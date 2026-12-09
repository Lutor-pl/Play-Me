// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.util.LruCache
import java.io.File

/** Eigene Hintergrundbilder: Import vom TV-Speicher oder USB-Stick in den App-Ordner, verkleinert laden. */
class Wallpapers(private val context: Context) {
    val ownDir = File(context.filesDir, "wallpapers").apply { mkdirs() }
    private val thumbs = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun ownImages(): List<File> = ownDir.listFiles()?.filter { it.isFile && isImage(it) }?.sortedBy { it.name.lowercase() }.orEmpty()

    /** Speicher, die durchsucht werden können: interner Speicher und eingesteckte USB-Sticks. */
    fun storageRoots(): List<Pair<String, File>> {
        val roots = mutableListOf<Pair<String, File>>()
        @Suppress("DEPRECATION")
        val internal = Environment.getExternalStorageDirectory()
        internal?.takeIf { it.canRead() }?.let { roots += "TV – interner Speicher" to it }
        // USB-Sticks: Ab Android 11 darf „/storage“ nicht mehr aufgelistet werden. Deshalb die Speicher über
        // Android selbst ermitteln (StorageManager bzw. die App-Ordner je Speicher) und „/storage“ nur zusätzlich.
        val found = LinkedHashSet<File>()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
                sm.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.mapNotNullTo(found) { it.directory }
            }
        }
        // …/Android/data/<App>/files → Wurzel des Speichers (funktioniert ab Android 4.4)
        context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
            val p = dir.absolutePath
            val i = p.indexOf("/Android/")
            if (i > 0) found += File(p.substring(0, i))
        }
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" }?.let { found += it }
        found.filter { it.canonicalPath != internal?.canonicalPath && !it.absolutePath.startsWith("/storage/emulated") && it.canRead() }
            .distinctBy { it.canonicalPath }
            .forEach { roots += "USB-Stick (${it.name})" to it }
        return roots
    }

    fun list(dir: File): List<File> = dir.listFiles()
        ?.filter { !it.name.startsWith(".") && (it.isDirectory || isImage(it)) }
        ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        .orEmpty()

    /** Bild in „Eigene“ kopieren; vorhandene Namen bekommen eine Nummer. */
    fun import(src: File): File {
        // Schon importiert (gleicher Name und gleiche Größe)? Dann das vorhandene Bild nehmen statt einer Kopie
        File(ownDir, src.name).takeIf { it.exists() && it.length() == src.length() }?.let { return it }
        var target = File(ownDir, src.name)
        var n = 1
        while (target.exists()) target = File(ownDir, "${src.nameWithoutExtension}-${n++}.${src.extension}")
        if (!importScaled(src, target)) src.copyTo(target)
        return target
    }

    /**
     * Große Fotos (z. B. 4K oder Handy-Fotos mit 12 MP) auf höchstens 1920×1080 verkleinern und als JPG speichern.
     * Spart Platz auf dem Fernseher und macht das Laden schneller. Kleine Bilder werden unverändert kopiert.
     */
    private fun importScaled(src: File, target: File): Boolean = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, b)
        if (b.outWidth <= 0 || (b.outWidth <= MAX_W && b.outHeight <= MAX_H)) return false
        var sample = 1
        while (b.outWidth / (sample * 2) >= MAX_W && b.outHeight / (sample * 2) >= MAX_H) sample *= 2
        val bmp = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        val scale = minOf(1f, maxOf(MAX_W.toFloat() / bmp.width, MAX_H.toFloat() / bmp.height))
        val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        target.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (out !== bmp) out.recycle()
        bmp.recycle()
        true
    }.getOrElse { target.delete(); false }

    fun delete(file: File) { if (file.parentFile == ownDir) file.delete(); thumbs.remove(file.path) }

    fun thumbnail(file: File): Bitmap? = thumbs.get(file.path) ?: decode(file, 320, 180)?.also { thumbs.put(file.path, it) }

    /** Vollbild-Hintergrund: höchstens 1280×720 in RGB_565 (ca. 1,8 MB). */
    fun fullImage(path: String): Bitmap? = decode(File(path), 1280, 720)

    fun clearThumbs() = thumbs.evictAll()

    companion object {
        private val EXT = setOf("jpg", "jpeg", "png", "webp")
        private const val MAX_W = 1920
        private const val MAX_H = 1080
        fun isImage(f: File) = f.isFile && f.extension.lowercase() in EXT

        fun decode(file: File, w: Int, h: Int): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            })
        }.getOrNull()
    }
}
