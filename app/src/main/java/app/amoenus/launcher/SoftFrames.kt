// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat

/**
 * Einzelbilder mit Androids Software-Decoder (c2.android… / OMX.google…) holen – am Videochip vorbei.
 * Androids MediaMetadataRetriever nimmt auf manchen Fernsehern (Philips/MediaTek) den Videochip und liefert nur Schwarz;
 * so machen es Kodi und VLC: zum Vollbild vor der Stelle springen, genau dieses eine Bild per Prozessor entschlüsseln.
 * Blockiert – nur im Hintergrund aufrufen; immer nur eins gleichzeitig.
 */
object SoftFrames {
    private val lock = Any()
    private const val TAG = "PlayMeThumb"
    private val works = HashMap<String, String>()
    private val broken = HashSet<String>()

    /** [atFraction]: statt fester Zeiten die Stelle bei diesem Anteil der Laufzeit nehmen (mindestens Minute 5), wenn die Dauer bekannt ist. */
    fun grab(context: Context, url: String, timesMs: List<Long>, width: Int = 960, stopAfterFirst: Boolean = true,
             atFraction: Double? = null, onFrame: (Int, Bitmap) -> Unit): Int = synchronized(lock) {
        // Während ein Film läuft, nichts nebenbei entschlüsseln; nach dem Beenden kurz warten, bis der Player zu ist
        var waited = 0
        while (MediaProcess.players > 0 && waited < 50) { Thread.sleep(200); waited++ }
        if (MediaProcess.players > 0) return 0
        // Erst Software-Decoder; scheitert der (z. B. HEVC mit 10 Bit), den Videochip – aber ins Speicherbild, nicht auf den Bildschirm
        // Datei nur einmal öffnen (über die Freigabe kostet das Zeit) und für alle Decoder-Versuche verwenden
        val ex = MediaExtractor()
        val tOpen = System.currentTimeMillis()
        try {
            if (url.startsWith("http")) ex.setDataSource(HttpRangeSource(url)) else ex.setDataSource(url)
        } catch (e: Throwable) { android.util.Log.i(TAG, "soft: öffnen fehlgeschlagen $e"); ex.release(); return 0 }
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?: run { android.util.Log.i(TAG, "soft: keine Videospur"); ex.release(); return 0 }
        val mime = ex.getTrackFormat(track).getString(MediaFormat.KEY_MIME)!!
        ex.selectTrack(track)
        val dar = displayAspect(ex, track, mime)
        if (dar != null) android.util.Log.i(TAG, "soft: Seitenverhältnis %.3f".format(dar))
        var times = timesMs
        if (atFraction != null) {
            val durUs = runCatching { ex.getTrackFormat(track).getLong(MediaFormat.KEY_DURATION) }.getOrNull() ?: 0L
            if (durUs > 0) {
                val at = (durUs / 1000 * atFraction).toLong().coerceAtLeast(5 * 60_000L).coerceAtMost(durUs / 1000 / 2)
                times = (0 until timesMs.size).map { at + it * 5_000L }
            }
        }
        android.util.Log.i(TAG, "soft: geöffnet in ${System.currentTimeMillis() - tOpen}ms ($mime)")
        try {
        // Den Decoder, der für diesen Typ zuletzt ging, gleich nehmen; die, die scheiterten, überspringen
        val list = decoders(mime).filterNot { "$mime|$it" in broken }.sortedByDescending { it == works[mime] }
        for (name in list) {
            val r = tryDecoder(name, ex, track, times, width, stopAfterFirst, dar, onFrame)
            if (r >= 0) { if (r > 0) works[mime] = name; return r }
            if (works[mime] != name) broken += "$mime|$name"
        }
        } finally { runCatching { ex.release() } }
        0
    }

    /** Ergebnis: Zahl der Bilder, oder -1 wenn dieser Decoder nicht kann (dann den nächsten probieren). */
    private fun tryDecoder(name: String, ex: MediaExtractor, track: Int, timesMs: List<Long>, width: Int, stopAfterFirst: Boolean,
                           dar: Double?, onFrame: (Int, Bitmap) -> Unit): Int {
        var codec: MediaCodec? = null
        var count = 0
        var allFlat = true
        try {
            val fmt = ex.getTrackFormat(track)
            val avc = fmt.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
            val tmp = java.nio.ByteBuffer.allocate(8 shl 20)
            val c = MediaCodec.createByCodecName(name).also { codec = it }
            runCatching {
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                c.configure(fmt, null, null, 0)
            }.onFailure {
                android.util.Log.i(TAG, "soft configure flexible failed ($it), ohne Farbformat")
                c.reset(); fmt.removeKey(MediaFormat.KEY_COLOR_FORMAT); c.configure(fmt, null, null, 0)
            }
            c.start()
            val info = MediaCodec.BufferInfo()
            for ((i, t) in timesMs.withIndex()) {
                val t0 = System.currentTimeMillis()
                ex.seekTo(t * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val tSeek = System.currentTimeMillis() - t0
                android.util.Log.i(TAG, "soft seek ${t / 1000}s -> ${ex.sampleTime / 1_000_000}s")
                var tFirst = -1L
                var bmp: Bitmap? = null
                var frames = 0
                var skipped = 0
                // Genau ein Vollbild (Keyframe) einspeisen und gleich „Ende“ melden – dann gibt der Decoder das Bild sofort
                // heraus, statt auf weitere Bilder zu warten (Blu-rays halten sonst viele Bilder zurück). Ist es dunkel,
                // das nächste Vollbild nehmen (höchstens 6).
                while (frames < 6 && System.currentTimeMillis() - t0 < 6000) {
                    // Nächster Versuch: nicht durch die Datei weiterlesen (bei 4K viele MB über die Freigabe),
                    // sondern über das Inhaltsverzeichnis weiter springen
                    // (Beim zweiten Versuch dasselbe Vollbild noch mal – das erste Bild nach dem Start ist bei manchen Decodern leer.)
                    if (frames > 0) ex.seekTo((t + (frames - 1) * 45_000L) * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)  // Abspann überspringen: je 45 s weiter
                    while (ex.sampleTime >= 0 && (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) == 0) { if (!ex.advance()) break }
                    if (ex.sampleTime < 0) break
                    // H.264 (Blu-ray): als Vollbild markierte Bilder sind oft kein IDR – der Software-Decoder liefert daraus
                    // nur eine graue Fläche. Darum nur kurz ins Bild schauen und bis zu 10-mal 4 s weiterspringen, bis ein IDR kommt.
                    if (avc) {
                        var jumps = 0
                        while (jumps < 10) {
                            tmp.clear(); val n = ex.readSampleData(tmp, 0)
                            if (n <= 0 || isAvcIdr(tmp, n)) break
                            jumps++; skipped++
                            ex.seekTo(ex.sampleTime + 4_000_000L, MediaExtractor.SEEK_TO_NEXT_SYNC)
                            if (ex.sampleTime < 0) break
                        }
                        if (ex.sampleTime < 0) break
                    }
                    var fed = false; var eos = false
                    var got: Bitmap? = null
                    val tf = System.currentTimeMillis()
                    while (System.currentTimeMillis() - tf < 3000) {
                        if (!eos) {
                            val ii = c.dequeueInputBuffer(10_000)
                            if (ii >= 0) {
                                if (!fed) {
                                    val n = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                                    c.queueInputBuffer(ii, 0, maxOf(n, 0), ex.sampleTime.coerceAtLeast(0), 0)
                                    ex.advance(); fed = true
                                } else { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eos = true }
                            }
                        }
                        val oi = c.dequeueOutputBuffer(info, 10_000)
                        if (oi >= 0) {
                            if (info.size > 0 && got == null) {
                                if (tFirst < 0) tFirst = System.currentTimeMillis() - t0
                                got = runCatching { c.getOutputImage(oi)?.use { toBitmap(it, width, dar) } }
                                    .onFailure { android.util.Log.w(TAG, "soft image: $it") }.getOrNull()
                            }
                            c.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                    c.flush()
                    frames++
                    if (got != null) { bmp = got; if (!LocalProgress.isDarkFrame(got)) break }
                }
                val dark = bmp?.let { LocalProgress.isDarkFrame(it) }
                android.util.Log.i(TAG, "soft $name at ${t / 1000}s: ${if (bmp == null) "kein Bild" else if (dark == true) "dunkel" else "ok"} nach $frames Bildern in ${System.currentTimeMillis() - t0}ms (Sprung ${tSeek}ms, erstes Bild ${tFirst}ms, ohne IDR übersprungen $skipped)")
                if (bmp == null) return if (count == 0 && i == 0) -1 else count
                if (dark == false) { allFlat = false; onFrame(i, bmp); count++; if (stopAfterFirst) break }
                // Liefert ein Decoder nur Flächen (z. B. der Videochip bei H.264: Bild im eigenen Format), den nächsten nehmen
                if (i == 0 && frames >= 6 && allFlat) return -1
            }
        } catch (e: Throwable) {
            android.util.Log.w(TAG, "soft $name failed: $e")
            return if (count == 0) -1 else count
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
        }
        return count
    }

    /** Decoder für den Videotyp: Videochip zuerst, dann Software (ohne „secure“, die gehen nicht ins Speicherbild). */
    private fun decoders(mime: String): List<String> {
        val all = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            .filter { ci -> !ci.isEncoder && ci.supportedTypes.any { it.equals(mime, true) } && !ci.name.endsWith(".secure") }
            .map { it.name }.distinct()
        fun soft(n: String) = n.startsWith("c2.android.") || n.startsWith("OMX.google.") || n.contains(".sw.", true)
        // Videochip zuerst (ins Speicherbild – schnell und kommt mit Blu-ray-Vollbildern ohne IDR zurecht),
        // Software als Ersatz, falls der Chip kein lesbares Bild liefert
        // Bei H.264 liefert der Chip nur unlesbare Flächen → dort Software zuerst; bei HEVC (oft 10 Bit) den Chip zuerst
        return if (mime == MediaFormat.MIMETYPE_VIDEO_AVC) all.filter(::soft) + all.filterNot(::soft)
        else all.filterNot(::soft) + all.filter(::soft)
    }

    /** Enthält das H.264-Bild ein IDR (NAL-Typ 5)? Versteht Startcodes und 4-Byte-Längen. */
    private fun isAvcIdr(b: java.nio.ByteBuffer, n: Int): Boolean {
        fun type(i: Int) = b.get(i).toInt() and 0x1F
        val annexB = n > 4 && b.get(0).toInt() == 0 && b.get(1).toInt() == 0 && (b.get(2).toInt() == 1 || (b.get(2).toInt() == 0 && b.get(3).toInt() == 1))
        if (annexB) {
            var i = 0
            while (i + 3 < n) {
                if (b.get(i).toInt() == 0 && b.get(i + 1).toInt() == 0 && b.get(i + 2).toInt() == 1) {
                    val t = type(i + 3); if (t == 5) return true; if (t == 1) return false; i += 3
                } else i++
            }
            return false
        }
        var i = 0
        while (i + 4 < n) {
            val len = ((b.get(i).toInt() and 0xFF) shl 24) or ((b.get(i + 1).toInt() and 0xFF) shl 16) or
                ((b.get(i + 2).toInt() and 0xFF) shl 8) or (b.get(i + 3).toInt() and 0xFF)
            if (len <= 0) return false
            val t = type(i + 4); if (t == 5) return true; if (t == 1) return false
            i += 4 + len
        }
        return false
    }

    /** YUV-Bild (8 oder 10 Bit) verkleinert in ein Bitmap umrechnen. */
    /**
     * Anzeige-Seitenverhältnis (Breite/Höhe), wenn die Bildpunkte nicht quadratisch sind (DVD-Rips 720x576 / 720x480).
     * Quellen: Pixel-Verhältnis aus dem Format, Anzeigegröße aus MKV, oder der MPEG-2-Sequenzkopf. null = quadratisch.
     */
    private fun displayAspect(ex: MediaExtractor, track: Int, mime: String): Double? {
        val f = ex.getTrackFormat(track)
        fun int(k: String) = runCatching { if (f.containsKey(k)) f.getInteger(k) else 0 }.getOrDefault(0)
        val w = int(MediaFormat.KEY_WIDTH); val h = int(MediaFormat.KEY_HEIGHT)
        if (w <= 0 || h <= 0) return null
        val sarW = int("sar-width"); val sarH = int("sar-height")
        if (sarW > 0 && sarH > 0 && sarW != sarH) return w.toDouble() * sarW / (h.toDouble() * sarH)
        val dw = int("display-width"); val dh = int("display-height")
        if (dw > 0 && dh > 0 && (dw != w || dh != h)) return dw.toDouble() / dh
        if (mime == MediaFormat.MIMETYPE_VIDEO_MPEG2) {
            // Sequenzkopf 00 00 01 B3: 12 Bit Breite, 12 Bit Höhe, 4 Bit Seitenverhältnis (2 = 4:3, 3 = 16:9, 4 = 2,21:1)
            val buf = java.nio.ByteBuffer.allocate(1 shl 20)
            val n = runCatching { ex.readSampleData(buf, 0) }.getOrDefault(-1)
            for (i in 0 until n - 8) {
                if (buf.get(i).toInt() == 0 && buf.get(i + 1).toInt() == 0 && buf.get(i + 2).toInt() == 1 && (buf.get(i + 3).toInt() and 0xFF) == 0xB3) {
                    return when ((buf.get(i + 7).toInt() and 0xF0) shr 4) { 2 -> 4.0 / 3; 3 -> 16.0 / 9; 4 -> 2.21; else -> null }
                }
            }
        }
        return null
    }

    private fun toBitmap(img: android.media.Image, width: Int, dar: Double? = null): Bitmap {
        val crop = img.cropRect
        val sw = crop.width(); val sh = crop.height()
        val hi = if (img.format == 0x36 /* YCBCR_P010 */) 1 else 0  // bei 10 Bit das obere Byte nehmen
        val (yP, uP, vP) = img.planes.let { Triple(it[0], it[1], it[2]) }
        val yB = yP.buffer; val uB = uP.buffer; val vB = vP.buffer
        fun luma(x: Int, y: Int) = (yB.get((crop.top + y) * yP.rowStride + (crop.left + x) * yP.pixelStride + hi).toInt() and 0xFF) - 16
        // Eingebrannte schwarze Balken finden (Kinoformat auf DVD, 4:3 mit Seitenbalken): eine Zeile/Spalte zählt als Balken,
        // wenn sie durchgehend fast schwarz ist. Höchstens 25 % pro Seite, damit dunkle Szenen nicht zerschnitten werden.
        fun blackRow(y: Int): Boolean { var sum = 0; var n = 0; var x = 0
            while (x < sw) { val l = luma(x, y); if (l > 28) return false; sum += l; n++; x += 8 }; return sum <= n * 10 }
        fun blackCol(x: Int, y0: Int, y1: Int): Boolean { var sum = 0; var n = 0; var y = y0
            while (y < y1) { val l = luma(x, y); if (l > 28) return false; sum += l; n++; y += 8 }; return sum <= n * 10 }
        var top = 0; var bot = sh
        while (top < sh / 4 && blackRow(top)) top += 2
        while (bot > sh * 3 / 4 && blackRow(bot - 1)) bot -= 2
        var left = 0; var right = sw
        while (left < sw / 4 && blackCol(left, top, bot)) left += 2
        while (right > sw * 3 / 4 && blackCol(right - 1, top, bot)) right -= 2
        // Danach mittig auf 16:9 zuschneiden (Anzeige-Seitenverhältnis beachten)
        val pxAspect = (dar ?: (sw.toDouble() / sh)) * sh / sw   // Breite eines Bildpunkts im Verhältnis zur Höhe
        var rw = (right - left).toDouble(); var rh = (bot - top).toDouble()
        val a = rw * pxAspect / rh
        val target = 16.0 / 9
        if (a > target) { val nw = rw * target / a; left += ((rw - nw) / 2).toInt(); rw = nw }
        else if (a < target) { val nh = rh * a / target; top += ((rh - nh) / 2).toInt(); rh = nh }
        val cw = rw.toInt().coerceAtLeast(1); val ch = rh.toInt().coerceAtLeast(1)
        val w = minOf(width, maxOf(cw, (ch * target).toInt())); val h = (w / target).toInt().coerceAtLeast(1)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val sy = crop.top + top + y * ch / h
            for (x in 0 until w) {
                val sx = crop.left + left + x * cw / w
                val yy = (yB.get(sy * yP.rowStride + sx * yP.pixelStride + hi).toInt() and 0xFF) - 16
                val cu = (uB.get((sy / 2) * uP.rowStride + (sx / 2) * uP.pixelStride + hi).toInt() and 0xFF) - 128
                val cv = (vB.get((sy / 2) * vP.rowStride + (sx / 2) * vP.pixelStride + hi).toInt() and 0xFF) - 128
                val yc = 298 * yy
                val r = ((yc + 409 * cv + 128) shr 8).coerceIn(0, 255)
                val g = ((yc - 100 * cu - 208 * cv + 128) shr 8).coerceIn(0, 255)
                val b = ((yc + 516 * cu + 128) shr 8).coerceIn(0, 255)
                px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
