package io.github.termlauncher

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import java.text.Normalizer
import kotlin.math.roundToInt

enum class Align { LEFT, CENTER, RIGHT }
enum class LetterCase { NORMAL, LOWER, UPPER }

const val MAX_SEARCH_SHIFT = 240

/** Dove sta la ricerca mentre si scrive. [at]: altezza del campo nello spazio libero sopra la tastiera, da 0 a 1. */
enum class SearchPlace(val label: String, val at: Float = 0f, val shifts: IntRange = -MAX_SEARCH_SHIFT..MAX_SEARCH_SHIFT) {
    HOME("come nella home", shifts = 0..0),
    TOP("in alto", shifts = 0..MAX_SEARCH_SHIFT),
    UPPER("poco sopra il centro", 0.3f),
    CENTER("al centro", 0.5f),
    KEYBOARD("appena sopra la tastiera", 1f, -MAX_SEARCH_SHIFT..0),
}

/**
 * Distanza del campo dall'alto, con tutte le misure nella stessa unità. [free] è lo spazio sopra la tastiera, [head] il campo,
 * [results] ciò che sta sotto e [reserve] quanto deve restarne visibile. Il campo non dipende dai risultati, così non salta
 * mentre si scrive; solo con [SearchPlace.KEYBOARD] è il blocco intero ad appoggiarsi in basso.
 */
fun searchTop(place: SearchPlace, shift: Int, free: Int, head: Int, results: Int, reserve: Int): Int {
    val room = free - head
    val keyboard = place == SearchPlace.KEYBOARD
    val wanted = if (keyboard) room - results else (room * place.at).roundToInt()
    return (wanted + shift).coerceIn(0, (room - if (keyboard) results else reserve).coerceAtLeast(0))
}

/** Di quali app il launcher mostra le notifiche. */
enum class NotifApps(val label: String) { HOME("solo quelle della home"), ALL("tutte"), PICKED("scelte a mano") }

/** Scritte e riquadri: TERMINAL usa prompt e percorsi, PLAIN parole comuni. */
enum class Deco { TERMINAL, PLAIN }
enum class BlockType(val label: String) {
    TIME("ora"), DATE("data"), BATTERY("batteria"), ALARM("prossima sveglia"),
    WEATHER("meteo"), SEARCH("ricerca"), APPS("app"), DRAWER("riga tutte le app"),
    /** Il lucchetto aperto: si vede solo in modalità privata. */
    LOCK("lucchetto");

    val isInfo get() = this == TIME || this == DATE || this == BATTERY || this == ALARM
}

@Serializable
data class Theme(
    val text: String = "#33FF66",
    val background: String = "#000000",
    val accent: String = "#B6FFC8",
    /** Uno di [SYSTEM_FONTS], oppure [USER_FONT] seguito dal nome di un font caricato. */
    val font: String = "monospace",
    val size: Int = 18,
    val spacing: Int = 8,
    val align: Align = Align.LEFT,
    val letterCase: LetterCase = LetterCase.LOWER,
    val prefix: String = "",
    /** Nome dello stile di partenza, uno di [STYLES]. */
    val style: String = "terminale",
    val deco: Deco = Deco.TERMINAL,
    val weight: Int = 400,
    /** Ora su una riga propria; senza [timeSize] è anche più grande. */
    val bigClock: Boolean = false,
    /** Dimensione di ora e data; 0: ricavata da [size]. */
    val timeSize: Int = 0,
    val dateSize: Int = 0,
) {
    val timeSp get() = if (timeSize > 0) timeSize else if (bigClock) (size * 2.4f).roundToInt() else size
    val dateSp get() = if (dateSize > 0) dateSize else size

    fun sanitized(): Theme {
        val d = Theme()
        return copy(
            text = if (isHexColor(text)) text else d.text,
            background = if (isHexColor(background)) background else d.background,
            accent = if (isHexColor(accent)) accent else d.accent,
            font = when {
                font == "file" -> LEGACY_FONT
                isUserFont(font) || SYSTEM_FONTS.any { it.first == font } -> font
                else -> d.font
            },
            size = size.coerceIn(10, 40),
            spacing = spacing.coerceIn(0, 32),
            timeSize = if (timeSize <= 0) 0 else timeSize.coerceIn(INFO_SIZES),
            dateSize = if (dateSize <= 0) 0 else dateSize.coerceIn(INFO_SIZES),
            prefix = prefix.take(8),
            style = if (STYLES.any { it.style == style }) style else d.style,
            weight = if (weight in WEIGHTS) weight else d.weight,
        )
    }

    fun format(label: String) = when (letterCase) {
        LetterCase.NORMAL -> label
        LetterCase.LOWER -> label.lowercase()
        LetterCase.UPPER -> label.uppercase()
    }
}

/** Aspetto dell'elenco "tutte le app", quando è separato da quello della home. Font e colori restano del tema. */
@Serializable
data class ListStyle(
    val size: Int = 18,
    val spacing: Int = 8,
    val align: Align = Align.LEFT,
    val letterCase: LetterCase = LetterCase.LOWER,
    val prefix: String = "",
    val weight: Int = 400,
) {
    constructor(t: Theme) : this(t.size, t.spacing, t.align, t.letterCase, t.prefix, t.weight)

    fun on(t: Theme) = t.copy(size = size, spacing = spacing, align = align, letterCase = letterCase, prefix = prefix, weight = weight)
}

val INFO_SIZES = 10..120

val WEIGHTS = listOf(300, 400, 500, 700)

private val PLAIN = Theme(deco = Deco.PLAIN, font = "system", letterCase = LetterCase.NORMAL, bigClock = true)

/** Stili completi: scritte, font, spazi e colori. */
val STYLES: List<Theme> = listOf(
    Theme(),
    PLAIN.copy(style = "lista", text = "#F2F2F2", background = "#000000", accent = "#9A9A9A", size = 20, spacing = 14),
    PLAIN.copy(style = "lista chiara", text = "#1A1A1A", background = "#FAFAFA", accent = "#6B6B6B", size = 20, spacing = 14),
    PLAIN.copy(style = "libro", text = "#2B2622", background = "#F5F1E6", accent = "#A0410D", font = "serif", size = 20, spacing = 10),
    PLAIN.copy(style = "dattilo", text = "#2A2A2A", background = "#EFEBE0", accent = "#8B1E1E", font = "monospace", size = 17, bigClock = false),
    PLAIN.copy(style = "poster", text = "#111111", background = "#FFD400", accent = "#A30015", size = 28, spacing = 4, letterCase = LetterCase.UPPER, weight = 700),
    PLAIN.copy(style = "notte", text = "#8A8F98", background = "#000000", accent = "#6F93BD", size = 18, spacing = 12, align = Align.CENTER, letterCase = LetterCase.LOWER, weight = 300),
)

/** I preset cambiano solo i colori: il resto delle scelte dell'utente resta com'è. */
val PRESETS: List<Pair<String, List<String>>> = listOf(
    "verde" to listOf("#33FF66", "#000000", "#B6FFC8"),
    "ambra" to listOf("#FFB000", "#0A0600", "#FFD980"),
    "bianco" to listOf("#E6E6E6", "#000000", "#FFFFFF"),
    "solarized" to listOf("#93A1A1", "#002B36", "#2AA198"),
    "dracula" to listOf("#F8F8F2", "#282A36", "#BD93F9"),
    "gruvbox" to listOf("#EBDBB2", "#282828", "#FABD2F"),
    "carta" to listOf("#222222", "#F5F1E6", "#A0410D"),
)

fun isHexColor(s: String) = Regex("#[0-9a-fA-F]{6}").matches(s)

@Serializable
data class Block(val type: BlockType, val on: Boolean = true)

/** Collegamento aggiunto da un'altra app, per esempio una pagina web dal browser. */
@Serializable
data class Pin(val pkg: String, val id: String, val user: Long)

/** I gesti sullo spazio della home. */
enum class Gesture(val label: String) {
    UP("swipe su"), DOWN("swipe giù"), RIGHT("swipe a destra"), LEFT("swipe a sinistra"),
    DOUBLE_TAP("doppio tocco"), LONG_PRESS("pressione lunga"),
}

enum class LauncherAction(val label: String) {
    APPS("tutte le app"), NOTES("pannello notifiche"), SHADE("notifiche di Android"), SEARCH("ricerca"),
    LOCK("blocca lo schermo"), SETTINGS("impostazioni"), WEATHER("meteo"),
    /** Entra o esce dalla modalità privata; si sceglie solo dopo averla attivata. */
    PRIVATE("modalità privata"),
}

/** Cosa fa un gesto. È valorizzato al massimo uno fra [app], [pin], [link] e [launcher]; nessuno: non fa niente. */
@Serializable
data class GestureAction(
    val app: String? = null,
    val pin: Pin? = null,
    val link: String? = null,
    val launcher: LauncherAction? = null,
    /** Nome di [pin]. */
    val name: String = "",
) {
    val isNone get() = this == NONE
    val isValid get() = listOfNotNull(app, pin, link, launcher).size <= 1 && (link == null || webAddress(link) == link)

    companion object { val NONE = GestureAction() }
}

/** [Gesture.LEFT] manca apposta: la prima volta chiede cosa fare. Le chiavi sono nomi, così un gesto sconosciuto non rende il file illeggibile. */
val DEFAULT_GESTURES = mapOf(
    Gesture.UP.name to GestureAction(launcher = LauncherAction.APPS),
    Gesture.DOWN.name to GestureAction(launcher = LauncherAction.SHADE),
    Gesture.RIGHT.name to GestureAction.NONE,
    Gesture.DOUBLE_TAP.name to GestureAction.NONE,
    Gesture.LONG_PRESS.name to GestureAction(launcher = LauncherAction.SETTINGS),
)

const val MAX_GAP = 400
const val MAX_SHIFT = 240

/** Una riga della home. È valorizzato uno solo fra [app], [folder], [link] e [pin]. */
@Serializable
data class HomeEntry(
    val app: String? = null,
    val folder: String? = null,
    /** Contenuto della cartella, in ordine: app e [id] delle righe in [extra]. */
    val apps: List<String> = emptyList(),
    /** Link e collegamenti dentro la cartella. */
    val extra: List<HomeEntry> = emptyList(),
    val open: Boolean = true,
    val link: String? = null,
    val pin: Pin? = null,
    /** Nome di [link] e [pin]. */
    val name: String = "",
    /** Spazio in più sopra la riga, in dp. */
    val gap: Int = 0,
    /** Spazio in più sotto la riga, o sotto il contenuto della cartella, in dp. */
    val below: Int = 0,
    /** Distanza dal lato a cui la riga è allineata, in dp. */
    val shift: Int = 0,
    /** null: come il resto della home. */
    val align: Align? = null,
    /** In fondo allo schermo, separata dalle altre. */
    val end: Boolean = false,
) {
    val id: String
        get() = when {
            app != null -> app
            folder != null -> "~$folder"
            link != null -> "link:$link"
            else -> "pin:${pin?.pkg}/${pin?.id}#${pin?.user}"
        }

    private val isExtra get() = link != null || pin != null

    val isValid get() = listOfNotNull(app, folder, link, pin).size == 1 && (link == null || webAddress(link) == link)

    fun sanitized(): HomeEntry {
        val inside = extra.filter { it.isValid && it.isExtra && it.id in apps }.distinctBy { it.id }
        val known = inside.map { it.id }.toSet()
        return copy(
            gap = gap.coerceIn(0, MAX_GAP), below = below.coerceIn(0, MAX_GAP), shift = shift.coerceIn(0, MAX_SHIFT), extra = inside,
            apps = apps.distinct().filter { it in known || !(it.startsWith("link:") || it.startsWith("pin:")) },
        )
    }
}

/** Completa un indirizzo web scritto a mano; null se non è valido. */
fun webAddress(s: String): String? {
    val url = if ("://" in s) s.trim() else "https://" + s.trim()
    return url.takeIf { Regex("https?://[^\\s/?#]+\\S*", RegexOption.IGNORE_CASE).matches(it) }
}

fun hostOf(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').removePrefix("www.")

@Serializable
data class City(val name: String, val lat: Double, val lon: Double)

val DEFAULT_BLOCKS = listOf(
    Block(BlockType.TIME), Block(BlockType.DATE),
    Block(BlockType.BATTERY, false), Block(BlockType.ALARM, false),
    Block(BlockType.WEATHER), Block(BlockType.SEARCH), Block(BlockType.APPS), Block(BlockType.DRAWER), Block(BlockType.LOCK),
)

const val GOOGLE = "https://www.google.com/search?q=%s"
val ENGINES = listOf(
    "google" to GOOGLE,
    "duckduckgo" to "https://duckduckgo.com/?q=%s",
    "startpage" to "https://www.startpage.com/sp/search?query=%s",
)

@Serializable
data class Config(
    val theme: Theme = Theme(),
    val blocks: List<Block> = DEFAULT_BLOCKS,
    val bottom: Boolean = false,
    val searchPlace: SearchPlace = SearchPlace.HOME,
    /** Regolazione fine di [searchPlace] in dp, positiva verso il basso. */
    val searchShift: Int = 0,
    /** "Cerca sul web" sopra il campo invece che sotto i risultati. */
    val webAbove: Boolean = false,
    val home: List<HomeEntry> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
    val searchUrl: String = GOOGLE,
    val city: City? = null,
    val autoLocation: Boolean = false,
    val weatherApp: String? = null,
    /** Gli stili già usati, con le modifiche dell'utente. */
    val themes: Map<String, Theme> = emptyMap(),
    val gestures: Map<String, GestureAction> = DEFAULT_GESTURES,
    /** Copia il colore di sfondo del tema sulla schermata di blocco e sullo sfondo della home di Android. */
    val lockWallpaper: Boolean = false,
    /** Nasconde la barra di stato finché si è nel launcher. */
    val hideStatusBar: Boolean = false,
    val notifCount: Boolean = false,
    val notifSection: Boolean = false,
    /** null: come nella home. */
    val notifCountList: Boolean? = null,
    val notifApps: NotifApps = NotifApps.HOME,
    /** App scelte a mano, come [packageId]; null finché non si passa la prima volta a [NotifApps.PICKED]. */
    val notifPicked: Set<String>? = null,
    /** null: l'elenco delle app ha lo stesso aspetto della home. */
    val list: ListStyle? = null,
    val letterBar: Boolean = true,
    /** Controlla una volta al giorno se su GitHub c'è una versione nuova. */
    val updateCheck: Boolean = false,
    val privateSearch: PrivateSearch = PrivateSearch(),
) {
    val listTheme get() = list?.on(theme) ?: theme
    val listCount get() = notifCountList ?: notifCount

    /** App ([packageId]) di cui mostrare le notifiche; null: tutte. */
    val notifAllowed: Set<String>? get() = when (notifApps) {
        NotifApps.ALL -> null
        NotifApps.HOME -> homePackages
        NotifApps.PICKED -> notifPicked.orEmpty()
    }

    /** Le app della home, comprese quelle nelle cartelle. Link e azioni rapide non contano. */
    private val homePackages get() = home.flatMap { e -> listOfNotNull(e.app) + e.apps.filter { id -> e.extra.none { it.id == id } } }.map(::packageId).toSet()

    /** La prima scelta a mano parte dalle app della home. */
    fun showNotifApps(mode: NotifApps) =
        copy(notifApps = mode, notifPicked = if (mode == NotifApps.PICKED) notifPicked ?: homePackages else notifPicked)

    fun toggleNotifApp(id: String) = notifPicked.orEmpty().let { copy(notifPicked = if (id in it) it - id else it + id) }

    /** Dimentica un'app disinstallata. */
    fun uninstalled(key: String) = removeFromHome(key).let { it.copy(notifPicked = it.notifPicked?.minus(packageId(key))) }

    fun sanitized(): Config {
        val known = blocks.distinctBy { it.type }
        return copy(
            theme = theme.sanitized(),
            themes = themes.mapValues { it.value.sanitized() },
            blocks = known + DEFAULT_BLOCKS.filter { d -> known.none { it.type == d.type } },
            home = home.filter { it.isValid }.distinctBy { it.id }.map { it.sanitized() },
            list = list?.let { ListStyle(it.on(theme).sanitized()) },
            gestures = (DEFAULT_GESTURES + gestures.filterKeys { k -> Gesture.entries.any { it.name == k } })
                .mapValues { if (it.value.isValid) it.value else GestureAction.NONE }
                .let { if (it.reachSettings) it else it + (Gesture.LONG_PRESS.name to GestureAction(launcher = LauncherAction.SETTINGS)) },
            searchShift = searchShift.coerceIn(searchPlace.shifts),
            searchUrl = if (isSearchUrl(searchUrl)) searchUrl else GOOGLE,
            privateSearch = privateSearch.sanitized(),
        )
    }

    /** null: ancora da scegliere. */
    fun action(g: Gesture) = gestures[g.name]

    /** null se così non resterebbe nessun gesto per arrivare alle impostazioni. */
    fun withGesture(g: Gesture, a: GestureAction): Config? = (gestures + (g.name to a)).let { if (it.reachSettings) copy(gestures = it) else null }

    /** Le azioni rapide in uso nella home e nei gesti: Android conserva solo quelle che il launcher tiene agganciate. */
    val pins get() = (entries.mapNotNull { it.pin } + gestures.values.mapNotNull { it.pin }).distinct()

    /** Cambia stile conservando le modifiche fatte a quello attuale. */
    fun applyStyle(name: String): Config {
        val preset = STYLES.firstOrNull { it.style == name } ?: return this
        if (name == theme.style) return this
        return copy(theme = themes[name] ?: preset, themes = themes + (theme.style to theme))
    }

    fun resetStyle() = copy(theme = STYLES.first { it.style == theme.style })

    /** Le righe in [skip] non si vedono nell'elenco: si salta oltre, così ogni tocco sposta qualcosa. */
    fun moveBlock(type: BlockType, delta: Int, skip: Set<BlockType> = emptySet()): Config {
        val from = blocks.indexOfFirst { it.type == type }
        val to = generateSequence(from + delta) { it + delta }.takeWhile { it in blocks.indices }.firstOrNull { blocks[it].type !in skip } ?: return this
        return copy(blocks = blocks.moved(from, to - from))
    }

    fun toggleBlock(type: BlockType) = copy(blocks = blocks.map { if (it.type == type) it.copy(on = !it.on) else it })

    fun isOnHome(key: String) = home.any { it.id == key || key in it.apps }

    fun inFolder(key: String) = home.any { key in it.apps }

    /** Toglie un'app, un link o un collegamento dalla home o dalla sua cartella. */
    fun removeFromHome(key: String) = copy(
        home = home.filter { it.id != key }
            .map { e -> if (key in e.apps) e.copy(apps = e.apps - key, extra = e.extra.filter { it.id != key }) else e },
    )

    /** Mette la riga nella home, o nella cartella indicata, togliendola da dov'era. */
    fun place(key: String, folder: String?): Config {
        // Link e collegamenti portano con sé nome e indirizzo, ma non la posizione che avevano.
        val extra = entry(key)?.takeIf { it.app == null }?.copy(gap = 0, below = 0, shift = 0, align = null, end = false)
        val c = removeFromHome(key)
        if (folder == null) return c.copy(home = c.home + (extra ?: HomeEntry(app = key)))
        val target = c.home.firstOrNull { it.folder == folder }
        val filled = (target ?: HomeEntry(folder = folder)).let { it.copy(apps = it.apps + key, extra = it.extra + listOfNotNull(extra)) }
        return c.copy(home = if (target == null) c.home + filled else c.home.map { if (it === target) filled else it })
    }

    /** Le righe della home e i link e collegamenti dentro le cartelle. */
    val entries get() = home.flatMap { listOf(it) + it.extra }

    fun entry(id: String) = entries.firstOrNull { it.id == id }

    fun editEntry(id: String, change: (HomeEntry) -> HomeEntry): Config {
        val edit = { e: HomeEntry -> if (e.id == id) change(e).sanitized() else e }
        return copy(home = home.map { e -> edit(e).let { if (it.extra.isEmpty()) it else it.copy(extra = it.extra.map(edit)) } })
    }

    fun addEntry(e: HomeEntry) = if (entry(e.id) != null) this else copy(home = home + e)

    /** Scambia la riga con la vicina dello stesso gruppo: quelle in fondo allo schermo si ordinano fra loro. */
    fun moveEntry(id: String, delta: Int): Config {
        val from = home.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = generateSequence(from + delta) { it + delta }.takeWhile { it in home.indices }
            .firstOrNull { home[it].end == home[from].end } ?: return this
        return copy(home = home.moved(from, to - from))
    }

    /** Sposta una riga all'interno del suo livello (home o cartella). */
    fun moveApp(key: String, delta: Int): Config {
        if (home.any { it.id == key }) return moveEntry(key, delta)
        return copy(home = home.map { if (key in it.apps) it.copy(apps = it.apps.moved(it.apps.indexOf(key), delta)) else it })
    }

    fun toggleFolder(name: String) = copy(home = home.map { if (it.folder == name) it.copy(open = !it.open) else it })

    fun renameFolder(old: String, new: String): Config =
        if (new.isBlank() || home.any { it.folder == new }) this
        else copy(home = home.map { if (it.folder == old) it.copy(folder = new) else it })

    /** Elimina la cartella; le sue app restano nella home, al suo posto. */
    fun dissolveFolder(name: String) = copy(
        home = home.flatMap { e -> if (e.folder == name) e.apps.map { id -> e.extra.firstOrNull { it.id == id } ?: HomeEntry(app = id) } else listOf(e) },
    )
}

/** Alle impostazioni si arriva direttamente o dall'elenco di tutte le app, che le ha in cima. */
private val Map<String, GestureAction>.reachSettings
    get() = values.any { it.launcher == LauncherAction.SETTINGS || it.launcher == LauncherAction.APPS }

/** Pacchetto e profilo di un'app: le notifiche non dicono da quale delle sue voci arrivano. */
fun packageId(pkg: String, user: Long) = "$pkg#$user"

/** Come sopra, dalla chiave "pacchetto/attività#profilo". */
fun packageId(key: String) = key.substringBefore('/') + "#" + key.substringAfterLast('#')

/** Alcune app troncano il nome breve ("Mario Rossi…"): in quel caso si usa quello lungo. */
fun shortcutName(short: String?, long: String?, id: String): String {
    val s = short.orEmpty().trim()
    val l = long.orEmpty().trim()
    return if (l.isNotEmpty() && (s.isEmpty() || s.endsWith("…") || s.endsWith("..."))) l else s.ifEmpty { id }
}

fun isSearchUrl(s: String) = (s.startsWith("https://") || s.startsWith("http://")) && "%s" in s

fun <T> List<T>.moved(index: Int, delta: Int): List<T> {
    val to = index + delta
    if (index !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(index)) }
}

/** File esportato: il solo tema (condivisibile) o tutta la configurazione. */
@Serializable
data class ExportFile(val version: Int = 1, val theme: Theme? = null, val config: Config? = null)

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true; encodeDefaults = true }

fun decodeConfig(text: String?): Config =
    text?.let { runCatching { json.decodeFromString<Config>(it).migrated(json.parseToJsonElement(it).jsonObject).sanitized() }.getOrNull() } ?: Config()

/** Porta alle opzioni di oggi una configurazione scritta da una versione precedente, senza cambiare come si comporta. */
private fun Config.migrated(saved: JsonObject?): Config {
    if (saved == null) return this
    fun was(name: String) = (saved[name] as? JsonPrimitive)?.booleanOrNull == true
    var c = this
    // Prima di notifApps si vedevano le notifiche di tutte le app.
    if ("notifApps" !in saved && (notifCount || listCount || notifSection || was("notifPanel"))) c = c.copy(notifApps = NotifApps.ALL)
    // Prima di gestures questi due gesti si potevano solo accendere o spegnere.
    if ("gestures" !in saved) {
        if (was("notifPanel")) c = c.copy(gestures = c.gestures + (Gesture.RIGHT.name to GestureAction(launcher = LauncherAction.NOTES)))
        if (was("doubleTapLock")) c = c.copy(gestures = c.gestures + (Gesture.DOUBLE_TAP.name to GestureAction(launcher = LauncherAction.LOCK)))
    }
    return c
}

/** Restituisce la configurazione aggiornata, o null se il file non è valido. */
fun importInto(current: Config, text: String): Config? {
    val f = runCatching { json.decodeFromString<ExportFile>(text) }.getOrNull() ?: return null
    val saved = json.parseToJsonElement(text).jsonObject["config"] as? JsonObject
    return (f.config?.migrated(saved) ?: f.theme?.let { current.copy(theme = it) })?.sanitized()
}

fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

/** Prima i nomi che iniziano con la ricerca, poi le parole interne, poi il resto. */
fun <T> search(items: List<T>, query: String, label: (T) -> String): List<T> {
    val q = normalize(query)
    if (q.isEmpty()) return items
    return items.mapNotNull { item -> rank(normalize(label(item)), q)?.let { it to item } }.sortedBy { it.first }.map { it.second }
}

/** 0: [n] comincia con [q]; 1: una sua parola; 2: lo contiene; null: no. Entrambi già passati da [normalize]. */
fun rank(n: String, q: String): Int? = when {
    n.startsWith(q) -> 0
    n.split(' ', '-', '_', '.').any { it.startsWith(q) } -> 1
    q in n -> 2
    else -> null
}

fun indexLetter(label: String): Char = normalize(label).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
