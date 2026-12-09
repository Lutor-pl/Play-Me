package app.amoenus.launcher

import android.graphics.Bitmap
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

/** Vorschau: Schriftzug-Logo statt Titeltext – vorher/nachher auf Startseite, Weiterschauen und Detailseite. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
@OptIn(ExperimentalTestApi::class)
class LogoPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val out = File("build/media-shots").apply { mkdirs() }
    private fun shot(name: String) {
        rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun run(logos: Boolean, route: MediaRoute, name: String, down: Boolean, wide: Boolean = false) {
        I18n.init(ApplicationProvider.getApplicationContext()); I18n.choose("de"); ProgressBus.marks.clear()
        val src = FakeSource().apply { this.logos = logos; wideLogo = wide }
        rule.setContent {
            val im = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.SideEffect { im.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            MediaApp(src, FakeImages(), 0, MediaActions(play = { _, _ -> }, openInPlex = {}, close = {}), route)
        }
        rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        if (down) rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        shot(name)
    }
    @Test fun weiterVorher() = run(false, MediaRoute.Home, "logo-1-weiterschauen-vorher", true)
    @Test fun weiterNachher() = run(true, MediaRoute.Home, "logo-2-weiterschauen-nachher", true)
    @Test fun detailVorher() = run(false, MediaRoute.Detail(FakeSource().movies[1]), "logo-3-detail-vorher", false)
    @Test fun detailBreit() = run(true, MediaRoute.Detail(FakeSource().movies[1]), "logo-5-detail-breit", false, wide = true)
    @Test fun detailNachher() = run(true, MediaRoute.Detail(FakeSource().movies[1]), "logo-4-detail-nachher", false)
}
