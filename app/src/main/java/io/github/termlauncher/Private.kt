package io.github.termlauncher

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Dove cerca la modalità privata. [APPS] è la ricerca di sempre; le altre leggono dati personali. */
enum class Source(val label: String, val head: String) {
    APPS("app", "app"),
    CONTACTS("contatti", "contatti"),
    CALENDAR("calendario", "calendario"),
    FILES("file e download", "file"),
    SHORTCUTS("azioni rapide", "azioni rapide"),
    APP_SEARCH("cerca in un'app", "cerca in un'app"),
}

/** [source] è il nome di una [Source]: una fonte tolta in una versione successiva non rende il file illeggibile. */
@Serializable
data class SourceOn(val source: String, val on: Boolean = false) {
    constructor(s: Source, on: Boolean = false) : this(s.name, on)

    val kind get() = Source.entries.firstOrNull { it.name == source }
}

/** Accese solo le app: ogni altra fonte chiede il suo permesso quando la si accende. */
val DEFAULT_SOURCES = Source.entries.map { SourceOn(it, it == Source.APPS) }

val DEFAULT_FOLDERS = listOf("Download", "Documents")

/** Aspetti pronti del lucchetto; si può anche scrivere un testo a mano. */
val LOCK_TEXTS = listOf("🔓", "[privata]", "esci", "#")

const val MAX_LOCK_TEXT = 16

/** Il lucchetto aperto nella home. [size] 0: come il resto della home. */
@Serializable
data class LockStyle(
    val text: String = LOCK_TEXTS.first(),
    val size: Int = 0,
    val align: Align? = null,
    val gap: Int = 0,
    /** In fondo allo schermo, con le righe tenute lì. */
    val end: Boolean = false,
) {
    fun sanitized() = copy(
        text = text.trim().take(MAX_LOCK_TEXT).ifEmpty { LOCK_TEXTS.first() },
        size = if (size <= 0) 0 else size.coerceIn(INFO_SIZES),
        gap = gap.coerceIn(0, MAX_GAP),
    )
}

/** Cosa trova la modalità privata. Finisce nell'export: password, comandi e sblocco no, stanno in [PrivateLock]. */
@Serializable
data class PrivateSearch(
    val sources: List<SourceOn> = DEFAULT_SOURCES,
    /** Risultati al massimo per fonte. */
    val max: Int = 5,
    /** Cartelle dei file, relative alla memoria del telefono. */
    val folders: List<String> = DEFAULT_FOLDERS,
    /** Pacchetti in cui cercare; null finché non si sceglie: quelli con uno schema di ricerca noto. */
    val searchApps: List<String>? = null,
    val lock: LockStyle = LockStyle(),
) {
    fun isOn(s: Source) = sources.any { it.kind == s && it.on }

    val active get() = sources.filter { it.on }.mapNotNull { it.kind }

    fun set(s: Source, on: Boolean) = copy(sources = sources.map { if (it.kind == s) it.copy(on = on) else it })

    fun move(s: Source, delta: Int) = copy(sources = sources.moved(sources.indexOfFirst { it.kind == s }, delta))

    fun sanitized(): PrivateSearch {
        val known = sources.filter { it.kind != null }.distinctBy { it.source }
        return copy(
            sources = known + DEFAULT_SOURCES.filter { d -> known.none { it.source == d.source } },
            max = max.coerceIn(1, MAX_PER_SOURCE),
            folders = folders.mapNotNull(::folderPath).distinct(),
            searchApps = searchApps?.distinct(),
            lock = lock.sanitized(),
        )
    }
}

const val MAX_PER_SOURCE = 20

/** Una cartella relativa alla memoria del telefono, senza salire di livello; null se non lo è. */
fun folderPath(s: String): String? {
    val parts = s.trim().trim('/').split('/').filter { it.isNotEmpty() }
    return parts.takeIf { it.isNotEmpty() && it.none { p -> p == "." || p == ".." } }?.joinToString("/")
}

enum class Unlock(val label: String) { PASSWORD("password del launcher"), DEVICE("blocco del telefono") }

/**
 * Come si entra ed esce dalla modalità privata. Resta sul telefono: non va nell'export.
 * [method] null: modalità privata non attivata, il comando non fa niente.
 */
@Serializable
data class PrivateLock(
    val method: Unlock? = null,
    /** Da [hashPassword]; mai la password in chiaro. */
    val hash: String = "",
    val command: String = DEFAULT_COMMAND,
    val exitCommand: String = DEFAULT_EXIT,
    val onScreenOff: Boolean = true,
    /** Minuti senza usare il launcher prima di tornare pubblica; 0: mai. */
    val minutes: Int = 0,
) {
    val ready get() = method == Unlock.DEVICE || (method == Unlock.PASSWORD && hash.isNotEmpty())

    fun isCommand(q: String) = ready && q.trim().equals(command, ignoreCase = true)

    fun isExit(q: String) = ready && q.trim().equals(exitCommand, ignoreCase = true)

    fun sanitized(): PrivateLock {
        val enter = commandOf(command) ?: DEFAULT_COMMAND
        return copy(
            command = enter,
            exitCommand = commandOf(exitCommand)?.takeUnless { it.equals(enter, ignoreCase = true) } ?: DEFAULT_EXIT,
            minutes = minutes.coerceIn(0, MAX_MINUTES),
        )
    }
}

const val DEFAULT_COMMAND = "su"
const val DEFAULT_EXIT = "exit"
const val MAX_MINUTES = 120

/** Un comando valido: una parola, senza spazi. */
fun commandOf(s: String): String? = s.trim().takeIf { it.isNotEmpty() && it.length <= 32 && it.none(Char::isWhitespace) }

private const val ITERATIONS = 120_000

/** "pbkdf2$iterazioni$salt$hash", in Base64. */
fun hashPassword(password: String, iterations: Int = ITERATIONS, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }): String {
    val b64 = Base64.getEncoder()
    return "pbkdf2$$iterations$${b64.encodeToString(salt)}$${b64.encodeToString(pbkdf2(password, salt, iterations))}"
}

fun checkPassword(password: String, stored: String): Boolean = runCatching {
    val (kind, iterations, salt, hash) = stored.split('$')
    val b64 = Base64.getDecoder()
    kind == "pbkdf2" && MessageDigest.isEqual(b64.decode(hash), pbkdf2(password, b64.decode(salt), iterations.toInt()))
}.getOrDefault(false)

private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded

/** Gli eventi che devono ancora finire, dal più vicino; poi quelli passati, dal più recente. Uno per evento ripetuto. */
fun <T> upcomingFirst(items: List<T>, now: Long, id: (T) -> Any, begin: (T) -> Long, end: (T) -> Long): List<T> {
    val (next, past) = items.partition { end(it) >= now }
    return (next.sortedBy(begin) + past.sortedByDescending(begin)).distinctBy(id)
}

/** Ricerca di un'app con uno schema di link noto: %s diventa il testo. */
val KNOWN_SEARCH = mapOf(
    "com.spotify.music" to "spotify:search:%s",
    "com.google.android.apps.maps" to "geo:0,0?q=%s",
    "com.google.android.youtube" to "https://www.youtube.com/results?search_query=%s",
    "com.google.android.apps.youtube.music" to "https://music.youtube.com/search?q=%s",
    "org.wikipedia" to "https://it.wikipedia.org/w/index.php?search=%s",
    "com.amazon.mShop.android.shopping" to "https://www.amazon.it/s?k=%s",
    "com.netflix.mediaclient" to "https://www.netflix.com/search?q=%s",
    "com.reddit.frontpage" to "https://www.reddit.com/search/?q=%s",
    "com.google.android.apps.photos" to "https://photos.google.com/search/%s",
)

/** Argomento di un LIKE che cerca il testo così com'è, con ESCAPE '\'. */
fun likeArg(q: String) = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
