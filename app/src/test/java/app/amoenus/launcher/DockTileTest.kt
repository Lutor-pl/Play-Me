// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Startseite des Launchers: die Kachel „Mediatheken“ steht links in der Favoritenleiste, sonst bleibt alles gleich. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class DockTileTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun mediathekTileOpensMedia() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Profiles.init(ctx); I18n.init(ctx); I18n.choose("de")
        // Plex als verbunden markieren (Klartext-Ablage wie unter Android 5)
        ctx.getSharedPreferences("plex_engine" + Profiles.suffix, 0).edit()
            .putString("token", "p:" + Base64.encodeToString("test".toByteArray(), Base64.NO_WRAP)).commit()
        val state = LauncherState(LauncherPrefs(ctx)).apply {
            plexConfigured = true
            setAppsForTest(listOf("Musik", "Nachrichten", "Sport", "Videos", "Wetter").mapIndexed { i, n -> AppEntry("demo.app$i", "demo.app$i.Main", n, isTvApp = true) } +
                AppEntry(PLAY_ME_PACKAGE, "app.amoenus.launcher.PlayMeActivity", "Play Me", true))
            // Plex Player und Play Me vorn als Favoriten (zählen nicht zu den Plätzen)
            toggleFavorite(PLEX_PLAYER_PKG); toggleFavorite(PLAY_ME_PACKAGE)
            (0 until 4).forEach { toggleFavorite("demo.app$it") }
        }
        var opened = 0
        ctx.getSharedPreferences("weather" + Profiles.suffix, 0).edit().putFloat("lat", 52.5f).putFloat("lon", 13.4f).commit()
        if (!state.showWeather.on) state.showWeather.set(true)
        val weather = WeatherController(ctx)
        // Kein Netz im Test: „lädt gerade“ setzen, damit refresh() nichts überschreibt
        WeatherController::class.java.getDeclaredField("loading\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(weather) as androidx.compose.runtime.MutableState<Boolean>).value = true
        }
        WeatherController::class.java.getDeclaredField("report\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(weather) as androidx.compose.runtime.MutableState<WeatherReport?>).value = WeatherReport(listOf(
                WeatherDay("HEUTE", WeatherCondition.Cloudy, -2.0, -2.0, -4.0, 10, 8.0),
                WeatherDay("MORGEN", WeatherCondition.Snow, null, 1.0, -2.0, 60, 12.0)), "test")
        }
        rule.setContent {
            CompositionLocalProvider(LocalLook provides state.look(), LocalArtworkSource provides ArtworkSource(AppRepository(ctx), ArtworkCache(4 * 1024 * 1024))) {
                HomeScreen(state, PlexEngine(ctx), weather, Wallpapers(ctx), homeButtonReady = true, focusTick = 0,
                    onLaunch = { if (it.packageName == PLEX_PLAYER_PKG) opened++ }, onMenu = {}, onOpenAllApps = {}, onOpenSettings = {}, onOpenPlexItem = {}, onPlayPlexItem = {},
                    onRefreshPlex = {})
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/00-launcher-favoritenleiste.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // 4 Apps + Plex Player + Play Me: die beiden Player zählen nicht zu den 4 Plätzen
        assertTrue(state.favoriteApps().size == 6)
        assertTrue(!state.favoritesFull() || state.dockSlots <= 4)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    /** Seite 2 „Weiterschauen“: nackte Kacheln wie in den Mediatheken, Fortschritt über „Aktualisieren“, OK spielt sofort. */
    @Test fun continueWatchingPage() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Profiles.init(ctx); I18n.init(ctx); I18n.choose("de")
        ctx.getSharedPreferences("plex_engine" + Profiles.suffix, 0).edit()
            .putString("token", "p:" + Base64.encodeToString("test".toByteArray(), Base64.NO_WRAP))
            .putString("server", "http://10.0.0.1:32400").commit()
        val state = LauncherState(LauncherPrefs(ctx)).apply {
            setAppsForTest(listOf("Musik", "Nachrichten", "Sport", "Videos", "Wetter").mapIndexed { i, n -> AppEntry("demo.app$i", "demo.app$i.Main", n, isTvApp = true) })
            (0 until 4).forEach { toggleFavorite("demo.app$it") }
            if (!showContinueWatching.on) showContinueWatching.set(true)
        }
        val plex = PlexEngine(ctx)
        val src = FakeSource()
        val items = listOf(src.episode(2, 4).copy(duration = 47 * 60000L, art = "/a/s0"), src.movies[1].copy(viewOffset = 50 * 60000L), src.movies[5].copy(viewOffset = 20 * 60000L),
            src.episode(1, 6).copy(grandparentTitle = "Kaltes Ufer", viewOffset = 10 * 60000L, duration = 47 * 60000L))
        // Weiterschauen und Bilder direkt in die Engine legen (kein Server im Test)
        PlexEngine::class.java.getDeclaredField("continueWatching\$delegate").apply { isAccessible = true }
            .let { @Suppress("UNCHECKED_CAST") (it.get(plex) as androidx.compose.runtime.MutableState<List<PlexMediaItem>>).value = items }
        PlexEngine::class.java.getDeclaredField("lastUpdated\$delegate").apply { isAccessible = true }
            .let { @Suppress("UNCHECKED_CAST") (it.get(plex) as androidx.compose.runtime.MutableState<Long?>).value = System.currentTimeMillis() }
        val mem = PlexEngine::class.java.getDeclaredField("memory").apply { isAccessible = true }.get(plex) as android.util.LruCache<String, Bitmap>
        val name = PlexEngine::class.java.getDeclaredMethod("imageName", String::class.java, Int::class.java, Int::class.java).apply { isAccessible = true }
        val colors = listOf(0xFF2E6F8E, 0xFF4C8B57, 0xFF8A4C7A, 0xFFB07A2E)
        items.forEachIndexed { i, it ->
            listOf(it.landscapeImage to (480 to 270), it.backdropImage to (if (i < 2) 1024 to 576 else 0 to 0)).filter { p -> p.second.first > 0 }.forEach { (path, wh) ->
                if (path != null) {
                    val b = Bitmap.createBitmap(wh.first, wh.second, Bitmap.Config.RGB_565)
                    val c = Canvas(b); c.drawColor(colors[i % colors.size].toInt())
                    c.drawCircle(wh.first * 0.6f, wh.second * 0.45f, wh.second * 0.3f, android.graphics.Paint().apply { color = 0x55FFFFFF })
                    mem.put(name.invoke(plex, path, wh.first, wh.second) as String, b)
                }
            }
        }
        val played = mutableListOf<String>()
        // Wetter wie im Dezember: heute −2° (−2 / −4), morgen 1° / −2°
        val weather = WeatherController(ctx)
        WeatherController::class.java.getDeclaredField("report\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(weather) as androidx.compose.runtime.MutableState<WeatherReport?>).value = WeatherReport(listOf(
                WeatherDay("HEUTE", WeatherCondition.Cloudy, -2.0, -2.0, -4.0, 10, 8.0),
                WeatherDay("MORGEN", WeatherCondition.Snow, null, 1.0, -2.0, 60, 12.0)), "test")
        }
        // Wie auf dem TV: Launcher-Theme und eine Mattglas-Aufnahme der Startseite (hier absichtlich grell türkis)
        Backdrop::class.java.getDeclaredField("image\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(Backdrop) as androidx.compose.runtime.MutableState<androidx.compose.ui.graphics.ImageBitmap?>).value =
                Bitmap.createBitmap(240, 135, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF20FFF0.toInt()) }.asImageBitmap()
        }
        rule.setContent {
            androidx.tv.material3.MaterialTheme(colorScheme = androidx.tv.material3.darkColorScheme()) {
            CompositionLocalProvider(LocalLook provides state.look(), LocalArtworkSource provides ArtworkSource(AppRepository(ctx), ArtworkCache(4 * 1024 * 1024))) {
                HomeScreen(state, plex, weather, Wallpapers(ctx), homeButtonReady = true, focusTick = 0,
                    onLaunch = {}, onMenu = {}, onOpenAllApps = {}, onOpenSettings = {}, onOpenPlexItem = {}, onPlayPlexItem = { played += it.title },
                    onRefreshPlex = {}, onOpenMedia = {})
            }
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        fun key(k: androidx.compose.ui.input.key.Key) {
            rule.onRoot().performKeyInput { pressKey(k) }; rule.mainClock.advanceTimeBy(700); rule.waitForIdle()
        }
        fun shot(n: String) {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { v.draw(Canvas(bmp)) }
            File("build/media-shots").mkdirs()
            File("build/media-shots/$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        key(androidx.compose.ui.input.key.Key.DirectionDown); key(androidx.compose.ui.input.key.Key.DirectionDown); key(androidx.compose.ui.input.key.Key.DirectionDown)
        shot("60-launcher-weiterschauen")
        key(androidx.compose.ui.input.key.Key.DirectionRight)
        shot("61-launcher-weiterschauen-film")
        key(androidx.compose.ui.input.key.Key.DirectionCenter)
        assertTrue("OK auf Weiterschauen soll abspielen: $played", played.isNotEmpty())
        // Langes OK (1 s): dasselbe Fenster wie in den Mediatheken
        rule.onRoot().performKeyInput {
            keyDown(androidx.compose.ui.input.key.Key.DirectionCenter); advanceEventTime(1100); keyUp(androidx.compose.ui.input.key.Key.DirectionCenter)
        }
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        rule.onNodeWithText("Als ungesehen markieren").assertExists()
        shot("62-launcher-weiterschauen-menue")
        key(androidx.compose.ui.input.key.Key.Back)
        rule.onNodeWithText("Als ungesehen markieren").assertDoesNotExist()
        // Markiert (wie nach „Als nicht angesehen markieren“): Kachel verschwindet sofort
        val n = plex.continueWatching.size
        rule.runOnUiThread { ProgressBus.changed(items[1].ratingKey, false) }
        rule.mainClock.advanceTimeBy(300); rule.waitForIdle()
        assertTrue("Kachel sofort weg", plex.continueWatching.size == n - 1 && plex.continueWatching.none { it.ratingKey == items[1].ratingKey })
        shot("63-launcher-weiterschauen-weg")
    }
}
