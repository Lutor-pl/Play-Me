// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Mattglas: Echte Live-Unschärfe gibt es erst ab Android 12 – Fernseher laufen oft mit Android 9 bis 11.
 * Deshalb wird die Startseite, solange kein Fenster offen ist, regelmäßig sehr klein abfotografiert
 * (240 × 135 Pixel, ca. 130 KB) und weichgezeichnet. Jedes Glasfenster zeigt genau den Ausschnitt dahinter.
 */
object Backdrop {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    private const val W = 240
    private const val H = 135
    private val main = Handler(Looper.getMainLooper())

    fun capture(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val window = activity.window ?: return
        val view = window.decorView
        if (view.width == 0 || view.height == 0) return
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(window, bmp, { result ->
                if (result == PixelCopy.SUCCESS) image = blur(bmp).asImageBitmap() else bmp.recycle()
            }, main)
        }.onFailure { bmp.recycle() }
    }

    fun clear() { image = null }

    /** Dreifacher Kastenfilter (wirkt wie Gaußsche Unschärfe), Farben kräftiger und etwas heller – wie Milchglas. */
    private fun blur(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        var r = IntArray(w * h) { (px[it] shr 16) and 0xFF }
        var g = IntArray(w * h) { (px[it] shr 8) and 0xFF }
        var b = IntArray(w * h) { px[it] and 0xFF }
        repeat(3) { r = box(r, w, h, 5); g = box(g, w, h, 5); b = box(b, w, h, 5) }
        for (i in px.indices) {
            // Sättigung 1,6 und Helligkeit +6 %
            val l = 0.299f * r[i] + 0.587f * g[i] + 0.114f * b[i]
            fun c(v: Int) = ((l + (v - l) * 1.6f) * 1.06f).roundToInt().coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (c(r[i]) shl 16) or (c(g[i]) shl 8) or c(b[i])
        }
        src.setPixels(px, 0, w, 0, 0, w, h)
        return src
    }

    private fun box(ch: IntArray, w: Int, h: Int, rad: Int): IntArray {
        val tmp = IntArray(ch.size); val out = IntArray(ch.size)
        for (y in 0 until h) {
            var sum = 0; val row = y * w
            for (x in -rad..rad) sum += ch[row + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / (2 * rad + 1)
                sum += ch[row + (x + rad + 1).coerceAtMost(w - 1)] - ch[row + (x - rad).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (y in -rad..rad) sum += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / (2 * rad + 1)
                sum += tmp[(y + rad + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - rad).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }
}

/**
 * Mattglas-Fläche für Fenster: weichgezeichnete Startseite dahinter, heller Schleier, Glanz von oben
 * und eine helle Glaskante. Ohne Aufnahme (direkt nach dem Start) dunkles Graphit wie bisher.
 */
fun Modifier.glass(shape: Shape): Modifier = composed {
    val img = Backdrop.image
    val root = LocalView.current.rootView
    var pos by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { pos = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (img != null && root.width > 0) {
                drawImage(
                    img,
                    srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                    dstOffset = IntOffset(-pos.x.roundToInt(), -pos.y.roundToInt()), dstSize = IntSize(root.width, root.height),
                    filterQuality = FilterQuality.Low,
                )
                drawRect(Color.White.copy(alpha = 0.14f))
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.40f to Color.Transparent))
            } else {
                drawRect(Glass.Graphite.copy(alpha = 0.94f))
            }
        }
        .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.14f))), shape)
}

/** Ganzer Bildschirm: weichgezeichnete Startseite, leicht abgedunkelt – hinter großen Fenstern (Alle Apps, Bild auswählen). */
fun Modifier.blurredScreen(): Modifier = drawBehind {
    val img = Backdrop.image
    if (img != null) {
        drawImage(img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
            dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low)
        drawRect(Color.Black.copy(alpha = 0.18f))
    } else drawRect(Glass.Graphite)
}
