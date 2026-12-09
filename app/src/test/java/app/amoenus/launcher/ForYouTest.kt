package app.amoenus.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Für dich“: Geschmack aus Gesehenem und eigenem Verlauf, Gesehenes und Angefangenes wird nie empfohlen. */
class ForYouTest {
    private fun m(k: String, g: List<String>, d: List<String> = emptyList(), a: List<String> = emptyList(), seen: Boolean = false, offset: Long? = null, at: Long? = null, r: Double = 7.0) =
        PlexMediaItem(key = "/library/metadata/$k", ratingKey = k, type = "movie", title = "T$k", summary = null, year = "2024", contentRating = null, rating = r,
            genres = g, duration = 6_000_000, viewOffset = offset, addedAt = 0, thumb = null, art = null, grandparentTitle = null, grandparentArt = null,
            grandparentThumb = null, index = null, parentIndex = null, slug = null, grandparentSlug = null,
            viewCount = if (seen) 1 else 0, directors = d, actors = a, lastViewedAt = at)

    private val items = listOf(
        m("1", listOf("Horror"), listOf("Cregger"), seen = true, at = 2000),
        m("2", listOf("Horror", "Thriller"), listOf("Cregger")),          // gleiche Regie + Genre → ganz oben
        m("3", listOf("Horror")),
        m("4", listOf("Komödie")),
        m("5", listOf("Horror"), offset = 60_000),                         // angefangen → nie
        m("6", listOf("Komödie"), seen = true, at = 1000),
        m("7", listOf("Horror", "Mystery")),
        m("8", listOf("Horror")),
    )

    @Test fun tasteFromWatched() {
        val r = ForYou.compute(items, emptyList())
        assertEquals("2", r.hero?.ratingKey)
        val all = (listOfNotNull(r.hero) + r.rows.flatMap { it.third }).map { it.ratingKey }
        assertTrue("Gesehenes/Angefangenes nie: $all", "1" !in all && "5" !in all && "6" !in all)
        assertTrue("Reihe „Weil du …“: ${r.rows.map { it.second }}", r.rows.any { it.first.startsWith("because") })
    }

    @Test fun abandonedCountsNegative() {
        // Komödie früh abgebrochen (eigener Verlauf) → Komödie sinkt, Horror bleibt vorn
        val hist = listOf(WatchHistory.Entry("4", null, 0.05f, 5000))
        val r = ForYou.compute(items.filter { it.ratingKey != "1" }, hist)
        val order = (listOfNotNull(r.hero) + r.rows.firstOrNull { it.first == "foryou" }?.third.orEmpty()).map { it.ratingKey }
        assertTrue("4 nicht empfohlen: $order", "4" !in order)
    }

    @Test fun nothingWithoutHistory() {
        val r = ForYou.compute(items.map { it.copy(viewCount = 0, viewOffset = null) }, emptyList())
        assertEquals(null, r.hero); assertTrue(r.rows.isEmpty())
    }
}
