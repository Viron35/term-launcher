package io.github.termlauncher

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import java.util.Date

private val SPACES = Regex("\\s+")

/** Un messaggio dentro una notifica. [mine] indica le risposte scritte dall'utente. */
data class NoteLine(val time: Long, val who: String, val text: String, val mine: Boolean = false) {
    val body = text.replace(SPACES, " ").trim()

    /** Mittente o titolo, con i due punti se sotto c'è un testo. */
    val head = who.replace(SPACES, " ").trim().let { if (it.isNotEmpty() && body.isNotEmpty()) "$it:" else it }
    val isEmpty get() = head.isEmpty() && body.isEmpty()
}

/** Quanti messaggi nuovi porta una notifica: le proprie risposte non contano. */
fun noteCount(lines: List<NoteLine>) = lines.count { !it.mine }.coerceAtLeast(1)

/** Raggruppa mettendo per primo il gruppo con l'elemento più recente. */
fun <T, G> groupRecent(items: List<T>, group: (T) -> G, time: (T) -> Long): List<Pair<G, List<T>>> =
    items.groupBy(group).map { it.key to it.value.sortedBy(time) }.sortedByDescending { time(it.second.last()) }

class Note(
    val key: String, val app: Pair<String, UserHandle>, val appName: String, val lines: List<NoteLine>,
    val intent: PendingIntent?, val autoCancel: Boolean,
) {
    val count = noteCount(lines)
    val time = lines.maxOf { it.time }
}

/** Notifiche presenti in questo momento. Restano solo in memoria: non vengono salvate né inviate. */
object Notes {
    var items by mutableStateOf<List<Note>>(emptyList())
        internal set
    internal var service: NoteService? = null

    fun dismiss(n: Note) { runCatching { service?.cancelNotification(n.key) } }

    /** Cancella anche i riassunti dei gruppi, che altrimenti resterebbero da soli. */
    fun dismiss(list: List<Note>) {
        val keys = list.map { it.key }.toSet()
        runCatching {
            val s = service ?: return
            val active = s.activeNotifications.orEmpty()
            val groups = active.filter { it.key in keys }.map { it.groupKey }.toSet()
            val summaries = active.filter { it.groupKey in groups && it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
            s.cancelNotifications((keys + summaries.map { it.key }).toTypedArray())
        }
    }

    fun dismissAll() { runCatching { service?.cancelAllNotifications() } }

    fun open(context: Context, n: Note): Boolean {
        val intent = n.intent ?: return false
        val options = if (Build.VERSION.SDK_INT < 34) null else {
            @Suppress("DEPRECATION")
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
        }
        return runCatching { intent.send(context, 0, null, null, null, null, options) }
            .onSuccess { if (n.autoCancel) dismiss(n) }.isSuccess
    }
}

class NoteService : NotificationListenerService() {
    private val thread = HandlerThread("notes").apply { start() }
    private val handler = Handler(thread.looper)
    private val refresh = Runnable {
        if (Notes.service === this) Notes.items = runCatching { read(activeNotifications.orEmpty().toList()) }.getOrDefault(emptyList())
    }

    override fun onListenerConnected() { Notes.service = this; schedule() }
    override fun onListenerDisconnected() { if (Notes.service === this) { Notes.service = null; Notes.items = emptyList() } }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = schedule()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = schedule()
    override fun onDestroy() { onListenerDisconnected(); thread.quitSafely(); super.onDestroy() }

    /** Le notifiche arrivano spesso a raffica: si rilegge una volta sola. */
    private fun schedule() { handler.removeCallbacks(refresh); handler.postDelayed(refresh, 150) }

    private fun read(all: List<StatusBarNotification>): List<Note> {
        val ranking = currentRanking
        val children = all.filter { !it.isSummary }.map { it.groupKey }.toSet()
        return all.filter { s ->
            val r = Ranking()
            s.packageName != packageName && !s.isOngoing && s.notification.category != Notification.CATEGORY_TRANSPORT &&
                !(s.isSummary && s.groupKey in children) && !(ranking.getRanking(s.key, r) && r.isAmbient)
        }.mapNotNull { s -> runCatching { note(s) }.getOrNull() }
    }

    private val StatusBarNotification.isSummary get() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    private fun note(s: StatusBarNotification): Note? {
        val lines = lines(s.notification, s.postTime).filterNot { it.isEmpty }
        if (lines.isEmpty()) return null
        return Note(s.key, s.packageName to s.user, appName(s), lines, s.notification.contentIntent, s.notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    /** Serve per i componenti di sistema che non sono nell'elenco delle app, come il meteo Samsung. */
    private fun appName(s: StatusBarNotification): String {
        val fromSystem = { packageManager.getApplicationInfo(s.packageName, 0) }
        @Suppress("DEPRECATION")
        val fromNotification = { s.notification.extras.getParcelable<ApplicationInfo>("android.appInfo") }
        return listOf(fromSystem, fromNotification).firstNotNullOfOrNull { source ->
            runCatching { source()?.let { packageManager.getApplicationLabel(it).toString() } }.getOrNull()
                ?.takeIf { it.isNotBlank() && it != s.packageName }
        } ?: s.packageName
    }

    private fun lines(n: Notification, posted: Long): List<NoteLine> {
        NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)?.let { style ->
            val group = style.conversationTitle?.toString()?.takeIf { style.isGroupConversation }
            if (style.messages.isNotEmpty()) return style.messages.map { m ->
                val person = m.person
                val mine = person == null || (person.key != null && person.key == style.user.key)
                val who = if (mine) "tu" else person?.name?.toString().orEmpty()
                NoteLine(m.timestamp, if (group != null) "$group, $who" else who, m.text.clean(), mine)
            }
        }
        val e = n.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE).clean()
        val inbox = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!inbox.isNullOrEmpty()) return inbox.map { NoteLine(posted, title, it.clean()) }
        val text = e.getCharSequence(Notification.EXTRA_BIG_TEXT).clean().ifEmpty { e.getCharSequence(Notification.EXTRA_TEXT).clean() }
        return listOf(NoteLine(posted, title, text))
    }

    private fun CharSequence?.clean() = this?.toString()?.take(1000).orEmpty()
}

@Composable
fun NotesScreen(m: LauncherModel, close: () -> Unit, show: (Sheet) -> Unit) {
    val look = LocalLook.current
    val context = LocalContext.current
    val list = rememberLazyListState()
    var expanded by remember { mutableStateOf(emptySet<Pair<String, NoteLine>>()) }
    val groups = groupRecent(m.notes, { it.app }, { it.time })
    Column(Modifier.fillMaxSize().padding(top = 12.dp).edgeSwipe({ false }, { false }, {}, {}, onLeft = close)) {
        Row(Modifier.fillMaxWidth()) {
            Line(look.backTo("notifiche"), Modifier.weight(1f), accent = true, align = TextAlign.Start, onClick = close)
            if (groups.isNotEmpty()) Line(look.ui("cancella tutte"), accent = true, align = TextAlign.End) { m.dismissNotes() }
        }
        if (!m.noteAccess) Line(look.ui("serve l'accesso alle notifiche: tocca qui"), Modifier.fillMaxWidth()) { show(Sheet.NoteAccess) }
        else if (groups.isEmpty()) Line(look.ui("nessuna notifica"), Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp), list) {
            for ((app, notes) in groups) {
                val item = m.apps.firstOrNull { it.component.packageName == app.first && it.user == app.second }
                val rows = notes.flatMap { n -> n.lines.map { n to it } }.sortedBy { it.second.time }
                item(key = "$app") {
                    TextLine(look.theme.format(item?.label ?: notes.last().appName) + " [${notes.sumOf { it.count }}]:", Modifier.padding(top = 8.dp), accent = true) {
                        item?.let { close(); m.open(it) }
                    }
                }
                items(rows) { (note, line) ->
                    val id = note.key to line
                    val indent = when (look.theme.align) {
                        Align.LEFT -> Modifier.padding(start = 20.dp)
                        Align.CENTER -> Modifier
                        Align.RIGHT -> Modifier.padding(end = 20.dp)
                    }
                    NoteRow(timeText(context, line.time), line, id in expanded, { expanded = if (id in expanded) expanded - id else expanded + id }, indent, { Notes.dismiss(note) }) {
                        if (Notes.open(context, note)) close() else item?.let { close(); m.open(it) }
                    }
                }
            }
        }
        if (groups.isNotEmpty()) Tip("Tocca per aprire, tieni premuto per cancellare.", align = look.textAlign)
    }
}

/**
 * Una riga sola: "ora mittente: testo". Se non ci sta compare un segno e il primo tocco la espande;
 * da aperta il testo va sotto il mittente, rientrato di due spazi.
 */
@Composable
private fun NoteRow(
    time: String, line: NoteLine, expanded: Boolean, toggle: () -> Unit, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit,
) {
    val look = LocalLook.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val twoSpaces = remember(look, density) { with(density) { measurer.measure("  ", look.style).size.width.toDp() } }
    var overflows by remember(line, look) { mutableStateOf(false) }
    val style = look.style
    val marker = style.copy(color = look.accent)
    val head = look.theme.format(line.head)
    val body = look.theme.format(line.body)
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = when (look.theme.align) {
            Align.LEFT -> Alignment.CenterStart
            Align.CENTER -> Alignment.Center
            Align.RIGHT -> Alignment.CenterEnd
        },
    ) {
        val click = if (overflows && !expanded) toggle else onClick
        Row(Modifier.combinedClickable(onLongClick = onLongClick, onClick = click).padding(vertical = (look.theme.spacing / 2f).dp)) {
            BasicText(time, Modifier.padding(end = twoSpaces / 2), style = style)
            if (!expanded) {
                BasicText(
                    "$head $body".trim(), Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (it.hasVisualOverflow) overflows = true },
                )
                if (overflows) BasicText(look.more, Modifier.padding(start = twoSpaces), style = marker)
            } else {
                Column(Modifier.weight(1f, fill = false)) {
                    if (head.isNotEmpty()) BasicText(head, style = style)
                    if (body.isNotEmpty()) BasicText(body, Modifier.padding(start = if (head.isEmpty()) 0.dp else twoSpaces), style = style)
                }
                BasicText(look.less, Modifier.clickable(onClick = toggle).padding(horizontal = twoSpaces), style = marker)
            }
        }
    }
}

private fun timeText(context: Context, time: Long): String {
    val hour = DateFormat.getTimeFormat(context).format(Date(time))
    return if (DateUtils.isToday(time)) hour else dateText("EEE", Date(time)) + " " + hour
}
