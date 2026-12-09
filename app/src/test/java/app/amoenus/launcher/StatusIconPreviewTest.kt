package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau: Symbole der Statusleiste mit orangem Akzent – groß, in Originalgröße und im Fokus. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class StatusIconPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun preview() {
        val glyphs = listOf(MediaGlyph.Gear, MediaGlyph.Wifi, MediaGlyph.Ethernet, MediaGlyph.WifiOff, MediaGlyph.Mic, MediaGlyph.Inputs)
        rule.setContent {
            Column(Modifier.fillMaxSize().background(Color(0xFF1B2430)).padding(40.dp), verticalArrangement = Arrangement.spacedBy(36.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) { glyphs.forEach { MediaIcon(it, Color.White.copy(alpha = 0.92f), Modifier.size(96.dp)) } }
                Row(horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    glyphs.forEach { g ->
                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { MediaIcon(g, Color.White.copy(alpha = 0.92f), Modifier.size(16.dp)) }
                        Box(Modifier.size(30.dp).background(Color.White.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) { MediaIcon(g, Color.White, Modifier.size(16.dp)) }
                    }
                }
            }
        }
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/status-symbole.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
