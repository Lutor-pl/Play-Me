// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/** Eigene Menü-Symbole der Mediatheken: weißer runder Umriss, ein oranger Akzent (Raster 48 × 48). */
enum class MediaGlyph { Home, Search, Watchlist, History, Movies, Shows,
    /** Statusleiste des Launchers: weißer Umriss mit kleinem orangen Akzent wie in den Mediatheken. */
    Gear, Mic, Ethernet, Inputs, Wifi, WifiOff,
    /** Kachel „Play Me“ (Entwürfe): Ordner mit Play, Kreis mit Play, Festplatte mit Play. */
    PlayFolder, PlayCircle, PlayDrive,
    /** Play Me: USB-Laufwerk (Stamm mit Pfeil orange), Netzwerkfreigabe (Lämpchen orange), Hinzufügen (oben und rechts orange). */
    Usb, Server, Plus,
    /** Kachel „Plex Player“: Bildstapel mit orangem Play-Dreieck. */
    PlexPlayer }

private sealed interface GlyphOp
private class StrokeOp(val d: String, val accent: Boolean, val width: Float) : GlyphOp
private class FillOp(val d: String, val accent: Boolean = true) : GlyphOp

private fun ops(g: MediaGlyph): List<GlyphOp> = when (g) {
    MediaGlyph.Home -> listOf(
        StrokeOp("M9 21 C9 19 10 18 11.5 16.8 L22 8.8 A3.2 3.2 0 0 1 26 8.8 L36.5 16.8 C38 18 39 19 39 21 V36 A5 5 0 0 1 34 41 H14 A5 5 0 0 1 9 36 Z", false, 3f),
        FillOp("M21 22.5 L31 28.5 L21 34.5 Z"),
    )
    MediaGlyph.Search -> listOf(
        StrokeOp("M33 21 A12 12 0 1 1 9 21 A12 12 0 1 1 33 21 Z", false, 3f),
        StrokeOp("M30 30 L39 39", true, 4f),
        StrokeOp("M15.5 19 A6.5 6.5 0 0 1 20.5 14", true, 2.4f),
    )
    MediaGlyph.Watchlist -> listOf(
        StrokeOp("M14 8 H34 A4 4 0 0 1 38 12 V40 A1.5 1.5 0 0 1 35.6 41.2 L24 33 L12.4 41.2 A1.5 1.5 0 0 1 10 40 V12 A4 4 0 0 1 14 8 Z", false, 3f),
        StrokeOp("M24 15 V25 M19 20 H29", true, 3f),
    )
    MediaGlyph.History -> listOf(
        StrokeOp("M10.5 18 A15 15 0 1 1 9 26", false, 3f),
        StrokeOp("M6 13 L10.5 18 L16 15", false, 3f),
        StrokeOp("M24 16 V25 L30 29", true, 3f),
    )
    MediaGlyph.Movies -> listOf(
        StrokeOp("M12 14 H36 A5 5 0 0 1 41 19 V35 A5 5 0 0 1 36 40 H12 A5 5 0 0 1 7 35 V19 A5 5 0 0 1 12 14 Z", false, 3f),
        StrokeOp("M8.5 15 L37 8.5", false, 3f),
        StrokeOp("M17 12.6 L20 18 M27 10.3 L30 15.8", true, 2.6f),
        FillOp("M21 22 L29.5 27 L21 32 Z"),
    )
    MediaGlyph.PlayFolder -> listOf(
        StrokeOp("M5 15 A4 4 0 0 1 9 11 H18 L22 15 H39 A4 4 0 0 1 43 19 V35 A4 4 0 0 1 39 39 H9 A4 4 0 0 1 5 35 Z", false, 3.6f),
        FillOp("M20.5 21 L31 27 L20.5 33 Z"),
    )
    MediaGlyph.PlexPlayer -> listOf(
        StrokeOp("M15 14 H39 A4 4 0 0 1 43 18 V36 A4 4 0 0 1 39 40 H15 A4 4 0 0 1 11 36 V18 A4 4 0 0 1 15 14 Z", false, 3.6f),
        StrokeOp("M5 32 V12 A4 4 0 0 1 9 8 H35", false, 3.6f),
        FillOp("M23 20.5 L34 27 L23 33.5 Z"),
    )
    MediaGlyph.PlayCircle -> listOf(
        StrokeOp("M42 24 A18 18 0 1 1 6 24 A18 18 0 1 1 42 24 Z", false, 3.6f),
        FillOp("M20 15.5 L33 24 L20 32.5 Z"),
    )
    MediaGlyph.PlayDrive -> listOf(
        StrokeOp("M8 10 H40 A3 3 0 0 1 43 13 V35 A3 3 0 0 1 40 38 H8 A3 3 0 0 1 5 35 V13 A3 3 0 0 1 8 10 Z M5 30 H43", false, 3.6f),
        FillOp("M20 15 L28.5 20 L20 25 Z"),
        FillOp("M37.5 34 A1.8 1.8 0 1 1 33.9 34 A1.8 1.8 0 1 1 37.5 34 Z", accent = false),
    )
    MediaGlyph.Gear -> listOf(
        StrokeOp("M37.9 19.7 L42.6 20.2 L42.6 27.8 L37.9 28.3 L36.9 30.8 L39.8 34.5 L34.5 39.8 L30.8 36.9 L28.3 37.9 L27.8 42.6 L20.2 42.6 L19.7 37.9 L17.2 36.9 L13.5 39.8 L8.2 34.5 L11.1 30.8 L10.1 28.3 L5.4 27.8 L5.4 20.2 L10.1 19.7 L11.1 17.2 L8.2 13.5 L13.5 8.2 L17.2 11.1 L19.7 10.1 L20.2 5.4 L27.8 5.4 L28.3 10.1 L30.8 11.1 L34.5 8.2 L39.8 13.5 L36.9 17.2 Z", false, 3.6f),
        StrokeOp("M30 24 A6 6 0 1 1 18 24 A6 6 0 1 1 30 24 Z", true, 3.6f),
    )
    MediaGlyph.Mic -> listOf(
        StrokeOp("M18 11 A6 6 0 0 1 30 11 V24 A6 6 0 0 1 18 24 Z", false, 3.6f),
        StrokeOp("M11 22 A13 13 0 0 0 37 22", false, 3.6f),
        StrokeOp("M24 35 V41 M17 42 H31", true, 3.6f),
    )
    MediaGlyph.Usb -> listOf(
        StrokeOp("M24 41 V11", true, 3.6f),
        FillOp("M24 3.5 L30 12 H18 Z"),
        StrokeOp("M24 31 L14 25 V19", false, 3.4f),
        FillOp("M17.2 16 A3.2 3.2 0 1 1 10.8 16 A3.2 3.2 0 1 1 17.2 16 Z", accent = false),
        StrokeOp("M24 27 L34 21 V16", false, 3.4f),
        FillOp("M31 10 H37 V16 H31 Z", accent = false),
        FillOp("M27.8 41.5 A3.8 3.8 0 1 1 20.2 41.5 A3.8 3.8 0 1 1 27.8 41.5 Z", accent = false),
    )
    MediaGlyph.Server -> listOf(
        StrokeOp("M10 7 H38 A4 4 0 0 1 42 11 V18 A4 4 0 0 1 38 22 H10 A4 4 0 0 1 6 18 V11 A4 4 0 0 1 10 7 Z", false, 3.4f),
        StrokeOp("M10 26 H38 A4 4 0 0 1 42 30 V37 A4 4 0 0 1 38 41 H10 A4 4 0 0 1 6 37 V30 A4 4 0 0 1 10 26 Z", false, 3.4f),
        FillOp("M12 12 H17.5 V17 H12 Z M12 31 H17.5 V36 H12 Z"),
        StrokeOp("M24 14.5 H35 M24 33.5 H35", false, 3f),
    )
    MediaGlyph.Plus -> listOf(
        StrokeOp("M24 24 V40 M24 24 H8", false, 3.8f),
        StrokeOp("M24 24 V8 M24 24 H40", true, 3.8f),
    )
    MediaGlyph.Ethernet -> listOf(
        StrokeOp("M13 13 L4 24 L13 35 M35 13 L44 24 L35 35", false, 3.6f),
        FillOp("M18.2 24 A2.2 2.2 0 1 1 13.8 24 A2.2 2.2 0 1 1 18.2 24 Z M26.2 24 A2.2 2.2 0 1 1 21.8 24 A2.2 2.2 0 1 1 26.2 24 Z M34.2 24 A2.2 2.2 0 1 1 29.8 24 A2.2 2.2 0 1 1 34.2 24 Z"),
    )
    MediaGlyph.Inputs -> listOf(
        StrokeOp("M16 15 V12 A4 4 0 0 1 20 8 H38 A4 4 0 0 1 42 12 V36 A4 4 0 0 1 38 40 H20 A4 4 0 0 1 16 36 V33", false, 3.6f),
        StrokeOp("M5 24 H29 M22 17 L29 24 L22 31", true, 3.6f),
    )
    MediaGlyph.Wifi -> listOf(
        StrokeOp("M4 19 A28 28 0 0 1 44 19", false, 3.6f),
        StrokeOp("M11 26.5 A18.5 18.5 0 0 1 37 26.5", true, 3.6f),
        StrokeOp("M17.5 33 A9 9 0 0 1 30.5 33", false, 3.6f),
        FillOp("M26.6 40 A2.6 2.6 0 1 1 21.4 40 A2.6 2.6 0 1 1 26.6 40 Z", accent = false),
    )
    MediaGlyph.WifiOff -> listOf(
        StrokeOp("M4 19 A28 28 0 0 1 44 19 M11 26.5 A18.5 18.5 0 0 1 37 26.5 M17.5 33 A9 9 0 0 1 30.5 33", false, 3.6f),
        StrokeOp("M8 6 L40 42", true, 3.6f),
    )
    MediaGlyph.Shows -> listOf(
        StrokeOp("M11 12 H37 A5 5 0 0 1 42 17 V31 A5 5 0 0 1 37 36 H11 A5 5 0 0 1 6 31 V17 A5 5 0 0 1 11 12 Z", false, 3f),
        StrokeOp("M18 42 H30", false, 3f),
        StrokeOp("M18 5.5 L24 11 L30 5.5", false, 2.6f),
        StrokeOp("M14 20.5 H27 M14 27.5 H22", true, 3f),
        FillOp("M35.4 27.5 A2.4 2.4 0 1 1 30.6 27.5 A2.4 2.4 0 1 1 35.4 27.5 Z"),
    )
}

/** Zeichnet ein Menü-Symbol: [base] für den Umriss (weiß bzw. dunkel im Fokus), Orange für den Akzent. */
@Composable
fun MediaIcon(glyph: MediaGlyph, base: Color, modifier: Modifier, accent: Color = MediaUi.Orange) {
    val paths = remember(glyph) {
        ops(glyph).map { op ->
            val d = when (op) { is StrokeOp -> op.d; is FillOp -> op.d }
            op to PathParser().parsePathString(d).toPath()
        }
    }
    Canvas(modifier) {
        val s = size.minDimension / 48f
        val dx = (size.width - 48f * s) / 2; val dy = (size.height - 48f * s) / 2
        withTransform({ translate(dx, dy); scale(s, s, Offset.Zero) }) {
            for ((op, p) in paths) when (op) {
                is StrokeOp -> drawPath(p, if (op.accent) accent else base,
                    style = Stroke(width = op.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                is FillOp -> {
                    val c = if (op.accent) accent else base
                    drawPath(p, c, style = Fill)
                    drawPath(p, c, style = Stroke(width = 2f, join = StrokeJoin.Round))
                }
            }
        }
    }
}
