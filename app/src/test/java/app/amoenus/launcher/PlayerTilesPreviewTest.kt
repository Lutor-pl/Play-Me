package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau: Plex Player und Play Me in der Favoritenleiste (Standard / Monochrom) und unter „Alle Apps“. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class PlayerTilesPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shot(name: String, mono: Boolean, allApps: Boolean) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Profiles.init(ctx); I18n.init(ctx); I18n.choose("de")
        ctx.getSharedPreferences("plex_engine" + Profiles.suffix, 0).edit()
            .putString("token", "p:" + Base64.encodeToString("test".toByteArray(), Base64.NO_WRAP)).commit()
        val state = LauncherState(LauncherPrefs(ctx)).apply {
            plexConfigured = true
            setAppsForTest(listOf("Musik", "Nachrichten", "Sport", "Videos").mapIndexed { i, n -> AppEntry("demo.app$i", "demo.app$i.Main", n, isTvApp = true) } +
                AppEntry(PLAY_ME_PACKAGE, "app.amoenus.launcher.PlayMeActivity", "Play Me", true))
            toggleFavorite(PLEX_PLAYER_PKG); toggleFavorite(PLAY_ME_PACKAGE)
            (0 until 4).forEach { toggleFavorite("demo.app$it") }
            chooseAppsDesign(if (mono) AppsDesign.Monochrome else AppsDesign.Standard)
        }
        rule.setContent {
            CompositionLocalProvider(LocalLook provides state.look(), LocalArtworkSource provides ArtworkSource(AppRepository(ctx), ArtworkCache(4 * 1024 * 1024))) {
                if (allApps) Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex]).padding(48.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(PLEX_PLAYER_ENTRY, AppEntry(PLAY_ME_PACKAGE, "x", "Play Me", true), AppEntry("demo.app0", "x", "Musik", true)).forEach {
                            AppCard(it, {}, {}, Modifier.width(220.dp))
                        }
                    }
                } else HomeScreen(state, PlexEngine(ctx), WeatherController(ctx), Wallpapers(ctx), homeButtonReady = true, focusTick = 0,
                    onLaunch = {}, onMenu = {}, onOpenAllApps = {}, onOpenSettings = {}, onOpenPlexItem = {}, onPlayPlexItem = {}, onRefreshPlex = {})
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun leisteStandard() = shot("player-leiste-standard", false, false)
    @Test fun leisteMonochrom() = shot("player-leiste-mono", true, false)
    @Test fun alleAppsStandard() = shot("player-alleapps-standard", false, true)
    @Test fun alleAppsMonochrom() = shot("player-alleapps-mono", true, true)
}
