package io.github.termlauncher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

enum class Screen { HOME, DRAWER, SETTINGS }

/** Finestra aperta sopra la schermata corrente. */
sealed interface Sheet {
    data class App(val key: String) : Sheet
    data class PickFolder(val key: String) : Sheet
    data class NewFolder(val key: String) : Sheet
    data class Rename(val key: String) : Sheet
    data class Folder(val name: String) : Sheet
    data class RenameFolder(val name: String) : Sheet
    data object PickCity : Sheet
    data object PickWeatherApp : Sheet
}

class MainActivity : ComponentActivity() {
    private val model: LauncherModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Root(model, ::setBars, ::openNotifications) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) model.homePresses++
    }

    override fun onResume() {
        super.onResume()
        model.refreshWeather()
    }

    private fun setBars(light: Boolean) {
        val t = AndroidColor.TRANSPARENT
        val style = if (light) SystemBarStyle.light(t, t) else SystemBarStyle.dark(t)
        enableEdgeToEdge(style, style)
    }

    /** Android non offre un'API pubblica per aprire le notifiche: i launcher usano questa. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun openNotifications() {
        runCatching {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar"))
        }.onFailure { model.toast("notifiche non disponibili") }
    }
}

/**
 * Il font del tema del dispositivo. FontFamily.Default non basta: su Samsung restituisce Roboto,
 * non il carattere usato dal sistema.
 */
private fun systemFont(context: Context): FontFamily {
    val view = TextView(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault))
    view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault)
    return view.typeface?.let { FontFamily(it) } ?: FontFamily.Default
}

@Composable
fun Root(m: LauncherModel, setBars: (Boolean) -> Unit, openNotifications: () -> Unit) {
    val theme = m.config.theme
    val context = LocalContext.current
    val font = when (theme.font) {
        "system" -> remember(context) { systemFont(context) }
        "sans-serif" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "file" -> m.userFont ?: FontFamily.Monospace
        else -> FontFamily.Monospace
    }
    val look = remember(theme, font) { Look(theme, font) }
    val light = look.background.luminance() > 0.4f
    LaunchedEffect(light) { setBars(light) }

    var screen by remember { mutableStateOf(Screen.HOME) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    LaunchedEffect(m.homePresses) { screen = Screen.HOME; sheet = null }
    BackHandler { screen = Screen.HOME }

    CompositionLocalProvider(LocalLook provides look) {
        Box(Modifier.fillMaxSize().background(look.background).safeDrawingPadding().padding(horizontal = 20.dp)) {
            when (screen) {
                Screen.HOME -> Home(m, { screen = Screen.DRAWER }, { screen = Screen.SETTINGS }, openNotifications) { sheet = it }
                Screen.DRAWER -> Drawer(m, { screen = Screen.HOME }, { screen = Screen.SETTINGS }) { sheet = it }
                Screen.SETTINGS -> Settings(m, { screen = Screen.HOME }) { sheet = it }
            }
        }
        sheet?.let { Sheets(m, it) { next -> sheet = next } }
    }
}
