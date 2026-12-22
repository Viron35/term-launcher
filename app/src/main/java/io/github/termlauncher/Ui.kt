package io.github.termlauncher

import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs

fun color(hex: String) = Color(0xFF000000 or hex.drop(1).toLong(16))

val Align.text get() = when (this) {
    Align.LEFT -> TextAlign.Start
    Align.CENTER -> TextAlign.Center
    Align.RIGHT -> TextAlign.End
}

class Look(val theme: Theme, font: FontFamily) {
    val text = color(theme.text)
    val background = color(theme.background)
    val accent = color(theme.accent)
    val textAlign = theme.align.text
    val style = TextStyle(color = text, fontFamily = font, fontSize = theme.size.sp)
    val plain = theme.deco == Deco.PLAIN

    /** Fondo dei riquadri; sui colori scuri serve più stacco perché si distingua. */
    val surface = lerp(background, text, if (background.luminance() < 0.1f) 0.25f else 0.1f)

    /** Altezza minima delle voci dei menu: segue il testo, ma resta comoda da toccare. */
    val rowHeight = (theme.size * 2.4f).coerceIn(34f, 48f).dp

    /** Scritta dell'interfaccia: com'è nel terminale, con l'iniziale maiuscola (e lettere del tema) altrove. */
    fun ui(s: String) = if (plain) theme.format(s.replaceFirstChar { it.uppercase() }) else s

    private fun pick(terminal: String, other: String) = if (plain) theme.format(other) else terminal
    val search = pick("> cerca_", "Cerca")
    val filter = pick("> filtra_", "Filtra")
    val allApps = pick("ls ~/apps", "Tutte le app")
    val settings = pick("./impostazioni", "Impostazioni")
    fun backTo(s: String) = if (plain) "‹ " + ui(s) else "< $s"
    val more = pick("[+]", "▾")
    val less = pick("[-]", "▴")
    val ok = pick("[ ok ]", "OK")
    fun web(q: String) = if (plain) theme.format("Cerca sul web: ") + q else "web: $q"
    fun folder(name: String, open: Boolean = true) =
        if (plain) theme.format(name) + (if (open) "" else " ›") else "~/" + theme.format(name) + (if (open) "" else " +")
    fun head(s: String) = if (plain) ui(s) else "## $s"
    fun check(on: Boolean, s: String) = if (plain) (if (on) "● " else "○ ") + ui(s) else (if (on) "[x] " else "[ ] ") + s
    fun selected(on: Boolean, s: String) = if (!on) ui(s) else if (plain) "• " + ui(s) else "[$s]"
}

/** Riquadro di finestre e pulsanti: bordo netto nel terminale, fondo morbido e arrotondato altrove. */
fun Modifier.frame(look: Look, radius: Dp = 10.dp): Modifier =
    if (look.plain) clip(RoundedCornerShape(radius)).background(look.surface)
    else background(look.background).border(1.dp, look.text)

/** Nascosta, la barra ricompare per un attimo trascinando dal bordo alto. */
fun Window.statusBar(hidden: Boolean) = WindowCompat.getInsetsController(this, decorView).run {
    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (hidden) hide(WindowInsetsCompat.Type.statusBars()) else show(WindowInsetsCompat.Type.statusBars())
}

val LocalHideStatusBar = staticCompositionLocalOf { false }

val LocalLook = staticCompositionLocalOf<Look> { error("Look mancante") }

/** Una riga di testo toccabile: l'elemento base di tutto il launcher. */
@Composable
fun Line(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    align: TextAlign = LocalLook.current.textAlign,
    scale: Float = 1f,
    maxLines: Int = Int.MAX_VALUE,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val look = LocalLook.current
    BasicText(
        text,
        modifier
            .then(if (onClick != null) Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick) else Modifier)
            .wrapContentHeight() // nelle voci più alte del testo, lo centra
            .padding(vertical = (look.theme.spacing / 2f).dp),
        style = look.style.copy(color = if (accent) look.accent else look.text, textAlign = align, fontSize = look.style.fontSize * scale),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Riga larga quanto lo schermo in cui si tocca solo il testo, non lo spazio vuoto accanto. */
@Composable
fun TextLine(
    text: String, modifier: Modifier = Modifier, accent: Boolean = false, maxLines: Int = Int.MAX_VALUE,
    align: Align? = null, scale: Float = 1f, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val side = align ?: LocalLook.current.theme.align
    val alignment = when (side) {
        Align.LEFT -> Alignment.CenterStart
        Align.CENTER -> Alignment.Center
        Align.RIGHT -> Alignment.CenterEnd
    }
    Box(modifier.fillMaxWidth(), contentAlignment = alignment) {
        Line(text, accent = accent, align = side.text, scale = scale, maxLines = maxLines, onLongClick = onLongClick, onClick = onClick)
    }
}

fun badge(count: Int) = if (count > 0) " [$count]" else ""

@Composable
fun AppLine(a: AppItem, modifier: Modifier = Modifier, count: Int = 0, align: Align? = null, onLongClick: () -> Unit, onClick: () -> Unit) {
    val t = LocalLook.current.theme
    TextLine(t.prefix + t.format(a.label) + badge(count), modifier, align = align, onLongClick = onLongClick, onClick = onClick)
}

/** Mostra "> " davanti al testo digitato, senza farlo entrare nel valore. */
private val PromptPrefix = VisualTransformation { text ->
    TransformedText(
        AnnotatedString("> ") + text,
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + 2
            override fun transformedToOriginal(offset: Int) = (offset - 2).coerceAtLeast(0)
        },
    )
}

@Composable
fun InputLine(
    value: String, onValue: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    action: ImeAction = ImeAction.Search, onDone: () -> Unit,
) {
    val look = LocalLook.current
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value, onValue, modifier.onFocusChanged { focused = it.isFocused }.fillMaxWidth().padding(vertical = (look.theme.spacing / 2f).dp),
        textStyle = look.style.copy(textAlign = look.textAlign),
        singleLine = true,
        visualTransformation = if (look.plain || (value.isEmpty() && !focused)) VisualTransformation.None else PromptPrefix,
        cursorBrush = SolidColor(look.accent),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = action),
        keyboardActions = KeyboardActions(onAny = { onDone() }),
        decorationBox = { field ->
            if (value.isEmpty() && !focused) {
                BasicText(hint, Modifier.fillMaxWidth(), style = look.style.copy(color = look.accent, textAlign = look.textAlign))
            }
            field()
        },
    )
}

/** Con [gravity] il riquadro sta in alto o in basso e lascia vedere la home mentre la si modifica. */
@Composable
fun Panel(title: String, onDismiss: () -> Unit, gravity: Int? = null, content: @Composable () -> Unit) {
    val look = LocalLook.current
    Dialog(onDismiss) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        // Ogni finestra decide per sé: senza questo la barra ricomparirebbe aprendo un menu.
        if (LocalHideStatusBar.current) SideEffect { window?.statusBar(true) }
        if (gravity != null) SideEffect { window?.setGravity(gravity); window?.setDimAmount(0f) }
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).frame(look, 22.dp)
                .verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Line(look.ui(title), Modifier.fillMaxWidth(), accent = true, align = TextAlign.Start)
            content()
        }
    }
}

/** Suggerimento o descrizione: più piccolo, smorzato e in corsivo, per non sembrare una voce da toccare. */
@Composable
fun Tip(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    val look = LocalLook.current
    BasicText(
        if (look.plain) "ⓘ " + look.theme.format(text) else "# $text",
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        style = look.style.copy(
            color = lerp(look.text, look.background, 0.35f), textAlign = align, fontStyle = FontStyle.Italic,
            fontSize = (look.theme.size * 0.75f).coerceIn(11f, 16f).sp,
        ),
    )
}

@Composable
fun MenuLine(text: String, onClick: () -> Unit) =
    Line(LocalLook.current.ui(text), Modifier.fillMaxWidth().heightIn(min = LocalLook.current.rowHeight).padding(vertical = 4.dp), align = TextAlign.Start, onClick = onClick)

@Composable
fun Prompt(
    title: String, initial: String, onDismiss: () -> Unit, tip: String? = null, secret: Boolean = false,
    extra: @Composable () -> Unit = {}, onOk: (String) -> Unit,
) {
    val look = LocalLook.current
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    Panel(title, onDismiss) {
        BasicTextField(
            value, { value = it }, Modifier.fillMaxWidth().border(1.dp, look.accent).padding(10.dp).focusRequester(focus),
            textStyle = look.style, singleLine = true, cursorBrush = SolidColor(look.accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, imeAction = ImeAction.Done, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            ),
            // Una password si confronta così com'è, spazi compresi.
            keyboardActions = KeyboardActions(onAny = { onOk(if (secret) value.text else value.text.trim()) }),
        )
        if (tip != null) Tip(tip)
        extra()
        MenuLine(look.ok) { onOk(if (secret) value.text else value.text.trim()) }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/**
 * Swipe verticale che parte quando la lista non può più scorrere in quella direzione.
 * I gesti che iniziano entro [ignoreRight] dal bordo destro vengono ignorati.
 */
@Composable
fun Modifier.edgeSwipe(
    canUp: () -> Boolean, canDown: () -> Boolean, onUp: () -> Unit, onDown: () -> Unit, ignoreRight: Dp = 0.dp,
    onRight: () -> Unit = {}, onLeft: () -> Unit = {},
): Modifier {
    val right by rememberUpdatedState(onRight)
    val left by rememberUpdatedState(onLeft)
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    val mayUp by rememberUpdatedState(canUp)
    val mayDown by rememberUpdatedState(canDown)
    return pointerInput(Unit) {
        val limit = 64.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (first.position.x > size.width - ignoreRight.toPx()) return@awaitEachGesture
            val upOk = mayUp()
            val downOk = mayDown()
            while (true) {
                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == first.id } ?: break
                if (!c.pressed) break
                val d = c.position - first.position
                if (abs(d.y) > limit && abs(d.y) > 2 * abs(d.x)) {
                    if (d.y < 0 && upOk) up() else if (d.y > 0 && downOk) down() else break
                    consumeRest(first.id)
                    break
                }
                if (abs(d.x) > limit && abs(d.x) > 2 * abs(d.y)) {
                    if (d.x > 0) right() else left()
                    consumeRest(first.id)
                    break
                }
            }
        }
    }
}

/** Il resto del gesto non deve valere anche come tocco o pressione lunga su quello che c'è sotto il dito. */
private suspend fun AwaitPointerEventScope.consumeRest(id: PointerId) {
    while (true) {
        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
        changes.forEach { it.consume() }
        if (changes.none { it.id == id && it.pressed }) break
    }
}
