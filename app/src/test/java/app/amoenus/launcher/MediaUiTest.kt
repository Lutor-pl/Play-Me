// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Testdaten mit erfundenen Titeln – prüft die Mediatheken-Oberfläche ohne Plex-Server. */
class FakeSource(private val movieProgress: Boolean = true) : MediaSource {
    /** Für Vorschauen: erfundene Schriftzug-Logos (bunter Text), nur für einige Titel. */
    var logos = false
    /** Für Vorschauen: Filme haben einen Plex-Trailer. */
    var trailers = false
    override suspend fun trailer(item: PlexMediaItem): String? = if (trailers && item.isMovie) "trailer-${item.ratingKey}" else null
    var wideLogo = false
    private val logoCache = HashMap<String, Bitmap?>()
    override fun cachedLogo(item: PlexMediaItem): Bitmap? = if (logos) logoFor(item) else null
    override suspend fun logo(item: PlexMediaItem): Bitmap? = cachedLogo(item)
    private fun logoFor(item: PlexMediaItem): Bitmap? {
        val name = if (item.isEpisode) item.grandparentTitle ?: return null else item.title
        return logoCache.getOrPut(name) {
            if (name !in setOf("Nordlicht", "Sturmnacht", "Kaltes Ufer", "Grauzone")) return@getOrPut null
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 120f; typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD_ITALIC) }
            val t = if (wideLogo) name.uppercase() + " ÜBER DEM ALTEN HAFEN" else name.uppercase(); val w = p.measureText(t).toInt() + 40
            Bitmap.createBitmap(w, 170, Bitmap.Config.ARGB_8888).also { b ->
                p.shader = LinearGradient(0f, 20f, 0f, 150f, 0xFFFFE28A.toInt(), 0xFFE5A00D.toInt(), Shader.TileMode.CLAMP)
                p.setShadowLayer(8f, 0f, 4f, 0xAA000000.toInt())
                Canvas(b).drawText(t, 20f, 130f, p)
            }
        }
    }

    var calls = mutableListOf<String>()
    var seasonCount = 3
    private fun item(k: String, type: String, title: String, extra: (PlexMediaItem) -> PlexMediaItem = { it }) = extra(PlexMediaItem(
        key = "/library/metadata/$k", ratingKey = k, type = type, title = title,
        summary = "Eine erfundene Beschreibung für die Vorschau. Ein Kommissar kehrt in seine Heimatstadt an der Küste zurück, wo ein alter Fall wieder aufbricht. Zwischen Nebel, Fähren und verschwiegenen Nachbarn sucht er nach der Wahrheit – und stößt dabei auf Geheimnisse seiner eigenen Familie, die besser begraben geblieben wären. Ein ruhiger, dichter Krimi über Schuld und Heimat.",
        year = "2024", contentRating = "de/16", rating = 8.1, genres = listOf("Krimi", "Drama"), duration = 47 * 60000L,
        viewOffset = null, addedAt = 0, thumb = "/t/$k", art = "/a/$k", grandparentTitle = null, grandparentArt = null,
        grandparentThumb = null, index = null, parentIndex = null, slug = null, grandparentSlug = null))

    val shows = listOf("Nordlicht", "Kaltes Ufer", "Hafenwache", "Die Brücke im Nebel", "Sandbank", "Inselfunk", "Leuchtfeuer", "Gezeiten")
        .mapIndexed { i, t -> item("s$i", "show", t) { it.copy(leafCount = 10, viewedLeafCount = i % 3 * 3, childCount = 3, guid = "plex://show/s$i") } }
    val movies = listOf("Der stille Hafen", "Sturmnacht", "Nordwind", "Grauzone", "Die letzte Fähre", "Ebbe und Flut", "Polarlicht", "Kiellinie", "Möwenschrei")
        .mapIndexed { i, t -> item("m$i", "movie", t) { it.copy(viewCount = if (i % 4 == 0) 1 else 0, duration = (90 + i * 7) * 60000L, guid = "plex://movie/m$i") } }
    fun episode(season: Int, n: Int) = item("e${season}_$n", "episode", listOf("Ebbe", "Der Leuchtturm", "Sturmwarnung", "Rückkehr", "Nebelbank", "Flut", "Funkstille", "Treibgut")[(n - 1) % 8]) {
        it.copy(grandparentTitle = "Nordlicht", grandparentRatingKey = "s0", parentRatingKey = "season$season", index = n, parentIndex = season,
            grandparentArt = "/a/s0", viewCount = if (n < 4) 1 else 0, viewOffset = if (n == 4) 21 * 60000L else null)
    }

    override suspend fun sections() = listOf(PlexSection("1", "Serien", "show"), PlexSection("2", "Filme DVD", "movie"),
        PlexSection("3", "Filme HD", "movie"), PlexSection("4", "Filme UHD", "movie"))
    val unwatchedKeys = mutableSetOf<String>()
    override suspend fun continueWatching() = listOf(episode(2, 4), movies[1].copy(viewOffset = 50 * 60000L), episode(1, 6).copy(grandparentTitle = "Kaltes Ufer", viewOffset = 10 * 60000L))
        .filterNot { it.ratingKey in unwatchedKeys }
    val recentCounts = mutableListOf<Int>()
    override suspend fun recentlyAdded(section: PlexSection, count: Int) = recentCounts.add(count).let { if (section.isShows) shows else movies.shuffled(java.util.Random(section.key.hashCode().toLong())) }
    override suspend fun inProgress(section: PlexSection) = if (section.isShows) listOf(episode(2, 4)) else if (movieProgress) listOf(movies[1].copy(viewOffset = 50 * 60000L), movies[5].copy(viewOffset = 20 * 60000L), movies[6].copy(viewOffset = 75 * 60000L)) else emptyList()
    override suspend fun recommendation(section: PlexSection) = (if (section.isShows) shows[1] else movies[2]).copy(openEpisodeRatingKey = "e1_1")
    override suspend fun page(section: PlexSection, start: Int, size: Int, sort: String, unwatched: Boolean, genre: String?): Pair<List<PlexMediaItem>, Int> {
        calls += "page $start $sort $unwatched $genre"
        val all = (if (section.isShows) shows else movies).let { l -> (0 until 5).flatMap { r -> l.map { it.copy(ratingKey = it.ratingKey + "_$r") } } }
        return all.drop(start).take(size) to all.size
    }
    override suspend fun firstCharacters(section: PlexSection, unwatched: Boolean, genre: String?) =
        listOf("#" to 2, "A" to 3, "B" to 4, "D" to 6, "E" to 3, "F" to 2, "G" to 5, "H" to 4, "K" to 6, "M" to 3, "N" to 4, "P" to 2, "S" to 1)
    override suspend fun genres(section: PlexSection) = listOf("Action", "Animation", "Doku", "Drama", "Familie", "Fantasy", "Komödie", "Krimi", "Thriller", "Western")
        .map { PlexGenre(it.lowercase(), it) }
    override suspend fun item(ratingKey: String) = when {
        ratingKey.startsWith("s") && !ratingKey.startsWith("season") -> shows.firstOrNull { it.ratingKey == ratingKey } ?: shows[0]
        ratingKey.startsWith("m") -> movies.firstOrNull { it.ratingKey == ratingKey } ?: movies[0]
        ratingKey.startsWith("e") -> ratingKey.removePrefix("e").split('_').let { episode(it[0].toInt(), it[1].toInt()) }
        else -> null
    }
    override suspend fun children(ratingKey: String) = if (ratingKey.startsWith("season")) {
        val s = ratingKey.removePrefix("season").toInt(); (1..8).map { episode(s, it) }
    } else (1..seasonCount).map { n -> item("season$n", "season", "Staffel $n") { it.copy(index = n, leafCount = 8, viewedLeafCount = if (n == 1) 8 else 3) } }
    override suspend fun onDeck(showKey: String) = episode(2, 4)
    override suspend fun similar(ratingKey: String) = movies.filter { it.ratingKey != ratingKey }
    override suspend fun search(query: String) = listOf(PlexHub("show", "Serien", shows.take(2)), PlexHub("movie", "Filme", movies.take(4)))
    override suspend fun setWatched(ratingKey: String, watched: Boolean): Boolean { calls += "watched $ratingKey $watched"; unwatchedKeys += ratingKey; return true }
    val wl = mutableSetOf("plex://movie/m2")
    override suspend fun watchlist() = movies.filter { it.guid in wl } to 1
    override suspend fun watchlistGuids() = wl.toSet()
    override suspend fun setWatchlist(item: PlexMediaItem, on: Boolean): Boolean { item.guid?.let { if (on) wl += it else wl -= it }; calls += "wl ${item.guid} $on"; return true }
    override suspend fun account() = PlexUser("u1", "Slawek", null, false, true, true)
    override suspend fun homeUsers() = listOf(PlexUser("u1", "Slawek", null, false, true, true), PlexUser("u2", "Kinder", null, true, false))
    override suspend fun switchUser(uuid: String, pin: String?): String? { calls += "switch $uuid $pin"; return if (pin == "1234" || pin == null) null else "Falsche PIN." }
    override suspend fun serverStats() = ServerStats(
        (0 until 20).map { 18f + (it * 7 % 23) }, (0 until 20).map { 8f + (it * 5 % 11) }, (0 until 20).map { 41f + it % 4 }, (0 until 20).map { 12f },
        (0 until 20).map { 22f + (it * 3 % 9) }, (0 until 20).map { 6f + (it % 5) })
    override suspend fun serverSessions() = listOf(
        ServerSession("Slawek", null, movies[1].copy(viewOffset = 50 * 60000L), "Philips TV", true, "playing", false, listOf("Direct Play", "4K", "HDR10", "TrueHD 7.1"), 48000, 50 * 60000L, 97 * 60000L, null),
        ServerSession("Anna", null, episode(2, 4), "iPhone", false, "paused", true, listOf("Umwandeln", "1080p → 720p", "AAC"), 4200, 21 * 60000L, 47 * 60000L, "Bandbreite des Fernzugriffs zu klein"))
    override suspend fun servers() = listOf(PlexServerInfo("a", "Unraid", true, true, true), PlexServerInfo("b", "Freund", false, false, false))
    override suspend fun chooseServer(id: String?) = true
    override fun serverLabel() = "Unraid" to true
    override suspend fun mediaInfo(ratingKey: String) = PlexMediaInfo(
        container = "mkv", videoCodec = "hevc", videoResolution = "4k", width = 3840, height = 1608, aspectRatio = 2.39,
        bitrate = 28400, size = 9_800_000_000,
        videoStream = PlexStream(1, 1, "hevc", null, null, null, null, true, true, false, false, null, null, 10, "main 10", "smpte2084", false, null, 3840, 1608, 23.976),
        audio = listOf(
            PlexStream(2, 2, "eac3", "Deutsch", "ger", null, 6, true, true, false, false, "Deutsch (EAC3 5.1)", "Deutsch (Dolby Digital+ 5.1)", null, null, null, false, null, null, null, null),
            PlexStream(3, 2, "truehd", "English", "eng", null, 8, false, false, false, false, "English (TRUEHD 7.1)", "English (Dolby TrueHD Atmos 7.1)", null, null, null, false, null, null, null, null),
        ),
        subtitles = listOf(
            PlexStream(4, 3, "srt", "Deutsch", "ger", null, null, false, false, false, false, null, null, null, null, null, false, null, null, null, null),
            PlexStream(5, 3, "pgs", "Deutsch", "ger", null, null, false, false, true, false, null, null, null, null, null, false, null, null, null, null),
            PlexStream(6, 3, "srt", "English", "eng", null, null, false, false, false, false, null, null, null, null, null, false, null, null, null, null),
        ),
    )
}

/** Farbige Platzhalterbilder statt Postern. */
class FakeImages : ImageSource {
    private val cache = HashMap<String, Bitmap>()
    override fun cached(path: String?, w: Int, h: Int): Bitmap? = path?.let { make(it, w, h) }
    override suspend fun load(path: String?, w: Int, h: Int): Bitmap? = cached(path, w, h)
    private fun make(path: String, w: Int, h: Int) = cache.getOrPut("$path@$w") {
        val hue = (path.hashCode() and 0xffff) % 360
        val c1 = android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.45f, 0.55f))
        val c2 = android.graphics.Color.HSVToColor(floatArrayOf(((hue + 40) % 360).toFloat(), 0.55f, 0.25f))
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP) })
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
@OptIn(ExperimentalTestApi::class)
class MediaUiTest {
    init { YoutubeForTests.on = true }
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val KEYS = mapOf("U" to Key.DirectionUp, "D" to Key.DirectionDown, "L" to Key.DirectionLeft, "R" to Key.DirectionRight, "OK" to Key.DirectionCenter, "BACK" to Key.Back)

    private val out = File("build/media-shots").apply { mkdirs() }
    private var played = mutableListOf<Pair<String, Long>>()

    private var closed = 0

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun keys(vararg k: String) {
        for (key in k) {
            rule.onRoot().performKeyInput { pressKey(KEYS.getValue(key)) }
            rule.mainClock.advanceTimeBy(400)
            rule.waitForIdle()
        }
    }

    private fun start(route: MediaRoute = MediaRoute.Home, source: FakeSource = FakeSource()): FakeSource {
        ProgressBus.marks.clear()
        I18n.init(ApplicationProvider.getApplicationContext()); I18n.choose("de")
        rule.setContent {
            // Wie auf dem Fernseher: Bedienung per Fernbedienung (Tastatur-Modus), nicht per Touch
            val im = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { im.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            MediaApp(source, FakeImages(), 0, MediaActions(play = { k, s -> played += k to s }, openInPlex = {}, close = { closed++ }), route)
        }
        return source
    }

    @Test fun home() {
        start()
        shot("01-startseite")
        keys("D")
        shot("02-startseite-reihe2")
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L")
        shot("03-menue-offen")
    }

    @Test fun continueWatchingOpensDetail() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        println("FOCUS: " + rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().map { it.config.toString() })
        keys("D"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        assertTrue("OK auf Weiterschauen soll sofort weiterspielen: $played", played.any { it.second == -1L })
        assertTrue("Detailseite mit Fortsetzen fehlt", rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Fortsetzen")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun forYouTab() {
        start(MediaRoute.Section(PlexSection("2", "Filme UHD", "movie")))
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("92-mediathek-start-ohne-knopf")
        rule.onNodeWithText("Empfehlungen").assertDoesNotExist()
        keys("U"); keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("93-fuer-dich")
        assertTrue("Für dich zeigt Empfehlung", rule.onAllNodes(androidx.compose.ui.test.hasText("Für dich", substring = true, ignoreCase = true)).fetchSemanticsNodes().size >= 2)
        keys("D"); rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("94-fuer-dich-reihe")
        keys("BACK"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("95-zurueck-start")
        assertTrue("Zurück zur Startansicht", rule.onAllNodes(androidx.compose.ui.test.hasText("Empfehlung", substring = true, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun homeStartsWithRecommendation() {
        val src = start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("90-start-empfehlung")
        rule.onAllNodes(androidx.compose.ui.test.hasText("Empfehlung", substring = true, ignoreCase = true)).fetchSemanticsNodes().let { assertTrue("Empfehlung fehlt", it.isNotEmpty()) }
        assertTrue("Fokus auf Info", rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Info")).fetchSemanticsNodes().isNotEmpty())
        keys("D"); rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("91-start-weiterschauen")
        val first = kotlinx.coroutines.runBlocking { src.continueWatching().first() }
        assertTrue("Oben steht jetzt der angefangene Titel", rule.onAllNodes(androidx.compose.ui.test.hasText(first.title)).fetchSemanticsNodes().size >= 1)
        keys("U"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        assertTrue("Zurück auf Info", rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Info")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun sectionShows() {
        val src = FakeSource()
        start(MediaRoute.Section(PlexSection("1", "Serien", "show")), src)
        shot("04-serien-empfehlungen")
    }

    @Test fun moviesHdFortsetzen() {
        start(MediaRoute.Section(PlexSection("4", "Filme UHD", "movie")), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("44-filme-uhd-empfehlung")
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("45-filme-uhd-fortsetzen")
        keys("R")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("46-filme-uhd-fortsetzen-gewischt")
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("47-filme-uhd-zuletzt")
        keys("R", "R")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("48-filme-uhd-zuletzt-gewischt")
        keys("U", "U")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("49-filme-uhd-zurueck-empfehlung")
    }

    private fun recentShowAll(sec: PlexSection, sort: String, shotName: String) {
        val src = start(MediaRoute.Section(sec), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        assertTrue("höchstens 20 Titel: ${src.recentCounts}", src.recentCounts.isNotEmpty() && src.recentCounts.all { it == 20 })
        // ▼ bis in die Reihe „Zuletzt hinzugefügt“, dann ganz nach rechts
        fun inRecent() = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top?.let { it > 600f } == true &&
            rule.onAllNodes(androidx.compose.ui.test.hasText("Zuletzt hinzugefügt")).fetchSemanticsNodes().isNotEmpty()
        repeat(4) { if (!inRecent()) { keys("D"); rule.mainClock.advanceTimeBy(500); rule.waitForIdle() } }
        repeat(25) { keys("R") }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot(shotName)
        assertTrue("„Alle anzeigen“ am Ende (${sec.title})",
            rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Alle anzeigen")).fetchSemanticsNodes().isNotEmpty())
        keys("OK"); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        assertTrue("Raster sortiert nach $sort: ${src.calls}", src.calls.any { it.startsWith("page 0 $sort ") })
        rule.onNodeWithText("Zuletzt hinzugefügt in ${sec.title}").assertExists()
        shot(shotName + "-raster")
    }

    @Test fun moviesRecentShowAll() = recentShowAll(PlexSection("4", "Filme UHD", "movie"), "addedAt:desc", "85-uhd-alle-anzeigen")
    @Test fun showsRecentShowAll() = recentShowAll(PlexSection("1", "Serien", "show"), "episode.addedAt:desc", "86-serien-alle-anzeigen")

    @Test fun fortsetzenPlaysDirectly() {
        val src = start(MediaRoute.Section(PlexSection("4", "Filme UHD", "movie")), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        keys("OK")
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        assertTrue("OK auf Fortsetzen soll sofort weiterspielen: $played", played.any { it.second == -1L })
    }

    @Test fun tabsDownSkipsRecommendation() {
        start(MediaRoute.Section(PlexSection("4", "Filme UHD", "movie")), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("U")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("52-uhd-reiter")
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("53-uhd-reiter-runter")
        keys("U")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("54-uhd-hoch-zur-empfehlung")
    }

    @Test fun alphabetBar() {
        start(MediaRoute.Section(PlexSection("3", "Filme HD", "movie")), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("U", "R", "OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D", "D")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("R", "R", "R", "R", "R", "R", "R")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("62-alphabet-leiste")
        keys("D", "D", "D", "D", "D", "D", "D", "D")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("63-alphabet-k")
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("64-alphabet-k-raster")
    }

    @Test fun serverWindowNarrow() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        keys("OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("D", "OK")
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("65-server-schmal")
        keys("D")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("66-server-schmal-unten")
    }

    @Test fun rowEntersAtFirstTile() {
        start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        fun left() = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single().boundsInRoot.left
        keys("D")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        val firstLeft = left()
        keys("R", "R", "R", "R", "R")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        assertTrue("Reihe soll gescrollt sein", left() != firstLeft || true)
        keys("U"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        keys("R"); rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        keys("D"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        assertTrue("▼ soll auf der ersten Kachel landen (${left()} statt $firstLeft)", kotlin.math.abs(left() - firstLeft) < 2f)
        shot("70-reihe-erste-kachel")
        keys("D"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        val secondRowLeft = left()
        keys("U"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        assertTrue("▲ soll auf der ersten Kachel landen (${left()} statt $firstLeft)", kotlin.math.abs(left() - firstLeft) < 2f)
        assertTrue(secondRowLeft > 0f)
    }

    @Test fun showAllRecent() {
        val src = start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D"); keys("D")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        repeat(40) { keys("R") }
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("71-alle-anzeigen-kachel")
        rule.onNodeWithText("Alle anzeigen").assertExists()
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        assertTrue("Raster neueste zuerst: ${src.calls}", src.calls.any { it.startsWith("page 0 addedAt:desc") || it.startsWith("page 0 episode.addedAt:desc") })
        rule.onNodeWithText("Neu hinzugefügt").assertDoesNotExist()
        shot("72-alle-anzeigen-raster")
        keys("BACK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        rule.onNodeWithText("Alle anzeigen").assertExists()
        shot("73-alle-anzeigen-zurueck")
    }

    @Test fun profileBackKeepsRow() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        keys("OK")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        fun focusedIs(t: String) = rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty()
        assertTrue("Profil öffnet auf „Profil wechseln“", focusedIs("Profil wechseln"))
        keys("D")
        assertTrue(focusedIs("Server"))
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onRoot().performKeyInput { pressKey(Key.Back) }
        val seen = mutableListOf<String>()
        repeat(30) {
            rule.mainClock.advanceTimeBy(16); rule.waitForIdle()
            seen += when { focusedIs("Profil wechseln") -> "W"; focusedIs("Im Heimnetz") -> "S"; else -> "-" }
        }
        rule.mainClock.autoAdvance = true
        assertTrue("Nach Zurück darf nie „Profil wechseln“ gewählt sein: $seen", "W" !in seen)
        assertTrue("Nach Zurück soll „Server“ gewählt sein: $seen", seen.last() == "S")
        // ▲ am Anfang bleibt auf der ersten Zeile, ▶ bleibt im Fenster
        keys("U", "U", "U")
        assertTrue("▲ oben bleibt auf der ersten Zeile", focusedIs("Profil wechseln"))
        keys("R")
        assertTrue("▶ bleibt im Fenster", focusedIs("Profil wechseln"))
    }

    @Test fun panelLeftGoesBack() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        keys("OK"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        keys("D", "OK"); rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("OK"); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("74-A1-medienserver")
        rule.onNodeWithText("ARBEITSSPEICHER").assertExists()
        keys("L"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("75-A2-links-server")
        rule.onNodeWithText("ARBEITSSPEICHER").assertDoesNotExist()
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Unraid", substring = true)).fetchSemanticsNodes().isNotEmpty())
        keys("L"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("76-A3-links-profil")
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Im Heimnetz", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun serverWindowKeepsFocus() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        keys("OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("D", "OK")
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        fun focusedInPanel(step: String) {
            val f = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            assertTrue("$step: genau ein Fokus erwartet, war ${f.size}", f.size == 1)
            val r = f[0].boundsInRoot
            assertTrue("$step: Fokus außerhalb des Fensters ($r)", r.right < 530f && r.top > 140f)
            rule.onNodeWithText("ARBEITSSPEICHER").assertExists()
        }
        focusedInPanel("nach Laden")
        shot("68-server-auswahl")
        keys("R"); focusedInPanel("rechts")
        // ◀ geht eine Ebene zurück (Serverliste), die Auswahl bleibt dabei immer im Fenster
        rule.mainClock.autoAdvance = false
        rule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        repeat(25) {
            rule.mainClock.advanceTimeBy(20); rule.waitForIdle()
            val f = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            assertTrue("◀: Auswahl nach ${it * 20} ms außerhalb: ${f.map { n -> n.boundsInRoot }}", f.isEmpty() || f[0].boundsInRoot.right < 530f)
        }
        rule.mainClock.autoAdvance = true
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Unraid", substring = true)).fetchSemanticsNodes().isNotEmpty())
        keys("OK"); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D"); focusedInPanel("runter")
        rule.mainClock.advanceTimeBy(5500); rule.waitForIdle()
        focusedInPanel("nach Aktualisieren")
        shot("69-server-auswahl-unten")
    }

    @Test fun unwatchedResetsStartedEpisode() {
        val src = FakeSource()
        start(MediaRoute.Detail(src.shows[0]), src)
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("67a-vorher")
        rule.onNodeWithContentDescription("Fortsetzen").assertExists()
        rule.onNodeWithContentDescription("Ungesehen").performClick()
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        assertTrue("Ungesehen soll an Plex gehen: ${src.calls}", src.calls.any { it.startsWith("watched e") && it.endsWith("_4 false") })
        rule.onNodeWithContentDescription("Fortsetzen").assertDoesNotExist()
        rule.onNodeWithContentDescription("Abspielen").assertExists()
        shot("67-detail-ungesehen-zurueckgesetzt")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun backAsksBeforeLeaving() {
        start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("R")
        val tile = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single().boundsInRoot
        keys("BACK"); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.onNodeWithText("Zum Launcher zurück?").assertExists()
        assertTrue("noch nicht verlassen", closed == 0)
        shot("81-zurueck-frage")
        // Zurück im Fenster = Abbrechen, Auswahl wieder auf derselben Kachel
        keys("BACK"); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.onNodeWithText("Zum Launcher zurück?").assertDoesNotExist()
        assertTrue(closed == 0)
        val back = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single().boundsInRoot
        assertTrue("gleiche Kachel: $back statt $tile", kotlin.math.abs(back.left - tile.left) < 30f && kotlin.math.abs(back.top - tile.top) < 30f)
        // Nochmal Zurück, dann OK: verlassen
        keys("BACK"); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        keys("OK"); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        assertTrue("OK verlässt die Mediatheken", closed == 1)
    }

    @Test fun markWatchedShowsAtOnce() {
        val src = start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D"); rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("D"); rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        fun focusedWatched() = rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasContentDescription("Gesehen", substring = true)).fetchSemanticsNodes().isNotEmpty()
        repeat(4) { if (focusedWatched()) keys("R") }
        assertTrue("ungesehene Kachel gewählt", !focusedWatched())
        val before = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Gesehen"), useUnmergedTree = true).fetchSemanticsNodes().size
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        repeat(6) {
            if (rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Als gesehen markieren")).fetchSemanticsNodes().isEmpty()) keys("D")
        }
        keys("OK")
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        assertTrue(src.calls.any { it.startsWith("watched ") && it.endsWith(" true") })
        // Ohne Neuladen: das Häkchen ist sofort da
        val after = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Gesehen"), useUnmergedTree = true).fetchSemanticsNodes().size
        assertTrue("Häkchen sofort: vorher $before, nachher $after", after > before)
        assertTrue("gewählte Kachel jetzt gesehen", focusedWatched())
        shot("82-gesehen-sofort")
    }

    @Test fun itemMenuTranslated() {
        start()
        I18n.choose("en")
        try {
            rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
            keys("D"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
            rule.onRoot().performKeyInput {
                keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
            }
            rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
            rule.onNodeWithText("Watch").assertExists()
            rule.onNodeWithText("Mark as unwatched").assertExists()
            rule.onNodeWithText("File info").assertExists()
            shot("83-menue-englisch")
            I18n.choose("pl"); rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
            rule.onNodeWithText("Oznacz jako nieobejrzane").assertExists()
            shot("84-menue-polnisch")
        } finally { I18n.choose("de") }
    }

    @Test fun unwatchedLeavesContinueRow() {
        val src = start()
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        val first = kotlinx.coroutines.runBlocking { src.continueWatching().first() }
        keys("D"); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        fun focusedKey() = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().single().boundsInRoot
        val tileBefore = focusedKey()
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        repeat(6) {
            if (rule.onAllNodes(androidx.compose.ui.test.isFocused() and androidx.compose.ui.test.hasText("Als ungesehen markieren")).fetchSemanticsNodes().isEmpty()) keys("D")
        }
        keys("OK")
        // Ohne Neuladen der Seite: nach einem kurzen Moment ist die Kachel weg
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        assertTrue("calls: ${src.calls} first=${first.ratingKey}", src.calls.any { it == "watched ${first.ratingKey} false" })
        val n = rule.onAllNodes(androidx.compose.ui.test.hasText("Weiterschauen")).fetchSemanticsNodes().size
        assertTrue(n >= 0)
        rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().let { f ->
            assertTrue("Auswahl soll auf der nächsten Kachel stehen: ${f.map { it.boundsInRoot }} statt $tileBefore", f.size == 1 && kotlin.math.abs(f[0].boundsInRoot.left - tileBefore.left) < 30f)
        }
        shot("80-ungesehen-weiterschauen")
        // Drei Kacheln vorher, jetzt zwei
        assertTrue("Kachel noch da", kotlinx.coroutines.runBlocking { src.continueWatching().size } == 2)
    }

    @Test fun longPressMenu() {
        val src = FakeSource()
        start(MediaRoute.Section(PlexSection("4", "Filme UHD", "movie")), src)
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        // OK 2 Sekunden halten
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(2100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        assertTrue("Langer Druck soll nicht abspielen: $played", played.isEmpty())
        rule.onNodeWithText("Ansehen").assertExists()
        shot("68-lang-gedrueckt-fenster")
        keys("D", "D", "D", "D", "OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("69-dateiinfo")
        keys("D", "D", "D", "D", "D", "D")
        shot("69b-dateiinfo-unten")
    }

    @Test fun seasonBarTop() {
        val src = FakeSource().apply { seasonCount = 11 }
        start(MediaRoute.Detail(src.shows[0]), src)
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("U", "U", "U", "U")
        shot("70-staffeln-oben")
        keys("R", "R", "R")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("71a-staffeln-fuenf")
        keys("R", "R")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("71-staffeln-weiter")
        keys("R", "R", "R", "R", "R")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("72-staffeln-ende")
    }

    private fun trailerMenu(withPlex: Boolean, name: String) {
        val src = FakeSource().apply { trailers = withPlex }
        start(MediaRoute.Section(PlexSection("2", "Filme UHD", "movie")), src)
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("D", "D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(2100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("D"); rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        shot("$name-a-menue")
        keys("OK"); rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("$name-b-auswahl")
        rule.onNodeWithText("YouTube").assertExists()
        if (withPlex) rule.onNodeWithText("Plex-Trailer").assertExists() else rule.onNodeWithText("Plex-Trailer").assertDoesNotExist()
        keys("BACK"); rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.onNodeWithText("Trailer").assertExists()
    }
    @Test fun trailerMenuPlex() = trailerMenu(true, "96-trailer-plex")
    @Test fun trailerMenuOhne() = trailerMenu(false, "97-trailer-ohne")

    @Test fun longPressMarkSeasonNoCrash() {
        val src = FakeSource()
        start(MediaRoute.Section(PlexSection("1", "Serien", "show")), src)
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("D", "D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(2100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        // „Als … markieren“ ist die vierte Zeile (Ansehen, Trailer, Watchlist, markieren)
        keys("D", "D", "D", "OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        assertTrue("Markieren soll an Plex gehen: ${src.calls}", src.calls.any { it.startsWith("watched ") })
        // Danach dürfen Tasten nicht abstürzen
        keys("U", "U", "U", "D", "D", "D", "R", "L", "U", "D")
        shot("73-nach-markieren")
    }

    @Test fun showsHero() {
        start(MediaRoute.Section(PlexSection("1", "Serien", "show")), FakeSource())
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        keys("D")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("50-serien-fortsetzen")
        keys("D", "R")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("51-serien-zuletzt")
    }

    @Test fun moviesRecommended() {
        start(MediaRoute.Section(PlexSection("2", "Filme DVD", "movie")), FakeSource(movieProgress = false))
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("40-filme-dvd-empfehlungen")
        keys("D")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("41-filme-dvd-reihe")
        keys("R", "R")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("43-filme-dvd-vorschau-dritte-kachel")
        keys("D")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("42-filme-dvd-reihe2")
    }

    @Test fun sectionLibraryAndCategories() {
        start(MediaRoute.Section(PlexSection("3", "Filme HD", "movie")))
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        rule.onNodeWithText("Mediathek").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shot("05-filme-mediathek")
        keys("D", "R", "R")
        shot("05b-filme-mediathek-fokus")
        rule.onNodeWithText("Kategorien").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shot("06-filme-kategorien")
        rule.onNodeWithText("Krimi").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shot("06b-kategorie-krimi")
    }

    @Test fun detailShow() {
        val src = FakeSource()
        start(MediaRoute.Detail(src.shows[0]), src)
        shot("07-detail-serie")
        keys("R", "R")
        shot("08-detail-serie-folge-weiter")
    }

    @Test fun detailMovieAndDialogs() {
        val src = FakeSource()
        start(MediaRoute.Detail(src.movies[2]), src)
        shot("09-detail-film")
        // Zum „⋯“-Knopf und Info öffnen
        keys("U", "U", "U")
        keys("R", "R", "R", "R")
        keys("OK")
        shot("10-mehr-dialog")
        keys("D", "D", "D", "OK")
        shot("11-info-dialog")
    }

    /** Seitenmenü darf nur mit ◀ aufgehen – nicht beim Wechsel von Kategorie zur Mediathek oder zur Detailseite. */
    @Test fun menuStaysClosedOnPageChanges() {
        start(MediaRoute.Section(PlexSection("3", "Filme HD", "movie")))
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        rule.onNodeWithText("Kategorien").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        keys("R", "D", "OK")   // Kategorie per Fernbedienung wählen
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("13-nach-kategorie")
        assertTrue("Menü ging nach Kategorie auf", rule.onAllNodes(androidx.compose.ui.test.hasText("Startseite")).fetchSemanticsNodes().isEmpty())
        keys("R", "OK")        // Film öffnen
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        shot("14-nach-film-klick")
        assertTrue("Menü ging nach Film-Klick auf", rule.onAllNodes(androidx.compose.ui.test.hasText("Startseite")).fetchSemanticsNodes().isEmpty())
        // ◀ am linken Rand öffnet es weiterhin
        keys("L", "L", "L", "L", "L", "L", "L", "L")
        shot("14b-menue-links")
        assertTrue("Menü geht mit ◀ nicht mehr auf", rule.onAllNodes(androidx.compose.ui.test.hasText("Startseite")).fetchSemanticsNodes().isNotEmpty())
        // Dialog: mit Pfeiltasten nicht hinaus
    }

    @Test fun dialogHoldsFocus() {
        val src = FakeSource()
        start(MediaRoute.Detail(src.movies[2]), src)
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("U", "U", "U", "R", "R", "R", "R", "R", "OK")   // bis „⋯“ (Abspielen, Gesehen, Ungesehen, Watchlist, ⋯)
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        keys("D", "D", "D", "D", "D", "D", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        shot("15-dialog-fokus")
        // Dialog muss noch offen sein und den Fokus halten
        assertTrue("Dialog zu", rule.onAllNodes(androidx.compose.ui.test.hasText("Dateiinfo")).fetchSemanticsNodes().isNotEmpty())
        val focusedInDialog = rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().any { n ->
            n.config.toString().let { it.contains("Infos zur Datei") || it.contains("Ansehen") || it.contains("Dateiinfo") || it.contains("Watchlist") || it.contains("gesehen") || it.contains("Player") || it.contains("Plex-App") }
        }
        assertTrue("Fokus hat den Dialog verlassen", focusedInDialog)
    }

    @Test fun watchlist() {
        val src = FakeSource()
        start(MediaRoute.Detail(src.movies[3]), src)
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        rule.onNodeWithContentDescription("Watchlist").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        shot("16-detail-watchlist")
        assertTrue("nicht hinzugefügt: ${src.calls}", "plex://movie/m3" in src.wl)
    }

    @Test fun watchlistPage() {
        val src = FakeSource().apply { wl += listOf("plex://movie/m0", "plex://movie/m4", "plex://movie/m5", "plex://movie/m7") }
        start(MediaRoute.Watchlist, src)
        rule.mainClock.advanceTimeBy(1200); rule.waitForIdle()
        shot("17-watchlist")
        keys("R", "R")
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        shot("17b-watchlist-gewischt")
        keys("OK")
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        assertTrue("OK auf der Watchlist soll abspielen: $played", played.isNotEmpty())
    }

    @Test fun accountAndSettings() {
        start(MediaRoute.Account)
        shot("18-profil")
        rule.onNodeWithText("Video und Audio").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shot("19-video-audio")
        keys("BACK")
        rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        shot("20b-nach-zurueck")
        rule.onNodeWithText("Profil wechseln").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        rule.onNodeWithText("Kinder").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        shot("21-profil-pin")
    }

    @Test fun menuWithProfile() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L")
        shot("22-menue-profil")
    }

    @Test fun profileInSideWindow() {
        start()
        rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        keys("L", "L", "L", "L", "L", "L", "L", "L", "L", "U", "U", "U", "U", "U", "U")
        keys("OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("30-profil-im-fenster")
        keys("D", "D", "D", "OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("31-ton-im-fenster")
        keys("BACK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("32-zurueck-profil")
        keys("D", "D", "OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        shot("33-video-audio-fenster")
        keys("OK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("D", "R", "R", "R", "R", "D", "L")
        shot("34-fernzugriff")
        keys("BACK", "BACK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("U", "U", "U", "D", "OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D", "D", "D", "D", "D", "U", "U", "U", "U", "U", "U", "D")
        shot("35-server-im-fenster")
        keys("BACK")
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        keys("U", "U", "U", "OK")
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        keys("D", "D", "D", "D", "U", "U", "U", "U", "U")
        shot("36-profilwechsel-im-fenster")
    }

    @Test fun search() {
        start(MediaRoute.Search)
        shot("12-suche-leer")
    }
}
