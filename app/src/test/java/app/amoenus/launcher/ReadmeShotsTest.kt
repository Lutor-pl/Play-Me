// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Bilder fürs README: nur erfundene Titel und gemalte Landschaften, keine echten Filme, Fotos oder Namen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class ReadmeShotsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val out = File("build/readme-shots").apply { mkdirs() }

    private val palettes = listOf(
        intArrayOf(0xFF1B2A4A.toInt(), 0xFFE8875A.toInt(), 0xFFFFD27A.toInt(), 0xFF2B2140.toInt(), 0xFF173A4F.toInt()),
        intArrayOf(0xFF0E2A3A.toInt(), 0xFF5FA8C8.toInt(), 0xFFEFF6F8.toInt(), 0xFF1D3B4A.toInt(), 0xFF0F4C5C.toInt()),
        intArrayOf(0xFF2A1A3A.toInt(), 0xFFB05A8A.toInt(), 0xFFFFB0C8.toInt(), 0xFF3A2450.toInt(), 0xFF2A3A6A.toInt()),
        intArrayOf(0xFF102A1E.toInt(), 0xFF6FA86A.toInt(), 0xFFF4E9A0.toInt(), 0xFF1E3A26.toInt(), 0xFF24503A.toInt()),
    )

    /** Gemalte Landschaft: Himmel, Sonne, zwei Bergketten, Wasser. */
    private fun scene(w: Int, h: Int, p: IntArray): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, w.toFloat(), h * 0.62f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h * 0.62f, p[0], p[1], Shader.TileMode.CLAMP) })
        c.drawCircle(w * 0.68f, h * 0.42f, h * 0.13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p[2] })
        fun ridge(base: Float, amp: Float, color: Int, seed: Int) {
            val path = Path(); path.moveTo(0f, h.toFloat())
            var x = 0f
            while (x <= w) { path.lineTo(x, base - amp * (0.5f + 0.5f * kotlin.math.sin((x / w) * 9f + seed) * kotlin.math.cos((x / w) * 4f + seed * 2))); x += w / 60f }
            path.lineTo(w.toFloat(), h.toFloat()); path.close()
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }
        ridge(h * 0.62f, h * 0.22f, p[3], 1)
        ridge(h * 0.66f, h * 0.12f, (p[3] and 0x00FFFFFF) or 0xCC000000.toInt(), 3)
        c.drawRect(0f, h * 0.64f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, h * 0.64f, 0f, h.toFloat(), p[4], 0xFF05080C.toInt(), Shader.TileMode.CLAMP) })
        val glint = Paint().apply { color = (p[2] and 0x00FFFFFF) or 0x66000000 }
        for (i in 0 until 7) c.drawRect(w * 0.6f + (i % 3) * 18f, h * (0.68f + i * 0.035f), w * 0.76f - (i % 2) * 22f, h * (0.68f + i * 0.035f) + 3f, glint)
        return b
    }

    private fun shot(name: String) {
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File(out, "$name.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private lateinit var state: LauncherState
    private lateinit var plex: PlexEngine
    private lateinit var weather: WeatherController
    private lateinit var ctx: Context

    private fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        Profiles.init(ctx); I18n.init(ctx); I18n.choose("en")
        ctx.getSharedPreferences("plex_engine" + Profiles.suffix, 0).edit()
            .putString("token", "p:" + Base64.encodeToString("test".toByteArray(), Base64.NO_WRAP))
            .putString("server", "http://10.0.0.1:32400").commit()
        state = LauncherState(LauncherPrefs(ctx)).apply {
            plexConfigured = true
            setAppsForTest(listOf("Music", "News", "Sports", "Videos", "Weather", "Radio", "Photos", "Podcasts", "Files", "Games", "Fitness", "Kids").mapIndexed { i, n -> AppEntry("demo.app$i", "demo.app$i.Main", n, isTvApp = true) } +
                AppEntry(PLAY_ME_PACKAGE, "app.amoenus.launcher.PlayMeActivity", "Play Me", true))
            toggleFavorite(PLEX_PLAYER_PKG); toggleFavorite(PLAY_ME_PACKAGE)
            (0 until 4).forEach { toggleFavorite("demo.app$it") }
            if (!showNewOnPlex.on) showNewOnPlex.set(true)
            if (!showWeather.on) showWeather.set(true)
        }
        plex = PlexEngine(ctx)
        val titles = listOf("Northern Lights", "Harbour Fog", "The Last Ferry", "Low Tide")
        val featured = FakeSource().movies.take(4).mapIndexed { i, m -> m.copy(title = titles[i], art = "/readme/a$i", thumb = "/readme/t$i",
            summary = "An invented story for this preview. A detective returns to his coastal home town, where an old case breaks open again – between fog, ferries and silent neighbours.",
            genres = listOf("Crime", "Drama")) }
        PlexEngine::class.java.getDeclaredField("featured\$delegate").apply { isAccessible = true }
            .let { @Suppress("UNCHECKED_CAST") (it.get(plex) as androidx.compose.runtime.MutableState<List<PlexMediaItem>>).value = featured }
        PlexEngine::class.java.getDeclaredField("lastUpdated\$delegate").apply { isAccessible = true }
            .let { @Suppress("UNCHECKED_CAST") (it.get(plex) as androidx.compose.runtime.MutableState<Long?>).value = System.currentTimeMillis() }
        val mem = PlexEngine::class.java.getDeclaredField("memory").apply { isAccessible = true }.get(plex) as android.util.LruCache<String, Bitmap>
        val name = PlexEngine::class.java.getDeclaredMethod("imageName", String::class.java, Int::class.java, Int::class.java).apply { isAccessible = true }
        mem.put(name.invoke(plex, featured[0].art, 1024, 576) as String, scene(1024, 576, palettes[0]))
        ctx.getSharedPreferences("weather" + Profiles.suffix, 0).edit().putFloat("lat", 52.5f).putFloat("lon", 13.4f).commit()
        weather = WeatherController(ctx)
        WeatherController::class.java.getDeclaredField("loading\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(weather) as androidx.compose.runtime.MutableState<Boolean>).value = true
        }
        WeatherController::class.java.getDeclaredField("report\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(weather) as androidx.compose.runtime.MutableState<WeatherReport?>).value = WeatherReport(listOf(
                WeatherDay("TODAY", WeatherCondition.Cloudy, 3.0, 4.0, -1.0, 10, 8.0),
                WeatherDay("TOMORROW", WeatherCondition.Snow, null, 2.0, -2.0, 60, 12.0)), "test")
        }
        // Mattglas: verschwommene Aufnahme der Startseite
        Backdrop::class.java.getDeclaredField("image\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(Backdrop) as androidx.compose.runtime.MutableState<androidx.compose.ui.graphics.ImageBitmap?>).value =
                Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(scene(480, 270, palettes[0]), 24, 14, true), 240, 135, true).asImageBitmap()
        }
    }

    private fun show(overlay: (@Composable () -> Unit)? = null) {
        setup()
        rule.setContent {
            androidx.tv.material3.MaterialTheme(colorScheme = androidx.tv.material3.darkColorScheme()) {
                CompositionLocalProvider(LocalLook provides state.look(), LocalArtworkSource provides ArtworkSource(AppRepository(ctx), ArtworkCache(4 * 1024 * 1024)),
                    LocalPanelBack provides {}) {
                    Box(Modifier.fillMaxSize()) {
                        HomeScreen(state, plex, weather, Wallpapers(ctx), homeButtonReady = true, focusTick = 0,
                            onLaunch = {}, onMenu = {}, onOpenAllApps = {}, onOpenSettings = {}, onOpenPlexItem = {}, onPlayPlexItem = {},
                            onRefreshPlex = {}, onOpenMedia = {})
                        overlay?.invoke()
                    }
                }
            }
        }
    }

    @Test fun a_home() { show(); shot("01-home") }
    @Test fun b_settings() { show { SettingsPanel(homeButtonReady = true, versionName = "2.0.0", onOpen = {}, onSystemSettings = {}) }; shot("02-settings") }
    @Test fun c_interface() { show { InterfacePanel(state) {} }; shot("03-interface") }
    @Test fun d_language() { show { LanguagePanel() }; shot("04-language") }
    @Test fun e_statusbar() { show { StatusBarPanel(state) }; shot("05-status-bar") }
    @Test fun f_channels() { show { PlexChannelsPanel(state, plex, onConnectFor = {}, onOpen = {}) }; shot("06-plex-channels") }
    @Test fun g_allapps() { show { AllAppsScreen(state, onLaunch = {}, onMenu = {}, onBack = {}) }; shot("07-all-apps") }
    @Test fun h_wallpaper() { show { WallpaperPicker(state, Wallpapers(ctx), onBack = {}, requestStorage = {}) }; shot("08-wallpaper") }
    @Test fun i_info() { show { InfoPanel("2.0.0") }; shot("09-info") }
}
