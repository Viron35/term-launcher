package io.github.termlauncher

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.view.ContextThemeWrapper
import android.widget.TextView

/** I font di Android: valore salvato nel tema → nome mostrato. "system" è il font scelto nelle impostazioni del telefono. */
val SYSTEM_FONTS = listOf(
    "monospace" to "monospace",
    "system" to "di sistema",
    "sans-serif" to "sans-serif",
    "serif" to "serif",
    "sans-serif-condensed" to "condensato",
    "serif-monospace" to "macchina da scrivere",
    "casual" to "informale",
    "cursive" to "corsivo",
    "sans-serif-smallcaps" to "maiuscoletto",
)

/** Prefisso dei font caricati dall'utente: segue il nome del file nella cartella dei font. */
const val USER_FONT = "file:"

/** Fino alla 0.4.0 si poteva caricare un solo font, salvato come "file": ora è uno dei font caricati. */
const val LEGACY_FONT = USER_FONT + "font caricato"

fun isUserFont(font: String) = font.startsWith(USER_FONT) && font.length > USER_FONT.length

private val FONT_EXTENSION = Regex("\\.(ttf|otf)$", RegexOption.IGNORE_CASE)

fun fontLabel(font: String): String =
    SYSTEM_FONTS.firstOrNull { it.first == font }?.second ?: font.removePrefix(USER_FONT).replace(FONT_EXTENSION, "")

/** Nome del file in cui salvare un font caricato: quello originale, senza caratteri che non possono stare in un nome di file. */
fun fontFileName(displayName: String?): String =
    displayName.orEmpty().replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1f]"), "_").trim().trimStart('.').take(80).ifEmpty { "font" }

/** Toglie [font] da tutti gli stili, per esempio quando lo si elimina: ognuno torna al font del suo stile di partenza. */
fun Config.withoutFont(font: String): Config {
    fun Theme.swap() = if (this.font != font) this else copy(font = STYLES.firstOrNull { it.style == style }?.font ?: Theme().font)
    return copy(theme = theme.swap(), themes = themes.mapValues { it.value.swap() })
}

/** Il carattere di [font] con lo spessore [weight]; un font caricato che non c'è più diventa monospace. */
fun typeface(context: Context, font: String, weight: Int, users: Map<String, Typeface>): Typeface {
    val base = when (font) {
        "system" -> systemFont(context)
        "monospace" -> Typeface.MONOSPACE
        "sans-serif" -> Typeface.SANS_SERIF
        "serif" -> Typeface.SERIF
        else -> if (isUserFont(font)) users[font] ?: Typeface.MONOSPACE else Typeface.create(font, Typeface.NORMAL)
    }
    return when {
        weight == 400 -> base
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(base, weight, false)
        else -> Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
}

/** Il font del tema del dispositivo. Su Samsung Typeface.DEFAULT è Roboto, non il carattere usato dal sistema. */
private fun systemFont(context: Context): Typeface {
    val view = TextView(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault))
    view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault)
    return view.typeface ?: Typeface.DEFAULT
}
