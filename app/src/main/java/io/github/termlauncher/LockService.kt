package io.github.termlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Blocca lo schermo. È l'unico modo che lascia funzionare impronta e volto allo sblocco:
 * il blocco da amministratore del dispositivo obbliga a inserire il PIN.
 */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { active = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean { active = null; return super.onUnbind(intent) }

    companion object {
        private var active: LockService? = null
        val supported = Build.VERSION.SDK_INT >= 28
        val enabled get() = active != null

        fun lock(): Boolean = supported && active?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true
    }
}
