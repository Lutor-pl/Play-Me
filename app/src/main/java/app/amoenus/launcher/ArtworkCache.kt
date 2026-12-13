// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

class Artwork(val bitmap: Bitmap, val isBanner: Boolean, val darkTile: Boolean = false) {
    val byteCount: Int = bitmap.byteCount
    val image: ImageBitmap = bitmap.asImageBitmap()
}

/** Speicherbegrenzter Bild-Cache. Wird geleert, sobald der Launcher länger im Hintergrund ist. */
class ArtworkCache(maxBytes: Int) {
    private val cache = object : LruCache<String, Artwork>(maxBytes) {
        override fun sizeOf(key: String, value: Artwork) = value.byteCount
    }

    fun get(key: String): Artwork? = cache.get(key)
    fun put(key: String, value: Artwork) { cache.put(key, value) }
    fun clear() = cache.evictAll()
}

/**
 * App-Bilder zusätzlich als kleine Dateien: Beendet das System den Launcher im Hintergrund (z. B. während Play Me
 * viel Speicher braucht), steht die Favoritenleiste beim Zurückkommen trotzdem sofort da.
 * Dateiname: Schlüssel, Stand der App (lastUpdateTime), Banner/dunkle Kachel – nach einem App-Update wird neu erzeugt.
 */
class DiskArtwork(context: android.content.Context) {
    private val pm = context.packageManager
    private val dir = java.io.File(context.cacheDir, "artwork").apply { mkdirs() }

    private fun stamp(pkg: String): Long? = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull()
    private fun base(key: String, pkg: String): String? = stamp(pkg)?.let { key.replace(':', '_') + "@" + it + "@" }

    fun load(key: String, pkg: String): Artwork? = runCatching {
        val b = base(key, pkg) ?: return null
        val f = dir.listFiles()?.firstOrNull { it.name.startsWith(b) } ?: return null
        val flags = f.name.removePrefix(b).removeSuffix(".png")
        val bmp = android.graphics.BitmapFactory.decodeFile(f.path) ?: return null
        Artwork(bmp, isBanner = flags.contains('b'), darkTile = flags.contains('d'))
    }.getOrNull()

    fun save(key: String, pkg: String, art: Artwork) {
        runCatching {
            val b = base(key, pkg) ?: return
            val safe = key.replace(':', '_') + "@"
            dir.listFiles()?.filter { it.name.startsWith(safe) }?.forEach { it.delete() } // alter Stand derselben App
            val name = b + (if (art.isBanner) "b" else "") + (if (art.darkTile) "d" else "") + ".png"
            val tmp = java.io.File(dir, "$name.tmp")
            tmp.outputStream().use { art.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(java.io.File(dir, name))
        }
    }
}
