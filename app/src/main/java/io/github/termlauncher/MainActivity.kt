package io.github.termlauncher

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.activity.viewModels
import androidx.compose.foundation.LocalIndication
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

enum class Screen { HOME, DRAWER, SETTINGS, NOTES }

/** Finestra aperta sopra la schermata corrente. */
sealed interface Sheet {
    data class App(val key: String) : Sheet
    data class PickFolder(val key: String) : Sheet
    data class NewFolder(val key: String) : Sheet
    data class Rename(val key: String) : Sheet
    data class Folder(val name: String) : Sheet
    data class RenameFolder(val name: String) : Sheet
    /** Menu di un link o di un collegamento. */
    data class Entry(val id: String) : Sheet
    data class RenameEntry(val id: String) : Sheet
    data class Position(val id: String) : Sheet
    data object NewLink : Sheet
    data class LinkName(val url: String) : Sheet
    data object PickWidget : Sheet
    /** Azioni rapide di un'app da mettere nella home. */
    data class AddFrom(val key: String) : Sheet
    data object ConfirmPin : Sheet
    data object PickCity : Sheet
    data object LockAccess : Sheet
    data object NoteAccess : Sheet
    data object LockWallpaper : Sheet
    data object PickWeatherApp : Sheet
    data object PickNotifApps : Sheet
    data class PickAction(val gesture: Gesture) : Sheet
    data object Unlock : Sheet
    /** Nuova password; con [confirm] la si scrive una seconda volta. */
    data class SetPassword(val confirm: String? = null) : Sheet
    data class Contact(val hit: ContactHit) : Sheet
    data object PickFolders : Sheet
    data object PickSearchApps : Sheet
    data class Command(val exit: Boolean) : Sheet
    data object LockText : Sheet
}

class MainActivity : ComponentActivity() {
    private val model: LauncherModel by viewModels()
    private var askedAt = 0L
    private var askedFromSettings = false

    private val roleRequest = registerForActivityResult(StartActivityForResult()) {
        model.checkDefault()
        // Dopo più rifiuti Android chiude subito la richiesta senza mostrarla: restano le sue impostazioni.
        if (!model.isDefault && askedFromSettings && SystemClock.elapsedRealtime() - askedAt < 400) openHomeSettings()
    }

    private val configRequest = registerForActivityResult(StartIntentSenderForResult()) {
        if (it.resultCode == RESULT_OK) model.configured(it.data)
    }

    private fun configure(info: LauncherActivityInfo) {
        runCatching { configRequest.launch(IntentSenderRequest.Builder(model.configIntent(info)!!).build()) }
            .onFailure { model.toast("impossibile aprire ${info.label}") }
    }

    private fun openHomeSettings() = model.start(Intent(Settings.ACTION_HOME_SETTINGS))

    private fun requestDefault(fromSettings: Boolean) {
        if (model.isDefault || Build.VERSION.SDK_INT < 29) return openHomeSettings()
        askedAt = SystemClock.elapsedRealtime()
        askedFromSettings = fromSettings
        runCatching { roleRequest.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)) }
            .onFailure { openHomeSettings() }
    }

    private fun readPin(intent: Intent) {
        if (intent.action != LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT) return
        val request = getSystemService(LauncherApps::class.java).getPinItemRequest(intent) ?: return
        if (request.isValid && request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) model.pinRequest = request
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readPin(intent)
        setContent { Root(model, ::setBars, ::openNotifications, ::configure) { requestDefault(fromSettings = true) } }
        model.checkDefault()
        if (model.firstOpen() && !model.isDefault) requestDefault(fromSettings = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) model.homePresses++
        readPin(intent)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model.touch()
    }

    override fun onStart() {
        super.onStart()
        model.checkIdle()
    }

    override fun onResume() {
        super.onResume()
        model.checkNoteAccess()
        model.resumed()
        model.checkDefault()
        model.refreshWeather()
        model.checkRelease()
        model.resumeInstall()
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

private fun typeface(context: Context, theme: Theme, user: Typeface?): Typeface {
    val base = when (theme.font) {
        "system" -> systemFont(context)
        "sans-serif" -> Typeface.SANS_SERIF
        "serif" -> Typeface.SERIF
        "file" -> user ?: Typeface.MONOSPACE
        else -> Typeface.MONOSPACE
    }
    return when {
        theme.weight == 400 -> base
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(base, theme.weight, false)
        else -> Typeface.create(base, if (theme.weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }
}

/** Il font del tema del dispositivo. Su Samsung Typeface.DEFAULT è Roboto, non il carattere usato dal sistema. */
private fun systemFont(context: Context): Typeface {
    val view = TextView(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault))
    view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault)
    return view.typeface ?: Typeface.DEFAULT
}

@Composable
fun Root(m: LauncherModel, setBars: (Boolean) -> Unit, openNotifications: () -> Unit, configure: (LauncherActivityInfo) -> Unit, requestDefault: () -> Unit) {
    val theme = m.config.theme
    val context = LocalContext.current
    val userFont = m.userFont
    val look = remember(theme, userFont, context) { Look(theme, FontFamily(typeface(context, theme, userFont))) }
    val listTheme = m.config.listTheme
    val listLook = remember(listTheme, userFont, context) { Look(listTheme, FontFamily(typeface(context, listTheme, userFont))) }
    val light = look.background.luminance() > 0.4f
    LaunchedEffect(light) { setBars(light) }
    val window = LocalActivity.current?.window
    LaunchedEffect(window, m.config.hideStatusBar) { window?.statusBar(m.config.hideStatusBar) }

    var screen by remember { mutableStateOf(Screen.HOME) }
    var settingsPage by remember { mutableStateOf<Page?>(null) }
    val openSettings = { page: Page? -> settingsPage = page; screen = Screen.SETTINGS }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    LaunchedEffect(m.homePresses) { screen = Screen.HOME; sheet = null }
    LaunchedEffect(m.pinRequest) { if (m.pinRequest != null) { screen = Screen.HOME; sheet = Sheet.ConfirmPin } }
    BackHandler { screen = Screen.HOME }

    CompositionLocalProvider(LocalLook provides look, LocalIndication provides PressGlow(look.accent), LocalHideStatusBar provides m.config.hideStatusBar) {
        Box(Modifier.fillMaxSize().background(look.background).safeDrawingPadding().padding(horizontal = 20.dp)) {
            when (screen) {
                Screen.HOME -> Home(
                    m, { screen = Screen.DRAWER }, { openSettings(null) }, openNotifications, { screen = Screen.NOTES }, { openSettings(Page.WEB) },
                ) { sheet = it }
                Screen.NOTES -> NotesScreen(m, { screen = Screen.HOME }) { sheet = it }
                Screen.DRAWER -> CompositionLocalProvider(LocalLook provides listLook) {
                    Drawer(m, { screen = Screen.HOME }, { openSettings(null) }) { sheet = it }
                }
                Screen.SETTINGS -> Settings(m, listLook, settingsPage, { screen = Screen.HOME }, requestDefault) { sheet = it }
            }
        }
        sheet?.let { Sheets(m, it, configure) { next -> sheet = next } }
    }
}
