// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.avi.AviExtractor
import androidx.media3.extractor.text.SubtitleParser

/**
 * AVI mit Xvid/DivX für den Android-Player – wie die Plex-App (Media3 + FFmpeg).
 *
 * AVI speichert nur die Dekodier-Reihenfolge. Bei Xvid mit B-Bildern (I P B P B …) gibt Media3 jedem Bild die Zeit
 * seines Platzes in der Datei. Der Chip gibt die Bilder aber in Anzeige-Reihenfolge aus (B vor P) – die P-Bilder haben
 * dann eine ältere Zeit als das B-Bild davor, und der Android-Player wirft sie als „zu spät“ weg (halbe Bildrate).
 *
 * Hier bekommt jedes Bild seine Anzeigezeit wie bei FFmpeg: B-Bilder behalten ihre Zeit, I- und P-Bilder bekommen die
 * Zeit des nächsten I-/P-Bildes. Dafür wird ein I-/P-Bild samt folgender B-Bilder kurz zurückgehalten.
 * Doppelpakete („packed bitstream“: zwei Bilder in einem Paket, danach ein leerer Platzhalter) werden dabei getrennt.
 */
@UnstableApi
object XvidUnpacker {
    /** Nur für AVI: eigener Leser mit Zeitkorrektur; csd = Kopfdaten (VOL) als csd-0 an den Decoder. */
    fun factory(csd: Boolean, reorder: Boolean = true) =
        ExtractorsFactory { arrayOf(Wrapped(AviExtractor(0, SubtitleParser.Factory.UNSUPPORTED), csd, reorder)) }

    class Wrapped(private val inner: Extractor, private val csd: Boolean = false, private val reorder: Boolean = true) : Extractor {
        private val tracks = mutableListOf<Reorder>()
        override fun sniff(input: ExtractorInput) = inner.sniff(input)
        override fun init(output: ExtractorOutput) {
            inner.init(object : ExtractorOutput {
                override fun track(id: Int, type: Int): TrackOutput {
                    val t = output.track(id, type)
                    return if (type == C.TRACK_TYPE_VIDEO) Reorder(t, csd, reorder).also { tracks += it } else t
                }
                override fun endTracks() = output.endTracks()
                override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
            })
        }
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            val r = inner.read(input, seekPosition)
            if (r == Extractor.RESULT_END_OF_INPUT) tracks.forEach { it.flushEnd() }
            return r
        }
        override fun seek(position: Long, timeUs: Long) { tracks.forEach { it.reset() }; inner.seek(position, timeUs) }
        override fun release() = inner.release()
    }

    private class Frame(val data: ByteArray, val dtsUs: Long, val flags: Int, val type: Int)

    class Reorder(private val out: TrackOutput, private val csd: Boolean = false, private val reorder: Boolean = true) : TrackOutput {
        private var active = false
        private var buf = ByteArray(256 * 1024)
        private var len = 0
        /** Abstand zweier Bilder (aus den Zeiten der Datei, z. B. 40 ms bei 25 fps). */
        private var frameUs = 40_000L
        private var lastDts = C.TIME_UNSET
        /** Zurückgehaltenes I-/P-Bild und die B-Bilder danach (in Dekodier-Reihenfolge). */
        private var ref: Frame? = null
        private val bs = ArrayList<Frame>()
        /** Zweites Bild eines Doppelpakets – kommt an die Stelle des folgenden Platzhalters. */
        private var packed: ByteArray? = null

        fun reset() { len = 0; ref = null; bs.clear(); packed = null; lastDts = C.TIME_UNSET; logged = 30; TestLog.i { "Zeitkorrektur: Sprung" } }

        fun flushEnd() {
            val r = ref ?: return
            emitGroup(r.dtsUs + frameUs * (bs.size + 1))
        }

        /** Für das Protokoll: die ersten Bilder mit Art und Zeiten. */
        private var logged = 0
        private var count = 0L

        /** Mit Kopfdaten: Format erst weitergeben, wenn der VOL-Header aus dem ersten Bild bekannt ist. */
        private var heldFormat: Format? = null

        override fun format(format: Format) {
            val mp4v = format.sampleMimeType == MimeTypes.VIDEO_MP4V
            active = mp4v && reorder
            // Farbraum setzt nicht mehr der Leser: BT.601 wurde hier zur PAL-Kennung (625) und wirkte auf dem Philips übersättigt.
            // Die Kennung gibt jetzt XvidRenderers vor (BT.601 525 wie Plex und mpv).
            val f = format
            TestLog.i { "Zeitkorrektur: Format ${format.sampleMimeType} → ${if (active) "aktiv" else "aus"}, Farbraum ${f.colorInfo}" }
            if (active && csd && f.initializationData.isEmpty()) heldFormat = f else out.format(f)
        }

        /** Kopfdaten (alles vor dem ersten Bild: VOS/VO/VOL) als csd-0 nachreichen. */
        private fun releaseFormat(sample: ByteArray, firstVop: Int) {
            val f = heldFormat ?: return
            heldFormat = null
            val header = if (firstVop > 0) sample.copyOfRange(0, firstVop) else null
            TestLog.i { "Kopfdaten: ${header?.size ?: 0} B ${header?.take(16)?.joinToString(" ") { "%02x".format(it) } ?: "-"}" }
            out.format(if (header != null) f.buildUpon().setInitializationData(listOf(header)).build() else f)
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            if (!active) return out.sampleData(input, length, allowEndOfInput, sampleDataPart)
            grow(len + length)
            val n = input.read(buf, len, length)
            if (n == C.RESULT_END_OF_INPUT) { if (allowEndOfInput) return C.RESULT_END_OF_INPUT; throw java.io.EOFException() }
            len += n
            return n
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (!active) { out.sampleData(data, length, sampleDataPart); return }
            grow(len + length)
            data.readBytes(buf, len, length)
            len += length
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            if (!active || offset != 0 || size > len) {
                // Unerwartet: alles Zurückgehaltene ausgeben und unverändert weiterreichen
                if (active) { flushEnd(); passthrough(timeUs, flags, size, offset, cryptoData) }
                else out.sampleMetadata(timeUs, flags, size, offset, cryptoData)
                return
            }
            val sample = buf.copyOfRange(0, size)
            System.arraycopy(buf, size, buf, 0, len - size); len -= size
            if (lastDts != C.TIME_UNSET && timeUs > lastDts) frameUs = timeUs - lastDts
            lastDts = timeUs

            val vops = vopStarts(sample)
            if (heldFormat != null) releaseFormat(sample, vops.firstOrNull() ?: 0)
            val held = packed
            if (held != null) {
                packed = null
                // Platzhalter nach einem Doppelpaket: hier das zurückgehaltene zweite Bild einsetzen
                add(Frame(held, timeUs, 0, vopType(held, 0)))
                if (vops.size == 1 && sample.size <= NVOP_MAX) return
            }
            if (vops.size >= 2) {
                add(Frame(sample.copyOfRange(0, vops[1]), timeUs, flags, vopType(sample, vops[0])))
                packed = sample.copyOfRange(vops[1], sample.size)
            } else add(Frame(sample, timeUs, flags, if (vops.isEmpty()) TYPE_P else vopType(sample, vops[0])))
        }

        /** I-/P-Bild schließt die vorige Gruppe ab (deren Anzeigezeit = diese Zeit); B-Bilder warten mit. */
        private fun add(f: Frame) {
            if (f.type == TYPE_B) {
                if (ref == null) emit(f, f.dtsUs) else bs += f
                return
            }
            if (ref != null) emitGroup(f.dtsUs)
            ref = f
        }

        private fun emitGroup(refPtsUs: Long) {
            val r = ref ?: return
            emit(r, refPtsUs)
            bs.forEach { emit(it, it.dtsUs) }
            ref = null; bs.clear()
        }

        private fun emit(f: Frame, ptsUs: Long) {
            count++
            if (logged < 40) { logged++; TestLog.i { "Zeitkorrektur #$count ${"IPBS"[f.type]} dts=${f.dtsUs / 1000}ms → pts=${ptsUs / 1000}ms ${f.data.size} B" } }
            else if (count % 1000 == 0L) TestLog.i { "Zeitkorrektur: $count Bilder weitergegeben" }
            out.sampleData(ParsableByteArray(f.data), f.data.size, TrackOutput.SAMPLE_DATA_PART_MAIN)
            out.sampleMetadata(ptsUs, f.flags, f.data.size, 0, null)
        }

        private fun passthrough(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            out.sampleData(ParsableByteArray(buf.copyOfRange(0, len)), len, TrackOutput.SAMPLE_DATA_PART_MAIN)
            len = 0
            out.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        }

        private fun grow(need: Int) { if (need > buf.size) buf = buf.copyOf(maxOf(need, buf.size * 2)) }

        /** Bildart nach dem VOP-Startcode: 0 = I, 1 = P, 2 = B, 3 = S (GMC, wird wie P behandelt). */
        private fun vopType(b: ByteArray, start: Int): Int =
            if (start + 4 < b.size) ((b[start + 4].toInt() and 0xFF) shr 6).let { if (it == 3) TYPE_P else it } else TYPE_P

        /** Anfänge der Bilder (VOP-Startcode 00 00 01 B6). */
        private fun vopStarts(b: ByteArray): List<Int> {
            val r = ArrayList<Int>(2)
            var i = 0
            while (i + 3 < b.size) {
                if (b[i].toInt() == 0 && b[i + 1].toInt() == 0 && b[i + 2].toInt() == 1 && (b[i + 3].toInt() and 0xFF) == 0xB6) { r += i; i += 4 }
                else i++
            }
            return r
        }

        private companion object {
            const val NVOP_MAX = 20
            const val TYPE_P = 1
            const val TYPE_B = 2
        }
    }
}
