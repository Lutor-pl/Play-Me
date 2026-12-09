package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau: Hintergrund wie Ambilight – vorher/nachher mit einem bunten Bild. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
@OptIn(ExperimentalTestApi::class)
class AmbientPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val out = File("build/media-shots").apply { mkdirs() }

    private class PhotoImages : ImageSource {
        val photo: Bitmap = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("ambient-photo.jpg"))
        val photo2: Bitmap = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("ambient-photo2.jpg"))
        val other = FakeImages()
        override fun cached(path: String?, w: Int, h: Int): Bitmap? =
            if (path?.startsWith("/a/") == true || path?.startsWith("/t/") == true) Bitmap.createScaledBitmap(if (path.hashCode() % 2 == 0) photo else photo2, w, h, true) else other.cached(path, w, h)
        override suspend fun load(path: String?, w: Int, h: Int) = cached(path, w, h)
    }

    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        Thread.sleep(300); rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun run(on: Boolean, name: String) {
        AmbientLight.enabled = on
        ProgressBus.marks.clear()
        I18n.init(ApplicationProvider.getApplicationContext()); I18n.choose("de")
        rule.setContent {
            val im = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { im.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            MediaApp(FakeSource(), PhotoImages(), 0, MediaActions(play = { _, _ -> }, openInPlex = {}, close = {}), MediaRoute.Home)
        }
        shot("$name-start")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        shot("$name-weiterschauen")
        AmbientLight.enabled = true
    }

    private fun frames(dir: File, seconds: Float, start: Int): Int {
        var t = start
        repeat((seconds * 20).toInt()) {
            Thread.sleep(25); rule.waitForIdle()
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { v.draw(Canvas(bmp)) }
            File(dir, "f%04d.png".format(t++)).outputStream().use { Bitmap.createScaledBitmap(bmp, 480, 270, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
            rule.mainClock.advanceTimeBy(50)
        }
        return t
    }

    /** Einzelbilder: auf der Startseite zweimal Kachel wechseln, dann Filme UHD → Mediathek und durchs Raster. */
    private fun ablauf(grid: Int) {
        run(true, "97-tmp")
        val dir = File(out, "ambient-$grid").apply { deleteRecursively(); mkdirs() }
        rule.mainClock.autoAdvance = false
        var t = frames(dir, 0.5f, 0)
        repeat(2) { rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }; t = frames(dir, 1.6f, t) }
        rule.mainClock.autoAdvance = true
    }

    @Test fun ablaufKombi() = ablauf(4)

    /** Raster: Hintergrund aus den sichtbaren Postern, bleibt beim Wischen. */
    @Test fun raster() {
        AmbientLight.enabled = true
        ProgressBus.marks.clear()
        I18n.init(ApplicationProvider.getApplicationContext()); I18n.choose("de")
        rule.setContent {
            val im = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { im.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            MediaApp(FakeSource(), PhotoImages(), 0, MediaActions(play = { _, _ -> }, openInPlex = {}, close = {}),
                MediaRoute.Recent(PlexSection("2", "Filme UHD", "movie")))
        }
        shot("98-raster-a")
        repeat(3) { rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }; rule.mainClock.advanceTimeBy(300) }
        shot("98-raster-b")
    }

    @Test fun vorher() = run(false, "95-vorher")
    @Test fun nachher() = run(true, "96-ambilight")
}
