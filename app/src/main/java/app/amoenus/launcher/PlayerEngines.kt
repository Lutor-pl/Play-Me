// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.SubtitleView
import dev.jdtech.mpv.MPVLib
import java.io.File
import java.util.Locale

/** Ton- oder Untertitelspur, wie sie im Menü erscheint. */
data class MediaTrack(val id: String, val label: String, val selected: Boolean, val lang: String? = null, val forced: Boolean = false,
                      /** Kann der Player diese Spur auf diesem Gerät abspielen (z. B. TrueHD auf dem Philips: nein)? */
                      val supported: Boolean = true)

enum class TrackKind { Audio, Subtitle }

/** Bildformat im Player. */
enum class VideoFit { Original, Fill, Stretch, Zoom, ZoomH, ZoomV }

/** Gemeinsame Schnittstelle für mpv und Media3 – die Oberfläche fragt den Zustand regelmäßig ab. */
interface VideoEngine {
    val label: String
    /** Fläche, auf der das Bild läuft; die Oberfläche legt sie in einen [VideoFrame]. */
    fun createSurface(context: Context): SurfaceView
    /** Zusätzliche Ebene über dem Bild (Media3-Untertitel), sonst null. */
    fun createOverlay(context: Context): View? = null
    fun load(url: String, startMs: Long)
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    val isPlaying: Boolean
    val isBuffering: Boolean
    val isEnded: Boolean
    val positionMs: Long
    val durationMs: Long
    val error: String?
    /** Seitenverhältnis des Bildes (Breite/Höhe, mit Pixelform), sobald bekannt. */
    val videoAspect: Float?
    /** Was gerade vom Server ankommt (Bit/s), null = unbekannt. */
    val inputBps: Long? get() = null
    /** Bitrate des laufenden Films (Bild + Ton, Bit/s), null = unbekannt. */
    val streamBps: Long? get() = null
    /** Vorausgepufferte Sekunden, null = unbekannt. */
    val bufferSec: Float? get() = null
    fun tracks(kind: TrackKind): List<MediaTrack>
    /** Kapitel der Datei (Start in ms, Name) – nur wo der Player sie selbst liest (mpv). */
    fun chapterList(): List<Pair<Long, String?>> = emptyList()
    /** null = Untertitel aus. */
    fun select(kind: TrackKind, id: String?)
    /** Kann der Player Helligkeit, Kontrast usw. verändern? (mpv ja, Media3 nein) */
    val supportsPicture: Boolean get() = false
    fun setPicture(p: PictureAdjust) {}
    /** Ton-Synchronisation: Versatz in ms (plus = Ton später). Nur mpv. */
    val supportsAudioDelay: Boolean get() = false
    fun setAudioDelay(ms: Int) {}
    /** Testanzeige: Messwerte (Bezeichnung, Wert), die der Player gerade liefert. */
    fun testInfo(): List<Pair<String, String>> = emptyList()
    /** Antwortet der Player noch? (mpv kann intern hängen) */
    val responding: Boolean get() = true
    fun release()
}

/** Bildeinstellungen, je −50 … +50 (0 = unverändert). */
data class PictureAdjust(val brightness: Int = 0, val contrast: Int = 0, val saturation: Int = 0, val gamma: Int = 0) {
    val neutral get() = brightness == 0 && contrast == 0 && saturation == 0 && gamma == 0
    override fun toString() = "$brightness:$contrast:$saturation:$gamma"
    companion object {
        const val MIN = -50
        const val MAX = 50
        fun parse(raw: String?): PictureAdjust = raw?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 }
            ?.let { PictureAdjust(it[0], it[1], it[2], it[3]) } ?: PictureAdjust()
    }
}

/**
 * Bild-Container: legt die Fläche je nach Bildformat in die Mitte – Original (mit Balken), Füllen (ohne Balken,
 * Rand abgeschnitten), Strecken (verzerrt) oder stufenloser Zoom. Was übersteht, wird abgeschnitten.
 */
class VideoFrame(context: Context, val surface: SurfaceView, overlay: View?) : FrameLayout(context) {
    var aspect: Float? = null; set(v) { if (field != v) { field = v; requestLayout() } }
    var fit: VideoFit = VideoFit.Original; set(v) { if (field != v) { field = v; requestLayout() } }
    var zoom: Float = 1f; set(v) { if (field != v) { field = v; requestLayout() } }
    /** Getrennter Zoom für Breite und Höhe („Zoomen horizontal/vertikal“) – beide gelten gemeinsam. */
    var zoomX: Float = 1f; set(v) { if (field != v) { field = v; requestLayout() } }
    var zoomY: Float = 1f; set(v) { if (field != v) { field = v; requestLayout() } }

    init {
        setBackgroundColor(android.graphics.Color.BLACK)
        clipChildren = true
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        overlay?.let { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val (sw, sh) = surfaceSize(w, h)
        surface.measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sh, MeasureSpec.EXACTLY))
        for (i in 0 until childCount) getChildAt(i).takeIf { it !== surface }?.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        val sw = surface.measuredWidth; val sh = surface.measuredHeight
        surface.layout((w - sw) / 2, (h - sh) / 2, (w - sw) / 2 + sw, (h - sh) / 2 + sh)
        for (i in 0 until childCount) getChildAt(i).takeIf { it !== surface }?.layout(0, 0, w, h)
    }

    private fun surfaceSize(w: Int, h: Int): Pair<Int, Int> {
        val a = aspect?.takeIf { it > 0.1f } ?: return w to h
        if (w == 0 || h == 0) return w to h
        val screen = w.toFloat() / h
        return when (fit) {
            VideoFit.Stretch -> w to h
            VideoFit.Original, VideoFit.Zoom, VideoFit.ZoomH, VideoFit.ZoomV -> {
                val axes = fit == VideoFit.ZoomH || fit == VideoFit.ZoomV
                val zx = when { fit == VideoFit.Zoom -> zoom; axes -> zoomX; else -> 1f }
                val zy = when { fit == VideoFit.Zoom -> zoom; axes -> zoomY; else -> 1f }
                val (bw, bh) = if (a > screen) w.toFloat() to w / a else h * a to h.toFloat()
                (bw * zx).toInt() to (bh * zy).toInt()
            }
            VideoFit.Fill -> if (a > screen) (h * a).toInt() to h else w to (w / a).toInt()
        }
    }
}

/** Einstellungen des Players – für alle Profile gleich. */
object PlayerSettings {
    const val ENGINE_AUTO = "auto"
    const val ENGINE_MPV = "mpv"
    const val ENGINE_MEDIA3 = "media3"
    const val ENGINE_PLEX = "plex"
    const val PLEX_APP_PACKAGE = "com.plexapp.android"

    /** Qualitätsstufen in kbit/s wie bei Plex; 0 = Original (Direct Play). */
    val QUALITIES = listOf(0, 40000, 20000, 12000, 10000, 8000, 4000, 3000, 2000, 1500, 720)

    fun resolutionFor(kbps: Int) = when {
        kbps >= 40000 -> "3840x2160"
        kbps >= 8000 -> "1920x1080"
        kbps >= 2000 -> "1280x720"
        else -> "854x480"
    }
    fun qualityName(kbps: Int) = when (kbps) {
        0 -> tr("Original (Direct Play)")
        else -> {
            val rate = if (kbps >= 1000) (if (kbps % 1000 == 0) "${kbps / 1000}" else String.format(I18n.locale, "%.1f", kbps / 1000.0)) + " Mbit/s" else "$kbps kbit/s"
            val res = when (resolutionFor(kbps)) { "3840x2160" -> "4K"; "1920x1080" -> "1080p"; "1280x720" -> "720p"; else -> "480p" }
            "$rate · $res"
        }
    }

    /** Launcher und Mediatheken laufen in zwei Prozessen → bei jedem Zugriff frisch lesen. */
    @Suppress("DEPRECATION")
    private fun sp(c: Context) = c.getSharedPreferences("player", Context.MODE_MULTI_PROCESS)
    val mpvSupported get() = Build.VERSION.SDK_INT >= 26

    /** Grundeinstellung: automatisch, immer mpv, immer Android-Player oder Plex-App. */
    fun engine(c: Context): String = sp(c).getString("engine_mode", ENGINE_AUTO)!!
        .let { if (it == ENGINE_MPV && !mpvSupported) ENGINE_MEDIA3 else if (it == ENGINE_PLEX) ENGINE_AUTO else it }
    fun setEngine(c: Context, v: String) = sp(c).edit().putString("engine_mode", v).apply()

    /**
     * Xvid/DivX/AVI in mpv: Bild per Software (Prozessor) oder über den Chip des Fernsehers. Gilt für dieses Gerät –
     * je nach Fernseher läuft das eine oder das andere besser. Grundeinstellung: Software.
     */
    const val XVID_SOFT = "soft"
    const val XVID_CHIP = "chip"
    /** Android-Player mit eigenem Xvid-Entpacker (wie die Plex-App): Direct Play, Chip, jedes Bild mit eigener Zeit. */
    const val XVID_MEDIA3 = "media3"
    /** Test: Android-Player mit dem AVI-Leser von Media3, ohne Zeitkorrektur (Vergleich). */
    const val XVID_MEDIA3_RAW = "media3raw"
    /** Test: Android-Player, Chip dekodiert, nur Reparatur der Chip-Zeiten (ohne Zeitkorrektur beim Einlesen). */
    const val XVID_MEDIA3_CHIP = "media3chip"
    /** Test: Android-Player mit dem Software-Decoder von Android (c2.android.mpeg4.decoder). */
    const val XVID_MEDIA3_SOFT = "media3soft"
    /** Alle Xvid/AVI-Varianten in der Reihenfolge des Menüs. */
    val XVID_MODES = listOf("media3", "media3clock", "media3match", "media3raw", "chip", "media3chip", "media3soft", "soft")
    /** Test: wie „wie Plex“, aber jedes Bild bekommt die echte Zeit aus der Datei (Abgleich mit den Eingangszeiten). */
    const val XVID_MEDIA3_MATCH = "media3match"
    fun xvidLabel(mode: String) = when (mode) {
        "media3clock" -> tr("Android-Player + fester Takt")
        "media3raw" -> tr("Android-Player ohne Korrektur")
        "media3" -> tr("Android-Player + Zeitreparatur")
        "media3match" -> tr("Android-Player + Zeitabgleich")
        "auto" -> tr("Automatisch")
        "chip" -> tr("Chip mit mpv")
        "media3chip" -> tr("Chip mit Android-Player")
        "media3soft" -> tr("Software mit Android-Player")
        else -> tr("Software mit mpv")
    }
    /** mpv bei „Chip mit mpv“ und „Software mit mpv“, sonst der Android-Player. */
    fun xvidUsesMpv(mode: String) = mode == XVID_CHIP || mode == XVID_SOFT
    /** Test: Zeitkorrektur + Kopfdaten + fester Takt (Bilder im Takt der Datei ausgeben, wie mpv). */
    const val XVID_MEDIA3_CLOCK = "media3clock"
    /** Automatisch: je Gerät und Film das Beste (siehe [EngineChooser.autoDecoder]). Grundeinstellung. */
    const val XVID_AUTO = "auto"
    fun xvidMode(c: Context): String = when (val m = sp(c).also { p ->
        // Einmalig: aus der Testphase (feste Wahl) zurück auf Automatisch
        if (!p.contains("decoder_v133")) p.edit().putString("xvid_mode", XVID_AUTO).putBoolean("decoder_v133", true).apply()
    }.getString("xvid_mode", null)) {
        null -> XVID_AUTO
        "server", "media3csd" -> XVID_MEDIA3
        else -> m
    }
    fun setXvidMode(c: Context, mode: String) = sp(c).edit().putString("xvid_mode", mode).apply()

    /** Für einen Film bzw. eine ganze Serie gemerkter Decoder (null = nicht gemerkt). */
    fun titleDecoder(c: Context, titleKey: String): String? = sp(c).getString("decoder_$titleKey", null)
    fun setTitleDecoder(c: Context, titleKey: String, mode: String?) =
        sp(c).edit().apply { if (mode == null) remove("decoder_$titleKey") else putString("decoder_$titleKey", mode) }.apply()
    /** Im Player gewählten Decoder pro Film/Serie merken (sonst gilt er nur für diese Wiedergabe). */
    fun rememberDecoder(c: Context) = sp(c).getBoolean("decoder_remember", true)
    fun setRememberDecoder(c: Context, on: Boolean) = sp(c).edit().putBoolean("decoder_remember", on).apply()
    /** Ohne Merken: Wahl nur für diese Wiedergabe (Film/Serie → Decoder), bis die App beendet wird. */
    val sessionDecoder = mutableMapOf<String, String>()

    /** Der Decoder, der für diese Wiedergabe gilt: gemerkt → diese Wiedergabe → Grundeinstellung → Automatik. */
    fun decoderFor(c: Context, p: PlexPlayback): String =
        titleDecoder(c, decoderKey(p)) ?: sessionDecoder[decoderKey(p)] ?: xvidMode(c).takeIf { it != XVID_AUTO } ?: EngineChooser.autoDecoder(p)
    /** Unter welchem Schlüssel der Decoder gemerkt wird: Film bzw. Serie (Plex), bei Dateien (Play Me) der Ordner. */
    fun decoderKey(p: PlexPlayback): String = memoryKey(p)
    /** Woher die Wahl kommt (für Menü und Protokoll). */
    fun decoderSource(c: Context, p: PlexPlayback): String = when {
        titleDecoder(c, decoderKey(p)) != null -> if (p.local) tr("für diesen Ordner gemerkt") else tr("für diesen Film bzw. diese Serie gemerkt")
        sessionDecoder[decoderKey(p)] != null -> tr("nur für diese Wiedergabe")
        xvidMode(c) != XVID_AUTO -> tr("Grundeinstellung")
        else -> tr("automatisch")
    }
    fun xvidChip(c: Context): Boolean = xvidMode(c) == XVID_CHIP
    /** Bitrate-Obergrenze für „Plex-Server bereitet auf“: so hoch, dass Plex das Bild nicht verkleinert. */
    const val SERVER_KBPS = 20000
    /** Puffer für den Film im Arbeitsspeicher (Android-Player und mpv): höchstens 1 Minute oder 150 MB. */
    const val BUFFER_BYTES = 150 * 1024 * 1024
    const val BUFFER_SECONDS = 60

    /** Für einen Film bzw. eine Serie gemerkter Player (null = Grundeinstellung). */
    fun titleEngine(c: Context, titleKey: String): String? = sp(c).getString("engine_$titleKey", null)
    fun setTitleEngine(c: Context, titleKey: String, v: String?) = sp(c).edit().apply { if (v == null) remove("engine_$titleKey") else putString("engine_$titleKey", v) }.apply()

    /** Bildformat pro Film bzw. Serie. */
    /** Gespeichertes Bildformat: Format, Zoom (beide Achsen), Zoom Breite, Zoom Höhe. */
    data class TitleFit(val fit: VideoFit, val zoom: Float, val zoomX: Float, val zoomY: Float)
    fun titleFit(c: Context, titleKey: String): TitleFit {
        val raw = sp(c).getString("fit_$titleKey", null) ?: return TitleFit(VideoFit.Original, 1f, 1f, 1f)
        val parts = raw.split(':')
        val fit = runCatching { VideoFit.valueOf(parts[0]) }.getOrDefault(VideoFit.Original)
        val z = parts.getOrNull(1)?.toFloatOrNull() ?: 1f
        // Ältere Einträge kannten nur einen Wert für beide Achsen
        val zx = parts.getOrNull(2)?.toFloatOrNull() ?: if (fit == VideoFit.ZoomH) z else 1f
        val zy = parts.getOrNull(3)?.toFloatOrNull() ?: if (fit == VideoFit.ZoomV) z else 1f
        return TitleFit(fit, z, zx, zy)
    }
    fun setTitleFit(c: Context, titleKey: String, fit: VideoFit, zoom: Float, zoomX: Float, zoomY: Float) =
        sp(c).edit().apply { if (fit == VideoFit.Original) remove("fit_$titleKey") else putString("fit_$titleKey", "${fit.name}:$zoom:$zoomX:$zoomY") }.apply()

    /** Bildeinstellungen je Film, Serie bzw. Ordner (Play Me). */
    fun titlePicture(c: Context, key: String) = PictureAdjust.parse(sp(c).getString("pic_$key", null))
    fun setTitlePicture(c: Context, key: String, p: PictureAdjust) =
        sp(c).edit().apply { if (p.neutral) remove("pic_$key") else putString("pic_$key", p.toString()) }.apply()

    /**
     * Unter welchem Schlüssel Bildformat und Bild gemerkt werden: Serie bzw. Film (Plex), bei Dateien der Ordner –
     * eine Serie liegt in Play Me meist in einem Ordner.
     */
    fun titleAudioDelay(c: Context, key: String) = sp(c).getInt("adelay_$key", 0)
    fun setTitleAudioDelay(c: Context, key: String, ms: Int) =
        sp(c).edit().apply { if (ms == 0) remove("adelay_$key") else putInt("adelay_$key", ms) }.apply()

    fun memoryKey(p: PlexPlayback): String = if (p.local) p.ratingKey.substringBeforeLast('/') else p.titleKey

    /** Fremde App zum Abspielen (Paketname) oder null = eingebauter Player. */
    fun externalApp(c: Context): String? = sp(c).getString("external_app", null)
        ?: if (sp(c).getString("engine_mode", null) == ENGINE_PLEX) PLEX_APP_PACKAGE else null
    fun setExternalApp(c: Context, pkg: String?) = sp(c).edit().apply {
        if (pkg == null) remove("external_app") else putString("external_app", pkg)
        if (sp(c).getString("engine_mode", null) == ENGINE_PLEX) putString("engine_mode", ENGINE_AUTO)
    }.apply()

    // ---- Video und Audio (wie in den Plex-Einstellungen)
    fun directPlay(@Suppress("UNUSED_PARAMETER") c: Context) = true  // immer zuerst Original
    fun directStream(@Suppress("UNUSED_PARAMETER") c: Context) = true  // beim Umwandeln Bild unverändert lassen
    /** Fernzugriff: Download am Fernseher und Upload am Server in Mbit/s (0 = nicht eingetragen). */
    val NET_STEPS = listOf(0, 5, 10, 16, 25, 32, 40, 50, 75, 100, 150, 200, 250, 300, 500, 1000)
    fun netDown(c: Context) = sp(c).getInt("net_down", 0)
    fun setNetDown(c: Context, v: Int) = sp(c).edit().putInt("net_down", v).apply()
    fun netUp(c: Context) = sp(c).getInt("net_up", 0)
    fun setNetUp(c: Context, v: Int) = sp(c).edit().putInt("net_up", v).apply()
    /** Herkunft des Upload-Werts: "server" (aus den Plex-Einstellungen), "hand" oder null. */
    fun netUpSource(c: Context): String? = sp(c).getString("net_up_src", null)
    fun setNetUpSource(c: Context, v: String?) = sp(c).edit().putString("net_up_src", v).apply()
    /** Unterwegs gemessen (Server → dieser Fernseher, Mbit/s), 0 = noch nie unterwegs gemessen. */
    fun netRemoteMeasured(c: Context) = sp(c).getFloat("net_remote_measured", 0f)
    fun setNetRemoteMeasured(c: Context, v: Float) = sp(c).edit().putFloat("net_remote_measured", v).apply()
    /**
     * Unterwegs nutzbar (kbit/s): 80 % des kleinsten bekannten Werts. Die Messung unterwegs zählt immer
     * (sie umfasst den ganzen Weg); Download und Upload nur, wenn sie noch kleiner sind. 0 = unbekannt.
     */
    fun remoteUsableKbps(c: Context): Int =
        listOf(netDown(c).toFloat(), netUp(c).toFloat(), netRemoteMeasured(c)).filter { it > 0f }.minOrNull()?.let { (it * 800).toInt() } ?: 0
    /** Nie umwandeln – auch kein Vorschlag bei Stocken. */
    fun forceDirectPlay(@Suppress("UNUSED_PARAMETER") c: Context) = false  // bei Stocken nur ein Vorschlag
    /** Tonausgang: "auto", "hdmi" oder "optical" (nur Android-Player; mpv nutzt den Ausgang des Fernsehers). */
    fun audioOutput(c: Context): String = sp(c).getString("audio_output", "auto")!!
    fun setAudioOutput(c: Context, v: String) = sp(c).edit().putString("audio_output", v).apply()

    /**
     * Was der angeschlossene digitale Ausgang im Original annimmt, als mpv-Namen (ac3, eac3, dts, dts-hd, truehd).
     * Android listet nur verbundene Ausgänge. Meldet ein Gerät keine Formate, gilt die sichere Grundmenge.
     */
    fun passthroughFormats(c: Context): List<String> = runCatching {
        if (Build.VERSION.SDK_INT < 23) return listOf("ac3", "dts")
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val wanted = audioOutput(c)
        val outs = am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .filter { d -> outputKind(d.type) != null && (wanted == "auto" || outputKind(d.type) == wanted) }
        if (outs.isEmpty()) return emptyList()
        val names = linkedSetOf<String>()
        for (d in outs) {
            val enc = d.encodings
            if (enc.isEmpty()) { names += listOf("ac3", "eac3", "dts"); continue }
            for (e in enc) when (e) {
                android.media.AudioFormat.ENCODING_AC3 -> names += "ac3"
                android.media.AudioFormat.ENCODING_E_AC3 -> names += "eac3"
                android.media.AudioFormat.ENCODING_DTS -> names += "dts"
                android.media.AudioFormat.ENCODING_DTS_HD -> names += "dts-hd"
                14 /* ENCODING_DOLBY_TRUEHD */ -> names += "truehd"
            }
        }
        // Optisch kann technisch nur Dolby Digital und DTS-Kern
        if (outs.all { outputKind(it.type) == "optical" }) names.retainAll(setOf("ac3", "dts"))
        names.toList()
    }.getOrDefault(emptyList())

    /** Ausgänge, die der Fernseher meldet (HDMI / optisch). */
    fun availableOutputs(c: Context): Set<String> = runCatching {
        if (Build.VERSION.SDK_INT < 23) return emptySet()
        val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d -> outputKind(d.type) }.toSet()
    }.getOrDefault(emptySet())

    fun outputKind(type: Int): String? = when (type) {
        android.media.AudioDeviceInfo.TYPE_HDMI, android.media.AudioDeviceInfo.TYPE_HDMI_ARC -> "hdmi"
        29 /* TYPE_HDMI_EARC */ -> "hdmi"
        android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL -> "optical"
        else -> null
    }

    /** Vorspann: "off" = nichts, "button" = Knopf „Vorspann überspringen“, "auto" = automatisch überspringen. */
    fun introMode(c: Context): String = sp(c).getString("intro_mode", "button")!!
    /** Testanzeige im Bild (Messwerte des Players), einschaltbar im Decoder-Menü. */
    fun testOverlay(c: Context) = sp(c).getBoolean("test_overlay", false)
    fun setTestOverlay(c: Context, on: Boolean) = sp(c).edit().putBoolean("test_overlay", on).apply()

    /** Wählbare Symbole links über dem Fortschritt (Einstellungen → Symbole in der Leiste). */
    val BAR_ICONS = listOf("format", "picture", "flow", "test", "decoder")
    fun barIcons(c: Context): Set<String> = sp(c).getString("bar_icons", "format,picture")!!.split(',').filter { it in BAR_ICONS }.toSet()
    fun setBarIcons(c: Context, icons: Set<String>) = sp(c).edit().putString("bar_icons", BAR_ICONS.filter { it in icons }.joinToString(",")).apply()
    /** Datenfluss-Fenster im Player (Einstellungen → Datenfluss). */
    fun bandwidthOpen(c: Context) = sp(c).getBoolean("bandwidth_open", false)
    fun setBandwidthOpen(c: Context, on: Boolean) = sp(c).edit().putBoolean("bandwidth_open", on).apply()
    /** Automatische Wiedergabe: nächste Folge startet nach dem Countdown von selbst. */
    fun autoplay(c: Context) = sp(c).getBoolean("autoplay", true)
    fun setAutoplay(c: Context, on: Boolean) = sp(c).edit().putBoolean("autoplay", on).apply()
    fun setIntroMode(c: Context, v: String) = sp(c).edit().putString("intro_mode", v).apply()

    /** Dolby/DTS unverändert an AV-Receiver oder Soundbar weitergeben (mpv; Media3 entscheidet selbst). */
    fun passthrough(c: Context) = sp(c).getBoolean("passthrough", false)
    fun setPassthrough(c: Context, v: Boolean) = sp(c).edit().putBoolean("passthrough", v).apply()

    /** Nach dem Abspielen: Startseite soll Weiterschauen neu laden (Datei-Kennzeichen, gilt über Prozesse hinweg). */
    private fun dirtyFile(c: Context) = File(c.filesDir, "plex_dirty")
    fun markPlexDirty(c: Context) { runCatching { dirtyFile(c).writeText("1") } }
    fun isPlexDirty(c: Context) = dirtyFile(c).exists()
    fun takePlexDirty(c: Context): Boolean = dirtyFile(c).let { f -> f.exists().also { if (it) f.delete() } }
}

/** Installierte Apps, die Videos vom Plex-Server abspielen können (Plex-App, VLC, Kodi, MX Player …). */
object PlayerApps {
    data class App(val pkg: String, val label: String, val isPlex: Boolean)

    fun find(context: Context): List<App> {
        val pm = context.packageManager
        val probe = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(android.net.Uri.parse("http://127.0.0.1/video.mkv"), "video/*")
        @Suppress("DEPRECATION")
        val found = runCatching { pm.queryIntentActivities(probe, 0) }.getOrDefault(emptyList())
            .map { it.activityInfo.packageName }.toMutableSet()
        if (runCatching { pm.getPackageInfo(PlayerSettings.PLEX_APP_PACKAGE, 0) }.isSuccess) found += PlayerSettings.PLEX_APP_PACKAGE
        found -= context.packageName
        return found.mapNotNull { pkg ->
            runCatching { App(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(), pkg == PlayerSettings.PLEX_APP_PACKAGE) }.getOrNull()
        }.sortedWith(compareBy({ !it.isPlex }, { it.label.lowercase() }))
    }

    fun label(context: Context, pkg: String?): String? = pkg?.let { p ->
        runCatching { context.packageManager.let { it.getApplicationLabel(it.getApplicationInfo(p, 0)).toString() } }.getOrNull()
    }
}

/**
 * Automatische Player-Wahl: Kann der Fernseher Bild und Ton selbst dekodieren und braucht es keine
 * ASS-Untertitel, spielt Media3 (schonend, schnell). Sonst mpv mit FFmpeg.
 */
object EngineChooser {
    /** hwVideo: Bild kann der Hardware-Decoder des Fernsehers (mpv darf dann den direkten, schnellen Weg nehmen). */
    data class Choice(val engine: String, val reason: String, val hwVideo: Boolean = true, val viaServer: Boolean = false)

    fun videoInHardware(p: PlexPlayback): Boolean {
        val m = p.media
        val mime = videoMime(m.videoCodec) ?: return false
        if (mime !in decoders) return false
        if (mime == "video/hevc" && (m.videoStream?.bitDepth ?: 8) > 8 && !hevcMain10()) return false
        return true
    }

    /**
     * Xvid/DivX (MPEG-4 Part 2) und AVI: Bild per Software. Der direkte Weg über den Hardware-Decoder bleibt bei
     * MPEG-4 Part 2 auf manchen Fernsehern schwarz (Sony BRAVIA), und solches SD-Material schafft jeder Fernseher.
     */
    fun softwareVideo(p: PlexPlayback): Boolean {
        if (p.local) {
            fun extOf(s: String) = s.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return listOf(extOf(p.ratingKey), extOf(p.partKey)).any { it in SOFT_EXT }
        }
        return videoMime(p.media.videoCodec) == "video/mp4v-es" || p.media.container?.lowercase() == "avi"
    }
    private val SOFT_EXT = setOf("avi", "divx", "xvid")

    /** Liegt das Video in einer AVI-Datei? (Nur dann greift der Xvid-Entpacker des Android-Players.) */
    fun isAvi(p: PlexPlayback): Boolean {
        if (p.local) {
            fun extOf(s: String) = s.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return listOf(extOf(p.ratingKey), extOf(p.partKey)).any { it == "avi" || it == "divx" }
        }
        return p.media.container?.lowercase() == "avi"
    }

    /** Für mpv: darf der direkte Hardware-Weg genommen werden? Bei Xvid/AVI nach Wahl „Software“ oder „Chip“. */
    fun mpvHwVideo(c: Context, p: PlexPlayback) = when {
        // „Software mit mpv“ gilt für jedes Bildmaterial, „Chip mit mpv“ ebenso
        PlayerSettings.decoderFor(c, p) == PlayerSettings.XVID_SOFT -> false
        PlayerSettings.decoderFor(c, p) == PlayerSettings.XVID_CHIP -> true
        softwareVideo(p) -> PlayerSettings.xvidChip(c)
        else -> p.local || videoInHardware(p)
    }

    private val codecs: List<MediaCodecInfo> by lazy {
        runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList())
    }
    private val decoders: Set<String> by lazy { codecs.flatMap { it.supportedTypes.map(String::lowercase) }.toSet() }

    private fun hevcMain10(): Boolean = runCatching {
        codecs.filter { ci -> ci.supportedTypes.any { it.equals("video/hevc", true) } }.any { ci ->
            ci.getCapabilitiesForType("video/hevc").profileLevels.any {
                it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
            }
        }
    }.getOrDefault(false)

    fun videoMime(codec: String?) = when (codec?.lowercase()) {
        "h264", "avc" -> "video/avc"
        "hevc", "h265" -> "video/hevc"
        "vp9" -> "video/x-vnd.on2.vp9"
        "vp8" -> "video/x-vnd.on2.vp8"
        "av1" -> "video/av01"
        "mpeg2video" -> "video/mpeg2"
        "mpeg4" -> "video/mp4v-es"
        else -> null // VC-1, MPEG-1, WMV … → mpv
    }

    private fun audioOk(codec: String?): Boolean = when (codec?.lowercase()) {
        null, "", "aac", "mp3", "mp2", "vorbis", "opus", "pcm", "lpcm" -> true
        "flac" -> Build.VERSION.SDK_INT >= 27 || "audio/flac" in decoders
        "ac3" -> "audio/ac3" in decoders
        "eac3" -> "audio/eac3" in decoders
        "dca", "dts", "dts-hd" -> "audio/vnd.dts" in decoders || "audio/vnd.dts.hd" in decoders
        "truehd" -> "audio/true-hd" in decoders
        else -> false
    }

    /**
     * Automatik: was auf diesem Gerät für diesen Film am besten läuft (Stand der Tests 12.12.2026).
     * – Bildformat, das der Chip nicht kann (z. B. VC-1, HEVC 10 Bit ohne Main10) → Software mit mpv
     * – Sony und Xvid/AVI: der Chip zeigt dort schwarz → Software mit mpv (wie Version 112)
     * – keine Tonspur, die Android abspielen kann (z. B. nur TrueHD auf dem Philips) → Chip mit mpv (mpv hat eigene Ton-Decoder)
     * – sonst → Android-Player + Zeitreparatur (Chip, repariert doppelte Bildzeiten, weicht notfalls auf Software aus)
     */
    fun autoDecoder(p: PlexPlayback): String {
        if (!PlayerSettings.mpvSupported) return PlayerSettings.XVID_MEDIA3
        // Dateien (Play Me): Spuren und Codecs sind vorher unbekannt. Xvid/AVI wie bei Plex (Sony: Software),
        // alles andere über den Allesspieler mpv mit dem Chip (wie bisher)
        if (p.local) return when {
            softwareVideo(p) && Build.MANUFACTURER.equals("Sony", true) -> PlayerSettings.XVID_SOFT
            softwareVideo(p) -> PlayerSettings.XVID_MEDIA3
            else -> PlayerSettings.XVID_CHIP
        }
        val vMime = videoMime(p.media.videoCodec)
        if (vMime == null || vMime !in decoders || !videoInHardware(p)) return PlayerSettings.XVID_SOFT
        if (softwareVideo(p) && Build.MANUFACTURER.equals("Sony", true)) return PlayerSettings.XVID_SOFT
        val audio = p.media.audio
        if (audio.isNotEmpty() && audio.none { audioOk(it.codec) }) return PlayerSettings.XVID_CHIP
        return PlayerSettings.XVID_MEDIA3
    }

    /** Der Player ergibt sich allein aus dem Decoder (Automatisch, eigene Wahl pro Titel bzw. Ordner oder Grundeinstellung). */
    fun choose(context: Context, p: PlexPlayback): Choice {
        val x = PlayerSettings.decoderFor(context, p)
        val why = PlayerSettings.xvidLabel(x) + " – " + PlayerSettings.decoderSource(context, p)
        return if (PlayerSettings.xvidUsesMpv(x) && PlayerSettings.mpvSupported) Choice(PlayerSettings.ENGINE_MPV, why, x == PlayerSettings.XVID_CHIP)
        else Choice(PlayerSettings.ENGINE_MEDIA3, why, true)
    }
}

/** Dreibuchstabige Sprachcodes (ger, deu, eng …) auf zweibuchstabige (de, en …). */
private val iso3: Map<String, String> by lazy {
    val m = HashMap<String, String>()
    for (l in Locale.getISOLanguages()) runCatching { m[Locale(l).isO3Language] = l }
    m += mapOf("ger" to "de", "fre" to "fr", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el", "rum" to "ro",
        "slo" to "sk", "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "geo" to "ka", "ice" to "is",
        "mac" to "mk", "mao" to "mi", "may" to "ms", "per" to "fa", "tib" to "bo", "wel" to "cy", "scc" to "sr", "scr" to "hr")
    m
}

fun normLang(code: String?): String? {
    val c = code?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotBlank() && it != "und" } ?: return null
    return if (c.length == 3) iso3[c] ?: c else c
}

fun languageName(code: String?): String? {
    val n = normLang(code) ?: return null
    val name = Locale(n).getDisplayLanguage(I18n.locale)
    return name.takeIf { it.isNotBlank() && it != n }?.replaceFirstChar { it.titlecase(I18n.locale) } ?: n.uppercase()
}

fun channelsName(n: Int?) = when (n) { null, 0 -> null; 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n ch" }

fun codecName(c: String?): String? = when (c?.lowercase()) {
    null, "" -> null
    "eac3", "e-ac-3", "ec-3", "audio/eac3" -> "Dolby Digital+"
    "ac3", "ac-3", "audio/ac3" -> "Dolby Digital"
    "truehd", "audio/true-hd" -> "Dolby TrueHD"
    "dts", "dca", "audio/vnd.dts" -> "DTS"
    "dts-hd", "audio/vnd.dts.hd" -> "DTS-HD"
    "aac", "mp4a", "audio/mp4a-latm" -> "AAC"
    "flac", "audio/flac" -> "FLAC"
    "mp3", "audio/mpeg" -> "MP3"
    "opus", "audio/opus" -> "Opus"
    "subrip", "srt", "application/x-subrip" -> "SRT"
    "ass", "ssa", "text/x-ssa" -> "ASS"
    "hdmv_pgs_subtitle", "pgs", "pgssub", "application/pgs" -> "PGS"
    "dvd_subtitle", "vobsub", "application/vobsub" -> "VobSub"
    "mov_text", "tx3g" -> "Text"
    "webvtt", "text/vtt" -> "WebVTT"
    else -> c.substringAfterLast('/').uppercase()
}

// ------------------------------------------------------------------------------------------- mpv

/**
 * mpv mit FFmpeg: spielt praktisch jedes Format, Untertitel (auch ASS/PGS) über libass.
 * Schnellster Weg: der Hardware-Decoder schreibt direkt auf die Fläche (vo=mediacodec_embed) – wie Media3.
 * Sobald Untertitel an sind, zeichnet mpv selbst (vo=gpu), weil der direkte Weg keine Untertitel kann.
 */
/**
 * xvid: Xvid/DivX/AVI. Mit Chip (hwVideo) erzeugt FFmpeg beim Einlesen die fehlenden Anzeige-Zeitstempel (genpts) –
 * AVI kennt nur die Dekodier-Reihenfolge, ohne Zeitstempel gibt der MediaTek-Chip keine Bilder aus (Philips).
 * In Software zeichnet mpv mit 8-Bit-Zwischenspeicher (rgba8): rgba16f bleibt auf Mali-Grafik (Philips) schwarz.
 */
class MpvEngine(private val context: Context, passthrough: Boolean, private val hwVideo: Boolean = true,
                private val xvid: Boolean = false) : VideoEngine {
    override val label = "mpv"
    private val mpv: MPVLib = MPVLib.create(context.applicationContext) ?: error("mpv nicht verfügbar")
    private var surfaceReady = false
    private var pending: Pair<String, Long>? = null
    private var loaded = false
    private var loadedAt = 0L
    @Volatile private var released = false
    /**
     * Aktuelle Ausgabe: direkt (mediacodec_embed, nur mit Hardware-Decoder) oder über die Grafik (gpu) –
     * nötig für Untertitel und für Bildformate, die der Fernseher nicht selbst dekodieren kann (Software-Decoder).
     */
    private var vo = if (hwVideo) "mediacodec_embed" else "gpu"
    private var subsOn = false
    private var picOn = false
    /** Bild-Regler brauchen die Grafik-Ausgabe – bei Xvid über den Chip nicht (Kopieren zur Grafik überlastet z. B. den Philips). */
    override val supportsPicture get() = !(xvid && hwVideo)

    /** Direkter Weg nur ohne Untertitel und ohne Bildeinstellungen – beides zeichnet mpv über die Grafik (gpu). */
    private fun updateVo() {
        val want = if (hwVideo && !subsOn && !picOn) "mediacodec_embed" else "gpu"
        if (want == vo) return
        vo = want
        // Ausgabe wechseln dauert bei mpv mitunter Sekunden – nie im Hauptthread warten („App reagiert nicht“)
        if (surfaceReady) async { mpv.setPropertyString("hwdec", hwdecFor(want)); mpv.setPropertyString("vo", want) }
        else { mpv.setOptionString("hwdec", hwdecFor(want)); mpv.setOptionString("vo", want) }
    }

    override val supportsAudioDelay get() = true
    override fun setAudioDelay(ms: Int) {
        if (released) return
        async { mpv.setPropertyString("audio-delay", String.format(Locale.US, "%.3f", ms / 1000.0)) }
    }

    override fun setPicture(p: PictureAdjust) {
        if (released || !supportsPicture) return
        picOn = !p.neutral
        updateVo()
        async {
            mpv.setPropertyString("brightness", p.brightness.toString())
            mpv.setPropertyString("contrast", p.contrast.toString())
            mpv.setPropertyString("saturation", p.saturation.toString())
            mpv.setPropertyString("gamma", p.gamma.toString())
        }
    }
    private fun hwdecFor(v: String) = when { !hwVideo -> "no"; v == "gpu" -> "mediacodec,mediacodec-copy"; else -> "mediacodec" }

    override fun chapterList(): List<Pair<Long, String?>> = if (released) emptyList() else runCatching {
        val n = mpv.getPropertyInt("chapter-list/count") ?: 0
        (0 until n).mapNotNull { i ->
            val t = mpv.getPropertyDouble("chapter-list/$i/time") ?: return@mapNotNull null
            (t * 1000).toLong() to mpv.getPropertyString("chapter-list/$i/title")?.takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    /*
     * Zustand von mpv wird im Hintergrund abgefragt (alle 150 ms) und hier zwischengespeichert. Die Oberfläche liest nur
     * diese Werte: Abfragen bei mpv können blockieren, solange mpv auf das Netz wartet (Netzwerkfreigabe beim Spulen) –
     * im Hauptthread führte das zum Hänger („App reagiert nicht“).
     */
    private val lock = Any()
    @Volatile private var cTime: Double? = null
    @Volatile private var cDur = 0.0
    @Volatile private var cPause = false
    @Volatile private var cCache = false
    @Volatile private var cSeeking = false
    @Volatile private var cEof = false
    @Volatile private var cIdle = false
    @Volatile private var cDw = 0
    @Volatile private var cDh = 0
    @Volatile private var cSpeed: Long? = null
    @Volatile private var cRate: Long? = null
    @Volatile private var cBuf: Float? = null
    /** Befehle an mpv (Spulen, Pause) der Reihe nach im Hintergrund – nie im Hauptthread warten. */
    private val cmd = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-cmd").apply { isDaemon = true } }
    private fun async(block: () -> Unit) { if (!released) runCatching { cmd.execute { synchronized(lock) { if (!released) runCatching(block) } } } }

    @Volatile private var lastRefreshOk = System.currentTimeMillis()
    @Volatile private var info: List<Pair<String, String>> = emptyList()
    private var lastInfo = 0L
    private var hangLogged = false
    override val responding: Boolean get() {
        val ok = released || System.currentTimeMillis() - lastRefreshOk < 3000
        if (!ok && !hangLogged) { hangLogged = true; TestLog.e("mpv antwortet seit 3 s nicht (letzte Position ${lastPos / 1000.0}s, Pause=$cPause)") }
        return ok
    }
    override fun testInfo(): List<Pair<String, String>> =
        if (!responding) info.map { if (it.first == "Zustand") it.first to "mpv antwortet nicht" else it } else info
    private fun refresh() = synchronized(lock) {
        if (released) return
        cTime = mpv.getPropertyDouble("time-pos"); cDur = mpv.getPropertyDouble("duration") ?: 0.0
        cPause = mpv.getPropertyBoolean("pause") == true; cCache = mpv.getPropertyBoolean("paused-for-cache") == true
        cSeeking = mpv.getPropertyBoolean("seeking") == true; cEof = mpv.getPropertyBoolean("eof-reached") == true
        cIdle = mpv.getPropertyBoolean("idle-active") == true
        cDw = mpv.getPropertyInt("video-params/dw") ?: 0; cDh = mpv.getPropertyInt("video-params/dh") ?: 0
        cSpeed = mpv.getPropertyInt("cache-speed")?.toLong()?.times(8)
        cRate = ((mpv.getPropertyDouble("video-bitrate") ?: 0.0) + (mpv.getPropertyDouble("audio-bitrate") ?: 0.0)).toLong().takeIf { it > 0 }
        cBuf = mpv.getPropertyDouble("demuxer-cache-duration")?.toFloat()
        if (syncing) {
            val waited = System.currentTimeMillis() - syncSince
            val ready = cTime != null && !cSeeking && mpv.getPropertyBoolean("vo-configured") == true && (cBuf ?: 0f) >= 1f
            if (ready || waited > 5000) {
                syncing = false
                if (!userPaused) mpv.setPropertyBoolean("pause", false)
                TestLog.i { "mpv gemeinsamer Start nach $waited ms (${if (ready) "bereit" else "Zeitlimit"})" }
            } else cPause = false
        }
        val now = System.currentTimeMillis()
        if (hangLogged) { hangLogged = false; TestLog.i { "mpv antwortet wieder (Hänger ${(now - lastRefreshOk) / 1000.0}s)" } }
        lastRefreshOk = now
        // Testanzeige: einmal pro Sekunde
        if (loaded && now - lastInfo > 1000) {
            lastInfo = now
            fun q(n: String) = runCatching { mpv.getPropertyString(n) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "-"
            info = listOf(
                "Player" to "mpv",
                "Bild-Decoder" to "${q("hwdec-current")} · ${q("current-vo")}",
                "Ton-Decoder" to q("audio-codec-name"),
                "Bild" to "${q("video-codec")} ${q("video-params/w")}x${q("video-params/h")}",
                "Farbraum" to "${q("video-params/colormatrix")} · ${q("video-params/primaries")} · ${q("video-params/colorlevels")}",
                "Zustand" to when { cSeeking -> "spult"; cCache -> "puffert"; cPause -> "Pause"; else -> "läuft" },
                "Bilder/s" to "${q("estimated-vf-fps").take(5)} / Datei ${q("container-fps").take(5)}",
                "Verworfen" to "${q("frame-drop-count")} (Decoder ${q("decoder-frame-drop-count")})",
                "Verspätet" to q("vo-delayed-frame-count"),
                "Ton ↔ Bild" to (runCatching { mpv.getPropertyDouble("avsync") }.getOrNull()?.let { "%.0f ms".format(Locale.US, it * 1000) } ?: "-"),
                "Ton-Verzögerung" to q("audio-delay"),
                "Puffer" to (cBuf?.let { "%.1f s".format(Locale.US, it) } ?: "-"),
            )
        }
        // Alle 5 s Messwerte ins Protokoll (Tag AmoenusTest)
        if (loaded && now - lastTestLog > 5000) {
            lastTestLog = now
            fun p(n: String) = runCatching { mpv.getPropertyString(n) }.getOrNull() ?: "-"
            TestLog.i { "mpv pos=${cTime?.toInt()}s hwdec=${p("hwdec-current")} vo=${p("current-vo")} fps=${p("estimated-vf-fps")}/${p("container-fps")} " +
                "verworfen=${p("frame-drop-count")} decoderVerworfen=${p("decoder-frame-drop-count")} verspätet=${p("vo-delayed-frame-count")} " +
                "avsync=${p("avsync")} xvid=$xvid chip=$hwVideo" }
        }
    }
    private var lastTestLog = 0L
    /** Gemeinsamer Start nach Laden/Umschalten (pausiert, bis Bild und Puffer bereit). */
    @Volatile private var syncing = false
    private var syncSince = 0L
    /** Hat der Nutzer während des Ladens pausiert, bleibt es pausiert. */
    @Volatile private var userPaused = false

    override val inputBps: Long? get() = if (released) null else cSpeed
    override val streamBps: Long? get() = if (released) null else cRate
    override val bufferSec: Float? get() = if (released) null else cBuf

    override val error: String? get() =
        if (!released && loaded && System.currentTimeMillis() - loadedAt > 6000 && cIdle) "mpv" else null

    init {
        with(mpv) {
            setOptionString("config", "no")
            // Nur Warnungen ins Protokoll – sonst verdrängt mpv dort in Sekunden alle anderen Einträge
            setOptionString("msg-level", "all=warn")
            setOptionString("vo", vo)
            setOptionString("gpu-context", "android")
            setOptionString("opengl-es", "yes")
            setOptionString("hwdec", hwdecFor(vo))
            setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1,vc1")
            if (xvid && hwVideo) {
                setOptionString("demuxer-lavf-o", "fflags=+genpts")
                // Gleichmäßig 25 Bilder: eigener Dekodier-Thread mit Vorrat – der Chip liefert Bilder oft paarweise,
                // ohne Vorrat kommen sie dann zu zweit an und danach entsteht eine Lücke
                setOptionString("vd-queue-enable", "yes")
                // 6 statt 12: hält der Vorrat zu viele Chip-Puffer fest, kann mpv beim Pausieren hängen (Philips, Version 126)
                setOptionString("vd-queue-max-samples", "6")
                setOptionString("vd-queue-max-secs", "1")
                setOptionString("video-sync", "audio")
                // Gepackte Xvid-Bilder: zwei Bilder kommen mit demselben Zeitstempel aus dem Chip und würden paarweise
                // gezeigt. AVI hat immer eine feste Bildrate → Bilder strikt im Takt der Datei ausgeben (z. B. 40 ms)
                setOptionString("correct-pts", "no")
            }
            if (xvid) setOptionString("fbo-format", "rgba8")
            // Ton über Android (AudioTrack), Ganzzahl-PCM: mit Fließkomma bleiben manche Fernseher stumm
            setOptionString("ao", "audiotrack,opensles")
            setOptionString("audiotrack-pcm-float", "no")
            // Durchreichen genau das, was der gerade angeschlossene Ausgang annimmt (HDMI/ARC/eARC/optisch).
            // Ist nichts Digitales angeschlossen (Receiver aus), spielt der Fernseher den Ton normal ab.
            if (passthrough) PlayerSettings.passthroughFormats(context).takeIf { it.isNotEmpty() }
                ?.let { setOptionString("audio-spdif", it.joinToString(",")) }
            // Mehrkanal-PCM können viele Fernseher nicht → Stereo-Abmischung (Durchreichen bleibt davon unberührt)
            setOptionString("audio-channels", "stereo")
            setOptionString("audio-samplerate", "48000")
            setOptionString("audio-set-media-role", "yes")
            setOptionString("tls-verify", "no")
            setOptionString("cache", "yes")
            setOptionString("cache-pause-initial", "yes")
            setOptionString("cache-pause-wait", "2")
            // Puffer wie beim Android-Player: höchstens 1 Minute voraus oder 150 MB (Vor- und Rücklauf zusammen),
            // je nachdem, was zuerst erreicht ist
            setOptionString("cache-secs", "${PlayerSettings.BUFFER_SECONDS}")
            setOptionString("demuxer-readahead-secs", "${PlayerSettings.BUFFER_SECONDS}")
            setOptionString("demuxer-max-bytes", "${PlayerSettings.BUFFER_BYTES - 16 * 1024 * 1024}")
            setOptionString("demuxer-max-back-bytes", "${16 * 1024 * 1024}")
            setOptionString("network-timeout", "30")
            setOptionString("vd-lavc-threads", "${Runtime.getRuntime().availableProcessors().coerceIn(1, 4)}")
            setOptionString("framedrop", "vo")
            setOptionString("keep-open", "yes")
            setOptionString("force-seekable", "yes")
            setOptionString("input-default-bindings", "no")
            setOptionString("save-position-on-quit", "no")
            setOptionString("sub-auto", "no")
            setOptionString("sid", "no")
            setOptionString("sub-scale-with-window", "yes")
            setOptionString("sub-use-margins", "yes")
            setOptionString("user-agent", "Amoenus Launcher")
            subtitleFontDir()?.let { setOptionString("sub-fonts-dir", it); setOptionString("osd-fonts-dir", it) }
            init()
            setOptionString("force-window", "no")
            setOptionString("idle", "once")
        }
        Thread({
            while (!released) { runCatching { refresh() }; Thread.sleep(150) }
        }, "mpv-poll").apply { isDaemon = true }.start()
    }

    /** libass braucht eine Schrift: eine Systemschrift in den App-Ordner kopieren (alle laden wäre zu langsam). */
    private fun subtitleFontDir(): String? = runCatching {
        val dir = File(context.filesDir, "fonts").apply { mkdirs() }
        val target = File(dir, "subfont.ttf")
        if (!target.exists()) {
            val src = listOf("Roboto-Regular.ttf", "RobotoStatic-Regular.ttf", "DroidSans.ttf", "NotoSans-Regular.ttf")
                .map { File("/system/fonts", it) }.firstOrNull { it.exists() } ?: return null
            src.copyTo(target)
        }
        dir.path
    }.getOrNull()

    override fun createSurface(context: Context): SurfaceView = SurfaceView(context).apply {
        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                if (released) return
                mpv.attachSurface(h.surface)
                mpv.setOptionString("force-window", "yes")
                surfaceReady = true
                val p = pending
                if (p != null) { pending = null; startFile(p.first, p.second) } else if (loaded) mpv.setPropertyString("vo", vo)
            }
            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hgt: Int) {
                if (released) return
                mpv.setPropertyString("android-surface-size", "${w}x$hgt")
            }
            override fun surfaceDestroyed(h: SurfaceHolder) {
                surfaceReady = false
                if (released) return
                runCatching {
                    mpv.setPropertyString("vo", "null")
                    mpv.setOptionString("force-window", "no")
                    mpv.detachSurface()
                }
            }
        })
    }

    override fun load(url: String, startMs: Long) {
        if (released) return
        if (surfaceReady) startFile(url, startMs) else pending = url to startMs
    }

    private fun startFile(url: String, startMs: Long) {
        TestLog.i { "mpv Start: xvid=$xvid chip=$hwVideo start=${startMs / 1000}s" }
        mpv.setPropertyString("start", if (startMs > 0) "%.3f".format(Locale.US, startMs / 1000.0) else "none")
        // Gemeinsamer Start: pausiert laden, bis das erste Bild da ist und der Puffer reicht (siehe refresh)
        mpv.setPropertyBoolean("pause", true)
        mpv.command(arrayOf("loadfile", url))
        syncing = true; syncSince = System.currentTimeMillis()
        loaded = true; loadedAt = System.currentTimeMillis()
    }

    override fun play() { TestLog.i { "Bedienung: Wiedergabe fortsetzen bei ${positionMs / 1000.0}s (mpv, antwortet=$responding)" }; userPaused = false; cPause = false; if (!syncing) async { mpv.setPropertyBoolean("pause", false) } }
    override fun pause() { TestLog.i { "Bedienung: Pause bei ${positionMs / 1000.0}s (mpv, antwortet=$responding)" }; userPaused = true; cPause = true; async { mpv.setPropertyBoolean("pause", true) } }
    override fun seekTo(ms: Long) {
        TestLog.i { "Bedienung: Spulen von ${positionMs / 1000.0}s auf ${ms / 1000.0}s (mpv, antwortet=$responding)" }
        // Sofort die neue Stelle zeigen; mpv springt im Hintergrund hin
        cTime = ms / 1000.0; lastPos = ms
        async { mpv.command(arrayOf("seek", "%.3f".format(Locale.US, ms / 1000.0), "absolute")) }
    }

    override val isPlaying get() = !released && !cPause && !isBuffering
    override val isBuffering get() = !released && (cCache || cSeeking || (loaded && cTime == null && error == null))
    override val isEnded get() = !released && cEof
    @Volatile private var lastPos = 0L
    override val positionMs get() = if (released) lastPos else ((cTime ?: 0.0) * 1000).toLong().also { if (it > 0) lastPos = it }
    override val durationMs get() = if (released) 0L else (cDur * 1000).toLong()
    override val videoAspect: Float? get() = if (released || cDw <= 0 || cDh <= 0) null else cDw.toFloat() / cDh

    override fun tracks(kind: TrackKind): List<MediaTrack> {
        if (released) return emptyList()
        val want = if (kind == TrackKind.Audio) "audio" else "sub"
        val n = mpv.getPropertyInt("track-list/count") ?: 0
        return (0 until n).mapNotNull { i ->
            if (mpv.getPropertyString("track-list/$i/type") != want) return@mapNotNull null
            val id = mpv.getPropertyInt("track-list/$i/id") ?: return@mapNotNull null
            val title = mpv.getPropertyString("track-list/$i/title")
            val lang = languageName(mpv.getPropertyString("track-list/$i/lang"))
            val codec = codecName(mpv.getPropertyString("track-list/$i/codec"))
            val ch = if (kind == TrackKind.Audio) channelsName(mpv.getPropertyInt("track-list/$i/demux-channel-count")) else null
            val forced = mpv.getPropertyBoolean("track-list/$i/forced") == true
            val parts = listOfNotNull(lang ?: if (title == null) tr("Unbekannt") else null, title?.takeIf { it != lang },
                codec, ch, if (forced) tr("Erzwungen") else null)
            MediaTrack(id.toString(), parts.joinToString(" · "), mpv.getPropertyBoolean("track-list/$i/selected") == true,
                normLang(mpv.getPropertyString("track-list/$i/lang")), forced)
        }
    }

    override fun select(kind: TrackKind, id: String?) {
        if (released) return
        if (kind == TrackKind.Subtitle) {
            // Untertitel brauchen die Grafik-Ausgabe; ohne Untertitel zurück auf den schnellen direkten Weg
            subsOn = id != null
            updateVo()
        }
        async { mpv.setPropertyString(if (kind == TrackKind.Audio) "aid" else "sid", id ?: "no") }
    }

    /** Ton klemmt (z. B. Durchreichen klappt am Ausgang nicht): auf normale Tonausgabe umstellen. */
    fun audioFallback() {
        if (released) return
        TestLog.i { "Wächter: Zeit steht – mpv-Ton wird zurückgesetzt (im Hintergrund)" }
        // Nie im Hauptthread: hängt mpv, würde sonst die ganze App einfrieren
        val pos = positionMs
        async {
            mpv.setPropertyString("audio-spdif", "")
            mpv.command(arrayOf("ao-reload"))
            if (pos > 0) mpv.command(arrayOf("seek", "%.3f".format(Locale.US, pos / 1000.0), "absolute"))
        }
    }

    override fun release() {
        if (released) return
        released = true
        // Im Hintergrund beenden, erst wenn keine Abfrage mehr läuft (Sperre) – hängt mpv am Netz, wartet nicht die Oberfläche
        cmd.shutdownNow()
        releasing.incrementAndGet()
        Thread({
            try {
                synchronized(lock) {
                    runCatching { mpv.command(arrayOf("stop")) }
                    runCatching { mpv.setPropertyString("vo", "null"); mpv.detachSurface() }
                    runCatching { mpv.destroy() }
                }
            } finally { releasing.decrementAndGet(); TestLog.i { "mpv beendet – Chip frei" } }
        }, "mpv-release").start()
    }

    companion object {
        /** Anzahl mpv-Instanzen, die gerade beendet werden (und den Video-Chip evtl. noch belegen). */
        val releasing = java.util.concurrent.atomic.AtomicInteger(0)
    }
}

// ------------------------------------------------------------------------------------------- Media3

/** Googles Player (ExoPlayer/Media3) mit den Decodern des Geräts; Ton-Durchreichen entscheidet Android selbst. */
@OptIn(UnstableApi::class)
/**
 * xvid: AVI mit Xvid/DivX – eigener Leser mit Zeitkorrektur ([XvidUnpacker]).
 * csd: Kopfdaten (VOL) beim Start an den Chip. clock: Bilder im festen Takt ausgeben. logVideo: Ausgabezeiten des Chips protokollieren.
 */
class Media3Engine(private val context: Context, output: String = "auto", private val xvid: Boolean = false,
                   private val csd: Boolean = false, private val clock: Boolean = false, private val logVideo: Boolean = false,
                   private val repair: Boolean = false, private val reorder: Boolean = true, private val preferSoftware: Boolean = false,
                   private val decoderFallback: Boolean = true, private val match: Boolean = false) : VideoEngine {
    override val label = "Android"
    private val player: ExoPlayer = ExoPlayer.Builder(
        context,
        (if (logVideo) XvidRenderers(context, clock, repair, preferSoftware, match).also { XvidRenderers.offsetMs = null; XvidRenderers.shiftMs = null; XvidRenderers.shiftCount = 0 } else DefaultRenderersFactory(context)).setEnableDecoderFallback(decoderFallback),
    )
        // Der Chip im Philips braucht zum Freigeben länger als die üblichen 0,5 s („Player release timed out“)
        .setReleaseTimeoutMs(2500)
        // Vorlauf höchstens 1 Minute oder 150 MB, je nachdem, was zuerst erreicht ist (Fernseher mit wenig Arbeitsspeicher)
        .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(50_000, PlayerSettings.BUFFER_SECONDS * 1000, 2_500, 5_000)
            .setTargetBufferBytes(PlayerSettings.BUFFER_BYTES).setPrioritizeTimeOverSizeThresholds(false).build())
        .build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        setHandleAudioBecomingNoisy(true)
        // Gewählter Tonausgang (HDMI oder optisch), sofern der Fernseher ihn einzeln meldet
        if (output != "auto" && Build.VERSION.SDK_INT >= 23) runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { PlayerSettings.outputKind(it.type) == output }
                ?.let { setPreferredAudioDevice(it) }
        }
    }
    override var error: String? = null; private set
    private var retries = 0
    /** Gemeinsamer Start von Bild und Ton nach Laden/Umschalten. */
    private var syncing = false
    private var firstFrame = false
    private var syncSince = 0L
    private val syncTimeout = Runnable { if (syncing && !released) syncGo("Zeitlimit") }
    private fun syncGo(why: String) {
        if (!syncing || released) return
        syncing = false
        logHandler.removeCallbacks(syncTimeout)
        player.playWhenReady = true
        TestLog.i { "Media3 gemeinsamer Start nach ${android.os.SystemClock.elapsedRealtime() - syncSince} ms ($why)" }
    }
    private var ended = false
    private var released = false
    private var lastPos = 0L
    override var videoAspect: Float? = null; private set
    /** Empfangene Datenmengen der letzten Sekunden (Zeitpunkt, Bytes) für die Bandbreiten-Anzeige. */
    private val samples = ArrayDeque<Pair<Long, Long>>()
    override val inputBps: Long? get() = synchronized(samples) {
        val now = android.os.SystemClock.elapsedRealtime()
        while (samples.isNotEmpty() && now - samples.first().first > 3000) samples.removeFirst()
        samples.sumOf { it.second } * 8 / 3
    }
    override val streamBps: Long? get() = if (released) null else
        ((player.videoFormat?.bitrate ?: -1).coerceAtLeast(0) + (player.audioFormat?.bitrate ?: -1).coerceAtLeast(0)).toLong().takeIf { it > 0 }
    override val bufferSec: Float? get() = if (released) null else player.totalBufferedDuration / 1000f

    /** Alle 5 s die Zähler des Video-Decoders ins Protokoll (Tag AmoenusTest). */
    private val logHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val logTick = object : Runnable {
        override fun run() {
            if (released) return
            player.videoDecoderCounters?.let { c ->
                c.ensureUpdated()
                TestLog.i { "Media3 pos=${player.currentPosition / 1000}s gerendert=${c.renderedOutputBufferCount} verworfen=${c.droppedBufferCount} " +
                    "übersprungen=${c.skippedOutputBufferCount} maxFolge=${c.maxConsecutiveDroppedBufferCount} bisKeyframe=${c.droppedToKeyframeCount} " +
                    "eingang=${c.queuedInputBufferCount} versatzSumme=${c.totalVideoFrameProcessingOffsetUs / 1000}ms/${c.videoFrameProcessingOffsetCount}" }
            }
            logHandler.postDelayed(this, 5000)
        }
    }

    init {
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                videoDecoderName = decoderName
                TestLog.i { "Media3 Decoder: $decoderName (${initializationDurationMs} ms)" }
            }
            override fun onVideoInputFormatChanged(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                TestLog.i { "Media3 Format: ${format.sampleMimeType} ${format.width}x${format.height} ${format.frameRate} fps codecs=${format.codecs} xvidKorrektur=$xvid" }
            }
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                TestLog.i { "Media3 verworfen: $droppedFrames Bilder in $elapsedMs ms" }
            }
            override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                audioDecoderName = decoderName
                TestLog.i { "Media3 Ton-Decoder: $decoderName" }
            }
            override fun onBandwidthEstimate(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                synchronized(samples) { samples.addLast(android.os.SystemClock.elapsedRealtime() to totalBytesLoaded) }
            }
        })
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { fixAudio(tracks) }
            override fun onPlayerError(e: PlaybackException) {
                // Ton nicht abspielbar (Renderer meldet „Format nicht unterstützt“): kein Neuversuch, klare Meldung
                val ex = e as? androidx.media3.exoplayer.ExoPlaybackException
                if (ex != null && ex.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
                    ex.rendererFormatSupport != C.FORMAT_HANDLED && ex.rendererFormat?.sampleMimeType?.startsWith("audio/") == true) {
                    val name = codecName(ex.rendererFormat?.sampleMimeType) ?: ex.rendererFormat?.sampleMimeType
                    error = tr("Die Tonspur %s kann der Android-Player auf diesem Gerät nicht abspielen. Wähle eine andere Tonspur oder unter Einstellungen → Decoder „Chip mit mpv“.").format(name)
                    TestLog.e("Media3: Tonspur $name nicht unterstützt (Renderer ${ex.rendererName}) – kein Neuversuch")
                    return
                }
                // Decoder (Chip) noch belegt, z. B. direkt nach mpv: einmal kurz warten und neu starten statt aufzugeben
                val decoder = e.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || e.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                if (decoder && retries < 2 && !released) {
                    retries++
                    TestLog.i { "Media3 Decoder-Fehler (${e.errorCodeName}) – neuer Versuch $retries in 1 s" }
                    logHandler.postDelayed({ if (!released) { player.seekTo(lastPos.coerceAtLeast(player.currentPosition)); player.prepare(); player.playWhenReady = true } }, 1000)
                    return
                }
                error = e.errorCodeName; TestLog.e("Media3 Fehler: ${e.errorCodeName}", e)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                TestLog.i { "Media3 ${if (isPlaying) "läuft" else "steht"} bei ${player.currentPosition / 1000.0}s (Zustand=${stateName(player.playbackState)}, abspielen=${player.playWhenReady})" }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)
                    TestLog.i { "Media3 Sprung: ${oldPosition.positionMs / 1000.0}s → ${newPosition.positionMs / 1000.0}s" }
            }
            override fun onPlaybackStateChanged(state: Int) {
                TestLog.i { "Media3 Zustand: ${stateName(state)} bei ${player.currentPosition / 1000.0}s" }
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY && firstFrame) syncGo("bereit")
            }
            override fun onRenderedFirstFrame() {
                firstFrame = true
                if (player.playbackState == Player.STATE_READY) syncGo("erstes Bild")
            }
            override fun onVideoSizeChanged(v: VideoSize) {
                if (v.width > 0 && v.height > 0) videoAspect = v.width * v.pixelWidthHeightRatio / v.height
            }
        })
    }

    override fun createSurface(context: Context): SurfaceView = SurfaceView(context).also { player.setVideoSurfaceView(it) }

    override fun createOverlay(context: Context): View {
        val subs = SubtitleView(context).apply { setUserDefaultStyle(); setUserDefaultTextSize() }
        player.addListener(object : Player.Listener { override fun onCues(cueGroup: CueGroup) { subs.setCues(cueGroup.cues) } })
        return subs
    }

    override fun load(url: String, startMs: Long) {
        if (released) return
        error = null; ended = false
        val hls = url.contains(".m3u8")
        TestLog.i { "Media3 Start: hls=$hls xvidKorrektur=${xvid && !hls} umsortieren=$reorder festerTakt=$clock reparatur=$repair zeitabgleich=$match software=$preferSoftware ausweichen=$decoderFallback start=${startMs / 1000}s" }
        logHandler.removeCallbacks(logTick); logHandler.postDelayed(logTick, 5000)
        lastPos = startMs.coerceAtLeast(0)
        val item = MediaItem.Builder().setUri(url).apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        if (xvid && !hls) {
            val src = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
                androidx.media3.datasource.DefaultDataSource.Factory(context), XvidUnpacker.factory(csd, reorder)).createMediaSource(item)
            player.setMediaSource(src, startMs.coerceAtLeast(0))
        } else player.setMediaItem(item, startMs.coerceAtLeast(0))
        // Gibt mpv den Video-Chip gerade noch frei (Wechsel mpv → Android-Player), bis zu 3 s warten
        val since = android.os.SystemClock.elapsedRealtime()
        fun start() {
            if (released) return
            if (MpvEngine.releasing.get() > 0 && android.os.SystemClock.elapsedRealtime() - since < 3000) { logHandler.postDelayed(::start, 100); return }
            val waited = android.os.SystemClock.elapsedRealtime() - since
            if (waited > 0) TestLog.i { "Media3: ${waited} ms auf Freigabe des Chips durch mpv gewartet" }
            // Gemeinsamer Start: erst pausiert laden, bis das erste Bild fertig ist und der Puffer reicht – dann Bild und Ton zusammen
            syncSince = android.os.SystemClock.elapsedRealtime(); firstFrame = false; syncing = true
            player.playWhenReady = false
            player.prepare()
            logHandler.postDelayed(syncTimeout, 5000)
        }
        start()
    }

    override fun play() { if (!released) { TestLog.i { "Bedienung: Wiedergabe fortsetzen bei ${player.currentPosition / 1000.0}s (Media3)" }; player.playWhenReady = true } }
    override fun pause() { if (!released) { TestLog.i { "Bedienung: Pause bei ${player.currentPosition / 1000.0}s (Media3)" }; syncing = false; logHandler.removeCallbacks(syncTimeout); player.playWhenReady = false } }
    override fun seekTo(ms: Long) { if (!released) { TestLog.i { "Bedienung: Spulen von ${player.currentPosition / 1000.0}s auf ${ms / 1000.0}s (Media3)" }; player.seekTo(ms.coerceAtLeast(0)) } }
    private fun stateName(s: Int) = when (s) { Player.STATE_IDLE -> "leer"; Player.STATE_BUFFERING -> "puffert"; Player.STATE_READY -> "bereit"; else -> "Ende" }
    private var videoDecoderName = "-"
    private var audioDecoderName = "-"
    override fun testInfo(): List<Pair<String, String>> {
        if (released) return emptyList()
        val c = player.videoDecoderCounters?.also { it.ensureUpdated() }
        val vf = player.videoFormat
        return listOf(
            "Player" to "Android (Media3)",
            "Bild-Decoder" to videoDecoderName,
            "Ton-Decoder" to audioDecoderName,
            "Bild" to (vf?.let { "${it.sampleMimeType?.substringAfter('/')} ${it.width}x${it.height}" } ?: "-"),
            "Farbraum" to (vf?.colorInfo?.toString() ?: "-"),
            "Zustand" to "${stateName(player.playbackState)}${if (player.isPlaying) ", läuft" else if (player.playWhenReady) "" else ", Pause"}",
            "Gezeigt" to "${c?.renderedOutputBufferCount ?: "-"}",
            "Übersprungen" to "${c?.skippedOutputBufferCount ?: "-"}",
            "Verworfen" to "${c?.droppedBufferCount ?: "-"}",
            "Bildzeit ↔ Datei" to (XvidRenderers.offsetMs?.let { "$it ms" } ?: "-"),
            "Chip verzählt" to (XvidRenderers.shiftMs?.let { if (it == 0L) "nein (${XvidRenderers.shiftCount}× seit Start)" else "$it ms korrigiert (${XvidRenderers.shiftCount}×)" } ?: "-"),
            "Puffer" to "%.1f s".format(Locale.US, player.totalBufferedDuration / 1000f),
        )
    }
    override val isPlaying get() = !released && player.isPlaying
    override val isBuffering get() = !released && player.playbackState == Player.STATE_BUFFERING
    override val isEnded get() = ended
    override val positionMs get() = if (released) lastPos else player.currentPosition
    override val durationMs get() = if (released) 0L else player.duration.takeIf { it != C.TIME_UNSET } ?: 0L

    override fun tracks(kind: TrackKind): List<MediaTrack> {
        if (released) return emptyList()
        val type = if (kind == TrackKind.Audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val textOff = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        return player.currentTracks.groups.withIndex().filter { it.value.type == type }.flatMap { (gi, g) ->
            (0 until g.length).map { ti ->
                val f = g.getTrackFormat(ti)
                val parts = listOfNotNull(languageName(f.language) ?: if (f.label == null) tr("Unbekannt") else null, f.label,
                    codecName(f.sampleMimeType ?: f.codecs), if (kind == TrackKind.Audio) channelsName(f.channelCount.takeIf { it > 0 }) else null,
                    if (f.selectionFlags and C.SELECTION_FLAG_FORCED != 0) tr("Erzwungen") else null)
                MediaTrack("$gi:$ti", parts.joinToString(" · "), g.isTrackSelected(ti) && !(kind == TrackKind.Subtitle && textOff),
                    normLang(f.language), f.selectionFlags and C.SELECTION_FLAG_FORCED != 0, g.isTrackSupported(ti))
            }
        }
    }

    override fun select(kind: TrackKind, id: String?) {
        if (released) return
        val type = if (kind == TrackKind.Audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val b = player.trackSelectionParameters.buildUpon()
        if (id == null) { player.trackSelectionParameters = b.setTrackTypeDisabled(type, true).build(); return }
        val (gi, ti) = id.split(':').map { it.toInt() }
        val group = player.currentTracks.groups.getOrNull(gi) ?: return
        player.trackSelectionParameters = b.setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, ti)).build()
        // Nach einem Fehler (z. B. TrueHD) steht der Player still: mit der neuen Spur neu starten
        if (player.playerError != null) {
            TestLog.i { "Media3: neue Spur nach Fehler – Neustart bei ${player.currentPosition / 1000.0}s" }
            error = null; retries = 0
            player.seekTo(player.currentPosition); player.prepare(); player.playWhenReady = true
        }
    }

    /**
     * Kann das Gerät die gewählte Tonspur nicht (z. B. Dolby TrueHD auf dem Philips), automatisch eine abspielbare Spur
     * derselben Sprache nehmen (sonst irgendeine abspielbare) und kurz Bescheid geben.
     */
    private fun fixAudio(tracks: androidx.media3.common.Tracks) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isEmpty()) return
        val selGroup = audio.firstOrNull { g -> (0 until g.length).any { g.isTrackSelected(it) } } ?: return
        val selIdx = (0 until selGroup.length).first { selGroup.isTrackSelected(it) }
        if (selGroup.isTrackSupported(selIdx)) return
        val bad = selGroup.getTrackFormat(selIdx)
        val cands = audio.flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        val pick = cands.firstOrNull { (g, i) -> g.getTrackFormat(i).language == bad.language } ?: cands.firstOrNull()
        if (pick == null) {
            TestLog.e("Media3: Tonspur ${codecName(bad.sampleMimeType)} nicht abspielbar, keine andere Spur vorhanden")
            return
        }
        val (g, i) = pick
        val good = g.getTrackFormat(i)
        TestLog.i { "Media3: Tonspur ${codecName(bad.sampleMimeType)} nicht abspielbar → automatisch ${good.label ?: ""} ${codecName(good.sampleMimeType)}" }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
        android.widget.Toast.makeText(context, tr("%1\$s wird hier nicht unterstützt – es läuft %2\$s").format(
            codecName(bad.sampleMimeType) ?: "?", listOfNotNull(codecName(good.sampleMimeType), channelsName(good.channelCount.takeIf { it > 0 })).joinToString(" ")),
            android.widget.Toast.LENGTH_LONG).show()
        if (player.playerError != null) { error = null; retries = 0; player.seekTo(player.currentPosition); player.prepare(); player.playWhenReady = true }
    }

    override fun release() { if (!released) { logHandler.removeCallbacks(syncTimeout); logTick.run(); logHandler.removeCallbacks(logTick); lastPos = player.currentPosition; released = true; player.release(); TestLog.i { "Media3 beendet" } } }
}
