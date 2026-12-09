// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

/** Weiche Rampe (smoothstep) von unsichtbar zu sichtbar und zurück, wie im Plex Launcher. */
internal fun ramp(edge: Float, smoother: Boolean = false): Array<Pair<Float, Color>> {
    val steps = if (smoother) 20 else 12
    val list = ArrayList<Pair<Float, Color>>()
    // smoothstep (Leiste); smootherstep = durchsichtiger auslaufend (Neu bei Plex, Weiterschauen wie 0.12.9–0.13.2)
    fun smooth(t: Float) = if (smoother) t * t * t * (t * (t * 6 - 15) + 10) else t * t * (3 - 2 * t)
    for (i in 0..steps) { val t = i / steps.toFloat(); list += (edge * t) to Color.Black.copy(alpha = smooth(t)) }
    for (i in steps downTo 0) { val t = i / steps.toFloat(); list += (1 - edge * t) to Color.Black.copy(alpha = smooth(t)) }
    return list.toTypedArray()
}

/** Lässt den Inhalt zu allen vier Rändern weich auslaufen – ohne sichtbare Kante. */
fun Modifier.feather(horizontalEdge: Float = 0.22f, verticalEdge: Float = 0.30f, smoother: Boolean = false): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.horizontalGradient(*ramp(horizontalEdge, smoother)), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(*ramp(verticalEdge, smoother)), blendMode = BlendMode.DstIn)
    }

/**
 * Weich auslaufen nur an den gewählten Seiten (Anteil der Breite/Höhe, 0 = scharfe Kante bis zum Rand).
 * Für die Vorschaubilder: „Neu bei Plex“ links/oben/unten, „Weiterschauen“ links/unten.
 */
fun Modifier.featherSides(left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f, smoother: Boolean = true): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        fun side(start: Float, end: Float): Array<Pair<Float, Color>> {
            val a = if (start > 0f) ramp(start, smoother).filter { it.first <= 0.5f } else listOf(0f to Color.Black)
            val b = if (end > 0f) ramp(end, smoother).filter { it.first > 0.5f } else listOf(1f to Color.Black)
            return (a + b).toTypedArray()
        }
        if (left > 0f || right > 0f) drawRect(Brush.horizontalGradient(*side(left, right)), blendMode = BlendMode.DstIn)
        if (top > 0f || bottom > 0f) drawRect(Brush.verticalGradient(*side(top, bottom)), blendMode = BlendMode.DstIn)
    }
