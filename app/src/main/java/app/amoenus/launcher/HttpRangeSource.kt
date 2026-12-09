// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.media.MediaDataSource
import java.net.HttpURLConnection
import java.net.URL

/**
 * Datei über HTTP mit Range-Anfragen lesen, in Blöcken mit kleinem Zwischenspeicher.
 * Wichtig für Androids MediaExtractor: Mit einer gewöhnlichen http-Adresse hält er MKV-Dateien für einen
 * Live-Stream und springt gar nicht (bleibt immer am Anfang – Vorschaubilder zeigten nur das Studio-Logo).
 * Über diese Quelle kennt er Größe und darf frei springen.
 */
class HttpRangeSource(private val url: String) : MediaDataSource() {
    private val block = 512 * 1024
    private val cache = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, ByteArray>?) = size > 24  // höchstens 12 MB
    }
    private val length: Long by lazy {
        runCatching {
            (URL(url).openConnection() as HttpURLConnection).run {
                requestMethod = "GET"; setRequestProperty("Range", "bytes=0-0"); connectTimeout = 8000; readTimeout = 8000
                try {
                    // „Content-Range: bytes 0-0/12345“
                    getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: contentLengthLong
                } finally { disconnect() }
            }
        }.getOrDefault(-1L)
    }

    override fun getSize(): Long = length

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (length in 0..position) return -1
        var done = 0
        var pos = position
        while (done < size) {
            if (length in 0..pos) break
            val idx = pos / block
            val data = cache[idx] ?: fetch(idx)?.also { cache[idx] = it } ?: break
            val inBlock = (pos - idx * block).toInt()
            if (inBlock >= data.size) break
            val n = minOf(size - done, data.size - inBlock)
            System.arraycopy(data, inBlock, buffer, offset + done, n)
            done += n; pos += n
        }
        return if (done == 0) -1 else done
    }

    private fun fetch(idx: Long): ByteArray? = runCatching {
        val start = idx * block
        val end = if (length > 0) minOf(start + block, length) - 1 else start + block - 1
        (URL(url).openConnection() as HttpURLConnection).run {
            setRequestProperty("Range", "bytes=$start-$end"); connectTimeout = 8000; readTimeout = 15000
            try { inputStream.use { it.readBytes() } } finally { disconnect() }
        }
    }.getOrNull()

    override fun close() { synchronized(this) { cache.clear() } }
}
