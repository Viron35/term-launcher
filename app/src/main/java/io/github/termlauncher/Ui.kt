package io.github.termlauncher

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.abs

fun color(hex: String) = Color(0xFF000000 or hex.drop(1).toLong(16))

class Look(val theme: Theme, font: FontFamily) {
    val text = color(theme.text)
    val background = color(theme.background)
    val accent = color(theme.accent)
    val textAlign = when (theme.align) {
        Align.LEFT -> TextAlign.Start
        Align.CENTER -> TextAlign.Center
        Align.RIGHT -> TextAlign.End
    }
    val style = TextStyle(color = text, fontFamily = font, fontSize = theme.size.sp)
}

val LocalLook = staticCompositionLocalOf<Look> { error("Look mancante") }

/** Una riga di testo toccabile: l'elemento base di tutto il launcher. */
@Composable
fun Line(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    align: TextAlign = LocalLook.current.textAlign,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val look = LocalLook.current
    BasicText(
        text,
        modifier
            .then(if (onClick != null) Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick) else Modifier)
            .padding(vertical = (look.theme.spacing / 2f).dp),
        style = look.style.copy(color = if (accent) look.accent else look.text, textAlign = align),
    )
}

/** Riga larga quanto lo schermo in cui si tocca solo il testo, non lo spazio vuoto accanto. */
@Composable
fun TextLine(
    text: String, modifier: Modifier = Modifier, accent: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val alignment = when (LocalLook.current.theme.align) {
        Align.LEFT -> Alignment.CenterStart
        Align.CENTER -> Alignment.Center
        Align.RIGHT -> Alignment.CenterEnd
    }
    Box(modifier.fillMaxWidth(), contentAlignment = alignment) {
        Line(text, accent = accent, onLongClick = onLongClick, onClick = onClick)
    }
}

@Composable
fun AppLine(a: AppItem, modifier: Modifier = Modifier, onLongClick: () -> Unit, onClick: () -> Unit) {
    val t = LocalLook.current.theme
    TextLine(t.prefix + t.format(a.label), modifier, onLongClick = onLongClick, onClick = onClick)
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
        visualTransformation = if (value.isEmpty() && !focused) VisualTransformation.None else PromptPrefix,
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

@Composable
fun Panel(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val look = LocalLook.current
    Dialog(onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).background(look.background).border(1.dp, look.text)
                .verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Line(title, Modifier.fillMaxWidth(), accent = true, align = TextAlign.Start)
            content()
        }
    }
}

@Composable
fun MenuLine(text: String, onClick: () -> Unit) =
    Line(text, Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), align = TextAlign.Start, onClick = onClick)

@Composable
fun Prompt(title: String, initial: String, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, onOk: (String) -> Unit) {
    val look = LocalLook.current
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    Panel(title, onDismiss) {
        BasicTextField(
            value, { value = it }, Modifier.fillMaxWidth().border(1.dp, look.accent).padding(10.dp).focusRequester(focus),
            textStyle = look.style, singleLine = true, cursorBrush = SolidColor(look.accent),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onAny = { onOk(value.text.trim()) }),
        )
        extra()
        MenuLine("[ ok ]") { onOk(value.text.trim()) }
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
): Modifier {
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
                    if (d.y < 0 && upOk) up() else if (d.y > 0 && downOk) down()
                    break
                }
            }
        }
    }
}
