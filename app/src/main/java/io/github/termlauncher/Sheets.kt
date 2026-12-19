package io.github.termlauncher

import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Sheets(m: LauncherModel, sheet: Sheet, addWidget: (AppWidgetProviderInfo) -> Unit, go: (Sheet?) -> Unit) {
    val close = { go(null) }
    val c = m.config
    when (sheet) {
        is Sheet.App -> m.byKey[sheet.key]?.let { a ->
            val key = a.key
            val onHome = c.isOnHome(key)
            val inFolder = c.home.any { key in it.apps }
            val actions = shortcutsOf(m, a)
            Panel(a.label, close) {
                actions?.take(5)?.forEach { s -> MenuLine("› " + s.title) { close(); m.open(s) } }
                if (!onHome || inFolder) MenuLine(if (inFolder) "sposta fuori dalla cartella" else "aggiungi alla home") { m.update { it.place(key, null) }; close() }
                MenuLine("aggiungi widget...") { go(Sheet.AddFrom(key)) }
                MenuLine("metti in una cartella...") { go(Sheet.PickFolder(key)) }
                if (inFolder) {
                    MenuLine("sposta su") { m.update { it.moveApp(key, -1) } }
                    MenuLine("sposta giù") { m.update { it.moveApp(key, 1) } }
                }
                if (onHome) {
                    if (!inFolder) MenuLine("posizione e spazi...") { go(Sheet.Position(key)) }
                    MenuLine("togli dalla home") { m.update { it.removeFromHome(key) }; close() }
                }
                MenuLine("rinomina") { go(Sheet.Rename(key)) }
                val hidden = key in c.hidden
                MenuLine(if (hidden) "mostra nell'elenco" else "nascondi dall'elenco") {
                    m.update { it.copy(hidden = if (hidden) it.hidden - key else it.hidden + key) }; close()
                }
                MenuLine("informazioni app") { close(); m.info(a) }
                MenuLine("disinstalla") { close(); m.uninstall(a) }
            }
        }
        is Sheet.PickFolder -> Panel("cartella", close) {
            c.home.mapNotNull { it.folder }.forEach { f -> MenuLine(LocalLook.current.folder(f)) { m.update { it.place(sheet.key, f) }; close() } }
            MenuLine("+ nuova cartella") { go(Sheet.NewFolder(sheet.key)) }
        }
        is Sheet.NewFolder -> Prompt("nome della cartella", "", close) { name ->
            if (name.isNotEmpty()) m.update { it.place(sheet.key, name) }
            close()
        }
        is Sheet.Rename -> Prompt("nuovo nome (vuoto = originale)", m.byKey[sheet.key]?.label.orEmpty(), close) { name ->
            m.update { it.copy(names = if (name.isEmpty()) it.names - sheet.key else it.names + (sheet.key to name)) }
            close()
        }
        is Sheet.Folder -> Panel(LocalLook.current.folder(sheet.name), close) {
            MenuLine("posizione e spazi...") { go(Sheet.Position("~" + sheet.name)) }
            MenuLine("rinomina") { go(Sheet.RenameFolder(sheet.name)) }
            MenuLine("elimina cartella (le app restano)") { m.update { it.dissolveFolder(sheet.name) }; close() }
        }
        is Sheet.RenameFolder -> Prompt("nome della cartella", sheet.name, close) { name ->
            m.update { it.renameFolder(sheet.name, name) }
            close()
        }
        is Sheet.Entry -> c.entry(sheet.id)?.let { e ->
            Panel(if (e.widget != null) "widget" else e.name, close) {
                e.link?.let { Line(it, align = TextAlign.Start, maxLines = 2) }
                MenuLine("posizione e spazi...") { go(Sheet.Position(e.id)) }
                if (e.widget == null) MenuLine("rinomina") { go(Sheet.RenameEntry(e.id)) }
                MenuLine("togli dalla home") { m.remove(e); close() }
            }
        }
        is Sheet.RenameEntry -> Prompt("nuovo nome", c.entry(sheet.id)?.name.orEmpty(), close) { name ->
            if (name.isNotEmpty()) m.update { it.editEntry(sheet.id) { e -> e.copy(name = name) } }
            close()
        }
        is Sheet.Position -> c.entry(sheet.id)?.let { e -> PositionPanel(m, e, close) }
        Sheet.NewLink -> Prompt("indirizzo della pagina web", "", close) { text ->
            val url = webAddress(text)
            if (url == null) m.toast("indirizzo non valido") else go(Sheet.LinkName(url))
        }
        is Sheet.LinkName -> key(sheet) {
            Prompt("nome del collegamento", hostOf(sheet.url), close) { name ->
                val new = HomeEntry(link = sheet.url, name = name.ifEmpty { hostOf(sheet.url) })
                m.toast(if (c.entry(new.id) == null) "aggiunto alla home" else "è già nella home")
                m.update { it.addEntry(new) }
                close()
            }
        }
        is Sheet.AddFrom -> m.byKey[sheet.key]?.let { a -> AddFromPanel(m, a, close) { close(); addWidget(it) } }
        Sheet.PickWidget -> WidgetPanel(m, close) { close(); addWidget(it) }
        Sheet.ConfirmPin -> {
            val cancel = { m.pinRequest = null; close() }
            Panel("aggiungere alla home?", cancel) {
                Line(m.pinRequest?.shortcutInfo?.title.orEmpty(), align = TextAlign.Start)
                MenuLine("aggiungi") { m.acceptPin(); close() }
                MenuLine("annulla", cancel)
            }
        }
        Sheet.PickCity -> CityPrompt(m, close)
        Sheet.LockAccess -> Panel("blocco con doppio tocco", close) {
            if (!LockService.supported) Line("Serve Android 9 o successivo.", align = TextAlign.Start)
            else {
                Line("Attiva \"term-launcher: blocca schermo\" nelle impostazioni di accessibilità. Il launcher lo usa solo per bloccare lo schermo.", align = TextAlign.Start)
                MenuLine("apri accessibilità") { close(); m.start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                Restricted(m, close)
            }
        }
        Sheet.NoteAccess -> Panel("accesso alle notifiche", close) {
            Line("Il launcher potrà leggere tutte le notifiche. Restano solo in memoria: non vengono salvate né inviate.", align = TextAlign.Start)
            MenuLine("apri le impostazioni") { close(); m.start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            Restricted(m, close)
        }
        Sheet.LockWallpaper -> Panel("sfondo della schermata di blocco", close) {
            Line("Lo sfondo attuale verrà sostituito dal colore del tema. Android non permette di salvarlo: per riaverlo dovrai reimpostarlo a mano.", align = TextAlign.Start)
            MenuLine("sostituisci") { m.update { it.copy(lockWallpaper = true) }; close() }
            MenuLine("annulla", close)
        }
        Sheet.PickWeatherApp -> Panel("quale app apre il meteo?", close) {
            m.visible.forEach { a -> MenuLine(a.label) { m.update { it.copy(weatherApp = a.key) }; close() } }
        }
    }
}

@Composable
private fun PositionPanel(m: LauncherModel, e: HomeEntry, close: () -> Unit) {
    val edit = { change: (HomeEntry) -> HomeEntry -> m.update { it.editEntry(e.id, change) } }
    val side = e.align ?: m.config.theme.align
    Panel("posizione e spazi", close, if (e.end) Gravity.TOP else Gravity.BOTTOM) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Line(LocalLook.current.ui("sposta"), Modifier.weight(1f), align = TextAlign.Start)
            Key("↑") { m.update { it.moveEntry(e.id, -1) } }
            Key("↓") { m.update { it.moveEntry(e.id, 1) } }
        }
        Stepper("spazio sopra", e.gap) { d -> edit { it.copy(gap = it.gap + 8 * d) } }
        if (e.widget != null) Stepper("altezza", e.height) { d -> edit { it.copy(height = it.height + 20 * d) } }
        else {
            Row2("allineamento", if (e.align == null) "come la home" else ALIGN_NAMES[e.align.ordinal]) {
                edit { it.copy(align = (listOf(null) + Align.entries).after(it.align)) }
            }
            if (side != Align.CENTER) Stepper("distanza dal lato", e.shift) { d -> edit { it.copy(shift = it.shift + 8 * d) } }
        }
        Row2("in fondo allo schermo", yes(e.end)) { edit { it.copy(end = !it.end) } }
        MenuLine("ripristina") { edit { it.copy(gap = 0, shift = 0, align = null, end = false) } }
        MenuLine(LocalLook.current.ok, close)
    }
}

/** null finché non sono state lette. */
@Composable
private fun shortcutsOf(m: LauncherModel, a: AppItem): List<ShortcutInfo>? {
    val list by produceState<List<ShortcutInfo>?>(null, a.key) { value = withContext(Dispatchers.IO) { m.shortcuts(a) } }
    return list
}

@Composable
private fun AddFromPanel(m: LauncherModel, a: AppItem, close: () -> Unit, pick: (AppWidgetProviderInfo) -> Unit) {
    val look = LocalLook.current
    val pm = LocalContext.current.packageManager
    val actions = shortcutsOf(m, a)
    val widgets by produceState<List<Pair<String, AppWidgetProviderInfo>>?>(null, a.key) {
        value = withContext(Dispatchers.IO) {
            m.widgets.available().filter { it.provider.packageName == a.component.packageName && it.profile == a.user }
                .map { (it.loadLabel(pm) ?: a.label) to it }
        }
    }
    Panel("aggiungi alla home", close) {
        if (!m.isDefault) Line(look.ui("per vedere le azioni rapide imposta term-launcher come launcher predefinito"), align = TextAlign.Start)
        if (!actions.isNullOrEmpty()) {
            Line(look.head("azioni rapide"), accent = true, align = TextAlign.Start)
            actions.forEach { s -> MenuLine(s.title) { close(); m.addShortcut(s) } }
        }
        widgets?.let { list ->
            if (list.isNotEmpty()) Line(look.head("widget grafici"), accent = true, align = TextAlign.Start)
            list.forEach { (name, info) -> MenuLine(name) { pick(info) } }
            if (list.isEmpty() && actions?.isEmpty() == true && m.isDefault) Line(look.ui("questa app non ne offre"), align = TextAlign.Start)
        }
    }
}

/** Prima l'app, poi i suoi widget. */
@Composable
private fun WidgetPanel(m: LauncherModel, close: () -> Unit, pick: (AppWidgetProviderInfo) -> Unit) {
    val pm = LocalContext.current.packageManager
    val groups by produceState<List<Pair<String, List<Pair<String, AppWidgetProviderInfo>>>>?>(null) {
        value = withContext(Dispatchers.IO) {
            m.widgets.available().groupBy { it.provider.packageName }.map { (pkg, list) ->
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                app to list.map { (it.loadLabel(pm) ?: app) to it }
            }.sortedBy { normalize(it.first) }
        }
    }
    var open by remember { mutableStateOf<String?>(null) }
    Panel("scegli un widget", close) {
        groups?.forEach { (app, list) ->
            MenuLine(app) { open = if (open == app) null else app }
            if (open == app) list.forEach { (name, info) ->
                Line(name, Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 20.dp), accent = true, align = TextAlign.Start) { pick(info) }
            }
        } ?: Line("...", align = TextAlign.Start)
    }
}

/** Da Android 13 le app installate da un file hanno questi permessi bloccati finché l'utente non li sblocca. */
@Composable
private fun Restricted(m: LauncherModel, close: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33) return
    Line("Se la voce è bloccata: informazioni app, menu ⋮, \"Consenti impostazioni con limitazioni\".", align = TextAlign.Start)
    MenuLine("informazioni app") { close(); m.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${BuildConfig.APPLICATION_ID}"))) }
}

@Composable
private fun CityPrompt(m: LauncherModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    Prompt("città per il meteo", m.config.city?.name.orEmpty(), close, extra = {
        if (status.isNotEmpty()) Line(status)
        results.forEach { r -> MenuLine(r.label) { m.setCity(City(r.name, r.latitude, r.longitude)); close() } }
    }) { name ->
        if (name.isNotEmpty()) scope.launch {
            status = "cerco..."
            try {
                results = findCities(name)
                status = if (results.isEmpty()) "nessun risultato" else "scegli:"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "connessione non riuscita"
            }
        }
    }
}
