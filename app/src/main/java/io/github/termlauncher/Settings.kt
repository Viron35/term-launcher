package io.github.termlauncher

import android.Manifest
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private class Ask(val title: String, val initial: String, val tip: String? = null, val swatches: Boolean = false, val ok: (String) -> Boolean)

/** Elenco con tutte le scelte, al posto di far girare i valori a ogni tocco. Con [custom] l'ultima voce fa scrivere un valore a mano. */
private class Choose(
    val title: String, val options: List<String>, val current: Int,
    val custom: String? = null, val onCustom: () -> Unit = {}, val pick: (Int) -> Unit,
)

/** Conferma prima di un'azione che fa perdere qualcosa. */
private class Confirm(val title: String, val tip: String, val action: String, val run: () -> Unit)

/** Le pagine con [parent] non stanno nell'elenco: ci si arriva da una riga di quella pagina, e "indietro" ci riporta. */
enum class Page(val title: String, val parent: Page? = null) {
    LOOK("stile e colori"), TEXT("testo"), FONT("font", TEXT), HOME("home"), GESTURES("gesti"), LIST("tutte le app"),
    NOTES("notifiche"), SEARCH("ricerca"), WEATHER("meteo"), PRIVATE("ricerca privata"), SYSTEM("sistema"),
}

internal val ALIGN_NAMES = listOf("sinistra", "centro", "destra")

internal fun <T> List<T>.after(x: T) = this[(indexOf(x) + 1) % size]

internal fun yes(on: Boolean) = if (on) "sì" else "no"

private val PREFIXES = listOf("", "> ", "$ ", "./", "- ")

private val WEIGHT_NAMES = mapOf(300 to "leggero", 400 to "normale", 500 to "medio", 700 to "grassetto")

/** Con [start] si apre una pagina precisa e "indietro" esce subito dalle impostazioni. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Settings(m: LauncherModel, listLook: Look, start: Page?, close: () -> Unit, requestDefault: () -> Unit, show: (Sheet) -> Unit) {
    val look = LocalLook.current
    val context = LocalContext.current
    val c = m.config
    val t = c.theme
    var page by remember { mutableStateOf(start) }
    val back = { val p = page; if (p == start) close() else page = p?.parent }
    BackHandler(onBack = back)
    var ask by remember { mutableStateOf<Ask?>(null) }
    var choose by remember { mutableStateOf<Choose?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    // Il font che si sta provando nell'anteprima: diventa quello del tema solo con "applica". null: quello in uso.
    var trialFont by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page) { trialFont = null }
    // Attivata, la pagina della modalità privata si vede solo da dentro: chi apre le impostazioni non deve scoprirla.
    val privateShown = !m.lock.ready || m.privateMode
    LaunchedEffect(privateShown) { if (!privateShown && page == Page.PRIVATE) page = null }
    val exportTheme = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { u -> m.export(u, true) } }
    val exportAll = rememberLauncherForActivityResult(CreateDocument("application/json")) { it?.let { u -> m.export(u, false) } }
    val import = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) confirm = Confirm(
            "importa",
            "Il file sostituisce le scelte attuali: un tema solo lo stile, una configurazione completa tutto. Per tenerle, esporta prima.",
            "importa",
        ) { m.import(uri) }
    }
    val font = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let(m::importFont)?.let { trialFont = it } }
    val location = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        if (ok) m.setAutoLocation(true) else m.toast("permesso di posizione negato")
    }
    fun askColor(name: String, value: String, set: (Theme, String) -> Theme) {
        ask = Ask(name, value, "Scrivi un codice #RRGGBB o tocca un colore.", swatches = true) { v ->
            isHexColor(v).also { if (it) m.theme { th -> set(th, v.uppercase()) } else m.toast("colore non valido") }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Line(look.backTo(page?.title ?: "impostazioni"), Modifier.fillMaxWidth(), accent = true, align = TextAlign.Start, onClick = back)
        when (page) {
            Page.LOOK, Page.TEXT -> Preview(look)
            Page.LIST -> Preview(listLook)
            Page.FONT -> {
                val trial = trialFont ?: t.font
                val fonts = m.userFonts
                val trialLook = remember(trial, t, fonts, context) { Look(t.copy(font = trial), FontFamily(typeface(context, trial, t.weight, fonts))) }
                Preview(trialLook, fontLabel(trial), sample = true)
                if (trial == t.font) Tip("Tocca un font per provarlo nell'anteprima: si usa solo dopo averlo applicato.")
                else Row(Modifier.padding(vertical = 4.dp)) {
                    Choice("applica", accent = true) { m.theme { it.copy(font = trial) }; page = Page.TEXT }
                    Choice("annulla", accent = false) { trialFont = null }
                }
            }
            else -> {}
        }
        key(page) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                when (page) {
                    null -> {
                        // Senza, widget e "Aggiungi a schermata Home" non funzionano: deve vedersi subito.
                        if (!m.isDefault) Row2("launcher predefinito", "no, imposta", requestDefault)
                        Page.entries.filter { it.parent == null && (it != Page.PRIVATE || privateShown) }.forEach { p ->
                            Row2(p.title + if (p == Page.SYSTEM) m.updateMark else "", "›") { page = p }
                        }
                    }
                    Page.LOOK -> {
                        Head("stile")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            STYLES.forEach { s ->
                                val on = s.style == t.style
                                Line(look.selected(on, s.style), Modifier.padding(vertical = 4.dp), accent = on) { m.update { it.applyStyle(s.style) } }
                            }
                        }
                        Row2("scritte e riquadri", if (look.plain) "semplici" else "da terminale") { m.theme { it.copy(deco = Deco.entries.after(it.deco)) } }
                        Row2("ripristina lo stile ${t.style}", "...") {
                            confirm = Confirm(
                                "ripristina lo stile ${t.style}",
                                "Colori, font, testo e spazi tornano com'erano nello stile originale: le modifiche fatte si perdono.",
                                "ripristina",
                            ) { m.update { it.resetStyle() } }
                        }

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

                        Head("telefono")
                        Row2("barra di stato", if (c.hideStatusBar) "nascosta" else "visibile") { m.update { it.copy(hideStatusBar = !it.hideStatusBar) } }
                        Row2("sfondo del telefono come il tema", yes(c.lockWallpaper)) {
                            if (c.lockWallpaper) m.update { it.copy(lockWallpaper = false) } else show(Sheet.LockWallpaper)
                        }
                    }
                    Page.TEXT -> {
                        Row2("font", fontLabel(t.font) + " ›") { page = Page.FONT }
                        TextOptions(t, { choose = it }) { m.theme(it) }
                    }
                    Page.FONT -> FontList(m, trialFont ?: t.font, { trialFont = it }, { font.launch(arrayOf("*/*")) }) { f ->
                        confirm = Confirm(
                            "elimina ${fontLabel(f)}",
                            "Il font si cancella dal telefono. Gli stili che lo usano tornano al font con cui erano nati.",
                            "elimina",
                        ) { m.deleteFont(f); trialFont = null }
                    }
                    Page.HOME -> {
                        Head("righe")
                        // Il lucchetto si vede solo in modalità privata, come la sua riga qui.
                        val hiddenBlocks = if (m.privateMode) emptySet() else setOf(BlockType.LOCK)
                        c.blocks.filter { it.type !in hiddenBlocks }.forEach { b ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Line(look.check(b.on, b.type.label), Modifier.weight(1f).padding(vertical = 4.dp), align = TextAlign.Start) {
                                    m.update { it.toggleBlock(b.type) }
                                }
                                Key("↑") { m.update { it.moveBlock(b.type, -1, hiddenBlocks) } }
                                Key("↓") { m.update { it.moveBlock(b.type, 1, hiddenBlocks) } }
                            }
                        }
                        Row2("posizione delle righe", if (c.bottom) "in basso" else "in alto") { m.update { it.copy(bottom = !it.bottom) } }

                        Head("ora e data")
                        Stepper("dimensione ora", t.timeSp) { d -> m.theme { it.copy(timeSize = it.timeSp + 2 * d).sanitized() } }
                        Stepper("dimensione data", t.dateSp) { d -> m.theme { it.copy(dateSize = it.dateSp + 2 * d).sanitized() } }
                        Row2("ora su una riga propria", yes(t.bigClock)) { m.theme { it.copy(bigClock = !it.bigClock, timeSize = it.timeSp) } }

                        Head("aggiungi")
                        Row2("collegamento web", "+") { show(Sheet.NewLink) }
                        Row2("widget", "+") { show(Sheet.PickWidget) }
                        Tip("Per spostare una riga tienila premuta nella home e scegli \"posizione e spazi\".")
                    }
                    Page.GESTURES -> {
                        Gesture.entries.forEach { g -> Row2(g.label, m.label(c.action(g))) { show(Sheet.PickAction(g)) } }
                        Tip("Doppio tocco e pressione lunga valgono sullo spazio vuoto della home; gli swipe ovunque, tranne mentre cerchi.")
                    }
                    Page.LIST -> {
                        Row2("aspetto", if (c.list == null) "come la home" else "separato") {
                            m.update { it.copy(list = if (it.list == null) ListStyle(it.theme) else null) }
                        }
                        if (c.list != null) {
                            Head("testo e spazi")
                            TextOptions(c.listTheme, { choose = it }) { change -> m.update { it.copy(list = ListStyle(change(it.listTheme))) } }
                        }
                        Row2("barra delle lettere", yes(c.letterBar)) { m.update { it.copy(letterBar = !it.letterBar) } }

                        val hidden = m.apps.filter { it.key in c.hidden }
                        if (hidden.isNotEmpty()) {
                            Head("app nascoste")
                            Tip("Tocca un'app per farla ricomparire nell'elenco.")
                            hidden.forEach { a -> Row2(a.label, "mostra") { m.update { it.copy(hidden = it.hidden - a.key) } } }
                        }
                    }
                    Page.NOTES -> {
                        Row2("accesso alle notifiche", if (m.noteAccess) "sì" else "no, imposta") { show(Sheet.NoteAccess) }
                        val needAccess = { on: Boolean -> if (on && !m.noteAccess) show(Sheet.NoteAccess) }
                        Row2("numero accanto alle app nella home", yes(c.notifCount)) { m.update { it.copy(notifCount = !it.notifCount, notifCountList = it.listCount) }; needAccess(!c.notifCount) }
                        Row2("numero in tutte le app", yes(c.listCount)) { m.update { it.copy(notifCountList = !it.listCount) }; needAccess(!c.listCount) }
                        Row2("in cima a tutte le app", yes(c.notifSection)) { m.update { it.copy(notifSection = !it.notifSection) }; needAccess(!c.notifSection) }
                        val panel = Gesture.entries.filter { c.action(it)?.launcher == LauncherAction.NOTES }
                        Row2("pannello notifiche", panel.joinToString { it.label }.ifEmpty { "nessun gesto" }) { page = Page.GESTURES }

                        Row2("app con notifiche", c.notifApps.label) {
                            choose = Choose("app con notifiche", NotifApps.entries.map { it.label }, c.notifApps.ordinal) { i ->
                                m.update { it.showNotifApps(NotifApps.entries[i]) }
                            }
                        }
                        when (c.notifApps) {
                            NotifApps.HOME -> Tip("Contano anche le app nelle cartelle. Le altre notifiche restano nella tendina di Android.")
                            NotifApps.ALL -> {}
                            NotifApps.PICKED -> {
                                val picked = c.notifPicked.orEmpty()
                                Row2("scegli le app (${m.apps.map { packageId(it.key) }.distinct().count { it in picked }})", "›") { show(Sheet.PickNotifApps) }
                            }
                        }
                    }
                    Page.SEARCH -> {
                        Row2("posizione", c.searchPlace.label) {
                            choose = Choose("posizione della ricerca", SearchPlace.entries.map { it.label }, c.searchPlace.ordinal) { i ->
                                val place = SearchPlace.entries[i]
                                if (place != c.searchPlace) m.update { it.copy(searchPlace = place, searchShift = 0) }
                            }
                        }
                        if (c.searchPlace != SearchPlace.HOME) {
                            val move = { d: Int -> m.update { it.copy(searchShift = it.searchShift + 8 * d).sanitized() } }
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                val shift = c.searchShift
                                Line(look.ui("regola" + if (shift == 0) "" else ": ${abs(shift)} più " + if (shift < 0) "su" else "giù"), Modifier.weight(1f), align = TextAlign.Start)
                                Key("↑") { move(-1) }
                                Key("↓") { move(1) }
                            }
                            Tip("Vale mentre scrivi, nello spazio libero sopra la tastiera. Poi la home torna com'era.")
                        }
                        Row2("cerca sul web", if (c.webAbove) "sopra il campo" else "sotto il campo") { m.update { it.copy(webAbove = !it.webAbove) } }
                        val engine = ENGINES.indexOfFirst { it.second == c.searchUrl }
                        Row2("motore", ENGINES.getOrNull(engine)?.first ?: "personalizzato") {
                            choose = Choose(
                                "motore di ricerca", ENGINES.map { it.first }, engine, custom = "personalizzato...",
                                onCustom = {
                                    ask = Ask("indirizzo del motore di ricerca", c.searchUrl, "Metti %s al posto delle parole cercate.") { v ->
                                        isSearchUrl(v).also { if (it) m.update { x -> x.copy(searchUrl = v) } else m.toast("serve un indirizzo http(s) con %s") }
                                    }
                                },
                            ) { i -> m.update { it.copy(searchUrl = ENGINES[i].second) } }
                        }
                    }
                    Page.WEATHER -> {
                        Row2("città", c.city?.name ?: "da scegliere") { show(Sheet.PickCity) }
                        Row2("posizione automatica", if (c.autoLocation) "sì" else "no") {
                            if (c.autoLocation) m.setAutoLocation(false) else location.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                        Row2("app da aprire", c.weatherApp?.let { m.byKey[it]?.label } ?: "nessuna") { show(Sheet.PickWeatherApp) }
                        Tip("È l'app che si apre toccando il meteo nella home. Senza, si apre questa pagina. Dati: open-meteo.com.")
                    }
                    Page.PRIVATE -> if (privateShown) PrivatePage(m, show)
                    Page.SYSTEM -> {
                        Row2("launcher predefinito", if (m.isDefault) "sì" else "no, imposta", requestDefault)

                        Head("aggiornamenti")
                        Row2("versione installata", BuildConfig.VERSION_NAME) { m.openRelease() }
                        Row2("controllo automatico", yes(c.updateCheck)) {
                            m.update { it.copy(updateCheck = !it.updateCheck) }
                            m.checkRelease()
                        }
                        val progress = m.downloading
                        Row2(
                            m.release?.let { "scarica la versione " + it.removePrefix("v") } ?: "controlla ora",
                            when { progress == null -> "..."; progress < 0 -> "attendi"; else -> "$progress%" },
                        ) {
                            if (m.release != null) m.downloadRelease() else m.checkRelease(manual = true)
                        }

                        Head("file")
                        Row2("esporta tema", "json") { exportTheme.launch("term-launcher-tema.json") }
                        Row2("esporta tutto", "json") { exportAll.launch("term-launcher.json") }
                        Row2("importa", "json") { import.launch(arrayOf("*/*")) }
                    }
                }
            }
        }
    }

    ask?.let { a ->
        Prompt(a.title, a.initial, { ask = null }, a.tip, extra = {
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
    choose?.let { ch ->
        Panel(ch.title, { choose = null }) {
            ch.options.forEachIndexed { i, o -> MenuLine(look.check(i == ch.current, o)) { choose = null; ch.pick(i) } }
            ch.custom?.let { MenuLine(look.check(ch.current < 0, it)) { choose = null; ch.onCustom() } }
        }
    }
    confirm?.let { cf ->
        Panel(cf.title, { confirm = null }) {
            Tip(cf.tip)
            MenuLine(cf.action) { confirm = null; cf.run() }
            MenuLine("annulla") { confirm = null }
        }
    }
}

@Composable
private fun Preview(look: Look, title: String = "Anteprima", sample: Boolean = false) = CompositionLocalProvider(LocalLook provides look) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).frame(look, 14.dp).padding(10.dp)) {
        Line(look.folder(title), Modifier.fillMaxWidth(), accent = true)
        Line(look.theme.prefix + look.theme.format("Fotocamera"), Modifier.fillMaxWidth())
        if (sample) {
            Line(look.theme.prefix + look.theme.format("Impostazioni"), Modifier.fillMaxWidth())
            // Maiuscole, accenti e cifre senza le lettere del tema, per vedere tutto il carattere.
            Line("Aa Bb Gg Qq · àèéìòù · 0123456789", Modifier.fillMaxWidth())
        }
    }
}

/** Pulsante sotto l'anteprima di un font. */
@Composable
private fun Choice(text: String, accent: Boolean, onClick: () -> Unit) {
    val look = LocalLook.current
    Line(look.ui(text), Modifier.padding(end = 12.dp).frame(look).padding(horizontal = 14.dp, vertical = 6.dp), accent = accent, onClick = onClick)
}

/** Tutti i font, ognuno scritto con sé stesso. Toccarne uno lo mette nell'anteprima, senza cambiare il tema. */
@Composable
private fun FontList(m: LauncherModel, trial: String, pick: (String) -> Unit, load: () -> Unit, delete: (String) -> Unit) {
    Head("di android")
    SYSTEM_FONTS.forEach { (font, _) -> FontRow(m, font, font == trial) { pick(font) } }
    Head("caricati")
    if (m.userFonts.isEmpty()) Tip("Un font caricato da un file .ttf o .otf resta qui, pronto da scegliere quando vuoi.")
    m.userFonts.keys.forEach { font -> FontRow(m, font, font == trial) { pick(font) } }
    Row2("aggiungi da file", ".ttf / .otf", load)
    if (isUserFont(trial) && trial in m.userFonts) Row2("elimina ${fontLabel(trial)}", "...") { delete(trial) }
    Tip("I font caricati non finiscono nell'export: su un altro telefono vanno caricati di nuovo.")
}

@Composable
private fun FontRow(m: LauncherModel, font: String, picked: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val look = LocalLook.current
    val fonts = m.userFonts
    val own = remember(font, look.theme, fonts, context) { Look(look.theme, FontFamily(typeface(context, font, look.theme.weight, fonts))) }
    CompositionLocalProvider(LocalLook provides own) {
        Row2(own.check(picked, fontLabel(font)), if (font == m.config.theme.font) "in uso" else "", onClick)
    }
}

/** Le scelte che la home e l'elenco di tutte le app possono avere diverse. */
@Composable
private fun TextOptions(t: Theme, choose: (Choose) -> Unit, set: ((Theme) -> Theme) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    Row2("spessore", WEIGHT_NAMES[t.weight].orEmpty()) {
        choose(Choose("spessore", WEIGHTS.map { WEIGHT_NAMES[it].orEmpty() }, WEIGHTS.indexOf(t.weight)) { i -> set { it.copy(weight = WEIGHTS[i]) } })
    }
    Stepper("dimensione", t.size) { d -> set { it.copy(size = it.size + d).sanitized() } }
    Stepper("spaziatura", t.spacing) { d -> set { it.copy(spacing = it.spacing + 2 * d).sanitized() } }
    Row2("allineamento", ALIGN_NAMES[t.align.ordinal]) {
        set { it.copy(align = Align.entries.after(it.align)) }
    }
    Row2("lettere", listOf("Originali", "minuscole", "MAIUSCOLE")[t.letterCase.ordinal]) {
        set { it.copy(letterCase = LetterCase.entries.after(it.letterCase)) }
    }
    Row2("prefisso", t.prefix.trim().ifEmpty { "nessuno" }) {
        choose(
            Choose(
                "prefisso", PREFIXES.map { it.trim().ifEmpty { "nessuno" } }, PREFIXES.indexOf(t.prefix),
                custom = "personalizzato...", onCustom = { custom = true },
            ) { i -> set { it.copy(prefix = PREFIXES[i]) } },
        )
    }
    if (custom) Prompt("prefisso", t.prefix.trim(), { custom = false }, "Al massimo 7 caratteri. Lascia vuoto per toglierlo.") { v ->
        set { it.copy(prefix = if (v.isEmpty()) "" else v.take(7) + " ") }
        custom = false
    }
}

@Composable
internal fun Head(text: String) = Line(LocalLook.current.head(text), Modifier.fillMaxWidth().padding(top = 18.dp), accent = true, align = TextAlign.Start)

@Composable
internal fun Row2(name: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Line(LocalLook.current.ui(name), Modifier.weight(1f), align = TextAlign.Start)
        Line(value, Modifier.padding(start = 12.dp), accent = true, align = TextAlign.End)
    }
}

@Composable
internal fun Key(text: String, onClick: () -> Unit) {
    val look = LocalLook.current
    // Segue il testo; l'area che risponde al tocco resta comunque più ampia del riquadro.
    val size = look.theme.size.coerceIn(12, 24)
    Box(
        Modifier.padding(horizontal = 4.dp, vertical = 2.dp).frame(look, (size * 0.5f).dp).size((size * 1.9f).dp, (size * 1.6f).dp)
            .clickable(null, PressGlow(look.accent, if (look.plain) 0.dp else 2.dp, 0.dp), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = look.style.copy(color = look.accent, fontSize = size.sp)) }
}

@Composable
internal fun Stepper(name: String, value: Int, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Line(LocalLook.current.ui("$name $value"), Modifier.weight(1f), align = TextAlign.Start)
        Key("-") { change(-1) }
        Key("+") { change(1) }
    }
}
