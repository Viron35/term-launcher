package io.github.termlauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

const val RELEASES = "https://github.com/Viron35/term-launcher/releases/latest"
const val UPDATE_INTERVAL = 24 * 3_600_000L

@Serializable
private data class Asset(val name: String = "", val browser_download_url: String = "")

@Serializable
private data class ReleaseJson(val tag_name: String, val assets: List<Asset> = emptyList())

/** Una versione pubblicata: [apk] è l'indirizzo del suo APK, null se la release non ne ha uno. */
data class Release(val tag: String, val apk: String?)

fun parseRelease(body: String): Release = json.decodeFromString<ReleaseJson>(body).let { r ->
    Release(r.tag_name, r.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) && it.browser_download_url.startsWith("https://") }?.browser_download_url)
}

private fun version(s: String): List<Int>? =
    s.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }.let { v -> List(maxOf(3, v.size)) { v.getOrElse(it) { 0 } } }

/** Vero se [tag] è successiva a [current]; le versioni di prova e i nomi non numerici vengono ignorati. */
fun isNewer(tag: String, current: String): Boolean {
    val a = version(tag) ?: return false
    val b = version(current) ?: return false
    return a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 }?.let { it > 0 } ?: (a.size > b.size)
}

suspend fun latestRelease(): Release = parseRelease(get("https://api.github.com/repos/Viron35/term-launcher/releases/latest"))

/** Nome del file in cui si scarica l'APK della versione [tag]. */
fun apkName(tag: String) = "term-launcher-${tag.removePrefix("v")}.apk"

/** I file della cartella degli aggiornamenti da cancellare: tutti tranne l'APK di [keep], se c'è una versione da tenere. */
fun staleUpdates(names: List<String>, keep: String?): List<String> = names.filter { keep == null || it != apkName(keep) }

/**
 * Scarica [url] in [dest] passando da un file ".part": [dest] compare solo se il download è completo.
 * [progress] riceve la percentuale, o -1 se il server non dice quanto è grande il file.
 */
suspend fun download(url: String, dest: File, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
    val part = File(dest.path + ".part")
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.setRequestProperty("User-Agent", "term-launcher")
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        // GitHub manda l'APK da un altro dominio: HttpURLConnection segue il rinvio perché resta su https.
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        val total = c.contentLengthLong
        var done = 0L
        var shown = -2
        c.inputStream.use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val p = if (total > 0) (done * 100 / total).toInt() else -1
                    if (p != shown) { shown = p; withContext(Dispatchers.Main) { progress(p) } }
                }
            }
        }
        if (total > 0 && done != total) throw IOException("download incompleto: $done di $total byte")
        if (!part.renameTo(dest)) throw IOException("impossibile salvare ${dest.name}")
    } finally {
        c.disconnect()
        part.delete()
    }
}
