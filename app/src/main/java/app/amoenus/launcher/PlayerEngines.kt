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
data class MediaTrack(val id: String, val label: String, val selected: Boolean, val lang: String? = null, val forced: Boolean = false)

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
    fun release()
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
    data class Choice(val engine: String, val reason: String, val hwVideo: Boolean = true)

    fun videoInHardware(p: PlexPlayback): Boolean {
        val m = p.media
        val mime = videoMime(m.videoCodec) ?: return false
        if (mime !in decoders) return false
        if (mime == "video/hevc" && (m.videoStream?.bitDepth ?: 8) > 8 && !hevcMain10()) return false
        return true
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

    fun choose(context: Context, p: PlexPlayback): Choice {
        val mode = PlayerSettings.titleEngine(context, p.titleKey) ?: PlayerSettings.engine(context)
        val hw = videoInHardware(p)
        // Dateien: Spuren und Codecs sind vorher unbekannt – der Allesspieler mpv, außer fest Media3 gewählt
        if (p.local) return if (mode == PlayerSettings.ENGINE_MEDIA3 || !PlayerSettings.mpvSupported) Choice(PlayerSettings.ENGINE_MEDIA3, tr("fest eingestellt"), true)
            else Choice(PlayerSettings.ENGINE_MPV, tr("Datei"), true)
        if (mode == PlayerSettings.ENGINE_MEDIA3) return Choice(mode, tr("fest eingestellt"), hw)
        if (mode == PlayerSettings.ENGINE_MPV && PlayerSettings.mpvSupported) return Choice(mode, tr("fest eingestellt"), hw)
        if (!PlayerSettings.mpvSupported) return Choice(PlayerSettings.ENGINE_MEDIA3, tr("mpv braucht Android 8"), hw)
        val m = p.media
        val vMime = videoMime(m.videoCodec) ?: return Choice(PlayerSettings.ENGINE_MPV, tr("Bildformat %s").format(m.videoCodec?.uppercase() ?: "?"), false)
        if (vMime !in decoders) return Choice(PlayerSettings.ENGINE_MPV, tr("Bildformat %s").format(m.videoCodec?.uppercase()), false)
        if (!hw) return Choice(PlayerSettings.ENGINE_MPV, "HEVC 10 Bit", false)
        val audio = m.audio.firstOrNull { it.selected } ?: m.audio.firstOrNull { it.default } ?: m.audio.firstOrNull()
        if (!audioOk(audio?.codec)) return Choice(PlayerSettings.ENGINE_MPV, tr("Ton %s").format(codecName(audio?.codec) ?: "?"))
        val sub = m.subtitles.firstOrNull { it.selected }
        if (sub?.codec?.lowercase() in setOf("ass", "ssa")) return Choice(PlayerSettings.ENGINE_MPV, tr("ASS-Untertitel"))
        if (m.container?.lowercase() in setOf("wmv", "asf", "flv", "rm", "rmvb", "iso")) return Choice(PlayerSettings.ENGINE_MPV, tr("Container %s").format(m.container?.uppercase()))
        return Choice(PlayerSettings.ENGINE_MEDIA3, tr("Fernseher kann alles selbst"))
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
class MpvEngine(private val context: Context, passthrough: Boolean, private val hwVideo: Boolean = true) : VideoEngine {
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
    }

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
            // Puffer: groß genug für 4K-Remux, aber nicht zu viel für Boxen mit 2 GB RAM
            setOptionString("demuxer-max-bytes", "${96 * 1024 * 1024}")
            setOptionString("demuxer-max-back-bytes", "${16 * 1024 * 1024}")
            setOptionString("demuxer-readahead-secs", "20")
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
        mpv.setPropertyString("start", if (startMs > 0) "%.3f".format(Locale.US, startMs / 1000.0) else "none")
        mpv.command(arrayOf("loadfile", url))
        mpv.setPropertyBoolean("pause", false)
        loaded = true; loadedAt = System.currentTimeMillis()
    }

    override fun play() { cPause = false; async { mpv.setPropertyBoolean("pause", false) } }
    override fun pause() { cPause = true; async { mpv.setPropertyBoolean("pause", true) } }
    override fun seekTo(ms: Long) {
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
            val want = if (id == null && hwVideo) "mediacodec_embed" else "gpu"
            if (want != vo) {
                vo = want
                mpv.setPropertyString("hwdec", hwdecFor(want))
                if (surfaceReady) mpv.setPropertyString("vo", want)
            }
        }
        mpv.setPropertyString(if (kind == TrackKind.Audio) "aid" else "sid", id ?: "no")
    }

    /** Ton klemmt (z. B. Durchreichen klappt am Ausgang nicht): auf normale Tonausgabe umstellen. */
    fun audioFallback() {
        if (released) return
        runCatching {
            mpv.setPropertyString("audio-spdif", "")
            mpv.command(arrayOf("ao-reload"))
            positionMs.takeIf { it > 0 }?.let { seekTo(it) }
        }
    }

    override fun release() {
        if (released) return
        released = true
        // Im Hintergrund beenden, erst wenn keine Abfrage mehr läuft (Sperre) – hängt mpv am Netz, wartet nicht die Oberfläche
        cmd.shutdownNow()
        Thread({
            synchronized(lock) {
                runCatching { mpv.command(arrayOf("stop")) }
                runCatching { mpv.setPropertyString("vo", "null"); mpv.detachSurface() }
                runCatching { mpv.destroy() }
            }
        }, "mpv-release").start()
    }
}

// ------------------------------------------------------------------------------------------- Media3

/** Googles Player (ExoPlayer/Media3) mit den Decodern des Geräts; Ton-Durchreichen entscheidet Android selbst. */
@OptIn(UnstableApi::class)
class Media3Engine(context: Context, output: String = "auto") : VideoEngine {
    override val label = "Android"
    private val player: ExoPlayer = ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setEnableDecoderFallback(true),
    ).build().apply {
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

    init {
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onBandwidthEstimate(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                synchronized(samples) { samples.addLast(android.os.SystemClock.elapsedRealtime() to totalBytesLoaded) }
            }
        })
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = e.errorCodeName }
            override fun onPlaybackStateChanged(state: Int) { ended = state == Player.STATE_ENDED }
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
        val item = MediaItem.Builder().setUri(url).apply { if (url.contains(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        player.setMediaItem(item, startMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = true
    }

    override fun play() { if (!released) player.playWhenReady = true }
    override fun pause() { if (!released) player.playWhenReady = false }
    override fun seekTo(ms: Long) { if (!released) player.seekTo(ms.coerceAtLeast(0)) }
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
                    normLang(f.language), f.selectionFlags and C.SELECTION_FLAG_FORCED != 0)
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
    }

    override fun release() { if (!released) { lastPos = player.currentPosition; released = true; player.release() } }
}
