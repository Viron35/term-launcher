package io.github.termlauncher

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Home(
    m: LauncherModel, openDrawer: () -> Unit, openSettings: () -> Unit, openNotifications: () -> Unit, openNotes: () -> Unit,
    openWeather: () -> Unit,
    show: (Sheet) -> Unit,
) {
    val look = LocalLook.current
    val c = m.config
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    var query by remember { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    // Il campo va ricreato, non solo svuotato: cambiare il testo di un campo attivo riavvia
    // la sessione di input e Android riapre la tastiera.
    var searchSession by remember { mutableIntStateOf(0) }
    val field = remember { FocusRequester() }
    // Aperta da un gesto: la riga compare anche se è spenta, finché non si chiude la ricerca.
    var searchAsked by remember { mutableStateOf(false) }
    // Legato a ogni richiesta, non al valore: reset() e il gesto cambiano searchAsked due volte prima di ricomporre,
    // e uscendo con "indietro" dalla tastiera resta vero. Così il gesto riapre la ricerca ogni volta.
    var searchRequests by remember { mutableIntStateOf(0) }
    LaunchedEffect(searchRequests) { if (searchAsked) { field.requestFocus(); keyboard?.show() } }
    val reset = { focus.clearFocus(); keyboard?.hide(); if (query.isNotEmpty()) searchSession++; query = ""; searchAsked = false }
    val launch = { a: AppItem -> reset(); m.open(a) }
    val weather = { reset(); if (!m.openWeatherApp()) openWeather() }
    val unlock = rememberUnlock(m, show)
    val run by rememberUpdatedState { g: Gesture ->
        reset()
        val a = m.config.action(g)
        when (a?.launcher) {
            LauncherAction.APPS -> openDrawer()
            LauncherAction.NOTES -> openNotes()
            LauncherAction.SHADE -> openNotifications()
            LauncherAction.SEARCH -> { searchAsked = true; searchRequests++ }
            LauncherAction.LOCK -> if (!LockService.lock()) show(Sheet.LockAccess)
            LauncherAction.SETTINGS -> openSettings()
            LauncherAction.WEATHER -> weather()
            LauncherAction.PRIVATE -> if (m.privateMode) m.exitPrivate() else unlock()
            null -> if (a == null) show(Sheet.PickAction(g)) else if (!m.run(a)) {
                m.toast("${m.label(a)}: non c'è più, scegli un'altra azione")
                show(Sheet.PickAction(g))
            }
        }
    }
    // Uno swipe che parte da un bordo laterale per Android è il gesto "indietro": qui vale come gli altri swipe.
    PredictiveBackHandler { events ->
        var edge: Gesture? = null
        events.collect {
            edge = when {
                it.progress <= 0f -> null
                it.swipeEdge == BackEventCompat.EDGE_LEFT -> Gesture.RIGHT
                it.swipeEdge == BackEventCompat.EDGE_RIGHT -> Gesture.LEFT
                else -> null
            }
        }
        val g = edge
        if (g != null && query.isBlank() && !searchAsked) run(g) else reset()
    }
    LaunchedEffect(m.homePresses) { reset(); scroll.scrollTo(0) }

    val arrangement = when (c.theme.align) {
        Align.LEFT -> Arrangement.spacedBy(16.dp, Alignment.Start)
        Align.CENTER -> Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
        Align.RIGHT -> Arrangement.spacedBy(16.dp, Alignment.End)
    }
    val searching = query.isNotBlank()
    val placed = searching && c.searchPlace != SearchPlace.HOME
    val secret = m.privateMode
    val hits by produceState<Map<Source, List<Hit>>>(emptyMap(), query, secret) {
        if (!secret || query.isBlank()) value = emptyMap()
        else { delay(120); value = m.searchPrivate(query.trim()) } // si aspetta che si smetta di scrivere
    }
    val lockOn = secret && c.blocks.any { it.type == BlockType.LOCK && it.on }
    val lockEnd = lockOn && c.privateSearch.lock.end

    BoxWithConstraints(
        Modifier.fillMaxSize().edgeSwipe(
            canUp = { !scroll.canScrollForward && !searching }, canDown = { !scroll.canScrollBackward && !searching },
            onUp = { run(Gesture.UP) }, onDown = { run(Gesture.DOWN) },
            onRight = { if (!searching) run(Gesture.RIGHT) }, onLeft = { if (!searching) run(Gesture.LEFT) },
        ),
    ) {
        val free = maxHeight - HOME_PADDING * 2 // la tastiera è già esclusa
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).heightIn(min = maxHeight)
                .pointerInput(c.action(Gesture.DOUBLE_TAP)) {
                    detectTapGestures(
                        // Senza azione il tocco singolo non deve aspettare il secondo.
                        onDoubleTap = if (c.action(Gesture.DOUBLE_TAP)?.isNone == true) null else ({ run(Gesture.DOUBLE_TAP) }),
                        onLongPress = { run(Gesture.LONG_PRESS) }, onTap = { reset() },
                    )
                }
                .padding(vertical = HOME_PADDING),
        ) {
            if (c.bottom && !placed) Spacer(Modifier.weight(1f))
            // Le righe informative consecutive (ora, data...) stanno sulla stessa riga.
            val groups = mutableListOf<MutableList<BlockType>>()
            for (b in c.blocks) {
                val on = (b.on || (searchAsked && b.type == BlockType.SEARCH)) && (b.type != BlockType.LOCK || (lockOn && !lockEnd))
                if (!on || (searching && b.type != BlockType.SEARCH)) continue
                val last = groups.lastOrNull()?.first()
                val alone = c.theme.bigClock && (b.type == BlockType.TIME || last == BlockType.TIME)
                if (b.type.isInfo && last?.isInfo == true && !alone) groups.last() += b.type
                else groups += mutableListOf(b.type)
            }
            for (g in groups) key(g.first()) {
                when (g.first()) {
                    BlockType.WEATHER -> WeatherLine(m, weather) { reset(); openWeather() }
                    BlockType.SEARCH -> {
                        val go = {
                            val q = query.trim()
                            when {
                                q.isEmpty() -> {}
                                // I comandi della modalità privata non finiscono mai nella ricerca web.
                                !secret && m.lock.isCommand(q) -> { reset(); unlock() }
                                secret && (m.lock.isExit(q) || m.lock.isCommand(q)) -> { reset(); if (m.lock.isExit(q)) m.exitPrivate() }
                                else -> { reset(); m.searchWeb(q) }
                            }
                        }
                        val web = @Composable { TextLine(look.web(query.trim()), accent = true, onClick = go) }
                        SearchBlock(
                            if (placed) c.searchPlace else SearchPlace.HOME, c.searchShift.dp, free, query,
                            field = {
                                if (!placed) Gap()
                                if (searching && c.webAbove) web()
                                key(searchSession) { InputLine(query, { query = it }, look.search, Modifier.focusRequester(field), onDone = go) }
                            },
                            results = {
                                val apps = @Composable { max: Int ->
                                    search(m.visible, query) { it.label }.take(max).forEach { a ->
                                        key(a.key) { AppLine(a, count = m.badge(a), onLongClick = { show(Sheet.App(a.key)) }) { launch(a) } }
                                    }
                                }
                                if (searching && !secret) apps(8)
                                if (searching && secret) PrivateResults(m, query, hits, apps) { h ->
                                    reset()
                                    if (h is ContactHit) show(Sheet.Contact(h)) else m.open(h)
                                }
                            },
                            below = { if (searching && !c.webAbove) web() },
                        )
                    }
                    BlockType.APPS -> Column { Gap(); HomeApps(m, false, show, launch) }
                    BlockType.LOCK -> Column { Gap(); LockLine(m) }
                    BlockType.DRAWER -> Column {
                        Gap()
                        TextLine(look.allApps, accent = true) { openDrawer() }
                    }
                    else -> FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = arrangement, itemVerticalAlignment = Alignment.Bottom) { g.forEach { InfoItem(m, it) } }
                }
            }
            val endApps = c.blocks.any { it.type == BlockType.APPS && it.on }
            if (!searching && (endApps || lockEnd)) {
                if (!c.bottom) Spacer(Modifier.weight(1f))
                if (endApps) HomeApps(m, true, show, launch)
                if (lockEnd) LockLine(m)
            }
        }
    }
}

private val HOME_PADDING = 12.dp

/** I risultati della modalità privata, raggruppati per fonte nell'ordine scelto. */
@Composable
private fun PrivateResults(m: LauncherModel, query: String, hits: Map<Source, List<Hit>>, apps: @Composable (Int) -> Unit, open: (Hit) -> Unit) {
    val look = LocalLook.current
    val t = look.theme
    val max = m.config.privateSearch.max
    for (s in m.config.privateSearch.active) key(s) {
        val head = @Composable { Line(look.head(s.head), Modifier.fillMaxWidth().padding(top = 6.dp), accent = true) }
        if (s == Source.APPS) {
            if (search(m.visible, query) { it.label }.isNotEmpty()) { head(); apps(max) }
        } else {
            val list = hits[s].orEmpty()
            if (list.isNotEmpty()) head()
            list.forEach { h ->
                key(h.key) { TextLine(t.prefix + t.format(h.title) + if (h.detail.isEmpty()) "" else " · " + h.detail, maxLines = 1) { open(h) } }
            }
        }
    }
}

/** Il lucchetto aperto: toccandolo si torna in modalità pubblica e sparisce. */
@Composable
private fun LockLine(m: LauncherModel) {
    val t = LocalLook.current.theme
    val ls = m.config.privateSearch.lock
    TextLine(
        ls.text, Modifier.padding(top = ls.gap.dp), accent = true, align = ls.align,
        scale = if (ls.size > 0) ls.size.toFloat() / t.size else 1f,
    ) { m.exitPrivate() }
}

/**
 * Campo, risultati e riga sotto. Con un [place] diverso da HOME occupa tutto lo spazio [free] e ci mette il campo dove serve;
 * se i risultati non ci stanno scorrono solo loro. È sempre lo stesso layout, perché spostare il campo in un altro
 * lo ricreerebbe, facendo riaprire la tastiera.
 */
@Composable
private fun SearchBlock(
    place: SearchPlace, shift: Dp, free: Dp, query: String,
    field: @Composable () -> Unit, results: @Composable () -> Unit, below: @Composable () -> Unit,
) {
    val placed = place != SearchPlace.HOME
    val scroll = rememberScrollState()
    LaunchedEffect(query) { scroll.scrollTo(0) } // i risultati migliori sono i primi
    val line = LocalLook.current.rowHeight
    Layout(
        contents = listOf(
            { Column { field() } },
            { Column(if (placed) Modifier.verticalScroll(scroll) else Modifier) { results() } },
            { Column { below() } },
        ),
    ) { (fields, lists, belows), constraints ->
        val any = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val head = fields.first().measure(any)
        val foot = belows.first().measure(any)
        val total = free.roundToPx()
        val room = (total - head.height - foot.height).coerceAtLeast(0)
        if (!placed) {
            val list = lists.first().measure(any)
            layout(constraints.maxWidth, head.height + list.height + foot.height) {
                head.place(0, 0)
                list.place(0, head.height)
                foot.place(0, head.height + list.height)
            }
        } else {
            val natural = lists.first().maxIntrinsicHeight(constraints.maxWidth).coerceAtMost(room)
            val reserve = foot.height + 2 * line.roundToPx()
            val top = searchTop(place, shift.roundToPx(), total, head.height, natural + foot.height, reserve)
            val list = lists.first().measure(any.copy(maxHeight = (room - top).coerceAtLeast(0)))
            layout(constraints.maxWidth, maxOf(total, head.height + foot.height)) {
                head.place(0, top)
                list.place(0, top + head.height)
                foot.place(0, top + head.height + list.height)
            }
        }
    }
}

@Composable
private fun Gap() = Spacer(Modifier.height((8 + LocalLook.current.theme.spacing).dp))

/** Le righe della home: quelle normali oppure, con [end], quelle tenute in fondo allo schermo. */
@Composable
private fun HomeApps(m: LauncherModel, end: Boolean, show: (Sheet) -> Unit, launch: (AppItem) -> Unit) {
    val look = LocalLook.current
    if (m.config.home.isEmpty() && !end) {
        Tip("Scorri verso l'alto e tieni premuta un'app per metterla qui.", align = look.textAlign)
    }
    for (e in m.config.home) if (e.end == end) key(e.id) {
        val side = e.align ?: look.theme.align
        val place = Modifier.padding(top = e.gap.dp).indent(side, e.shift)
        val app = e.app?.let { m.byKey[it] }
        when {
            app != null -> AppLine(app, place, m.badge(app), side, onLongClick = { show(Sheet.App(app.key)) }) { launch(app) }
            e.folder != null -> {
                TextLine(
                    look.folder(e.folder, e.open) + if (e.open) "" else badge(e.apps.mapNotNull { m.byKey[it] }.sumOf { m.badge(it) }),
                    place, accent = true, align = side, onLongClick = { show(Sheet.Folder(e.folder)) },
                ) { m.update { it.toggleFolder(e.folder) } }
                if (e.open) e.apps.forEach { id ->
                    key(id) {
                        val inside = Modifier.indent(side, e.shift + 20)
                        val a = m.byKey[id]
                        if (a != null) AppLine(a, inside, m.badge(a), side, onLongClick = { show(Sheet.App(id)) }) { launch(a) }
                        else e.extra.firstOrNull { it.id == id }?.let { ExtraLine(m, it, inside, side, show) }
                    }
                }
            }
            e.app == null -> ExtraLine(m, e, place, side, show)
        }
        if (e.below > 0 && (app != null || e.app == null)) Spacer(Modifier.height(e.below.dp))
    }
}

/** Link, pagina web o azione rapida di un'app. */
@Composable
private fun ExtraLine(m: LauncherModel, e: HomeEntry, modifier: Modifier, side: Align, show: (Sheet) -> Unit) {
    val t = LocalLook.current.theme
    TextLine(t.prefix + t.format(e.name), modifier, align = side, onLongClick = { show(Sheet.Entry(e.id)) }) { m.open(e) }
}

/** Distanza dal lato a cui è allineata la riga; al centro non ha effetto. */
private fun Modifier.indent(side: Align, dp: Int) = when (side) {
    Align.LEFT -> padding(start = dp.dp)
    Align.CENTER -> this
    Align.RIGHT -> padding(end = dp.dp)
}

@Composable
private fun WeatherLine(m: LauncherModel, open: () -> Unit, openWeather: () -> Unit) {
    val c = m.config
    val w = m.weather
    val configured = c.city != null || c.autoLocation
    val text = when {
        !configured -> LocalLook.current.ui("meteo: scegli la città")
        w != null -> {
            val old = System.currentTimeMillis() - w.at > 2 * 3_600_000L
            c.theme.format(w.line()) + if (old) " (ore ${DateFormat.getTimeFormat(LocalContext.current).format(Date(w.at))})" else ""
        }
        m.weatherFailed -> LocalLook.current.ui("meteo: non disponibile")
        else -> LocalLook.current.ui("meteo: ...")
    }
    TextLine(text, onLongClick = openWeather, onClick = open)
}

@Composable
private fun InfoItem(m: LauncherModel, type: BlockType) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(type) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { tick++; if (type == BlockType.TIME) m.refreshWeather() }
        }
        context.registerReceiver(
            receiver,
            IntentFilter().apply {
                when (type) {
                    BlockType.BATTERY -> addAction(Intent.ACTION_BATTERY_CHANGED)
                    BlockType.ALARM -> addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                    else -> {
                        addAction(Intent.ACTION_TIME_TICK)
                        addAction(Intent.ACTION_TIME_CHANGED)
                        addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    }
                }
            },
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    val text = remember(tick, type) {
        when (type) {
            BlockType.TIME -> DateFormat.getTimeFormat(context).format(Date())
            BlockType.DATE -> dateText("EEEdMMM", Date())
            BlockType.BATTERY ->
                "bat " + context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%"
            else -> {
                val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime?.let { Date(it) }
                "sveglia " + (next?.let { dateText("EEE", it) + " " + DateFormat.getTimeFormat(context).format(it) } ?: "no")
            }
        }
    }
    val theme = LocalLook.current.theme
    val size = when (type) {
        BlockType.TIME -> theme.timeSp
        BlockType.DATE -> theme.dateSp
        else -> theme.size
    }
    Line(theme.format(text), accent = type == BlockType.TIME && !theme.bigClock, scale = size.toFloat() / theme.size) {
        m.start(
            when (type) {
                BlockType.DATE -> Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}"))
                BlockType.BATTERY -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
                else -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            },
        )
    }
}

internal fun dateText(skeleton: String, d: Date): String {
    val l = Locale.getDefault()
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(l, skeleton), l).format(d)
}

@Composable
fun Drawer(m: LauncherModel, close: () -> Unit, openSettings: () -> Unit, show: (Sheet) -> Unit) {
    val look = LocalLook.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val shown = remember(m.visible, query) { search(m.visible, query) { it.label } }
    val letters = remember(shown) {
        shown.withIndex().groupBy({ indexLetter(it.value.label) }, { it.index }).map { it.key to it.value.first() }.sortedBy { it.second }
    }
    val launch = { a: AppItem -> close(); m.open(a) }
    val noted = if (m.config.notifSection && query.isBlank()) m.noted else emptyList()
    val offset = if (noted.isEmpty()) 0 else noted.size + 2 // le app con notifiche e i due titoli
    LaunchedEffect(query) { list.scrollToItem(0) }
    // Un dito che parte dalla barra delle lettere può essere preso per il gesto "indietro" di Android.
    var barTouch by remember { mutableLongStateOf(0L) }
    BackHandler { if (SystemClock.uptimeMillis() - barTouch > 1000) close() }

    Column(
        Modifier.fillMaxSize().padding(top = 12.dp).edgeSwipe(
            canUp = { false }, canDown = { !list.canScrollBackward }, onUp = {}, onDown = close, ignoreRight = 48.dp,
        ),
    ) {
        TextLine(look.settings + m.updateMark, accent = true, onClick = openSettings)
        InputLine(query, { query = it }, look.filter, action = androidx.compose.ui.text.input.ImeAction.Go) {
            if (query.isNotBlank()) shown.firstOrNull()?.let(launch)
        }
        Gap()
        Row(Modifier.weight(1f)) {
            LazyColumn(Modifier.weight(1f).fillMaxSize(), list) {
                if (noted.isNotEmpty()) {
                    item(key = "#notifiche") { Line(look.head("notifiche"), Modifier.fillMaxWidth(), accent = true) }
                    items(noted, key = { "#" + it.key }) { a -> AppLine(a, count = m.count(a), onLongClick = { show(Sheet.App(a.key)) }) { launch(a) } }
                    item(key = "#tutte") { Line(look.head("tutte le app"), Modifier.fillMaxWidth().padding(top = 12.dp), accent = true) }
                }
                items(shown, key = { it.key }) { a -> AppLine(a, count = m.listBadge(a), onLongClick = { show(Sheet.App(a.key)) }) { launch(a) } }
            }
            if (m.config.letterBar && query.isBlank() && letters.size > 1) {
                Column(
                    Modifier.width(32.dp).fillMaxSize().systemGestureExclusion().pointerInput(letters, offset) {
                        awaitEachGesture {
                            var y = awaitFirstDown().also { it.consume() }.position.y
                            while (true) {
                                barTouch = SystemClock.uptimeMillis()
                                val i = (y / size.height * letters.size).toInt().coerceIn(letters.indices)
                                scope.launch { list.scrollToItem(letters[i].second + offset) }
                                val change = awaitPointerEvent().changes.first()
                                change.consume()
                                if (!change.pressed) break
                                y = change.position.y
                            }
                        }
                    },
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    letters.forEach { (letter, _) ->
                        BasicText(
                            letter.toString(), Modifier.fillMaxWidth(),
                            style = look.style.copy(color = look.accent, fontSize = (look.theme.size * 0.7f).coerceIn(9f, 14f).sp, textAlign = TextAlign.End),
                        )
                    }
                }
            }
        }
    }
}
