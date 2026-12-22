package io.github.termlauncher

import android.Manifest
import android.app.Application
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.OpenableColumns
import android.service.notification.NotificationListenerService
import android.telecom.TelecomManager
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.Collator
import kotlin.coroutines.resume
import kotlin.math.abs

class AppItem(val key: String, val label: String, val component: ComponentName, val user: UserHandle)

val ShortcutInfo.title get() = shortcutName(shortLabel?.toString(), longLabel?.toString(), id)

private const val WEATHER_MAX_AGE = 30 * 60_000L

class LauncherModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("launcher", 0)
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val users = app.getSystemService(UserManager::class.java)
    private val fontsDir = File(app.filesDir, "fonts")

    var config by mutableStateOf(decodeConfig(prefs.getString("config", null)))
        private set
    private var installed by mutableStateOf<List<AppItem>>(emptyList())
    var weather by mutableStateOf(
        prefs.getString("weather", null)?.let { runCatching { json.decodeFromString<Weather>(it) }.getOrNull() },
    )
        private set
    var weatherFailed by mutableStateOf(false)
        private set
    /** I font caricati dall'utente, per valore nel tema ([USER_FONT] seguito dal nome del file), in ordine alfabetico. */
    var userFonts by mutableStateOf(loadFonts())
        private set

    /** Collegamento che un'altra app chiede di mettere nella home, in attesa di conferma. */
    var pinRequest by mutableStateOf<LauncherApps.PinItemRequest?>(null)

    var isDefault by mutableStateOf(false)
        private set

    /** Vero solo la prima volta che viene chiamata dopo l'installazione. */
    fun firstOpen(): Boolean = !prefs.getBoolean("asked", false).also { prefs.edit().putBoolean("asked", true).apply() }

    fun checkDefault() {
        isDefault = if (Build.VERSION.SDK_INT >= 29) {
            app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        } else {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            app.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == app.packageName
        }
    }

    /** Cresce a ogni pressione del tasto home. */
    var homePresses by mutableIntStateOf(0)

    /** App installate, con i nomi scelti dall'utente, in ordine alfabetico. */
    val apps by derivedStateOf {
        val collator = Collator.getInstance()
        installed.map { a -> config.names[a.key]?.let { AppItem(a.key, it, a.component, a.user) } ?: a }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }
    val byKey by derivedStateOf { apps.associateBy { it.key } }
    val visible by derivedStateOf { apps.filter { it.key !in config.hidden } }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            shortcutCache = null
            installed.filter { it.component.packageName == packageName && it.user == user }
                .forEach { gone -> update { it.uninstalled(gone.key) } }
            val serial = users.getSerialNumberForUser(user)
            config.entries.filter { it.pin?.pkg == packageName && it.pin.user == serial }
                .forEach { gone -> update { it.removeFromHome(gone.id) } }
            reload()
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) { shortcutCache = null; reload() }
        override fun onPackageChanged(packageName: String, user: UserHandle) { shortcutCache = null; reload() }
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    init {
        launcherApps.registerCallback(callback)
        reload()
    }

    override fun onCleared() {
        launcherApps.unregisterCallback(callback)
        exitPrivate()
    }

    fun update(change: (Config) -> Config) {
        val old = config
        config = change(old)
        if (config.lockWallpaper && (!old.lockWallpaper || old.theme.background != config.theme.background)) setWallpaper()
        prefs.edit().putString("config", json.encodeToString(Config.serializer(), config)).apply()
    }

    private var wallpaperJob: Job? = null

    private fun setWallpaper() {
        wallpaperJob?.cancel()
        wallpaperJob = viewModelScope.launch {
            delay(600) // provando più colori di fila si applica solo l'ultimo
            val color = AndroidColor.parseColor(config.theme.background)
            val (home, lock) = withContext(Dispatchers.IO) {
                runCatching {
                    val screen = app.resources.displayMetrics
                    val image = Bitmap.createBitmap(screen.widthPixels, screen.heightPixels, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                    // Due chiamate: con i due flag insieme ColorOS cambia solo la home. Quello della home si vede, sfocato, dietro le app aperte.
                    applyWallpaper(image, WallpaperManager.FLAG_SYSTEM) to applyWallpaper(image, WallpaperManager.FLAG_LOCK)
                }.getOrDefault(false to false)
            }
            when {
                !home && !lock -> toast("sfondo non modificato")
                !lock -> toast("sfondo della schermata di blocco non modificato: impostalo dalle impostazioni del telefono", long = true)
                !home -> toast("sfondo della home non modificato: impostalo dalle impostazioni del telefono", long = true)
            }
        }
    }

    /** Vero se Android ha registrato uno sfondo nuovo: ogni sfondo impostato riceve un id diverso. */
    private fun applyWallpaper(image: Bitmap, which: Int): Boolean = runCatching {
        val manager = WallpaperManager.getInstance(app)
        val before = manager.getWallpaperId(which)
        val result = manager.setBitmap(image, null, false, which)
        val after = manager.getWallpaperId(which)
        if (BuildConfig.DEBUG) Log.d("term-launcher", "sfondo which=$which risultato=$result id=$before->$after")
        result != 0 && after != before
    }.onFailure { Log.w("term-launcher", "sfondo which=$which", it) }.getOrDefault(false)

    // --- notifiche

    var noteAccess by mutableStateOf(false)
        private set

    /** Le notifiche delle app scelte: tutto il launcher legge da qui. */
    val notes by derivedStateOf {
        val allowed = config.notifAllowed ?: return@derivedStateOf Notes.items
        val serials = users.userProfiles.associateWith { users.getSerialNumberForUser(it) }
        Notes.items.filter { n -> serials[n.app.second]?.let { packageId(n.app.first, it) in allowed } == true }
    }

    /** Cancella le notifiche mostrate, non quelle delle app escluse. */
    fun dismissNotes() = if (config.notifAllowed == null) Notes.dismissAll() else Notes.dismiss(notes)

    private val counts by derivedStateOf { notes.groupBy { it.app }.mapValues { e -> e.value.sumOf { it.count } } }

    fun count(a: AppItem) = counts[a.component.packageName to a.user] ?: 0

    /** Numero da mostrare accanto al nome, 0 se l'opzione è spenta. */
    fun badge(a: AppItem) = if (config.notifCount) count(a) else 0

    /** Come [badge], per l'elenco di tutte le app. */
    fun listBadge(a: AppItem) = if (config.listCount) count(a) else 0

    /** App con notifiche, dalla più recente. */
    val noted by derivedStateOf {
        groupRecent(notes, { it.app }, { it.time }).flatMap { (app, _) ->
            visible.filter { it.component.packageName == app.first && it.user == app.second }
        }
    }

    fun checkNoteAccess() {
        noteAccess = app.packageName in NotificationManagerCompat.getEnabledListenerPackages(app)
        if (noteAccess && Notes.service == null) {
            runCatching { NotificationListenerService.requestRebind(ComponentName(app, NoteService::class.java)) }
        }
    }

    fun theme(change: (Theme) -> Theme) = update { it.copy(theme = change(it.theme)) }

    private var reloadJob: Job? = null

    private fun reload() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            installed = withContext(Dispatchers.IO) {
                users.userProfiles.flatMap { user ->
                    val serial = users.getSerialNumberForUser(user)
                    runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList())
                        .filter { it.componentName.packageName != app.packageName }
                        .map { AppItem("${it.componentName.flattenToShortString()}#$serial", it.label.toString(), it.componentName, user) }
                }
            }
        }
    }

    fun toast(text: String, long: Boolean = false) = Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    fun open(a: AppItem) {
        runCatching { launcherApps.startMainActivity(a.component, a.user, null, null) }
            .onFailure { toast("impossibile aprire ${a.label}") }
    }

    /** Apre un link o un collegamento della home. */
    fun open(e: HomeEntry) {
        if (e.link != null) return openLink(e.link)
        if (e.pin?.let(::openPin) == false) toast("impossibile aprire ${e.name}")
    }

    private fun openLink(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun openPin(p: Pin) = runCatching { launcherApps.startShortcut(p.pkg, p.id, null, null, users.getUserForSerialNumber(p.user)!!) }.isSuccess

    /** L'app scelta per il meteo; falso se non c'è e va mostrata la pagina delle impostazioni. */
    fun openWeatherApp(): Boolean {
        val a = config.weatherApp?.let { byKey[it] }
        if (a == null || (config.city == null && !config.autoLocation)) return false
        open(a)
        return true
    }

    // --- gesti

    /** Esegue un'azione che apre un'app o una pagina; falso se quello che era stato scelto non esiste più. */
    fun run(a: GestureAction): Boolean {
        when {
            a.app != null -> if (installed.isNotEmpty()) open(byKey[a.app] ?: return false) // vuoto: l'elenco non è ancora stato letto
            a.link != null -> openLink(a.link)
            a.pin != null -> if (!openPin(a.pin)) {
                if (isDefault) return false
                toast("serve term-launcher come launcher predefinito")
            }
        }
        return true
    }

    fun label(a: GestureAction?) = when {
        a == null -> "da scegliere"
        a.app != null -> byKey[a.app]?.label ?: "app non installata"
        a.pin != null -> a.name
        a.link != null -> hostOf(a.link)
        else -> a.launcher?.label ?: "nessuna azione"
    }

    fun actionOf(s: ShortcutInfo) = GestureAction(pin = pinOf(s), name = s.title)

    /** Falso, con un avviso, se la scelta non si può fare. */
    fun setGesture(g: Gesture, a: GestureAction): Boolean {
        val new = config.withGesture(g, a)
        if (new == null) {
            toast("prima scegli un altro gesto per aprire le impostazioni o tutte le app", long = true)
            return false
        }
        val old = config.action(g)?.pin
        update { new }
        setOfNotNull(old, a.pin).forEach(::syncPins)
        return true
    }

    /** Azioni rapide offerte dall'app ("Aggiungi promemoria"...). Android le mostra solo al launcher predefinito. */
    fun shortcuts(a: AppItem): List<ShortcutInfo> {
        val query = LauncherApps.ShortcutQuery().setActivity(a.component).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
        )
        return runCatching { launcherApps.getShortcuts(query, a.user) }.getOrNull().orEmpty()
            .filter { it.isEnabled }.sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
    }

    fun open(s: ShortcutInfo) {
        runCatching { launcherApps.startShortcut(s, null, null) }.onFailure { toast("impossibile aprire ${s.title}") }
    }

    private fun pinOf(s: ShortcutInfo) = Pin(s.`package`, s.id, users.getSerialNumberForUser(s.userHandle))

    /** Aggancia le azioni rapide di quell'app ancora in uso e sgancia le altre. */
    private fun syncPins(p: Pin) {
        runCatching { launcherApps.pinShortcuts(p.pkg, pinned(p), users.getUserForSerialNumber(p.user)!!) }
    }

    private fun pinned(p: Pin) = config.pins.filter { it.pkg == p.pkg && it.user == p.user }.map { it.id }

    /** Mette nella home un'azione rapida, come riga di testo. */
    fun addShortcut(s: ShortcutInfo) {
        val pin = pinOf(s)
        val e = HomeEntry(pin = pin, name = s.title)
        if (config.entry(e.id) != null) return toast("è già nella home")
        runCatching { launcherApps.pinShortcuts(pin.pkg, (pinned(pin) + pin.id).distinct(), s.userHandle) }
            .onFailure { return toast("non aggiunto alla home") }
        update { it.addEntry(e) }
        homePresses++
    }

    fun acceptPin() {
        val request = pinRequest ?: return
        pinRequest = null
        accept(request)
    }

    private fun accept(request: LauncherApps.PinItemRequest) {
        val s = request.shortcutInfo ?: return
        val e = HomeEntry(pin = pinOf(s), name = s.title)
        if (config.entry(e.id) != null) return toast("è già nella home")
        if (!runCatching { request.accept() }.getOrDefault(false)) return toast("collegamento non aggiunto")
        update { it.addEntry(e) }
    }

    /**
     * Collegamenti da configurare nell'app che li offre: un contatto da chiamare, una chat...
     * Il telefono mostra anche quelli dei contatti, perché di solito "chiamata diretta" sta lì.
     */
    fun configurable(a: AppItem): List<LauncherActivityInfo> {
        val pkg = a.component.packageName
        val contacts = if (pkg != app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) null else {
            app.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS), 0)?.activityInfo?.packageName
        }
        return listOfNotNull(pkg, contacts).distinct()
            .flatMap { runCatching { launcherApps.getShortcutConfigActivityList(it, a.user) }.getOrDefault(emptyList()) }
    }

    fun configIntent(info: LauncherActivityInfo) = runCatching { launcherApps.getShortcutConfigActivityIntent(info) }.getOrNull()

    /** Collegamento appena creato in un'altra app: l'utente l'ha già scelto lì, non serve chiedere conferma. */
    fun configured(data: Intent?) {
        val request = data?.let { runCatching { launcherApps.getPinItemRequest(it) }.getOrNull() }
        if (request?.isValid != true || request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            return toast("collegamento di un tipo non supportato")
        }
        accept(request)
        homePresses++
    }

    /** Toglie dalla home un link o un collegamento. */
    fun remove(e: HomeEntry) {
        update { it.removeFromHome(e.id) }
        e.pin?.let(::syncPins)
    }

    // --- modalità privata

    private val sources = PrivateSources(app)

    /** Come si sblocca. Sta in una chiave a parte: l'export legge solo [config]. */
    var lock by mutableStateOf(prefs.getString("privateLock", null)?.let { runCatching { json.decodeFromString<PrivateLock>(it) }.getOrNull()?.sanitized() } ?: PrivateLock())
        private set

    /** Mai salvato: dopo un riavvio del launcher o del telefono si riparte in modalità pubblica. */
    var privateMode by mutableStateOf(false)
        private set

    fun updateLock(change: (PrivateLock) -> PrivateLock) {
        lock = change(lock).sanitized()
        prefs.edit().putString("privateLock", json.encodeToString(PrivateLock.serializer(), lock)).apply()
        if (privateMode) { watch(); touch() }
    }

    /** Attiva la modalità privata con una password; poi si è già dentro. */
    fun setPassword(password: String) = viewModelScope.launch {
        val hash = withContext(Dispatchers.Default) { hashPassword(password) }
        updateLock { it.copy(method = Unlock.PASSWORD, hash = hash) }
        enterPrivate()
    }

    fun useDeviceLock() {
        updateLock { it.copy(method = Unlock.DEVICE, hash = "") }
        enterPrivate()
    }

    /** Dimentica password e comandi e torna pubblica. */
    fun disablePrivate() {
        exitPrivate()
        updateLock { PrivateLock() }
    }

    private var failures = 0
    private var waitUntil = 0L

    /** Dopo cinque password sbagliate si aspetta mezzo minuto. */
    fun tryPassword(password: String, done: (Boolean) -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (now < waitUntil) return toast("troppi tentativi: riprova fra ${(waitUntil - now) / 1000 + 1} secondi")
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { checkPassword(password, lock.hash) }
            if (ok) { failures = 0; enterPrivate() } else {
                failures++
                if (failures >= 5) { failures = 0; waitUntil = SystemClock.elapsedRealtime() + 30_000 }
                toast("password errata")
            }
            done(ok)
        }
    }

    fun enterPrivate() {
        if (!lock.ready) return
        privateMode = true
        watch()
        touch()
        prepareSources()
    }

    fun exitPrivate() {
        if (!privateMode) return
        privateMode = false
        watch()
        fileIndex = emptyList()
        shortcutCache = null
        indexJob?.cancel()
    }

    private var screenOff: BroadcastReceiver? = null
    private var idleJob: Job? = null
    private var idleAt = Long.MAX_VALUE

    /** Accende e spegne i controlli del ritorno automatico secondo lo stato. */
    private fun watch() {
        val want = privateMode && lock.onScreenOff
        if (want && screenOff == null) {
            screenOff = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = exitPrivate() }
                .also { ContextCompat.registerReceiver(app, it, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED) }
        } else if (!want && screenOff != null) {
            runCatching { app.unregisterReceiver(screenOff) }
            screenOff = null
        }
        if (!privateMode || lock.minutes <= 0) { idleJob?.cancel(); idleAt = Long.MAX_VALUE }
    }

    /** Ogni tocco nel launcher rimanda il ritorno automatico. Il tempo conta anche mentre il telefono dorme. */
    fun touch() {
        if (!privateMode || lock.minutes <= 0) return
        idleAt = SystemClock.elapsedRealtime() + lock.minutes * 60_000L
        idleJob?.cancel()
        idleJob = viewModelScope.launch { delay(lock.minutes * 60_000L); exitPrivate() }
    }

    /** Al ritorno nel launcher: se è passato il tempo, si esce prima di mostrare qualcosa. */
    fun checkIdle() {
        if (privateMode && SystemClock.elapsedRealtime() >= idleAt) exitPrivate()
    }

    /** Cresce a ogni ritorno nel launcher: i permessi concessi altrove si rileggono. */
    var resumes by mutableIntStateOf(0)
        private set

    fun resumed() {
        resumes++
        // L'accesso ai file si concede da una pagina di Android: l'indice va fatto al ritorno.
        if (privateMode && privateSearch.isOn(Source.FILES) && fileIndex.isEmpty() && indexJob?.isActive != true && granted(Source.FILES)) indexFiles()
    }

    private var fileIndex: List<FileEntry> = emptyList()
    private var indexedAt = 0L
    private var indexJob: Job? = null
    @Volatile private var shortcutCache: List<ShortcutHit>? = null

    private val privateSearch get() = config.privateSearch

    private fun prepareSources() {
        if (privateSearch.isOn(Source.FILES)) indexFiles()
    }

    /** Rilegge le cartelle dei file, in background. */
    fun indexFiles() {
        if (!privateMode) return
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            val folders = privateSearch.folders
            fileIndex = withContext(Dispatchers.IO) { sources.indexFiles(folders) }
            indexedAt = SystemClock.elapsedRealtime()
        }
    }

    fun permissions(s: Source) = sources.permissions(s)

    fun granted(s: Source) = sources.granted(s)

    fun setSource(s: Source, on: Boolean) {
        update { it.copy(privateSearch = it.privateSearch.set(s, on)) }
        if (on && s == Source.FILES) indexFiles()
    }

    fun topFolders() = sources.topFolders()

    /** Le app in cui cercare: quelle scelte o, finché non si sceglie, quelle installate con uno schema noto. */
    val searchApps get() = privateSearch.searchApps ?: visible.map { it.component.packageName }.distinct().filter { it in KNOWN_SEARCH }

    fun searchable(packages: List<String>) = sources.searchable(packages)

    /** I risultati di ogni fonte accesa, tranne le app. Fuori dalla modalità privata non legge niente. */
    suspend fun searchPrivate(q: String): Map<Source, List<Hit>> {
        if (!privateMode || q.isBlank()) return emptyMap()
        val max = privateSearch.max
        if (privateSearch.isOn(Source.FILES) && SystemClock.elapsedRealtime() - indexedAt > 10 * 60_000L && indexJob?.isActive != true) indexFiles()
        return coroutineScope {
            privateSearch.active.filter { it != Source.APPS }.map { s ->
                async(Dispatchers.IO) {
                    s to runCatching {
                        when (s) {
                            Source.CONTACTS -> sources.contacts(q, max)
                            Source.CALENDAR -> sources.events(q, max)
                            Source.FILES -> findFiles(fileIndex, q, max)
                            Source.SHORTCUTS -> search(shortcutHits(), q) { it.title }.take(max)
                            Source.APP_SEARCH -> appSearchHits(q).take(max)
                            Source.APPS -> emptyList()
                        }
                    }.onFailure { Log.w("term-launcher", "ricerca $s", it) }.getOrDefault(emptyList())
                }
            }.awaitAll().toMap()
        }.takeIf { privateMode }.orEmpty()
    }

    private fun shortcutHits(): List<ShortcutHit> = shortcutCache ?: visible.flatMap { a -> shortcuts(a).map { ShortcutHit(it, a.label) } }.also { shortcutCache = it }

    private fun appSearchHits(q: String): List<AppSearchHit> {
        val chosen = searchApps.toSet()
        return visible.filter { it.component.packageName in chosen }.distinctBy { it.component.packageName }
            .map { AppSearchHit(it.component.packageName, it.label, q) }
    }

    fun contactActions(c: ContactHit) = runCatching { sources.contactActions(c) }.getOrDefault(emptyList())

    /** Apre un risultato; i contatti hanno un loro menu, che apre la home. */
    fun open(h: Hit) {
        when (h) {
            is ContactHit -> {}
            is EventHit -> start(sources.openEvent(h))
            is FileHit -> sources.openFile(h)?.let(::start) ?: toast("impossibile aprire ${h.title}")
            is ShortcutHit -> open(h.info)
            is AppSearchHit -> sources.appSearch(h.pkg, h.query)?.let(::start) ?: toast("impossibile cercare in ${h.label}")
        }
    }

    // --- aggiornamenti

    /** Ultima versione pubblicata, se è più nuova di quella installata. */
    var release by mutableStateOf(newer(prefs.getString("release", null)))
        private set
    private var releaseJob: Job? = null

    /** Segno accanto alle impostazioni quando c'è una versione nuova. */
    val updateMark get() = if (config.updateCheck && release != null) " [*]" else ""

    private fun newer(tag: String?) = tag?.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }

    fun openRelease() = start(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)))

    private val updatesDir = File(app.cacheDir, "updates")

    /** Avanzamento del download dell'aggiornamento in percentuale, -1 finché non si sa; null se non è in corso. */
    var downloading by mutableStateOf<Int?>(null)
        private set
    private var downloadJob: Job? = null

    // Dopo l'aggiornamento l'APK appena installato non serve più.
    init { cleanUpdates() }

    private fun cleanUpdates() {
        val names = updatesDir.list() ?: return
        staleUpdates(names.toList(), release).forEach { File(updatesDir, it).delete() }
    }

    /** Scarica l'APK dell'ultima versione e chiede ad Android di installarlo; senza APK nella release apre la pagina su GitHub. */
    fun downloadRelease() {
        if (downloadJob?.isActive == true) return
        downloading = -1
        downloadJob = viewModelScope.launch {
            try {
                val r = latestRelease()
                release = newer(r.tag)
                prefs.edit().putString("release", r.tag).putLong("releaseAt", System.currentTimeMillis()).apply()
                val tag = release ?: return@launch toast("hai già l'ultima versione")
                val url = r.apk ?: return@launch openRelease()
                cleanUpdates()
                val file = File(updatesDir, apkName(tag))
                // Un APK già scaricato, per esempio prima di annullare l'installazione, non si riscarica.
                if (!file.exists() || checkApk(file) != null) {
                    file.delete()
                    updatesDir.mkdirs()
                    download(url, file) { downloading = it }
                }
                checkApk(file)?.let { problem ->
                    file.delete()
                    return@launch toast(problem, long = true)
                }
                install(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("term-launcher", "download dell'aggiornamento", e)
                toast("download non riuscito, riprova")
            } finally {
                downloading = null
            }
        }
    }

    /** Null se [file] è un APK di term-launcher più nuovo di quello installato e con la stessa firma, altrimenti il motivo. */
    private suspend fun checkApk(file: File): String? = withContext(Dispatchers.IO) {
        val pm = app.packageManager
        @Suppress("DEPRECATION")
        val sign = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(file.path, sign) ?: return@withContext "l'APK scaricato non è valido"
        if (info.packageName != app.packageName || !isNewer(info.versionName ?: "", BuildConfig.VERSION_NAME)) {
            return@withContext "l'APK scaricato non è una versione più nuova"
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val theirs = info.signingInfo?.apkContentsSigners?.toSet()
            val ours = pm.getPackageInfo(app.packageName, sign).signingInfo?.apkContentsSigners?.toSet()
            // Android rifiuterebbe l'aggiornamento senza spiegare perché.
            if (theirs != null && ours != null && theirs != ours) {
                return@withContext "la firma è diversa da quella installata: esporta la configurazione e installa l'APK a mano"
            }
        }
        null
    }

    private fun install(file: File) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            // Va ricordato fuori dalla memoria: concedendo l'autorizzazione alcuni Android chiudono il launcher.
            prefs.edit().putString("installPending", file.name).apply()
            toast("consenti a term-launcher di installare app", long = true)
            start(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        start(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Al ritorno dalla pagina che autorizza a installare app riprende l'installazione, senza riscaricare. */
    fun resumeInstall() {
        val name = prefs.getString("installPending", null) ?: return
        prefs.edit().remove("installPending").apply()
        val file = File(updatesDir, name)
        when {
            !file.exists() -> {}
            app.packageManager.canRequestPackageInstalls() -> install(file)
            else -> toast("senza autorizzazione l'aggiornamento non si installa")
        }
    }

    /** Automatico una volta al giorno se l'opzione è attiva; [manual] controlla subito e dice com'è andata. */
    fun checkRelease(manual: Boolean = false) {
        val now = System.currentTimeMillis()
        if (releaseJob?.isActive == true) return
        if (!manual && (!config.updateCheck || now - prefs.getLong("releaseAt", 0) in 0 until UPDATE_INTERVAL)) return
        releaseJob = viewModelScope.launch {
            try {
                val tag = latestRelease().tag
                release = newer(tag)
                prefs.edit().putString("release", tag).putLong("releaseAt", now).apply()
                if (manual) toast(release?.let { "versione ${it.removePrefix("v")} disponibile" } ?: "hai già l'ultima versione")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Senza rete si riprova fra un'ora.
                prefs.edit().putLong("releaseAt", now - UPDATE_INTERVAL + 3_600_000L).apply()
                if (manual) toast("controllo non riuscito")
            }
        }
    }

    fun info(a: AppItem) {
        runCatching { launcherApps.startAppDetailsActivity(a.component, a.user, null, null) }
            .onFailure { toast("informazioni non disponibili") }
    }

    fun uninstall(a: AppItem) = start(
        Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.component.packageName}")).putExtra(Intent.EXTRA_USER, a.user),
    )

    fun start(intent: Intent) {
        runCatching { app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { toast("nessuna app per questa azione") }
    }

    fun searchWeb(query: String) =
        start(Intent(Intent.ACTION_VIEW, Uri.parse(config.searchUrl.replace("%s", Uri.encode(query)))))

    // --- meteo

    private var weatherJob: Job? = null

    fun refreshWeather(force: Boolean = false) {
        if (config.blocks.none { it.type == BlockType.WEATHER && it.on }) return
        if (force) weatherJob?.cancel() else if (weatherJob?.isActive == true) return
        val w = weather
        val fresh = w != null && abs(System.currentTimeMillis() - w.at) < WEATHER_MAX_AGE
        if (fresh && !force) return
        weatherJob = viewModelScope.launch {
            try {
                val place = (if (config.autoLocation) locate() else null) ?: config.city ?: return@launch
                val new = fetchWeather(place)
                weather = new
                weatherFailed = false
                prefs.edit().putString("weather", json.encodeToString(Weather.serializer(), new)).apply()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                weatherFailed = true
            }
        }
    }

    fun setCity(c: City) {
        update { it.copy(city = c, autoLocation = false) }
        weather = null
        refreshWeather(force = true)
    }

    fun setAutoLocation(on: Boolean) {
        update { it.copy(autoLocation = on) }
        weather = null
        refreshWeather(force = true)
    }

    private suspend fun locate(): City? {
        if (app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = app.getSystemService(LocationManager::class.java)
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER).firstOrNull { it in lm.allProviders } ?: return null
        val current: Location? = if (Build.VERSION.SDK_INT < 30) null else withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                lm.getCurrentLocation(provider, null, app.mainExecutor) { if (cont.isActive) cont.resume(it) }
            }
        }
        val l = current ?: lm.getLastKnownLocation(provider) ?: return null
        return City("qui", l.latitude, l.longitude)
    }

    // --- file

    fun export(uri: Uri, themeOnly: Boolean) {
        val file = if (themeOnly) ExportFile(theme = config.theme) else ExportFile(config = config)
        runCatching {
            app.contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(json.encodeToString(ExportFile.serializer(), file).toByteArray())
            }
        }.onSuccess { toast("esportato") }.onFailure { toast("esportazione non riuscita") }
    }

    fun import(uri: Uri) {
        val text = runCatching { app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull()
        val new = text?.let { importInto(config, it) } ?: return toast("file non valido")
        // Un file importato non deve cambiare da solo lo sfondo del telefono.
        update { new.copy(lockWallpaper = it.lockWallpaper) }
        weather = null
        refreshWeather(force = true)
        toast("importato")
    }

    /** Aggiunge un font a quelli caricati, senza usarlo; restituisce il suo valore per il tema, o null se il file non è un font. */
    fun importFont(uri: Uri): String? {
        val name = fontFileName(
            runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull(),
        )
        val tmp = File(app.cacheDir, "font")
        runCatching { app.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } } }
        if (loadFont(tmp) == null) {
            tmp.delete()
            toast("font non valido")
            return null
        }
        fontsDir.mkdirs()
        // Un font con lo stesso nome viene sostituito: di solito è lo stesso file caricato di nuovo.
        tmp.copyTo(File(fontsDir, name), overwrite = true)
        tmp.delete()
        userFonts = loadFonts()
        return USER_FONT + name
    }

    /** Elimina un font caricato; gli stili che lo usavano tornano al font del loro stile di partenza. */
    fun deleteFont(font: String) {
        val file = File(fontsDir, font.removePrefix(USER_FONT))
        if (!isUserFont(font) || file.parentFile != fontsDir) return
        file.delete()
        update { it.withoutFont(font) }
        userFonts = loadFonts()
    }

    private fun loadFonts(): Map<String, Typeface> {
        // Il font unico delle versioni precedenti diventa uno dei font caricati.
        val legacy = File(app.filesDir, "font")
        if (legacy.exists()) {
            fontsDir.mkdirs()
            legacy.renameTo(File(fontsDir, LEGACY_FONT.removePrefix(USER_FONT)))
        }
        val collator = Collator.getInstance()
        return fontsDir.listFiles().orEmpty().filter { it.isFile }.sortedWith { a, b -> collator.compare(a.name, b.name) }
            .mapNotNull { f -> loadFont(f)?.let { USER_FONT + f.name to it } }.toMap()
    }

    private fun loadFont(f: File): Typeface? =
        if (!f.exists()) null else runCatching { Typeface.Builder(f).build() }.getOrNull()
}
