package io.github.termlauncher

import android.Manifest
import android.app.SearchManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.text.format.DateFormat
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Un risultato della ricerca privata. */
sealed interface Hit {
    val key: String
    val title: String
    val detail: String get() = ""
}

data class ContactHit(val id: Long, val lookup: String, override val title: String) : Hit {
    override val key get() = "contact:$id"
}

data class EventHit(val id: Long, override val title: String, val begin: Long, val end: Long, override val detail: String) : Hit {
    override val key get() = "event:$id"
}

data class FileHit(val path: String, override val title: String, override val detail: String) : Hit {
    override val key get() = "file:$path"
}

data class MediaHit(val uri: Uri, override val title: String, val mime: String, override val detail: String) : Hit {
    override val key get() = "media:$uri"
}

class ShortcutHit(val info: ShortcutInfo, override val detail: String) : Hit {
    override val key get() = "shortcut:${info.`package`}/${info.id}#${info.userHandle.hashCode()}"
    override val title get() = info.title
}

class AppSearchHit(val pkg: String, val label: String, val query: String) : Hit {
    override val key get() = "search:$pkg"
    override val title get() = "cerca \"$query\" in $label"
}

class FileEntry(val path: String, val name: String, val folder: String, val modified: Long) {
    val key = normalize(name)
}

private const val MAX_FILES = 20_000
private const val MAX_DEPTH = 8

private const val WHATSAPP = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
private const val WHATSAPP_BUSINESS = "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile"

/** Le letture dei dati personali. Le chiama solo il modello, e solo in modalità privata. */
class PrivateSources(private val context: Context) {
    private val resolver get() = context.contentResolver

    private fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** I permessi da chiedere accendendo la fonte; vuoto se non servono o se, per i file, serve la pagina delle impostazioni. */
    fun permissions(s: Source): Array<String> = when (s) {
        Source.CONTACTS -> arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        Source.CALENDAR -> arrayOf(Manifest.permission.READ_CALENDAR)
        Source.MEDIA -> when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        Source.FILES -> if (Build.VERSION.SDK_INT >= 30) emptyArray() else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> emptyArray()
    }

    fun granted(s: Source) = when (s) {
        Source.CONTACTS -> has(Manifest.permission.READ_CONTACTS)
        Source.CALENDAR -> has(Manifest.permission.READ_CALENDAR)
        Source.MEDIA -> when {
            Build.VERSION.SDK_INT >= 34 -> has(Manifest.permission.READ_MEDIA_IMAGES) || has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> has(Manifest.permission.READ_MEDIA_IMAGES)
            else -> has(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        Source.FILES -> if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else has(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> true
    }

    // --- contatti

    fun contacts(q: String, max: Int): List<ContactHit> {
        if (!granted(Source.CONTACTS)) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q))
        val cols = arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
        return resolver.query(uri, cols, null, null, null).rows(max) {
            ContactHit(it.getLong(0), it.getString(1).orEmpty(), it.getString(2).orEmpty())
        }.filter { it.title.isNotBlank() }
    }

    /** Le voci del menu di un contatto: chiamate e messaggi per ogni numero, chat WhatsApp, scheda. */
    fun contactActions(c: ContactHit): List<Pair<String, Intent>> {
        val id = c.id.toString()
        val numbers = resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?", arrayOf(id), null,
        ).rows(20) { it.getString(0).orEmpty() }.filter { it.isNotBlank() }.distinctBy { n -> n.filter { it.isDigit() || it == '+' } }
        val chats = resolver.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?)", arrayOf(id, WHATSAPP, WHATSAPP_BUSINESS), null,
        ).rows(10) { row ->
            val mime = row.getString(1)
            val business = mime == WHATSAPP_BUSINESS
            val number = row.getString(2).orEmpty().substringBefore('@').takeIf { n -> n.isNotEmpty() && n.all { it.isDigit() } }?.let { "+$it" }.orEmpty()
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, row.getLong(0)), mime)
                .setPackage(if (business) "com.whatsapp.w4b" else "com.whatsapp")
            ("chat WhatsApp" + (if (business) " Business" else "") + (if (number.isEmpty()) "" else " $number")) to intent
        }
        val call = if (has(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val one = numbers.size == 1
        return numbers.flatMap { n ->
            listOf(
                (if (one) "chiama" else "chiama $n") to Intent(call, Uri.fromParts("tel", n, null)),
                (if (one) "messaggio" else "messaggio a $n") to Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", n, null)),
            )
        } + chats + ("scheda del contatto" to Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(c.id, c.lookup)))
    }

    // --- calendario

    fun events(q: String, max: Int): List<EventHit> {
        if (!granted(Source.CALENDAR)) return emptyList()
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 60 * day)
            ContentUris.appendId(it, now + 730 * day)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
        )
        val all = resolver.query(uri, cols, "${CalendarContract.Instances.TITLE} LIKE ? ESCAPE '\\'", arrayOf(likeArg(q)), null).rows(2000) {
            val allDay = it.getInt(4) == 1
            val begin = it.getLong(2)
            EventHit(it.getLong(0), it.getString(1).orEmpty(), begin, it.getLong(3), eventTime(begin, allDay))
        }
        return upcomingFirst(all, now, { it.id }, { it.begin }, { it.end }).take(max)
    }

    private fun eventTime(begin: Long, allDay: Boolean): String {
        val l = Locale.getDefault()
        val year = { t: Long -> java.util.Calendar.getInstance().apply { timeInMillis = t }.get(java.util.Calendar.YEAR) }
        val skeleton = if (year(begin) == year(System.currentTimeMillis())) "EEEdMMM" else "EEEdMMMyyyy"
        val date = SimpleDateFormat(DateFormat.getBestDateTimePattern(l, skeleton), l)
        // Gli eventi di un giorno intero iniziano alla mezzanotte UTC.
        if (allDay) return date.apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(begin))
        return date.format(Date(begin)) + " " + DateFormat.getTimeFormat(context).format(Date(begin))
    }

    fun openEvent(e: EventHit) = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end)

    // --- foto e video

    fun media(q: String, max: Int): List<MediaHit> {
        if (!granted(Source.MEDIA)) return emptyList()
        val found = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "image/*",
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "video/*",
        ).flatMap { (base, fallback) ->
            val cols = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED,
            )
            val where = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR ${MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME} LIKE ? ESCAPE '\\'"
            resolver.query(base, cols, where, arrayOf(likeArg(q), likeArg(q)), "${MediaStore.MediaColumns.DATE_MODIFIED} DESC").rows(max) {
                it.getLong(4) to MediaHit(ContentUris.withAppendedId(base, it.getLong(0)), it.getString(1).orEmpty(), it.getString(2) ?: fallback, it.getString(3).orEmpty())
            }
        }
        return found.sortedByDescending { it.first }.map { it.second }.take(max)
    }

    fun openMedia(m: MediaHit) = Intent(Intent.ACTION_VIEW).setDataAndType(m.uri, m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    // --- file

    val storage: File get() = Environment.getExternalStorageDirectory()

    /** Le cartelle principali della memoria, per sceglierle. */
    fun topFolders(): List<String> =
        storage.listFiles()?.filter { it.isDirectory && !it.isHidden && it.name != "Android" }?.map { it.name }?.sortedBy { it.lowercase() }.orEmpty()

    /** Tutti i file delle cartelle scelte, con un limite di profondità e di numero. */
    fun indexFiles(folders: List<String>): List<FileEntry> {
        if (!granted(Source.FILES)) return emptyList()
        val out = ArrayList<FileEntry>()
        fun walk(dir: File, depth: Int, top: String) {
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (out.size >= MAX_FILES) return
                if (f.isHidden) continue
                if (f.isDirectory) { if (depth < MAX_DEPTH) walk(f, depth + 1, top) }
                else out += FileEntry(f.path, f.name, f.parentFile?.relativeTo(storage)?.path ?: top, f.lastModified())
            }
        }
        folders.forEach { walk(File(storage, it), 0, it) }
        return out.sortedByDescending { it.modified }
    }

    fun openFile(f: FileHit): Intent? = runCatching {
        val file = File(f.path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.getOrNull()

    // --- cerca in un'app

    /** Pacchetti fra [packages] che offrono una ricerca: schema noto, ACTION_SEARCH o ACTION_WEB_SEARCH. */
    fun searchable(packages: List<String>): List<String> = packages.filter { appSearch(it, "x") != null }

    fun appSearch(pkg: String, q: String): Intent? {
        KNOWN_SEARCH[pkg]?.let { return Intent(Intent.ACTION_VIEW, Uri.parse(it.replace("%s", Uri.encode(q)))).setPackage(pkg) }
        return listOf(Intent.ACTION_SEARCH, Intent.ACTION_WEB_SEARCH).firstNotNullOfOrNull { action ->
            val intent = Intent(action).setPackage(pkg).putExtra(SearchManager.QUERY, q)
            val info = context.packageManager.queryIntentActivities(intent, 0).firstOrNull { it.activityInfo.exported } ?: return@firstNotNullOfOrNull null
            intent.setClassName(pkg, info.activityInfo.name)
        }
    }
}

/** Le prime [max] righe, chiudendo il cursore. Un cursore nullo o una riga illeggibile non fanno fallire la ricerca. */
private fun <T> Cursor?.rows(max: Int, read: (Cursor) -> T): List<T> = this?.use { c ->
    val out = ArrayList<T>()
    while (out.size < max && c.moveToNext()) runCatching { read(c) }.onSuccess { out += it }
    out
}.orEmpty()

/** I file che corrispondono, dal nome che comincia con la ricerca; a parità, nell'ordine dell'indice (il più recente prima). */
fun findFiles(index: List<FileEntry>, q: String, max: Int): List<FileHit> {
    val n = normalize(q)
    if (n.isEmpty()) return emptyList()
    return index.mapNotNull { f -> rank(f.key, n)?.let { it to f } }.sortedBy { it.first }.take(max).map { (_, f) -> FileHit(f.path, f.name, f.folder) }
}
