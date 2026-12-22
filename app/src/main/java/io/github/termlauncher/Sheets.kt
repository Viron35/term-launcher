package io.github.termlauncher

import android.content.Intent
import android.content.pm.LauncherActivityInfo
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Sheets(m: LauncherModel, sheet: Sheet, configure: (LauncherActivityInfo) -> Unit, go: (Sheet?) -> Unit) {
    val close = { go(null) }
    val c = m.config
    if (PrivateSheets(m, sheet, go)) return
    when (sheet) {
        is Sheet.App -> m.byKey[sheet.key]?.let { a ->
            val key = a.key
            val onHome = c.isOnHome(key)
            val inFolder = c.inFolder(key)
            val actions = shortcutsOf(m, a)
            val extra = configurableOf(m, a).orEmpty()
            Panel(a.label, close) {
                actions?.take(5)?.forEach { s -> MenuLine("› " + s.title) { close(); m.open(s) } }
                extra.forEach { i -> MenuLine(i.addLabel) { close(); configure(i) } }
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
        is Sheet.Rename -> Prompt("nuovo nome", m.byKey[sheet.key]?.label.orEmpty(), close, "Lascia vuoto per rimettere il nome originale.") { name ->
            m.update { it.copy(names = if (name.isEmpty()) it.names - sheet.key else it.names + (sheet.key to name)) }
            close()
        }
        is Sheet.Folder -> Panel(LocalLook.current.folder(sheet.name), close) {
            MenuLine("posizione e spazi...") { go(Sheet.Position("~" + sheet.name)) }
            MenuLine("rinomina") { go(Sheet.RenameFolder(sheet.name)) }
            MenuLine("elimina cartella") { m.update { it.dissolveFolder(sheet.name) }; close() }
            Tip("Eliminando la cartella, il contenuto resta nella home.")
        }
        is Sheet.RenameFolder -> Prompt("nome della cartella", sheet.name, close) { name ->
            m.update { it.renameFolder(sheet.name, name) }
            close()
        }
        is Sheet.Entry -> c.entry(sheet.id)?.let { e ->
            val inFolder = c.inFolder(e.id)
            Panel(e.name, close) {
                e.link?.let { Line(it, align = TextAlign.Start, maxLines = 2) }
                if (inFolder) {
                    MenuLine("sposta fuori dalla cartella") { m.update { it.place(e.id, null) }; close() }
                    MenuLine("sposta su") { m.update { it.moveApp(e.id, -1) } }
                    MenuLine("sposta giù") { m.update { it.moveApp(e.id, 1) } }
                } else MenuLine("posizione e spazi...") { go(Sheet.Position(e.id)) }
                MenuLine("metti in una cartella...") { go(Sheet.PickFolder(e.id)) }
                MenuLine("rinomina") { go(Sheet.RenameEntry(e.id)) }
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
        is Sheet.AddFrom -> m.byKey[sheet.key]?.let { a -> AddFromPanel(m, a, configure, close) }
        Sheet.PickWidget -> WidgetPanel(m, configure, close)
        Sheet.ConfirmPin -> {
            val cancel = { m.pinRequest = null; close() }
            Panel("aggiungere alla home?", cancel) {
                Line(m.pinRequest?.shortcutInfo?.title.orEmpty(), align = TextAlign.Start)
                MenuLine("aggiungi") { m.acceptPin(); close() }
                MenuLine("annulla", cancel)
            }
        }
        Sheet.PickCity -> CityPrompt(m, close)
        Sheet.LockAccess -> Panel("blocco dello schermo", close) {
            if (!LockService.supported) Tip("Serve Android 9 o successivo.")
            else {
                Tip("Attiva \"term-launcher: blocca schermo\" nelle impostazioni di accessibilità. Il launcher lo usa solo per bloccare lo schermo.")
                MenuLine("apri accessibilità") { close(); m.start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                Restricted(m, close)
            }
        }
        Sheet.NoteAccess -> Panel("accesso alle notifiche", close) {
            Tip("Il launcher potrà leggere tutte le notifiche. Restano solo in memoria: non vengono salvate né inviate.")
            MenuLine("apri le impostazioni") { close(); m.start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            Restricted(m, close)
        }
        Sheet.LockWallpaper -> Panel("sfondo del telefono", close) {
            Tip("Gli sfondi attuali della schermata di blocco e della home verranno sostituiti dal colore del tema, che si vedrà anche dietro le app aperte. Android non permette di salvarli: per riaverli dovrai reimpostarli a mano.")
            MenuLine("sostituisci") { m.update { it.copy(lockWallpaper = true) }; close() }
            MenuLine("annulla", close)
        }
        is Sheet.PickAction -> ActionPanel(m, sheet.gesture, go)
        Sheet.PickNotifApps -> NotifAppsPanel(m, close)
        Sheet.PickWeatherApp -> Panel("app da aprire con il meteo", close) {
            MenuLine("nessuna") { m.update { it.copy(weatherApp = null) }; close() }
            m.visible.forEach { a -> MenuLine(a.label) { m.update { it.copy(weatherApp = a.key) }; close() } }
        }
        else -> {} // in PrivateSheets
    }
}

@Composable
private fun PositionPanel(m: LauncherModel, e: HomeEntry, close: () -> Unit) {
    val edit = { change: (HomeEntry) -> HomeEntry -> m.update { it.editEntry(e.id, change) } }
    val side = e.align ?: m.config.theme.align
    Panel("posizione e spazi", close, if (e.end) Gravity.TOP else Gravity.BOTTOM) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Line(LocalLook.current.ui("sposta"), Modifier.weight(1f), align = TextAlign.Start)
            Key("↑") { m.update { it.moveEntry(e.id, -1) } }
            Key("↓") { m.update { it.moveEntry(e.id, 1) } }
        }
        Stepper("spazio sopra", e.gap) { d -> edit { it.copy(gap = it.gap + 8 * d) } }
        Stepper("spazio sotto", e.below) { d -> edit { it.copy(below = it.below + 8 * d) } }
        Row2("allineamento", if (e.align == null) "come la home" else ALIGN_NAMES[e.align.ordinal]) {
            edit { it.copy(align = (listOf(null) + Align.entries).after(it.align)) }
        }
        if (side != Align.CENTER) Stepper("distanza dal lato", e.shift) { d -> edit { it.copy(shift = it.shift + 8 * d) } }
        Row2("in fondo allo schermo", yes(e.end)) { edit { it.copy(end = !it.end) } }
        MenuLine("ripristina") { edit { it.copy(gap = 0, below = 0, shift = 0, align = null, end = false) } }
        MenuLine(LocalLook.current.ok, close)
    }
}

/** Le app dello stesso pacchetto si accendono insieme: le notifiche non le distinguono. */
@Composable
private fun NotifAppsPanel(m: LauncherModel, close: () -> Unit) {
    val look = LocalLook.current
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val picked = m.config.notifPicked.orEmpty()
    Panel("app con notifiche", close) {
        InputLine(query, { query = it }, look.filter, action = ImeAction.Done) { focus.clearFocus() }
        search(m.apps, query) { it.label }.forEach { a ->
            val id = packageId(a.key)
            key(a.key) { MenuLine(look.check(id in picked, a.label)) { m.update { it.toggleNotifApp(id) } } }
        }
        MenuLine(look.ok, close)
    }
}

/** null finché non sono state lette. */
@Composable
private fun shortcutsOf(m: LauncherModel, a: AppItem): List<ShortcutInfo>? {
    val list by produceState<List<ShortcutInfo>?>(null, a.key) { value = withContext(Dispatchers.IO) { m.shortcuts(a) } }
    return list
}

@Composable
private fun configurableOf(m: LauncherModel, a: AppItem): List<LauncherActivityInfo>? {
    val list by produceState<List<LauncherActivityInfo>?>(null, a.key) { value = withContext(Dispatchers.IO) { m.configurable(a) } }
    return list
}

/** I puntini dicono che la scelta continua nell'altra app. */
private val LauncherActivityInfo.addLabel get() = "+ ${label.toString().replaceFirstChar { it.lowercase() }}..."

/** I widget di term-launcher sono le azioni rapide di un'app, mostrate come testo. */
@Composable
private fun AddFromPanel(m: LauncherModel, a: AppItem, configure: (LauncherActivityInfo) -> Unit, close: () -> Unit) {
    val actions = shortcutsOf(m, a)
    val extra = configurableOf(m, a)
    Panel("aggiungi alla home", close) {
        NeedDefault(m)
        actions?.forEach { s -> MenuLine(s.title) { close(); m.addShortcut(s) } }
        extra?.forEach { i -> MenuLine(i.addLabel) { close(); configure(i) } }
        if (m.isDefault && actions?.isEmpty() == true && extra?.isEmpty() == true) Tip("Questa app non offre widget.")
    }
}

private enum class ActionStep { MAIN, APPS, SHORTCUTS, LINK }

/** Cosa fa un gesto della home. */
@Composable
private fun ActionPanel(m: LauncherModel, g: Gesture, go: (Sheet?) -> Unit) {
    val look = LocalLook.current
    var step by remember { mutableStateOf(ActionStep.MAIN) }
    var query by remember { mutableStateOf("") }
    val now = m.config.action(g)
    val pick = { a: GestureAction ->
        if (m.setGesture(g, a)) go(
            when {
                a.launcher == LauncherAction.LOCK && !LockService.enabled -> Sheet.LockAccess
                a.launcher == LauncherAction.NOTES && !m.noteAccess -> Sheet.NoteAccess
                else -> null
            },
        )
    }
    if (step == ActionStep.LINK) return Prompt("indirizzo della pagina web", now?.link.orEmpty(), { step = ActionStep.MAIN }) { text ->
        val url = webAddress(text)
        if (url == null) m.toast("indirizzo non valido") else pick(GestureAction(link = url))
    }
    Panel(g.label, { if (step == ActionStep.MAIN) go(null) else step = ActionStep.MAIN }) {
        when (step) {
            ActionStep.APPS -> {
                InputLine(query, { query = it }, look.filter, action = ImeAction.Done) {}
                search(m.apps, query) { it.label }.forEach { a -> key(a.key) { MenuLine(look.selected(a.key == now?.app, a.label)) { pick(GestureAction(app = a.key)) } } }
            }
            ActionStep.SHORTCUTS -> ShortcutGroups(m) { s -> pick(m.actionOf(s)) }
            else -> {
                if (now == null) Tip("Scegli cosa fa questo gesto. Puoi cambiarlo quando vuoi in impostazioni, gesti.")
                else if (now.app != null || now.pin != null || now.link != null) Line(look.selected(true, m.label(now)), accent = true, align = TextAlign.Start)
                MenuLine("apri un'app...") { step = ActionStep.APPS }
                MenuLine("azione rapida di un'app...") { step = ActionStep.SHORTCUTS }
                MenuLine("pagina web...") { step = ActionStep.LINK }
                LauncherAction.entries.filter { it != LauncherAction.PRIVATE || m.lock.ready }.forEach { a -> MenuLine(look.selected(now?.launcher == a, a.label)) { pick(GestureAction(launcher = a)) } }
                MenuLine(look.selected(now?.isNone == true, "nessuna azione")) { pick(GestureAction.NONE) }
            }
        }
    }
}

/** Le azioni rapide di tutte le app, da scegliere. */
@Composable
private fun ShortcutGroups(m: LauncherModel, configure: ((LauncherActivityInfo) -> Unit)? = null, pick: (ShortcutInfo) -> Unit) {
    val groups by produceState<List<Triple<AppItem, List<ShortcutInfo>, List<LauncherActivityInfo>>>?>(null) {
        value = withContext(Dispatchers.IO) {
            m.visible.map { Triple(it, m.shortcuts(it), if (configure == null) emptyList() else m.configurable(it)) }.filter { it.second.isNotEmpty() || it.third.isNotEmpty() }
        }
    }
    var open by remember { mutableStateOf<String?>(null) }
    NeedDefault(m)
    groups?.forEach { (a, list, extra) ->
        MenuLine(a.label) { open = if (open == a.key) null else a.key }
        if (open == a.key) {
            val inside = Modifier.fillMaxWidth().heightIn(min = LocalLook.current.rowHeight).padding(start = 20.dp)
            list.forEach { s -> Line(s.title, inside, accent = true, align = TextAlign.Start) { pick(s) } }
            extra.forEach { i -> Line(i.addLabel, inside, accent = true, align = TextAlign.Start) { configure?.invoke(i) } }
        }
    } ?: Line("...", align = TextAlign.Start)
}

/** Prima l'app, poi le sue azioni. */
@Composable
private fun WidgetPanel(m: LauncherModel, configure: (LauncherActivityInfo) -> Unit, close: () -> Unit) {
    Panel("scegli un widget", close) { ShortcutGroups(m, { close(); configure(it) }) { close(); m.addShortcut(it) } }
}

@Composable
private fun NeedDefault(m: LauncherModel) {
    if (!m.isDefault) Tip("Per vedere i widget imposta term-launcher come launcher predefinito.")
}

/** Da Android 13 le app installate da un file hanno questi permessi bloccati finché l'utente non li sblocca. */
@Composable
private fun Restricted(m: LauncherModel, close: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33) return
    Tip("Se la voce è bloccata: informazioni app, menu ⋮, \"Consenti impostazioni con limitazioni\".")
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
