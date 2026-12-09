// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Eigener Verlauf des Players, je Profil, nur auf diesem Gerät: welcher Titel, wie weit geschaut, wann.
 * Folgen zählen für ihre Serie. Höchstens 300 Einträge, ältere fallen heraus.
 */
object WatchHistory {
    data class Entry(val key: String, val section: String?, val fraction: Float, val time: Long)

    private const val MAX = 300
    private fun prefs(c: Context) = c.getSharedPreferences("watch_history" + Profiles.suffix, Context.MODE_MULTI_PROCESS)

    fun record(c: Context, item: PlexMediaItem, fraction: Float) {
        val key = (if (item.isEpisode) item.grandparentRatingKey else item.ratingKey) ?: return
        // Kurzes Reinschauen (unter 2 % oder unter 1 Minute bei langen Titeln) zählt nicht
        if (fraction < 0.02f) return
        val list = entries(c).toMutableList()
        list += Entry(key, item.librarySectionId, fraction.coerceIn(0f, 1f), System.currentTimeMillis())
        val keep = list.takeLast(MAX)
        prefs(c).edit().putString("list", JSONArray(keep.map {
            JSONObject().put("k", it.key).put("s", it.section).put("f", it.fraction.toDouble()).put("t", it.time)
        }).toString()).apply()
    }

    fun entries(c: Context): List<Entry> = runCatching {
        val a = JSONArray(prefs(c).getString("list", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { Entry(it.getString("k"), it.optString("s").takeIf { s -> s.isNotBlank() && s != "null" }, it.optDouble("f").toFloat(), it.optLong("t")) } }
    }.getOrDefault(emptyList())
}

/**
 * „Für dich“: persönliche Empfehlungen, ganz auf dem Gerät berechnet. Grundlage sind die Titel der Mediathek (mit
 * Genre, Regie, Darstellern und Gesehen-Stand vom Plex-Server) und der eigene Verlauf des Players.
 *
 * Geschmack: Gesehene Titel zählen positiv (neuere stärker), ganz Gesehenes mehr als Angefangenes, früh
 * Abgebrochenes negativ. Daraus ein Gewicht je Genre, Regie und Darsteller; ungesehene Titel werden danach bewertet.
 */
object ForYou {
    data class Result(val hero: PlexMediaItem?, val rows: List<Triple<String, String, List<PlexMediaItem>>>)

    private const val W_GENRE = 1.0; private const val W_DIRECTOR = 2.0; private const val W_ACTOR = 0.8
    private const val ROW = 20

    private fun features(i: PlexMediaItem): Map<String, Double> = buildMap {
        i.genres.forEach { put("g:$it", W_GENRE) }
        i.directors.forEach { put("d:$it", W_DIRECTOR) }
        i.actors.forEach { put("a:$it", W_ACTOR) }
    }

    private fun started(i: PlexMediaItem) = (i.viewOffset ?: 0) > 0 || ((i.isShow || i.isSeason) && (i.viewedLeafCount ?: 0) > 0)

    fun compute(items: List<PlexMediaItem>, history: List<WatchHistory.Entry>, now: Long = System.currentTimeMillis()): Result {
        val byKey = items.associateBy { it.ratingKey }
        // Signale: Titel → (Wertung, Zeitpunkt)
        val signals = HashMap<String, Pair<Double, Long>>()
        items.forEach { i ->
            val k = i.ratingKey ?: return@forEach
            val seen = if (i.isShow) (i.viewedLeafCount ?: 0) > 0 else i.viewCount > 0
            if (seen) signals[k] = 1.0 to (i.lastViewedAt?.times(1000) ?: 0L)
        }
        // Eigener Verlauf: der jüngste Eintrag je Titel zählt
        history.groupBy { it.key }.forEach { (k, list) ->
            if (k !in byKey) return@forEach
            val last = list.maxBy { it.time }
            val w = when {
                last.fraction >= 0.8f -> 1.2
                last.fraction >= 0.3f -> 0.7
                last.fraction < 0.15f && list.size == 1 && signals[k] == null -> -0.6 // früh abgebrochen
                else -> 0.3
            }
            val old = signals[k]
            signals[k] = (if (old != null) maxOf(old.first, w) else w) to maxOf(old?.second ?: 0L, last.time)
        }
        if (signals.isEmpty()) return Result(null, emptyList())

        // Neuere Titel zählen mehr: Rang im Verlauf (0 = zuletzt) → Gewicht 1 … 0,3
        val ranked = signals.entries.sortedByDescending { it.value.second }
        val taste = HashMap<String, Double>()
        ranked.forEachIndexed { rank, (k, v) ->
            val rec = maxOf(0.3, 1.0 - rank * 0.025)
            features(byKey[k] ?: return@forEachIndexed).forEach { (f, w) -> taste[f] = (taste[f] ?: 0.0) + w * v.first * rec }
        }

        val candidates = items.filter { it.ratingKey !in signals && !it.watched && !started(it) }
        fun score(i: PlexMediaItem): Double {
            val f = features(i); if (f.isEmpty()) return 0.0
            val s = f.entries.sumOf { (k, w) -> (taste[k] ?: 0.0) * w }
            return s / kotlin.math.sqrt(f.size.toDouble()) + (i.rating ?: 0.0) * 0.05
        }
        val scored = candidates.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }
        val used = HashSet<String?>()
        val rows = ArrayList<Triple<String, String, List<PlexMediaItem>>>()

        val forYou = scored.take(ROW).map { it.first }
        val hero = forYou.firstOrNull()
        if (forYou.size > 1) rows += Triple("foryou", tr("Für dich"), forYou.drop(1))
        // Die weiteren Reihen dürfen Titel aus „Für dich“ wiederholen, aber nicht untereinander (und nie das große Bild)
        used += hero?.ratingKey

        // „Weil du … gesehen hast“: die zwei zuletzt gern gesehenen Titel
        ranked.filter { it.value.first > 0.5 }.take(2).forEachIndexed { n, (k, _) ->
            val src = byKey[k] ?: return@forEachIndexed
            val sf = features(src)
            val near = candidates.filter { it.ratingKey !in used }
                .map { c -> c to features(c).entries.sumOf { (f, w) -> if (f in sf) w else 0.0 } + (c.rating ?: 0.0) * 0.01 }
                .sortedByDescending { it.second }
            // Bevorzugt Titel mit gleicher Regie oder mehreren gleichen Genres; reicht das nicht, genügt ein Genre
            val similar = near.filter { it.second >= 2.0 }.takeIf { it.size >= 3 }?.take(ROW)?.map { it.first }
                ?: near.filter { it.second >= 1.0 }.take(ROW).map { it.first }
            if (similar.size >= 3) {
                rows += Triple("because$n", tr("Weil du „%s“ gesehen hast").format(src.title), similar); used += similar.map { it.ratingKey }
            }
        }

        // „Mehr aus …“: das Lieblingsgenre, ungesehen, nach Bewertung
        taste.entries.filter { it.key.startsWith("g:") }.maxByOrNull { it.value }?.key?.removePrefix("g:")?.let { g ->
            val more = candidates.filter { g in it.genres && it.ratingKey !in used }.sortedByDescending { it.rating ?: 0.0 }.take(ROW)
            if (more.size >= 3) rows += Triple("genre", tr("Mehr aus „%s“").format(GenreNames.of(g)), more)
        }
        return Result(hero, rows)
    }
}
