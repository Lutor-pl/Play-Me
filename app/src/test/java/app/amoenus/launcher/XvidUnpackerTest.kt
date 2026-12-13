package app.amoenus.launcher

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.avi.AviExtractor
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile

/** Liest eine echte AVI (Pfad in XVID_FILE) mit dem Zeitkorrektur-Leser und schreibt die Video-Samples als CSV. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class XvidUnpackerTest {
    @Test
    fun dumpSamples() {
        val path = System.getenv("XVID_FILE") ?: "/tmp/xvid/01.avi"
        assumeTrue(File(path).exists())
        val raf = RandomAccessFile(path, "r")
        val reader = object : DataReader {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val n = raf.read(buffer, offset, length); return if (n < 0) C.RESULT_END_OF_INPUT else n
            }
        }
        val lines = StringBuilder()
        val sink = object : TrackOutput {
            override fun format(format: Format) {}
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val b = ByteArray(length); val n = input.read(b, 0, length); return n
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) { data.skipBytes(length) }
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                lines.append(timeUs).append(',').append(size).append(',').append(flags).append('\n')
            }
        }
        val audio = object : TrackOutput {
            override fun format(format: Format) {}
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val b = ByteArray(length); return input.read(b, 0, length)
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) { data.skipBytes(length) }
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {}
        }
        val raw = System.getenv("XVID_RAW") == "1"
        val ex: Extractor = if (raw) AviExtractor(0, SubtitleParser.Factory.UNSUPPORTED)
            else XvidUnpacker.Wrapped(AviExtractor(0, SubtitleParser.Factory.UNSUPPORTED), System.getenv("XVID_CSD") == "1")
        ex.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int) = if (type == C.TRACK_TYPE_VIDEO) sink else audio
            override fun endTracks() {}
            override fun seekMap(seekMap: SeekMap) {}
        })
        var pos = 0L
        raf.seek(0)
        var input = DefaultExtractorInput(reader, 0, raf.length())
        val holder = PositionHolder()
        while (true) {
            val r = ex.read(input, holder)
            if (r == Extractor.RESULT_END_OF_INPUT) break
            if (r == Extractor.RESULT_SEEK) { pos = holder.position; raf.seek(pos); input = DefaultExtractorInput(reader, pos, raf.length()) }
        }
        File(System.getenv("XVID_OUT") ?: "/tmp/xvid/out.csv").writeText(lines.toString())
    }
}
