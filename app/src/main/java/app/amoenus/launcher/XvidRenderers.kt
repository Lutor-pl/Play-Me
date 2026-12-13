// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.nio.ByteBuffer

/**
 * Renderer für Xvid/AVI im Android-Player.
 *
 * Der MediaTek-Chip im Philips gibt bei Xvid mit B-Bildern je zwei Bildern dieselbe Zeit zurück (…240, 240, 320, 320 …).
 * Der Android-Player zeigt dann nur eines davon – halbe Bildrate. Abhilfe:
 * - repair: Bekommt ein Bild dieselbe (oder eine ältere) Zeit wie das vorige, wird es ein Bild später gezeigt.
 * - clock: Bilder strikt im Takt der Datei (erste Zeit + n × Bilddauer), wie mpv mit correct-pts=no.
 * Protokolliert die Zeiten, die der Chip zurückgibt (Tag AmoenusTest).
 */
@UnstableApi
class XvidRenderers(context: Context, private val clock: Boolean, private val repair: Boolean, preferSoftware: Boolean = false,
                    private val match: Boolean = false) :
    DefaultRenderersFactory(context) {
    init {
        // „Software mit Android-Player“: den Software-Decoder von Android (c2.android.…) vor den Chip stellen
        if (preferSoftware) setMediaCodecSelector { mime, secure, tunneling ->
            androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).sortedBy { if (it.softwareOnly) 0 else 1 }
        }
    }

    companion object {
        /** Letzte gemessene Abweichung der gezeigten Bildzeit von der Datei (ms), für die Testanzeige. */
        @Volatile var offsetMs: Long? = null
        /** Wie oft sich der Chip seit Start des Players verzählt hat, und um wie viel zuletzt (ms). */
        @Volatile var shiftCount = 0
        @Volatile var shiftMs: Long? = null
    }

    override fun buildVideoRenderers(context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
                                     enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
                                     allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>) {
        out += Fixing(context, mediaCodecSelector, allowedVideoJoiningTimeMs, enableDecoderFallback, eventHandler, eventListener, clock, repair, match)
    }

    private class Fixing(context: Context, selector: MediaCodecSelector, joiningMs: Long, fallback: Boolean,
                         handler: Handler, listener: VideoRendererEventListener, private val clock: Boolean, private val repair: Boolean,
                         private val match: Boolean) :
        MediaCodecVideoRenderer(context, selector, joiningMs, fallback, handler, listener, 50) {
        private var n = 0
        private var lastIn = Long.MIN_VALUE
        /** Bilddauer: kleinster Abstand zweier aufeinanderfolgender Eingangszeiten (z. B. 40 ms bei 25 fps). */
        private var frameUs = 0L
        private var lastOut = Long.MIN_VALUE
        private var baseUs = Long.MIN_VALUE
        private var outCount = 0L
        /** Dasselbe Bild kann mehrmals angeboten werden, bis es an der Reihe ist – dann dieselbe Zeit behalten. */
        private var pendingIndex = -1
        private var pendingPts = 0L
        private var pendingFixed = false
        private var repaired = 0L
        private var shown = 0L

        override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
            super.onQueueInputBuffer(buffer)
            val t = buffer.timeUs
            if (lastIn != Long.MIN_VALUE) {
                val d = kotlin.math.abs(t - lastIn)
                if (d in 5_000..200_000 && (frameUs == 0L || d < frameUs)) frameUs = d
            }
            lastIn = t
            inputs.add(t); if (inputs.size > 300) inputs.pollFirst()
            if (inSinceReset++ == 0) { firstInUs = t; TestLog.i { "Chip-Eingang: erstes Bild nach Sprung ${t / 1000}ms" } }
        }

        /** Zeiten, die dem Chip übergeben wurden und noch nicht wieder herausgekommen sind (Zeitabgleich). */
        private val inputs = java.util.TreeSet<Long>()
        private var inSinceReset = 0
        /** Erstes Eingangsbild nach Start/Sprung (immer das Schlüsselbild) und Verzählung des Chips. */
        private var firstInUs = Long.MIN_VALUE
        private var firstOutPending = true
        private var chipShift = 0L
        private var shadowLast = Long.MIN_VALUE
        private var pendingMatched: Long? = null
        // Messung: Abweichung der gezeigten Bildzeit von der echten Zeit aus der Datei
        private var sumDiff = 0L; private var cntDiff = 0; private var minDiff = Long.MAX_VALUE; private var maxDiff = Long.MIN_VALUE
        private var startLogged = false
        private var unmatched = 0

        /** Passende echte Zeit für ein Bild vom Chip: die nächste noch offene Eingangszeit ab [chip] (bzw. nach [after]). */
        private fun take(chip: Long, after: Long, step: Long): Long? {
            // Vom Chip verworfene Bilder: ihre Zeiten liegen weit zurück und kommen nie mehr
            while (inputs.isNotEmpty() && inputs.first() < chip - 3 * step) inputs.pollFirst()
            val lo = if (after == Long.MIN_VALUE) chip - step / 2 else maxOf(after + 1, chip - step / 2)
            val c = inputs.ceiling(lo) ?: return null
            if (c > chip + 3 * step) return null
            inputs.remove(c)
            return c
        }

        private fun measure(shownPts: Long, matched: Long?) {
            if (matched == null) { unmatched++; return }
            val d = shownPts - matched
            sumDiff += d; cntDiff++; if (d < minDiff) minDiff = d; if (d > maxDiff) maxDiff = d
            val mean = sumDiff / cntDiff / 1000
            offsetMs = mean
            if (!startLogged && cntDiff >= 50) {
                startLogged = true
                TestLog.i { "Bildzeit-Abgleich nach Start/Sprung: gezeigte Zeit weicht im Mittel ${mean} ms von der Datei ab " +
                    "(min ${minDiff / 1000}, max ${maxDiff / 1000}, ohne Zuordnung $unmatched) – Modus=${modeName()}" }
                sumDiff = 0; cntDiff = 0; minDiff = Long.MAX_VALUE; maxDiff = Long.MIN_VALUE
            } else if (startLogged && cntDiff >= 250) {
                TestLog.i { "Bildzeit-Abgleich: Mittel ${mean} ms (min ${minDiff / 1000}, max ${maxDiff / 1000}, ohne Zuordnung $unmatched) – Modus=${modeName()}" }
                sumDiff = 0; cntDiff = 0; minDiff = Long.MAX_VALUE; maxDiff = Long.MIN_VALUE
            }
        }
        private val raw get() = !clock && !repair && !match
        private fun modeName() = when { match -> "Zeitabgleich"; clock -> "fester Takt"; repair -> "Reparatur"; else -> "ohne Korrektur" }

        override fun processOutputBuffer(positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?,
                                         bufferIndex: Int, bufferFlags: Int, sampleCount: Int, bufferPresentationTimeUs: Long,
                                         isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format): Boolean {
            val step = if (frameUs > 0) frameUs else 40_000L
            var pts = bufferPresentationTimeUs
            var fixed = false
            var matched: Long?
            if (bufferIndex == pendingIndex) { pts = pendingPts; fixed = pendingFixed; matched = pendingMatched }
            else {
                // Das erste Bild nach Start/Sprung muss das Schlüsselbild sein. Gibt der Chip eine andere Zeit zurück, hat er sich
                // verzählt (Philips: einmal um 8 Bilder = 320 ms → Ton asynchron bis zum nächsten Sprung) → alle Zeiten verschieben
                if (firstOutPending && firstInUs != Long.MIN_VALUE) {
                    firstOutPending = false
                    val off = bufferPresentationTimeUs - firstInUs
                    chipShift = if (off != 0L && kotlin.math.abs(off) < 3_000_000) off else 0L
                    if (off != 0L) {
                        shiftCount++; shiftMs = off / 1000
                        TestLog.e("Chip verzählt: erste Ausgabe ${bufferPresentationTimeUs / 1000}ms statt Schlüsselbild ${firstInUs / 1000}ms → " +
                            if (raw) "${off / 1000} ms erkannt (ohne Korrektur: nicht verschoben)" else "alle Zeiten um ${off / 1000} ms korrigiert")
                    } else shiftMs = 0
                }
                val chip = if (raw) bufferPresentationTimeUs else bufferPresentationTimeUs - chipShift
                pts = chip
                matched = take(chip, shadowLast, step)
                if (matched != null) shadowLast = matched
                if (!isDecodeOnlyBuffer) {
                    if (clock) {
                        if (baseUs == Long.MIN_VALUE) baseUs = chip
                        pts = baseUs + outCount * step
                    } else if (match && matched != null) { pts = matched; fixed = matched != chip }
                    else if ((repair || match) && lastOut != Long.MIN_VALUE && pts <= lastOut) { pts = lastOut + step; fixed = true }
                }
                pendingIndex = bufferIndex; pendingPts = pts; pendingFixed = fixed; pendingMatched = matched
            }
            val handled = super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, sampleCount,
                pts, isDecodeOnlyBuffer, isLastBuffer, format)
            if (handled) pendingIndex = -1
            if (handled && !isDecodeOnlyBuffer) {
                outCount++; lastOut = pts
                measure(pts, matched)
                if (fixed) repaired++
                shown++
                if (shown % 500 == 0L) TestLog.i { "Chip-Ausgabe: $shown Bilder, davon $repaired Zeiten repariert, Bilddauer ${step / 1000} ms" }
            }
            if (n < 60 && handled) {
                n++
                TestLog.i { "Chip-Ausgabe #$n chip=${bufferPresentationTimeUs / 1000}ms → ${pts / 1000}ms position=${positionUs / 1000}ms " +
                    "früh=${(pts - positionUs) / 1000}ms nurDekodieren=$isDecodeOnlyBuffer repariert=$fixed datei=${matched?.div(1000) ?: "-"}ms" }
            }
            return handled
        }

        /**
         * Xvid/MPEG-4 Part 2 hat keine Farbkennung. Ohne Angabe rät der Chip, mit „BT.601“ aus Media3 wird es die PAL-Kennung 625 –
         * beides wirkte auf dem Philips teils übersättigt. Plex und mpv kommen dort mit BT.601 525 (NTSC-Grundfarben) an: genau das vorgeben.
         */
        override fun getMediaFormat(format: Format, codecMimeType: String, codecMaxValues: CodecMaxValues, codecOperatingRate: Float,
                                    deviceNeedsNoPostProcessWorkaround: Boolean, tunnelingAudioSessionId: Int): android.media.MediaFormat {
            val mf = super.getMediaFormat(format, codecMimeType, codecMaxValues, codecOperatingRate, deviceNeedsNoPostProcessWorkaround, tunnelingAudioSessionId)
            if (android.os.Build.VERSION.SDK_INT >= 24 && format.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_MP4V && format.colorInfo == null) {
                // SD (bis 576 Zeilen): BT.601 525 wie Plex/mpv; HD-Xvid (selten): BT.709
                val hd = format.height > 576
                mf.setInteger(android.media.MediaFormat.KEY_COLOR_STANDARD,
                    if (hd) android.media.MediaFormat.COLOR_STANDARD_BT709 else android.media.MediaFormat.COLOR_STANDARD_BT601_NTSC)
                mf.setInteger(android.media.MediaFormat.KEY_COLOR_RANGE, android.media.MediaFormat.COLOR_RANGE_LIMITED)
                mf.setInteger(android.media.MediaFormat.KEY_COLOR_TRANSFER, android.media.MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                TestLog.i { "Farbraum für den Chip: " + (if (hd) "BT.709 (HD-Xvid ${format.height} Zeilen)" else "BT.601 525 (NTSC-Grundfarben, wie Plex)") + " – Xvid ohne Farbkennung" }
            }
            return mf
        }

        override fun onOutputFormatChanged(format: Format, mediaFormat: android.media.MediaFormat?) {
            super.onOutputFormatChanged(format, mediaFormat)
            fun k(n: String) = runCatching { if (mediaFormat?.containsKey(n) == true) mediaFormat.getInteger(n).toString() else "-" }.getOrDefault("-")
            TestLog.i { "Chip-Ausgabe Format: decoder=${codecInfo?.name} software=${codecInfo?.softwareOnly} " +
                "farbe=${k("color-standard")} bereich=${k("color-range")} transfer=${k("color-transfer")} ${format.colorInfo}" }
        }

        override fun onPositionReset(positionUs: Long, joining: Boolean) {
            super.onPositionReset(positionUs, joining)
            baseUs = Long.MIN_VALUE; outCount = 0; lastOut = Long.MIN_VALUE; pendingIndex = -1; n = 30
            inputs.clear(); inSinceReset = 0; firstInUs = Long.MIN_VALUE; firstOutPending = true; chipShift = 0; shadowLast = Long.MIN_VALUE; startLogged = false; unmatched = 0
            sumDiff = 0; cntDiff = 0; minDiff = Long.MAX_VALUE; maxDiff = Long.MIN_VALUE
            TestLog.i { "Chip-Ausgabe: Sprung auf ${positionUs / 1000}ms" }
        }
    }
}
