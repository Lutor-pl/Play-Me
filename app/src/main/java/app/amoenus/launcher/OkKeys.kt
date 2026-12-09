// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

private const val LONG_PRESS_MS = 1_000L

/**
 * Nach einem langen OK-Druck: das weiter gehaltene OK (Wiederholungen und Loslassen) gehört noch zu diesem Druck.
 * Die Activity verschluckt es, bis OK losgelassen wird – sonst löst es im gerade geöffneten Fenster
 * oder auf der Kachel dahinter gleich den nächsten Druck aus.
 */
object OkGuard { @Volatile var holding = false }

/**
 * Kurzer und langer OK-Druck, selbst gemessen.
 *
 * Fernbedienungen schicken beim Halten nicht immer Tasten-Wiederholungen, deshalb verlassen wir uns
 * nicht darauf: Nach 2 s Halten kommt das Menü, kürzer startet die App. Die Menü-Taste öffnet
 * das Menü ebenfalls. Ein Loslassen ohne vorheriges Drücken (z. B. aus einem anderen Fenster) wird ignoriert.
 */
fun Modifier.okKeys(onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    if (onLongClick == null) this else composed {
        val scope = rememberCoroutineScope()
        val click by rememberUpdatedState(onClick)
        val long by rememberUpdatedState(onLongClick)
        var timer by remember { mutableStateOf<Job?>(null) }
        var down by remember { mutableStateOf(false) }
        var fired by remember { mutableStateOf(false) }

        onPreviewKeyEvent { e ->
            if (e.key == Key.Menu) {
                if (e.type == KeyEventType.KeyUp) long()
                return@onPreviewKeyEvent true
            }
            val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
            if (!ok) return@onPreviewKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) {
                    down = true
                    fired = false
                    timer?.cancel()
                    timer = scope.launch {
                        delay(LONG_PRESS_MS)
                        fired = true
                        OkGuard.holding = true
                        long()
                    }
                }
                KeyEventType.KeyUp -> {
                    timer?.cancel()
                    timer = null
                    if (down && !fired) click()
                    down = false
                    fired = false
                }
            }
            true
        }
    }
