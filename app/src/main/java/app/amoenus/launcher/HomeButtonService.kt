// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Bedienungshilfe, die die Home-Taste der Fernbedienung zu Amoenus umleitet.
 *
 * Auf vielen TV-Boxen (z. B. Xiaomi Mi Box) gibt es keinen Menüpunkt, um den Standard-Launcher zu ändern:
 * Die Home-Taste öffnet immer den Original-Launcher. Dieser Dienst löst das auf zwei Wegen:
 *  1. Er fängt die Home-Taste ab, bevor das System sie verarbeitet, und öffnet Amoenus.
 *  2. Erscheint der Original-Launcher trotzdem (z. B. nach dem Einschalten), wird Amoenus sofort nach vorne geholt.
 */
class HomeButtonService : AccessibilityService() {

    private val redirectTimes = ArrayDeque<Long>()
    private var pausedUntil = 0L

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val intent = when (event.keyCode) {
            KeyEvent.KEYCODE_HOME -> HomeIntegration.homeIntent(this)
            // „mi“-Taste der Xiaomi-Fernbedienung (Code 284): „Alle Apps“ in Amoenus statt im Original-Launcher
            KeyEvent.KEYCODE_ALL_APPS -> HomeIntegration.allAppsIntent(this)
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) runCatching { startActivity(intent) }
        return true // Taste verbrauchen, damit der Original-Launcher nicht startet
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in HomeIntegration.STOCK_LAUNCHERS) return
        // Nur den Startbildschirm des Original-Launchers ersetzen, nicht seine Einstellungen
        // (z. B. „Startbildschirm → Kanäle“), sonst wären diese nicht mehr erreichbar.
        val cls = event.className?.toString().orEmpty()
        if (cls.contains("setting", ignoreCase = true) || cls.contains("Channel", ignoreCase = false)) return
        if (allowRedirect()) openLauncher()
    }

    /**
     * Schutz gegen Endlosschleifen: Startet Amoenus nicht (z. B. nach einem Absturz), würde der
     * Original-Launcher immer wieder ersetzt. Nach 3 Umleitungen in 10 s pausiert der Dienst 60 s.
     */
    private fun allowRedirect(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < pausedUntil) return false
        while (redirectTimes.isNotEmpty() && now - redirectTimes.first() > 10_000) redirectTimes.removeFirst()
        if (redirectTimes.size >= 3) {
            pausedUntil = now + 60_000
            redirectTimes.clear()
            return false
        }
        redirectTimes.addLast(now)
        return true
    }

    private fun openLauncher() {
        runCatching { startActivity(HomeIntegration.homeIntent(this)) }
    }

    override fun onInterrupt() = Unit
}
