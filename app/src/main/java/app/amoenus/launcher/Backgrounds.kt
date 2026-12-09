// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.exp

/** Ein Hintergrund besteht aus übereinandergelegten Verläufen. Er wird gezeichnet, nicht als Bild geladen. */
class BackgroundOption(val name: String, val layers: List<Brush>)

fun Modifier.launcherBackground(option: BackgroundOption): Modifier =
    option.layers.fold(this) { m, brush -> m.background(brush) }

/** Weicher Leuchtfleck. x/y relativ zur Bildschirmgröße, Radius relativ zur Breite. */
private fun glow(x: Float, y: Float, radius: Float, color: Color, alpha: Float): Brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val stops = List(8) { it / 7f }
        return RadialGradientShader(
            center = Offset(x * size.width, y * size.height),
            radius = radius * size.width,
            colors = stops.map { t -> color.copy(alpha = alpha * (exp(-4f * t * t) * (1f - t * t))) },
            colorStops = stops,
        )
    }
}

private fun vertical(top: Long, bottom: Long) = Brush.verticalGradient(listOf(Color(top), Color(bottom)))

/** Die 8 eingebauten Hintergründe. Alle werden gezeichnet, keiner belegt Bildspeicher. */
val Backgrounds = listOf(
    BackgroundOption(
        "Nordlicht",
        listOf(
            vertical(0xFF070B18, 0xFF0C1528),
            glow(0.55f, -0.05f, 0.50f, Color(0xFF6A3FD1), 0.45f),
            glow(0.84f, 0.16f, 0.55f, Color(0xFF1FB5A8), 0.55f),
            glow(0.08f, 1.05f, 0.60f, Color(0xFF1E4FA8), 0.50f),
            glow(0.98f, 0.95f, 0.35f, Color(0xFFB03A8C), 0.28f),
        ),
    ),
    BackgroundOption(
        "Sonnenuntergang",
        listOf(
            vertical(0xFF1A0B1E, 0xFF2B0F17),
            glow(0.85f, 0.95f, 0.60f, Color(0xFFFF7A3D), 0.55f),
            glow(0.55f, 1.10f, 0.55f, Color(0xFFE0446A), 0.45f),
            glow(0.15f, 0.00f, 0.45f, Color(0xFF5B2A86), 0.40f),
        ),
    ),
    BackgroundOption(
        "Ozean",
        listOf(
            vertical(0xFF031522, 0xFF06283D),
            glow(0.80f, 0.20f, 0.55f, Color(0xFF1E90C8), 0.50f),
            glow(0.20f, 1.00f, 0.60f, Color(0xFF0FB5B0), 0.40f),
        ),
    ),
    BackgroundOption(
        "Wald",
        listOf(
            vertical(0xFF06140D, 0xFF0D2418),
            glow(0.75f, 0.10f, 0.55f, Color(0xFF3FA35B), 0.42f),
            glow(0.10f, 0.95f, 0.50f, Color(0xFF1E6B4A), 0.50f),
            glow(0.95f, 0.90f, 0.30f, Color(0xFFB8A23A), 0.20f),
        ),
    ),
    BackgroundOption(
        "Lavendel",
        listOf(
            vertical(0xFF130E24, 0xFF1F1636),
            glow(0.70f, 0.15f, 0.55f, Color(0xFF9B7BE0), 0.50f),
            glow(0.15f, 0.90f, 0.50f, Color(0xFFC77DCB), 0.35f),
        ),
    ),
    BackgroundOption(
        "Mitternacht",
        listOf(
            vertical(0xFF02040A, 0xFF070B16),
            glow(0.80f, 0.10f, 0.45f, Color(0xFF223A7A), 0.45f),
            glow(0.15f, 1.00f, 0.40f, Color(0xFF15204A), 0.45f),
        ),
    ),
    BackgroundOption(
        "Glut",
        listOf(
            vertical(0xFF120604, 0xFF1E0905),
            glow(0.85f, 1.00f, 0.55f, Color(0xFFE2541B), 0.50f),
            glow(0.40f, 1.15f, 0.45f, Color(0xFFB8261A), 0.45f),
            glow(0.10f, 0.05f, 0.35f, Color(0xFF6B2A10), 0.30f),
        ),
    ),
    BackgroundOption(
        "Gletscher",
        listOf(
            vertical(0xFF0A1820, 0xFF12303A),
            glow(0.75f, 0.10f, 0.55f, Color(0xFF8ED8E8), 0.40f),
            glow(0.15f, 0.95f, 0.50f, Color(0xFF4FA8C8), 0.40f),
            glow(0.95f, 0.85f, 0.30f, Color(0xFFDDF4FA), 0.18f),
        ),
    ),
)

/** Standard-Hintergrund bei Neuinstallation (und später für neue Benutzer und die Anmeldeseite): „Gletscher“. */
val DefaultBackgroundIndex: Int get() = Backgrounds.indexOfFirst { it.name == "Gletscher" }.coerceAtLeast(0)
