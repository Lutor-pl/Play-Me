// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Fortschritt von Dateien (Play Me), nur auf diesem Gerät: Stelle, Dauer, gesehen, zuletzt. Dazu ein Standbild der
 * Stelle, an der man aufgehört hat – für „Weiterschauen“. Kennung = Quelle + Pfad der Datei.
 */
/** Bilder aus Dateien auf dem Gerät (Standbilder, Kapitelbilder) – klein geladen, zwischengespeichert. */
object LocalImages : ImageSource {
    private val cache = object : android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    override fun cached(path: String?, w: Int, h: Int): Bitmap? = path?.let { cache.get("$it|$w") }
    override suspend fun load(path: String?, w: Int, h: Int): Bitmap? = path?.let { p ->
        cache.get("$p|$w") ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(p, o)
                var s = 1; while (o.outWidth / (s * 2) >= w) s *= 2
                android.graphics.BitmapFactory.decodeFile(p, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()?.also { cache.put("$p|$w", it) }
        }
    }
}

object LocalProgress {
    data class Entry(val id: String, val pos: Long, val dur: Long, val watched: Boolean, val time: Long)

    private const val MAX = 200
    private fun prefs(c: Context) = c.getSharedPreferences("local_progress", Context.MODE_MULTI_PROCESS)

    fun all(c: Context): List<Entry> = runCatching {
        val a = JSONArray(prefs(c).getString("list", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { Entry(it.getString("id"), it.optLong("p"), it.optLong("d"), it.optBoolean("w"), it.optLong("t")) } }
    }.getOrDefault(emptyList())

    fun get(c: Context, id: String) = all(c).firstOrNull { it.id == id }
    fun position(c: Context, id: String): Long = get(c, id)?.takeIf { !it.watched }?.pos ?: 0L

    private fun write(c: Context, list: List<Entry>) {
        prefs(c).edit().putString("list", JSONArray(list.takeLast(MAX).map {
            JSONObject().put("id", it.id).put("p", it.pos).put("d", it.dur).put("w", it.watched).put("t", it.time)
        }).toString()).commit()
    }

    /** Ab 90 % gilt die Datei als gesehen; unter 1 Minute zählt nicht als angefangen. */
    fun save(c: Context, id: String, pos: Long, dur: Long) {
        val watched = dur > 0 && pos >= dur * 0.9
        val old = get(c, id)
        if (!watched && pos < 5_000 && old == null) return  // ab 5 Sekunden in „Weiterschauen“
        write(c, all(c).filter { it.id != id } + Entry(id, if (watched) 0 else pos, dur, watched || (old?.watched == true && pos < 60_000), System.currentTimeMillis()))
        // Zu Ende geschaut: Kachel weg, Bilder weg
        if (watched) deleteImages(c, id)
    }

    fun setWatched(c: Context, id: String, watched: Boolean) {
        val old = get(c, id)
        write(c, all(c).filter { it.id != id } + Entry(id, 0, old?.dur ?: 0, watched, System.currentTimeMillis()))
        if (watched) deleteImages(c, id)
    }

    /** Aus „Weiterschauen“ nehmen (Stelle und Standbild vergessen). */
    fun remove(c: Context, id: String) {
        write(c, all(c).filter { it.id != id }); deleteImages(c, id)
    }

    /** Alles einer Quelle vergessen (Freigabe entfernt): Stellen und Bilder. */
    fun removeSource(c: Context, srcId: String) {
        val (gone, keep) = all(c).partition { it.id.startsWith("$srcId|") }
        if (gone.isEmpty()) return
        write(c, keep); gone.forEach { deleteImages(c, it.id) }
    }

    /** Alle Bilder eines Titels: Standbild, Vorschaubild und Kapitelbilder. */
    fun deleteImages(c: Context, id: String) {
        thumb(c, id).delete(); preview(c, id).delete()
        val prefix = Integer.toHexString(id.hashCode()) + "_"
        File(c.filesDir, "chapters").listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    /** Höchstens so viel Platz: Bilder der Titel in „Weiterschauen“ bzw. Vorschaubilder vom Durchsuchen. */
    private const val CONTINUE_LIMIT = 10L * 1024 * 1024
    private const val BROWSE_LIMIT = 30L * 1024 * 1024

    /**
     * Bilder aufräumen, älteste zuerst: Titel in „Weiterschauen“ (Standbild, Vorschau, Kapitel) höchstens 10 MB,
     * Vorschaubilder nur durchsuchter Titel höchstens 30 MB. Läuft beim Start von Play Me und nach neuen Bildern.
     */
    fun trimImages(c: Context) {
        val files = listOf("thumbs", "previews", "chapters").flatMap { File(c.filesDir, it).listFiles()?.toList().orEmpty() }.filter { it.isFile }
        val active = continueList(c).map { Integer.toHexString(it.id.hashCode()) }.toSet()
        fun keyOf(f: File) = f.name.substringBefore('.').substringBefore('_')
        val (cont, browse) = files.partition { keyOf(it) in active }
        fun trim(list: List<File>, limit: Long) {
            var total = list.sumOf { it.length() }
            for (f in list.sortedBy { it.lastModified() }) { if (total <= limit) break; total -= f.length(); f.delete() }
        }
        trim(cont, CONTINUE_LIMIT); trim(browse, BROWSE_LIMIT)
    }

    /**
     * Standbild direkt aus der Datei holen (an der Stelle, an der man aufgehört hat). Zuverlässiger als ein Bild
     * vom Bildschirm: Der Hardware-Decoder zeichnet am Grafikweg vorbei, dort käme nur Schwarz an.
     * Läuft im Hintergrund; funktioniert für Pfade (USB) und Adressen (Netzwerkfreigabe über den eigenen Datenweg).
     */
    fun frameFromFile(c: Context, id: String, url: String, posMs: Long) {
        // Hat das Bild vom Bildschirm eben geklappt, reicht das
        thumb(c, id).let { if (it.isFile && System.currentTimeMillis() - it.lastModified() < 5000) return }
        Thread({
            if (grabThumb(c, id, url, posMs)) { runCatching { trimImages(c) }; return@Thread }
            val r = android.media.MediaMetadataRetriever()
            runCatching {
                if (url.startsWith("http")) r.setDataSource(url, HashMap()) else r.setDataSource(url)
                val us = posMs.coerceAtLeast(1000) * 1000
                val bmp = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 540)
                    else r.getFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { Bitmap.createScaledBitmap(it, 960, 540, true) }
                if (bmp != null && !isDark(bmp)) thumb(c, id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                android.util.Log.i("PlayMeThumb", "frame $id -> ${bmp != null}")
            }.onFailure { android.util.Log.w("PlayMeThumb", "frame $id failed: $it") }
            runCatching { r.release() }
            runCatching { trimImages(c) }
        }, "thumb").apply { isDaemon = true }.start()
    }

    /** Standbild für „Weiterschauen“ mit unsichtbarem mpv an der Stelle [posMs] holen (bei dunklem Bild je 5 s weiter). Blockiert. */
    fun grabThumb(c: Context, id: String, url: String, posMs: Long): Boolean {
        // Nur kurz angeschaut (unter 10 Minuten)? Dann zeigt die Stoppstelle meist Vorspann – lieber ein Bild bei 30 % der Laufzeit
        val early = posMs < 10 * 60_000L
        val times = (0 until 3).map { posMs.coerceAtLeast(1000) + it * 5_000L }
        val got = SoftFrames.grab(c, url, times, atFraction = if (early) PREVIEW_AT else null) { _, b ->
            runCatching { thumb(c, id).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
        }
        android.util.Log.i("PlayMeThumb", "frame $id -> ${got > 0}")
        return got > 0
    }

    /** Stelle für Vorschaubilder: Anteil der Laufzeit. */
    const val PREVIEW_AT = 0.30

    fun isDarkFrame(bmp: Bitmap) = isDark(bmp)

    private fun isDark(bmp: Bitmap): Boolean {
        val px = IntArray(48 * 27); Bitmap.createScaledBitmap(bmp, 48, 27, true).getPixels(px, 0, 48, 0, 0, 48, 27)
        val lum = px.map { ((it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF)) / 3 }
        val mean = lum.sum() / lum.size
        if (mean < 8) return true
        // Ganz gleichmäßige Fläche (grau, grün, schwarz) = kaputtes oder leeres Bild aus dem Decoder
        val varSum = lum.sumOf { (it - mean) * (it - mean) }
        if (varSum / lum.size < 36) return true   // Streuung unter 6
        // Vor- oder Abspann: fast alles dunkel, nur etwas Schrift → kein gutes Vorschaubild
        return lum.count { it < 28 } > lum.size * 78 / 100
    }

    /** Vorschaubild beim Durchsuchen (Bild aus der Mitte der Datei), getrennt vom Standbild für „Weiterschauen“. */
    fun preview(c: Context, id: String) = File(File(c.filesDir, "previews").apply { mkdirs() }, Integer.toHexString(id.hashCode()) + ".jpg")

    /** Bild für eine Kachel: Standbild (wo man aufgehört hat), sonst Vorschaubild, sonst null. */
    fun image(c: Context, id: String): File? = thumb(c, id).takeIf { it.isFile } ?: preview(c, id).takeIf { it.isFile }

    /** Bild laden; ein schwarzes (von früheren Versionen gespeichert) wird gelöscht, damit es neu geholt wird. */
    fun loadImage(c: Context, id: String): Bitmap? {
        for (f in listOf(thumb(c, id), preview(c, id))) {
            if (!f.isFile) continue
            val b = android.graphics.BitmapFactory.decodeFile(f.path)
            if (b == null || isDark(b)) { f.delete(); continue }
            return b
        }
        return null
    }

    /** Vorschaubild aus der Mitte der Datei holen (blockiert – im Hintergrund aufrufen). */
    fun makePreview(c: Context, id: String, url: String): Boolean {
        val f = preview(c, id); if (f.isFile) return true
        // Netzwerk und USB gleich: eigener Bildleser bei 30 % (Androids Leser liefert auf manchen Fernsehern nur Schwarz)
        run {
            val t1 = System.currentTimeMillis()
            // Vorschaubild bei 30 % der Laufzeit (mindestens Minute 5) – weit hinter Vorspann und Titeln
            val got = SoftFrames.grab(c, url, (0 until 6).map { 5 * 60_000L + it * 5_000L }, atFraction = PREVIEW_AT) { i, b ->
                runCatching { f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
                android.util.Log.i("PlayMeThumb", "soft preview $id #$i in ${System.currentTimeMillis() - t1}ms")
            }
            if (got > 0) return true
        }
        val r = android.media.MediaMetadataRetriever()
        val t0 = System.currentTimeMillis()
        return runCatching {
            if (url.startsWith("http")) r.setDataSource(url, HashMap()) else r.setDataSource(url)
            val dur = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            // Ab 5 Minuten (bei kurzen Dateien ab einem Viertel); schwarz oder kein Bild: je 5 Sekunden weiter, höchstens 12-mal
            val start = if (dur in 1..(20 * 60_000L)) dur / 4 else 5 * 60_000L
            var b: Bitmap? = null
            for (i in 0 until 12) {
                val t = start + i * 5_000L
                if (dur > 0 && t >= dur) break
                b = frame(r, t)
                if (b != null) { android.util.Log.i("PlayMeThumb", "preview $id at=${t / 1000}s"); break }
            }
            if (b == null) b = frameAny(r)
            android.util.Log.i("PlayMeThumb", "preview $id dur=$dur frame=${b != null} ${System.currentTimeMillis() - t0} ms")
            b?.let { f.outputStream().use { o -> it.compress(Bitmap.CompressFormat.JPEG, 82, o) }; true } ?: false
        }.onFailure { android.util.Log.w("PlayMeThumb", "preview $id failed after ${System.currentTimeMillis() - t0} ms: $it") }
            .getOrDefault(false).also { runCatching { r.release() }; if (it) trimImages(c) }
    }

    /** Bild an einer Stelle (480 × 270), schwarze Bilder zählen nicht. */
    fun frame(r: android.media.MediaMetadataRetriever, ms: Long, w: Int = 480, h: Int = 270,
              mode: Int = android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC): Bitmap? {
        val us = ms.coerceAtLeast(1000) * 1000
        val raw = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, mode, w, h)
            else r.getFrameAtTime(us, mode)?.let { Bitmap.createScaledBitmap(it, w, h, true) }
        }.getOrNull()
        if (raw != null && isDark(raw)) android.util.Log.i("PlayMeThumb", "frame at ${ms / 1000}s too dark")
        return raw?.takeIf { !isDark(it) }
    }

    /** Irgendein Bild der Datei (meist das erste) – letzter Versuch. */
    private fun frameAny(r: android.media.MediaMetadataRetriever): Bitmap? = runCatching {
        r.getFrameAtTime()?.let { Bitmap.createScaledBitmap(it, 960, 540, true) }
    }.getOrNull()?.takeIf { !isDark(it) }

    /**
     * Kapitel für Dateien: die eigenen Kapitel der Datei, sonst 10 gleich lange Abschnitte.
     * Vorschaubilder liegen in filesDir/chapters (falls schon einmal geholt).
     */
    fun chapters(c: Context, id: String, own: List<Pair<Long, String?>>, durationMs: Long): List<PlexChapter> {
        val starts = if (own.size > 1) own else List(10) { i -> durationMs * i / 10 to null }
        return starts.mapIndexed { i, (start, title) ->
            val end = starts.getOrNull(i + 1)?.first ?: durationMs
            PlexChapter(i, title, start, end, chapterThumb(c, id, i).takeIf { it.isFile }?.absolutePath)
        }
    }

    fun chapterThumb(c: Context, id: String, i: Int) = File(File(c.filesDir, "chapters").apply { mkdirs() }, Integer.toHexString(id.hashCode()) + "_" + i + ".jpg")

    /** Fehlende Kapitelbilder der Reihe nach holen; [done] bekommt jeweils Nummer und Pfad. Blockiert – im Hintergrund aufrufen. */
    fun makeChapterThumbs(c: Context, id: String, url: String, chapters: List<PlexChapter>, done: (Int, String) -> Unit) {
        val todo = chapters.filter { it.thumb == null }
        if (todo.isEmpty()) return
        val r = android.media.MediaMetadataRetriever()
        runCatching {
            if (url.startsWith("http")) r.setDataSource(url, HashMap()) else r.setDataSource(url)
            for (ch in todo) {
                if (Thread.currentThread().isInterrupted) break
                val at = ch.startMs + minOf(10_000L, (ch.endMs - ch.startMs) / 2)
                val b = frame(r, at, 240, 135) ?: continue
                val f = chapterThumb(c, id, ch.index)
                f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                done(ch.index, f.absolutePath)
            }
        }
        runCatching { r.release() }
        trimImages(c)
    }

    /** Angefangene Dateien, zuletzt geschaute zuerst. */
    fun continueList(c: Context): List<Entry> = all(c).filter { !it.watched && it.pos > 0 }.sortedByDescending { it.time }

    fun thumb(c: Context, id: String) = File(File(c.filesDir, "thumbs").apply { mkdirs() }, Integer.toHexString(id.hashCode()) + ".jpg")
}
