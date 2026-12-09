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
