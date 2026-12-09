// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Namensverzeichnis je Quelle für die Suche: Ordner, Filme und Musik (nur Namen und Pfade, kein Inhalt).
 * Wird im Hintergrund eingelesen und gespeichert; beim Start höchstens alle 6 Stunden aufgefrischt, nie während ein Film läuft.
 */
object PmIndex {
    data class Hit(val sourceId: String, val path: String, val name: String, val kind: Char)  // kind: d Ordner, v Film, a Musik

    private const val MAX = 60_000
    private const val MAX_AGE = 6 * 3600_000L
    private val running = HashSet<String>()
    @Volatile private var cache: Map<String, List<Hit>> = emptyMap()

    private fun file(c: Context, sourceId: String) = File(File(c.filesDir, "index").apply { mkdirs() }, Integer.toHexString(sourceId.hashCode()) + ".txt")

    /** Verzeichnis einer Quelle laden (aus der Datei). */
    private fun load(c: Context, sourceId: String): List<Hit> {
        cache[sourceId]?.let { return it }
        val f = file(c, sourceId)
        val list = if (!f.isFile) emptyList() else runCatching {
            f.readLines().mapNotNull { l ->
                if (l.length < 3) return@mapNotNull null
                val path = l.substring(2).substringBefore('\t'); val name = l.substringAfter('\t', path.substringAfterLast('/'))
                Hit(sourceId, path, name, l[0])
            }
        }.getOrDefault(emptyList())
        cache = cache + (sourceId to list)
        return list
    }

    /** Im Hintergrund alle Quellen einlesen, die (noch) kein frisches Verzeichnis haben. */
    fun refresh(c: Context, sources: List<PmSource>, browser: (PmSource) -> PmBrowser) {
        sources.forEach { s ->
            val f = file(c, s.id)
            if (f.isFile && System.currentTimeMillis() - f.lastModified() < MAX_AGE) return@forEach
            synchronized(running) { if (!running.add(s.id)) return@forEach }
            Thread({
                try { crawl(c, s, browser(s)) } catch (e: Throwable) { android.util.Log.w("PlayMeSearch", "index ${s.name}: $e") }
                finally { synchronized(running) { running.remove(s.id) } }
            }, "playme-index").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        }
    }

    private fun crawl(c: Context, s: PmSource, b: PmBrowser) {
        val out = ArrayList<String>()
        val queue = ArrayDeque<Pair<String, Int>>().apply { add("" to 0) }
        while (queue.isNotEmpty() && out.size < MAX) {
            // Nicht nebenbei lesen, solange ein Film läuft
            while (MediaProcess.players > 0) Thread.sleep(2000)
            val (path, depth) = queue.removeFirst()
            val entries = runCatching { runBlocking { b.list(path) } }.getOrNull() ?: continue
            for (e in entries) {
                when {
                    e.dir -> { out += "d " + e.path + "\t" + e.name; if (depth < 8) queue.add(e.path to depth + 1) }
                    e.isVideo -> out += "v " + e.path + "\t" + e.name
                    e.isAudio -> out += "a " + e.path + "\t" + e.name
                }
            }
        }
        // Name extra gespeichert: bei DLNA bestehen Ordnerpfade aus IDs, der Titel steht nur im Namen
        file(c, s.id).writeText(out.joinToString("\n"))
        cache = cache - s.id
        android.util.Log.i("PlayMeSearch", "index ${s.name}: ${out.size} Einträge")
    }

    /** Treffer für [query] in allen Quellen (Wörter in beliebiger Reihenfolge, Groß/klein egal). */
    fun search(c: Context, sources: List<PmSource>, query: String, limit: Int = 300): List<Hit> {
        val words = query.lowercase().split(' ', '.', '_', '-').filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        for (s in sources) for (h in load(c, s.id)) {
            val n = h.name.lowercase()
            if (words.all { n.contains(it) }) { out += h; if (out.size >= limit) return out }
        }
        return out
    }

    fun forget(c: Context, sourceId: String) { file(c, sourceId).delete(); cache = cache - sourceId }
}
