// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.graphics.Bitmap

/**
 * Engine für „Monochrome Apps“: macht aus jedem Banner oder Icon eine weiße Kachel mit dunklem Logo.
 * Läuft für jede App beim ersten Anzeigen, also auch für Apps, die später installiert werden.
 *
 *  - Heller Hintergrund (z. B. YouTube, Netflix): bleibt hell, Logo wird dunkel.
 *  - Dunkler oder farbiger Hintergrund (z. B. Plex schwarz, Prime blau): wird umgekehrt → weiß mit dunklem Logo.
 *  - Icon mit durchsichtigem Hintergrund: Logo als dunkle Silhouette auf Weiß.
 *  - Notfall: Ist das Logo danach kaum zu erkennen, wird die Kachel dunkel mit hellem Logo.
 */
object Monochrome {
    class Result(val bitmap: Bitmap, val darkTile: Boolean)

    fun convert(src: Bitmap): Result {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val lum = FloatArray(px.size); val alpha = FloatArray(px.size)
        for (i in px.indices) {
            val c = px[i]
            alpha[i] = (c ushr 24) / 255f
            lum[i] = (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f
        }
        // Rand untersuchen: Hintergrundfarbe und ob er durchsichtig ist
        val border = ArrayList<Int>()
        val e = maxOf(1, minOf(w, h) / 20)
        for (y in 0 until h) for (x in 0 until w) if (x < e || y < e || x >= w - e || y >= h - e) border += y * w + x
        val transparentBg = border.map { alpha[it] }.average() < 0.35
        val out = IntArray(px.size)

        if (transparentBg) {
            // Silhouette: Logo dunkel auf Weiß
            for (i in px.indices) {
                val v = 1f - alpha[i] * 0.88f
                out[i] = gray(v)
            }
            return Result(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888), darkTile = false)
        }

        val bg = border.map { lum[it] }.sorted().let { it[it.size / 2] }
        val invert = bg < 0.5f
        val v = FloatArray(px.size) { if (invert) 1f - lum[it] else lum[it] }
        val bgV = if (invert) 1f - bg else bg
        val sorted = v.copyOf().apply { sort() }
        val low = sorted[(sorted.size * 0.04f).toInt()]
        val contrast = bgV - low
        val range = maxOf(contrast, 0.2f)
        val darkTile = contrast < 0.18f
        for (i in px.indices) {
            var t = ((v[i] - low) / range).coerceIn(0f, 1f)   // Hintergrund → 1 (weiß), Logo → 0 (dunkel)
            t = t * t * (3 - 2 * t)                             // weich, aber kräftiger Kontrast
            out[i] = gray(if (darkTile) 1f - t * 0.92f else 0.06f + t * 0.94f)
        }
        return Result(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888), darkTile)
    }

    private fun gray(v: Float): Int {
        val g = (v.coerceIn(0f, 1f) * 255).toInt()
        return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }
}
