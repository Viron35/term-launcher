package io.github.termlauncher

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Chiede il blocco del telefono (impronta, volto o PIN) e chiama [onOk] se riesce. */
@Composable
fun rememberDeviceCheck(m: LauncherModel, onOk: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val ok by rememberUpdatedState(onOk)
    val keyguard = rememberLauncherForActivityResult(StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) ok() }
    return remember(activity, keyguard) { { activity?.let { confirmDevice(it, m, { ok() }) { i -> keyguard.launch(i) } } } }
}

/** Apre la richiesta di sblocco del metodo scelto. Se riesce si entra in modalità privata. */
@Composable
fun rememberUnlock(m: LauncherModel, show: (Sheet) -> Unit): () -> Unit {
    val device = rememberDeviceCheck(m) { m.enterPrivate() }
    return {
        when (m.lock.method) {
            Unlock.PASSWORD -> show(Sheet.Unlock)
            Unlock.DEVICE -> device()
            null -> {}
        }
    }
}

private fun confirmDevice(activity: Activity, m: LauncherModel, ok: () -> Unit, fallback: (Intent) -> Unit) {
    val keyguard = activity.getSystemService(KeyguardManager::class.java)
    if (!keyguard.isDeviceSecure) return m.toast("il telefono non ha un blocco dello schermo", long = true)
    val title = "modalità privata"
    if (Build.VERSION.SDK_INT >= 30) {
        val prompt = BiometricPrompt.Builder(activity).setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = ok()
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                if (code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) m.toast(message.toString())
            }
        })
    } else {
        @Suppress("DEPRECATION")
        keyguard.createConfirmDeviceCredentialIntent(title, null)?.let(fallback) ?: m.toast("blocco del telefono non disponibile")
    }
}

private val MINUTE_STEPS = listOf(0, 1, 2, 5, 10, 15, 30, 60, MAX_MINUTES)

/** La pagina "ricerca privata" delle impostazioni. */
@Composable
fun PrivatePage(m: LauncherModel, show: (Sheet) -> Unit) {
    val look = LocalLook.current
    val lock = m.lock
    val ps = m.config.privateSearch
    m.resumes // i permessi si rileggono quando si torna dalle impostazioni di Android
    val useDevice = rememberDeviceCheck(m) { m.useDeviceLock(); m.toast("modalità privata attiva") }
    var pending by remember { mutableStateOf<Source?>(null) }
    val permissions = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        val s = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (m.granted(s)) m.setSource(s, true) else m.toast("permesso negato: \"${s.label}\" resta spenta")
    }
    val ask = { s: Source ->
        if (s == Source.FILES && Build.VERSION.SDK_INT >= 30) {
            // "Accesso a tutti i file" si concede da una pagina delle impostazioni, non con la richiesta di un permesso.
            m.setSource(s, true)
            m.start(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${BuildConfig.APPLICATION_ID}")))
        } else {
            pending = s
            permissions.launch(m.permissions(s))
        }
    }
    val search = { change: (PrivateSearch) -> PrivateSearch -> m.update { it.copy(privateSearch = change(it.privateSearch).sanitized()) } }
    val style = { change: (LockStyle) -> LockStyle -> search { it.copy(lock = change(it.lock)) } }

    Tip("È un filtro di comodità, non una protezione: chi ha il telefono sbloccato può comunque aprire Contatti, Galleria o i file.")
    if (!lock.ready) {
        Tip("In modalità privata la ricerca della home trova anche contatti, eventi, file e azioni delle app. Si entra scrivendo un comando nella ricerca e si esce con il lucchetto aperto.")
        MenuLine("attiva con una password del launcher") { show(Sheet.SetPassword()) }
        MenuLine("attiva con il blocco del telefono") { useDevice() }
        Tip("Dopo l'attivazione questa pagina compare solo in modalità privata.")
        return
    }

    Head("sblocco")
    Row2("metodo", lock.method?.label.orEmpty()) { if (lock.method == Unlock.PASSWORD) useDevice() else show(Sheet.SetPassword()) }
    if (lock.method == Unlock.PASSWORD) Row2("cambia password", "...") { show(Sheet.SetPassword()) }
    Row2("comando per entrare", lock.command) { show(Sheet.Command(exit = false)) }
    Row2("comando per uscire", lock.exitCommand) { show(Sheet.Command(exit = true)) }
    Tip("Scrivi il comando nella ricerca della home e conferma con invio. Chi non lo conosce non vede nessun segno della modalità privata.")

    Head("ritorno alla modalità pubblica")
    Row2("allo spegnimento dello schermo", yes(lock.onScreenOff)) { m.updateLock { it.copy(onScreenOff = !it.onScreenOff) } }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val n = lock.minutes
        Line(look.ui(if (n == 0) "dopo un tempo: no" else "dopo $n minut${if (n == 1) "o" else "i"} senza usare il launcher"), Modifier.weight(1f), align = TextAlign.Start)
        val step = { d: Int ->
            val i = MINUTE_STEPS.indexOfLast { it <= n }.coerceAtLeast(0)
            m.updateLock { it.copy(minutes = MINUTE_STEPS[(i + d).coerceIn(MINUTE_STEPS.indices)]) }
        }
        Key("-") { step(-1) }
        Key("+") { step(1) }
    }

    Head("fonti")
    ps.sources.forEach { so ->
        val s = so.kind ?: return@forEach
        val on = so.on
        key(s) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Line(look.check(on, s.label), Modifier.weight(1f).padding(vertical = 4.dp), align = TextAlign.Start) {
                    when {
                        on -> m.setSource(s, false)
                        m.granted(s) -> m.setSource(s, true)
                        else -> ask(s)
                    }
                }
                Key("↑") { search { it.move(s, -1) } }
                Key("↓") { search { it.move(s, 1) } }
            }
            if (on && !m.granted(s)) Row2("   permesso mancante", "concedi") { ask(s) }
            if (on && s == Source.FILES) Row2("   cartelle", ps.folders.size.toString() + " ›") { show(Sheet.PickFolders) }
            if (on && s == Source.APP_SEARCH) Row2("   app", m.searchApps.size.toString() + " ›") { show(Sheet.PickSearchApps) }
        }
    }
    Stepper("risultati per fonte", ps.max) { d -> search { it.copy(max = it.max + d) } }
    Tip("Il testo dei messaggi, gli SMS, le email e le note delle altre app non si possono cercare: Android non lo permette. Per quelli c'è \"cerca in un'app\". Le azioni rapide si vedono solo con term-launcher come launcher predefinito.")

    Head("lucchetto")
    val shown = m.config.blocks.any { it.type == BlockType.LOCK && it.on }
    Row2("mostra nella home", yes(shown)) { m.update { it.toggleBlock(BlockType.LOCK) } }
    if (!shown) Tip("Senza lucchetto si esce scrivendo \"${lock.exitCommand}\" nella ricerca o con il ritorno automatico.")
    val ls = ps.lock
    Row2("aspetto", ls.text) { style { it.copy(text = LOCK_TEXTS.getOrElse(LOCK_TEXTS.indexOf(it.text) + 1) { LOCK_TEXTS.first() }) } }
    Row2("testo personalizzato", "...") { show(Sheet.LockText) }
    val size = if (ls.size > 0) ls.size else m.config.theme.size
    Stepper("dimensione", size) { d -> style { it.copy(size = size + 2 * d) } }
    Row2("allineamento", if (ls.align == null) "come la home" else ALIGN_NAMES[ls.align.ordinal]) {
        style { it.copy(align = (listOf(null) + Align.entries).after(it.align)) }
    }
    Stepper("spazio sopra", ls.gap) { d -> style { it.copy(gap = it.gap + 8 * d) } }
    Row2("in fondo allo schermo", yes(ls.end)) { style { it.copy(end = !it.end) } }
    Tip("Per spostarlo fra le altre righe: home, righe. Toccandolo si torna subito in modalità pubblica.")

    Head("disattiva")
    MenuLine("disattiva la modalità privata") { m.disablePrivate(); m.toast("modalità privata disattivata") }
    Tip("Dimentica password e comandi. Le fonti scelte restano.")
}

/** Le finestre della modalità privata; falso se [sheet] non è una di queste. */
@Composable
fun PrivateSheets(m: LauncherModel, sheet: Sheet, go: (Sheet?) -> Unit): Boolean {
    val close = { go(null) }
    val look = LocalLook.current
    val ps = m.config.privateSearch
    val search = { change: (PrivateSearch) -> PrivateSearch -> m.update { it.copy(privateSearch = change(it.privateSearch).sanitized()) } }
    when (sheet) {
        Sheet.Unlock -> Prompt("password", "", close, secret = true) { pw -> m.tryPassword(pw) { ok -> if (ok) close() } }
        is Sheet.SetPassword -> key(sheet) {
            val first = sheet.confirm
            if (first == null) Prompt("nuova password", "", close, "Almeno 4 caratteri. Se la dimentichi, per riavere la modalità privata dovrai cancellare i dati del launcher.", secret = true) { pw ->
                if (pw.length < 4) m.toast("almeno 4 caratteri") else go(Sheet.SetPassword(pw))
            } else Prompt("ripeti la password", "", close, secret = true) { pw ->
                if (pw != first) { m.toast("le password non coincidono"); go(Sheet.SetPassword()) }
                else { m.setPassword(pw); m.toast("modalità privata attiva"); close() }
            }
        }
        is Sheet.Contact -> {
            val actions by produceState<List<Pair<String, Intent>>?>(null, sheet.hit) { value = withContext(Dispatchers.IO) { m.contactActions(sheet.hit) } }
            Panel(sheet.hit.title, close) {
                actions?.forEach { (label, intent) -> MenuLine(label) { close(); m.start(intent) } } ?: Line("...", align = TextAlign.Start)
            }
        }
        Sheet.PickFolders -> {
            val top by produceState<List<String>?>(null) { value = withContext(Dispatchers.IO) { m.topFolders() } }
            Panel("cartelle dei file", { close(); m.indexFiles() }) {
                if (!m.granted(Source.FILES)) Tip("Concedi prima l'accesso ai file.")
                (top.orEmpty() + ps.folders).distinct().forEach { f ->
                    key(f) { MenuLine(look.check(f in ps.folders, f)) { search { it.copy(folders = if (f in it.folders) it.folders - f else it.folders + f) } } }
                }
                Tip("Si cerca anche nelle sottocartelle.")
                MenuLine(look.ok) { close(); m.indexFiles() }
            }
        }
        Sheet.PickSearchApps -> {
            val candidates by produceState<List<AppItem>?>(null, m.visible) {
                value = withContext(Dispatchers.IO) {
                    val ok = m.searchable(m.visible.map { it.component.packageName }.distinct()).toSet()
                    m.visible.filter { it.component.packageName in ok }.distinctBy { it.component.packageName }
                }
            }
            val chosen = m.searchApps
            Panel("app in cui cercare", close) {
                candidates?.forEach { a ->
                    val pkg = a.component.packageName
                    key(pkg) { MenuLine(look.check(pkg in chosen, a.label)) { search { it.copy(searchApps = if (pkg in chosen) chosen - pkg else chosen + pkg) } } }
                } ?: Line("...", align = TextAlign.Start)
                if (candidates?.isEmpty() == true) Tip("Nessuna app installata offre una ricerca che il launcher possa aprire.")
                MenuLine(look.ok, close)
            }
        }
        is Sheet.Command -> {
            val now = if (sheet.exit) m.lock.exitCommand else m.lock.command
            val other = if (sheet.exit) m.lock.command else m.lock.exitCommand
            Prompt(if (sheet.exit) "comando per uscire" else "comando per entrare", now, close, "Una parola, senza spazi. Maiuscole e minuscole non contano.") { v ->
                val cmd = commandOf(v)
                when {
                    cmd == null -> m.toast("una parola, senza spazi")
                    cmd.equals(other, ignoreCase = true) -> m.toast("deve essere diverso dall'altro comando")
                    else -> { m.updateLock { if (sheet.exit) it.copy(exitCommand = cmd) else it.copy(command = cmd) }; close() }
                }
            }
        }
        Sheet.LockText -> Prompt("testo del lucchetto", ps.lock.text, close, "Al massimo $MAX_LOCK_TEXT caratteri. Lascia vuoto per il simbolo.") { v ->
            search { it.copy(lock = it.lock.copy(text = v)) }
            close()
        }
        else -> return false
    }
    return true
}
