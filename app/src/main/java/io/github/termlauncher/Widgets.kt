package io.github.termlauncher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.UserManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs

/** I widget delle altre app mostrati nella home. */
class Widgets(private val app: Context) : AppWidgetHost(app, 1) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(app)

    override fun onCreateView(context: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView = WidgetView(context)

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun available(): List<AppWidgetProviderInfo> = app.getSystemService(UserManager::class.java).userProfiles
        .flatMap { runCatching { manager.getInstalledProvidersForProfile(it) }.getOrDefault(emptyList()) }
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }

    /** Elimina i widget che non sono più nella home. */
    fun clean(keep: Set<Int>) = appWidgetIds.filter { it !in keep }.forEach(::deleteAppWidgetId)
}

/** Un widget che riconosce la pressione lunga anche sopra i propri pulsanti. */
class WidgetView(context: Context) : AppWidgetHostView(context) {
    var onHold: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x = 0f
    private var y = 0f
    private var held = false
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // Il pulsante sotto il dito non deve scattare al rilascio.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, x, y, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        onHold()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false; scrolling = false; x = e.x; y = e.y
                removeCallbacks(hold)
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - x) > slop || abs(e.y - y) > slop) removeCallbacks(hold)
            else -> removeCallbacks(hold)
        }
        if (!held) super.dispatchTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) scrolling = false
        return true
    }

    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (disallow) { scrolling = true; removeCallbacks(hold) }
        super.requestDisallowInterceptTouchEvent(disallow)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        scrolling = false
        super.onDetachedFromWindow()
    }

    companion object {
        /** Vero mentre il dito scorre una lista dentro un widget: la home non deve reagire. */
        var scrolling = false
            private set
    }
}

@Suppress("DEPRECATION")
@Composable
fun WidgetBox(m: LauncherModel, id: Int, height: Int, modifier: Modifier, onHold: () -> Unit) {
    val context = LocalContext.current
    val info = m.widgets.info(id)
    if (info == null) {
        TextLine(LocalLook.current.ui("widget non disponibile"), modifier, onLongClick = onHold, onClick = onHold)
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth().height(height.dp)) {
        val width = maxWidth.value.toInt()
        key(id) {
            AndroidView(
                factory = { m.widgets.createView(context, id, info) },
                modifier = Modifier.fillMaxWidth().height(height.dp),
                update = {
                    (it as WidgetView).onHold = onHold
                    val size = width to height
                    if (it.tag != size) { it.tag = size; it.updateAppWidgetSize(null, width, height, width, height) }
                },
            )
        }
    }
}
