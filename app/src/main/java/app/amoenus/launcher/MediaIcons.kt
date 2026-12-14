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
    PlexPlayer,
    /** Player-Leiste: zum Anfang, nächste Folge, Untertitel, Ton; Mitte: Pause, Play – jeweils mit kleinem Akzent. */
    SkipBack, SkipNext, Subtitles, Audio, Pause, Play,
    /** Player-Leiste links (wählbar): Anzeigemodus, Bild, Datenfluss, Testanzeige, Decoder. */
    PFormat, PPicture, PFlow, PTest, PDecoder,
    /** Symbole der Launcher-Fenster (fein, mit kleinem Akzent). */
    LApps, LSpaceDashboard, LGroup, LLanguage, LHome, LSettings, LInfo, LPlace, LLock, LLockOpen, LImage, LDelete, LCloud, LZoomIn, LViewCarousel, LTipsAndUpdates, LThermostat, LSwapHoriz, LStarBorder, LSkipNext, LSchedule, LPowerSettingsNew, LPlayCircleOutline, LPersonAdd, LManageAccounts, LEdit, LDownload, LContrast, LCalendarToday, LFolder, LWifi, LRefresh, LInput, LLogout, LOpenInNew, LMic, LTv }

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
    MediaGlyph.SkipBack -> listOf(
        StrokeOp("M38 11 L17 24 L38 37 Z", false, 3f),
        StrokeOp("M11 11 V37", true, 3.4f),
    )
    MediaGlyph.SkipNext -> listOf(
        StrokeOp("M10 11 L31 24 L10 37 Z", false, 3f),
        StrokeOp("M37 11 V37", true, 3.4f),
    )
    MediaGlyph.Subtitles -> listOf(
        StrokeOp("M9 10 H39 A5 5 0 0 1 44 15 V33 A5 5 0 0 1 39 38 H9 A5 5 0 0 1 4 33 V15 A5 5 0 0 1 9 10 Z", false, 3f),
        StrokeOp("M11 25 H22 M27 25 H37", true, 3f),
        StrokeOp("M11 31 H31", false, 3f),
    )
    MediaGlyph.Audio -> listOf(
        StrokeOp("M5 19 H12 L22 11 V37 L12 29 H5 Z", false, 3f),
        StrokeOp("M29 18.5 A7.5 7.5 0 0 1 29 29.5 M34 13 A15 15 0 0 1 34 35", true, 3f),
    )
    MediaGlyph.PFormat -> listOf(
        StrokeOp("M9 11 H39 A5 5 0 0 1 44 16 V32 A5 5 0 0 1 39 37 H9 A5 5 0 0 1 4 32 V16 A5 5 0 0 1 9 11 Z", false, 3f),
        StrokeOp("M12 22 V18 H17 M36 26 V30 H31", true, 3f),
    )
    MediaGlyph.PPicture -> listOf(
        StrokeOp("M40 24 A16 16 0 1 1 8 24 A16 16 0 1 1 40 24 Z", false, 3f),
        FillOp("M24 12 A12 12 0 0 1 24 36 Z"),
    )
    MediaGlyph.PFlow -> listOf(
        StrokeOp("M5 38 H43", false, 3f),
        StrokeOp("M6 30 L15 21 L23 27 L33 15 L42 15", false, 3f),
        StrokeOp("M36 10 H42 V16", true, 3f),
    )
    MediaGlyph.PTest -> listOf(
        StrokeOp("M8 33 A16 16 0 1 1 40 33", false, 3f),
        StrokeOp("M24 31 L32 20", true, 3.2f),
        FillOp("M27 31 A3 3 0 1 1 21 31 A3 3 0 1 1 27 31 Z", accent = false),
    )
    MediaGlyph.PDecoder -> listOf(
        StrokeOp("M14 12 H34 A2 2 0 0 1 36 14 V34 A2 2 0 0 1 34 36 H14 A2 2 0 0 1 12 34 V14 A2 2 0 0 1 14 12 Z", false, 3f),
        StrokeOp("M19 6 V12 M29 6 V12 M19 36 V42 M29 36 V42 M6 19 H12 M6 29 H12 M36 19 H42 M36 29 H42", false, 2.6f),
        StrokeOp("M19 19 H29 V29 H19 Z", true, 3f),
    )
    MediaGlyph.Pause -> listOf(
        StrokeOp("M17 11 V37", false, 4.2f),
        StrokeOp("M31 11 V37", true, 4.2f),
    )
    MediaGlyph.Play -> listOf(
        FillOp("M15 9 L39 24 L15 39 Z"),
    )
    MediaGlyph.LApps -> listOf(
        StrokeOp("M 8 8 h 12 v 12 H 8 z M 28 8 h 12 v 12 h -12 z M 8 28 h 12 v 12 H 8 z", false, 3.4f),
        StrokeOp("M 28 28 h 12 v 12 h -12 z", true, 3.4f),
    )
    MediaGlyph.LSpaceDashboard -> listOf(
        StrokeOp("M 6 8 h 36 v 32 H 6 z M 20 18 v 22", false, 3.4f),
        StrokeOp("M 6 18 h 36", true, 3.4f),
    )
    MediaGlyph.LGroup -> listOf(
        StrokeOp("M 25 16 a 7 7 0 1 1 -14 0 a 7 7 0 1 1 14 0 z M 6 40 c 0 -7 5.4 -12 12 -12 s 12 5 12 12", false, 3.4f),
        StrokeOp("M 32 11 a 6 6 0 0 1 0 11 M 36 28 c 4 1.6 6 5.6 6 12", true, 3.4f),
    )
    MediaGlyph.LLanguage -> listOf(
        StrokeOp("M 42 24 a 18 18 0 1 1 -36 0 a 18 18 0 1 1 36 0 z M 24 6 c 5 5 7 11 7 18 s -2 13 -7 18 M 24 6 c -5 5 -7 11 -7 18 s 2 13 7 18", false, 3.4f),
        StrokeOp("M 6 24 h 36", true, 3.4f),
    )
    MediaGlyph.LHome -> listOf(
        StrokeOp("M 8 22 l 16 -12 16 12 v 18 H 8 z", false, 3.4f),
        StrokeOp("M 20 40 v -10 h 8 v 10", true, 3.4f),
    )
    MediaGlyph.LSettings -> listOf(
        StrokeOp("M 24 6 v 5 M 24 37 V 42 M 6 24 h 5 M 37 24 H 42 M 11.2 11.2 l 3.6 3.6 M 33.2 33.2 l 3.6 3.6 M 11.2 36.8 l 3.6 -3.6 M 33.2 14.8 l 3.6 -3.6", false, 3.4f),
        StrokeOp("M 30 24 a 6 6 0 1 1 -12 0 a 6 6 0 1 1 12 0 z", true, 3.4f),
    )
    MediaGlyph.LInfo -> listOf(
        StrokeOp("M 42 24 a 18 18 0 1 1 -36 0 a 18 18 0 1 1 36 0 z M 24 22 v 12", false, 3.4f),
        StrokeOp("M 24 15 v 0.4", true, 3.4f),
    )
    MediaGlyph.LPlace -> listOf(
        StrokeOp("M 24 42 s -14 -12.4 -14 -23 a 14 14 0 0 1 28 0 C 38 29.6 24 42 24 42 z", false, 3.4f),
        StrokeOp("M 29 19 a 5 5 0 1 1 -10 0 a 5 5 0 1 1 10 0 z", true, 3.4f),
    )
    MediaGlyph.LLock -> listOf(
        StrokeOp("M 10 22 h 28 v 20 H 10 z", false, 3.4f),
        StrokeOp("M 16 22 V 15 a 8 8 0 0 1 16 0 V 22", true, 3.4f),
    )
    MediaGlyph.LLockOpen -> listOf(
        StrokeOp("M 10 22 h 28 v 20 H 10 z", false, 3.4f),
        StrokeOp("M 16 22 V 15 a 8 8 0 0 1 15.6 -2.4", true, 3.4f),
    )
    MediaGlyph.LImage -> listOf(
        StrokeOp("M 6 10 h 36 v 28 H 6 z M 6 34 l 10 -10 8 8 6 -6 12 12", false, 3.4f),
        StrokeOp("M 35 17 a 3 3 0 1 1 -6 0 a 3 3 0 1 1 6 0 z", true, 3.4f),
    )
    MediaGlyph.LDelete -> listOf(
        StrokeOp("M 12 14 l 2 26 h 20 l 2 -26 M 20 22 v 10 M 28 22 v 10", false, 3.4f),
        StrokeOp("M 8 14 h 32 M 18 14 V 8 h 12 v 6", true, 3.4f),
    )
    MediaGlyph.LCloud -> listOf(
        StrokeOp("M 14 36 h 20 a 8 8 0 0 0 1.2 -16 A 12 12 0 0 0 12.4 22 7 7 0 0 0 14 36 z", false, 3.4f),
        StrokeOp("M 18 42 h 12", true, 3.4f),
    )
    MediaGlyph.LZoomIn -> listOf(
        StrokeOp("M 34 21 a 13 13 0 1 1 -26 0 a 13 13 0 1 1 26 0 z M 16 21 h 10 M 21 16 v 10", false, 3.4f),
        StrokeOp("M 31 31 L 42 42", true, 3.4f),
    )
    MediaGlyph.LViewCarousel -> listOf(
        StrokeOp("M 14 10 h 20 v 28 H 14 z", false, 3.4f),
        StrokeOp("M 6 14 v 20 M 42 14 v 20", true, 3.4f),
    )
    MediaGlyph.LTipsAndUpdates -> listOf(
        StrokeOp("M 18 36 h 12 M 20 42 h 8 M 24 6 a 12 12 0 0 0 -7 21.8 V 32 h 14 v -4.2 A 12 12 0 0 0 24 6 z", false, 3.4f),
        StrokeOp("M 40 8 l -3 3 M 43 18 H 39", true, 3.4f),
    )
    MediaGlyph.LThermostat -> listOf(
        StrokeOp("M 20 29 V 10 a 4 4 0 0 1 8 0 v 19", false, 3.4f),
        StrokeOp("M 31 35 a 7 7 0 1 1 -14 0 c 0 -2.4 1.2 -4.6 3 -5.8 h 8 c 1.8 1.2 3 3.4 3 5.8 z", true, 3.4f),
    )
    MediaGlyph.LSwapHoriz -> listOf(
        StrokeOp("M 8 16 h 30 M 32 10 l 6 6 -6 6", false, 3.4f),
        StrokeOp("M 40 32 H 10 M 16 26 l -6 6 6 6", true, 3.4f),
    )
    MediaGlyph.LStarBorder -> listOf(
        StrokeOp("M 24 7 l 5.2 10.6 11.8 1.8 -8.6 8.2 2 11.6 L 24 33.8 l -10.4 5.4 2 -11.6 L 7 19.4 l 11.8 -1.8 z", false, 3.4f),
        StrokeOp("M 24 22 v 4", true, 3.4f),
    )
    MediaGlyph.LSkipNext -> listOf(
        StrokeOp("M 10 11 l 21 13 L 10 37 z", false, 3.4f),
        StrokeOp("M 37 11 v 26", true, 3.4f),
    )
    MediaGlyph.LSchedule -> listOf(
        StrokeOp("M 42 24 a 18 18 0 1 1 -36 0 a 18 18 0 1 1 36 0 z", false, 3.4f),
        StrokeOp("M 24 14 v 10 l 7 4", true, 3.4f),
    )
    MediaGlyph.LPowerSettingsNew -> listOf(
        StrokeOp("M 14.2 13.2 a 16 16 0 1 0 19.6 0", false, 3.4f),
        StrokeOp("M 24 6 v 16", true, 3.4f),
    )
    MediaGlyph.LPlayCircleOutline -> listOf(
        StrokeOp("M 42 24 a 18 18 0 1 1 -36 0 a 18 18 0 1 1 36 0 z", false, 3.4f),
        StrokeOp("M 20 17 l 11 7 -11 7 z", true, 3.4f),
    )
    MediaGlyph.LPersonAdd -> listOf(
        StrokeOp("M 26 16 a 7 7 0 1 1 -14 0 a 7 7 0 1 1 14 0 z M 6 40 c 0 -7 5.4 -12 13 -12 s 13 5 13 12", false, 3.4f),
        StrokeOp("M 38 16 v 12 M 32 22 h 12", true, 3.4f),
    )
    MediaGlyph.LManageAccounts -> listOf(
        StrokeOp("M 26 16 a 7 7 0 1 1 -14 0 a 7 7 0 1 1 14 0 z M 6 40 c 0 -7 5.4 -12 13 -12 2.4 0 4.6 0.6 6.4 1.6", false, 3.4f),
        StrokeOp("M 42 35 a 5 5 0 1 1 -10 0 a 5 5 0 1 1 10 0 z", true, 3.4f),
    )
    MediaGlyph.LEdit -> listOf(
        StrokeOp("M 8 40 l 2 -8 L 31 11 l 6 6 L 16 38 z", false, 3.4f),
        StrokeOp("M 27 15 l 6 6", true, 3.4f),
    )
    MediaGlyph.LDownload -> listOf(
        StrokeOp("M 8 30 v 8 h 32 v -8", false, 3.4f),
        StrokeOp("M 24 8 v 22 M 16 22 l 8 8 8 -8", true, 3.4f),
    )
    MediaGlyph.LContrast -> listOf(
        StrokeOp("M 42 24 a 18 18 0 1 1 -36 0 a 18 18 0 1 1 36 0 z", false, 3.4f),
        StrokeOp("M 24 6 v 36 M 24 14 h 8 M 24 22 h 10 M 24 30 h 8", true, 3.4f),
    )
    MediaGlyph.LCalendarToday -> listOf(
        StrokeOp("M 8 12 h 32 v 28 H 8 z M 16 6 v 8 M 32 6 v 8", false, 3.4f),
        StrokeOp("M 8 20 h 32", true, 3.4f),
    )
    MediaGlyph.LFolder -> listOf(
        StrokeOp("M 6 14 h 36 v 24 H 6 z", false, 3.4f),
        StrokeOp("M 6 14 V 10 h 14 l 4 4", true, 3.4f),
    )
    MediaGlyph.LWifi -> listOf(
        StrokeOp("M 4 19 a 28 28 0 0 1 40 0 M 17.6 33 a 9.2 9.2 0 0 1 12.8 0", false, 3.4f),
        StrokeOp("M 11 26.4 a 18.6 18.6 0 0 1 26 0", true, 3.4f),
        StrokeOp("M 24 40 v 0.4", false, 3.4f),
    )
    MediaGlyph.LRefresh -> listOf(
        StrokeOp("M 40 24 a 16 16 0 1 1 -4.6 -11.4", false, 3.4f),
        StrokeOp("M 40 8 v 9 h -9", true, 3.4f),
    )
    MediaGlyph.LInput -> listOf(
        StrokeOp("M 20 8 h 18 v 32 h -18", false, 3.4f),
        StrokeOp("M 6 24 h 22 M 22 17 l 7 7 -7 7", true, 3.4f),
    )
    MediaGlyph.LLogout -> listOf(
        StrokeOp("M 28 8 H 10 v 32 h 18", false, 3.4f),
        StrokeOp("M 20 24 h 22 M 35 17 L 42 24 l -7 7", true, 3.4f),
    )
    MediaGlyph.LOpenInNew -> listOf(
        StrokeOp("M 38 26 v 14 H 8 V 10 h 14", false, 3.4f),
        StrokeOp("M 28 8 h 12 v 12 M 40 8 l -18 18", true, 3.4f),
    )
    MediaGlyph.LMic -> listOf(
        StrokeOp("M 18 11 a 6 6 0 0 1 12 0 V 24 a 6 6 0 0 1 -12 0 z M 11 22 a 13 13 0 0 0 26 0", false, 3.4f),
        StrokeOp("M 24 35 v 6 M 17 42 h 14", true, 3.4f),
    )
    MediaGlyph.LTv -> listOf(
        StrokeOp("M6 10 H42 V34 H6 Z M18 42 H30 M24 34 V42", false, 3.4f),
        StrokeOp("M28.4 22 A4.4 4.4 0 1 1 19.6 22 A4.4 4.4 0 1 1 28.4 22 Z", true, 3.4f),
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
fun MediaIcon(glyph: MediaGlyph, base: Color, modifier: Modifier, accent: Color = Pop.Gold) {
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
                // Filigraner: Linien gut ein Drittel dünner als ursprünglich gezeichnet
                is StrokeOp -> drawPath(p, if (op.accent) accent else base,
                    style = Stroke(width = op.width * 0.66f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                is FillOp -> {
                    val c = if (op.accent) accent else base
                    drawPath(p, c, style = Fill)
                    drawPath(p, c, style = Stroke(width = 1.3f, join = StrokeJoin.Round))
                }
            }
        }
    }
}


/** Feines Symbol mit Akzent statt des Material-Symbols (alle Launcher-Fenster), sonst null. */
fun launcherGlyph(icon: androidx.compose.ui.graphics.vector.ImageVector): MediaGlyph? =
    runCatching { MediaGlyph.valueOf("L" + icon.name.substringAfterLast('.')) }.getOrNull()
