package io.github.termlauncher

import kotlinx.serialization.Serializable

const val RELEASES = "https://github.com/Viron35/term-launcher/releases/latest"
const val UPDATE_INTERVAL = 24 * 3_600_000L

@Serializable
private data class Release(val tag_name: String)

fun parseRelease(body: String): String = json.decodeFromString<Release>(body).tag_name

private fun version(s: String): List<Int>? =
    s.removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }.let { v -> List(maxOf(3, v.size)) { v.getOrElse(it) { 0 } } }

/** Vero se [tag] è successiva a [current]; le versioni di prova e i nomi non numerici vengono ignorati. */
fun isNewer(tag: String, current: String): Boolean {
    val a = version(tag) ?: return false
    val b = version(current) ?: return false
    return a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 }?.let { it > 0 } ?: (a.size > b.size)
}

suspend fun latestRelease(): String = parseRelease(get("https://api.github.com/repos/Viron35/term-launcher/releases/latest"))
