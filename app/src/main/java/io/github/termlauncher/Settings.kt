package io.github.termlauncher

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private class Ask(val title: String, val initial: String, val swatches: Boolean = false, val ok: (String) -> Boolean)

private fun <T> List<T>.after(x: T) = this[(indexOf(x) + 1) % size]

private fun yes(on: Boolean) = if (on) "sì" else "no"

private val PREFIXES = listOf("", "> ", "$ ", "./", "- ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Settings(m: LauncherModel, close: () -> Unit, requestDefault: () -> Unit, show: (Sheet) -> Unit) {
    val look = LocalLook.current
    val c = m.config
    val t = c.theme
    var ask by remember { mutableStateOf<Ask?>(null) }
    val exportTheme = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { u -> m.export(u, true) } }
    val exportAll = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { u -> m.export(u, false) } }
    val import = rememberLauncherForActivityResult(OpenDocument()) { it?.let(m::import) }
    val font = rememberLauncherForActivityResult(OpenDocument()) { it?.let(m::importFont) }
    val location = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) m.setAutoLocation(true) else m.toast("permesso di posizione negato")
    }
    fun askColor(name: String, value: String, set: (Theme, String) -> Theme) {
        ask = Ask("$name (#RRGGBB)", value, swatches = true) { v ->
            isHexColor(v).also { if (it) m.theme { th -> set(th, v.uppercase()) } else m.toast("colore non valido") }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Line(look.backTo("impostazioni"), Modifier.fillMaxWidth(), accent = true, align = TextAlign.Start, onClick = close)
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).frame(look, 14.dp).padding(10.dp)) {
            Line(look.folder("Anteprima"), Modifier.fillMaxWidth(), accent = true)
            Line(t.prefix + t.format("Fotocamera"), Modifier.fillMaxWidth())
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Head("stile")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                STYLES.forEach { s ->
                    val on = s.style == t.style
                    Line(look.selected(on, s.style), Modifier.padding(vertical = 4.dp), accent = on) { m.update { it.applyStyle(s.style) } }
                }
            }
            Row2("ripristina questo stile", "...") { m.update { it.resetStyle() } }
            Row2("scritte e riquadri", if (look.plain) "semplici" else "da terminale") { m.theme { it.copy(deco = Deco.entries.after(it.deco)) } }
            Row2("ora grande", if (t.bigClock) "sì" else "no") { m.theme { it.copy(bigClock = !it.bigClock) } }

            Head("colori")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                PRESETS.forEach { (name, p) ->
                    val on = listOf(t.text, t.background, t.accent) == p
                    Line(look.selected(on, name), Modifier.padding(vertical = 4.dp), accent = on) {
                        m.theme { it.copy(text = p[0], background = p[1], accent = p[2]) }
                    }
                }
            }
            Row2("testo", t.text) { askColor("testo", t.text) { th, v -> th.copy(text = v) } }
            Row2("sfondo", t.background) { askColor("sfondo", t.background) { th, v -> th.copy(background = v) } }
            Row2("accento", t.accent) { askColor("accento", t.accent) { th, v -> th.copy(accent = v) } }

            Head("testo e spazi")
            Row2("spessore", mapOf(300 to "leggero", 400 to "normale", 500 to "medio", 700 to "grassetto")[t.weight].orEmpty()) {
                m.theme { it.copy(weight = WEIGHTS.after(it.weight)) }
            }
            Row2("font", if (t.font == "system") "di sistema" else t.font) {
                val fonts = if (m.userFont == null) FONTS - "file" else FONTS
                m.theme { it.copy(font = fonts.after(it.font)) }
            }
            Row2("carica font", ".ttf / .otf") { font.launch(arrayOf("*/*")) }
            Stepper("dimensione", t.size) { d -> m.theme { it.copy(size = it.size + d).sanitized() } }
            Stepper("spaziatura", t.spacing) { d -> m.theme { it.copy(spacing = it.spacing + 2 * d).sanitized() } }
            Row2("allineamento", listOf("sinistra", "centro", "destra")[t.align.ordinal]) {
                m.theme { it.copy(align = Align.entries.after(it.align)) }
            }
            Row2("lettere", listOf("Originali", "minuscole", "MAIUSCOLE")[t.letterCase.ordinal]) {
                m.theme { it.copy(letterCase = LetterCase.entries.after(it.letterCase)) }
            }
            Row2("prefisso", t.prefix.ifEmpty { "nessuno" }) { m.theme { it.copy(prefix = PREFIXES.after(it.prefix)) } }
            Row2("prefisso personalizzato", "...") {
                ask = Ask("prefisso (max 7 caratteri)", t.prefix.trim()) { v ->
                    m.theme { it.copy(prefix = if (v.isEmpty()) "" else v.take(7) + " ") }; true
                }
            }

            Head("home")
            c.blocks.forEach { b ->
                Row(Modifier.fillMaxWidth()) {
                    Line(look.check(b.on, b.type.label), Modifier.weight(1f).padding(vertical = 4.dp), align = TextAlign.Start) {
                        m.update { it.toggleBlock(b.type) }
                    }
                    Key("↑") { m.update { it.moveBlock(b.type, -1) } }
                    Key("↓") { m.update { it.moveBlock(b.type, 1) } }
                }
            }
            Row2("contenuto", if (c.bottom) "in basso" else "in alto") { m.update { it.copy(bottom = !it.bottom) } }

            Row2("doppio tocco blocca lo schermo", yes(c.doubleTapLock)) {
                m.update { it.copy(doubleTapLock = !it.doubleTapLock) }
                if (!c.doubleTapLock && !LockService.enabled) show(Sheet.LockAccess)
            }
            Row2("sfondo del blocco come il tema", yes(c.lockWallpaper)) {
                if (c.lockWallpaper) m.update { it.copy(lockWallpaper = false) } else show(Sheet.LockWallpaper)
            }

            Head("notifiche")
            Row2("accesso alle notifiche", if (m.noteAccess) "sì" else "no, imposta") { show(Sheet.NoteAccess) }
            val needAccess = { on: Boolean -> if (on && !m.noteAccess) show(Sheet.NoteAccess) }
            Row2("numero accanto alle app", yes(c.notifCount)) { m.update { it.copy(notifCount = !it.notifCount) }; needAccess(!c.notifCount) }
            Row2("in cima a tutte le app", yes(c.notifSection)) { m.update { it.copy(notifSection = !it.notifSection) }; needAccess(!c.notifSection) }
            Row2("swipe a destra nella home", yes(c.notifPanel)) { m.update { it.copy(notifPanel = !it.notifPanel) }; needAccess(!c.notifPanel) }
            Row2("testo delle notifiche", if (c.notifFull) "completo" else "una riga") { m.update { it.copy(notifFull = !it.notifFull) } }

            Head("meteo")
            Row2("città", c.city?.name ?: "da scegliere") { show(Sheet.PickCity) }
            Row2("posizione automatica", if (c.autoLocation) "sì" else "no") {
                if (c.autoLocation) m.setAutoLocation(false) else location.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            Row2("app da aprire", c.weatherApp?.let { m.byKey[it]?.label } ?: "da scegliere") { show(Sheet.PickWeatherApp) }

            Head("ricerca web")
            val engine = ENGINES.firstOrNull { it.second == c.searchUrl }
            Row2("motore", engine?.first ?: "personalizzato") {
                m.update { it.copy(searchUrl = ENGINES.map { e -> e.second }.after(it.searchUrl)) }
            }
            Row2("indirizzo personalizzato", "...") {
                ask = Ask("indirizzo, con %s al posto della ricerca", c.searchUrl) { v ->
                    isSearchUrl(v).also { if (it) m.update { x -> x.copy(searchUrl = v) } else m.toast("serve un indirizzo http(s) con %s") }
                }
            }

            val hidden = m.apps.filter { it.key in c.hidden }
            if (hidden.isNotEmpty()) {
                Head("app nascoste (tocca per mostrare)")
                hidden.forEach { a -> Row2(a.label, "mostra") { m.update { it.copy(hidden = it.hidden - a.key) } } }
            }

            Head("file")
            Row2("esporta tema", "json") { exportTheme.launch("term-launcher-tema.json") }
            Row2("esporta tutto", "json") { exportAll.launch("term-launcher.json") }
            Row2("importa", "json") { import.launch(arrayOf("*/*")) }

            Head("sistema")
            Row2("launcher predefinito", if (m.isDefault) "sì" else "no, imposta", requestDefault)
            Line(look.ui(if (look.plain) "dati meteo: open-meteo.com" else "# dati meteo: open-meteo.com"), Modifier.padding(vertical = 12.dp), align = TextAlign.Start)
        }
    }

    ask?.let { a ->
        Prompt(a.title, a.initial, { ask = null }, extra = {
            if (a.swatches) FlowRow(
                Modifier.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PRESETS.flatMap { it.second }.distinct().forEach { hex ->
                    Box(Modifier.size(36.dp).background(color(hex)).border(1.dp, look.text).clickable { if (a.ok(hex)) ask = null })
                }
            }
        }) { if (a.ok(it)) ask = null }
    }
}

@Composable
private fun Head(text: String) = Line(LocalLook.current.head(text), Modifier.fillMaxWidth().padding(top = 18.dp), accent = true, align = TextAlign.Start)

@Composable
private fun Row2(name: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Line(LocalLook.current.ui(name), Modifier.weight(1f), align = TextAlign.Start)
        Line(value, Modifier.padding(start = 12.dp), accent = true, align = TextAlign.End)
    }
}

@Composable
private fun Key(text: String, onClick: () -> Unit) {
    val look = LocalLook.current
    Box(
        Modifier.padding(horizontal = 4.dp, vertical = 2.dp).frame(look).size(40.dp, 36.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = look.style.copy(color = look.accent, fontSize = 18.sp)) }
}

@Composable
private fun Stepper(name: String, value: Int, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Line(LocalLook.current.ui("$name $value"), Modifier.weight(1f), align = TextAlign.Start)
        Key("-") { change(-1) }
        Key("+") { change(1) }
    }
}
