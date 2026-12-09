package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Forward30
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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

/** Vorschau: Download-Kachel (starr, ohne Kurve) und Datenfluss-Fenster (Rauchglas) über einem echten Fernsehbild. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class BandwidthPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun preview() {
        I18n.init(ApplicationProvider.getApplicationContext()); I18n.choose("de")
        val frame = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("tv-frame.png")).asImageBitmap()
        val hist = listOf(0.2f, 3.5f, 0.1f, 0.1f, 4.2f, 0.2f, 0.1f, 3.8f, 0.1f, 0.1f, 0.1f, 4.0f, 0.2f, 0.1f, 0.1f, 3.9f, 0.1f, 0.1f)
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                BandwidthPanel(hist, 10_000, 14_200_000, 52f, true, false,
                    Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 150.dp))
                // Bedienleiste wie im Player (Nachbau für die Vorschau), im selben Rauchglas
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 18.dp)
                    .smokyGlass(androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 10.dp)) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                        val h = 4.dp.toPx(); val y = size.height / 2
                        drawRoundRect(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.25f), androidx.compose.ui.geometry.Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
                        drawRoundRect(MediaUi.Orange, androidx.compose.ui.geometry.Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width * 0.05f, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        androidx.tv.material3.Text("2:01", color = androidx.compose.ui.graphics.Color.White, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp))
                        Spacer(Modifier.weight(1f))
                        androidx.tv.material3.Text("-44:57", color = MediaUi.Soft, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip("Von vorne", {}, icon = androidx.compose.material.icons.Icons.Outlined.RestartAlt, height = 30.dp, fontSize = 12f)
                            GlassChip("Bildformat", {}, icon = androidx.compose.material.icons.Icons.Outlined.AspectRatio, height = 30.dp, fontSize = 12f)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.Replay10, height = 36.dp)
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.Pause, height = 46.dp, selected = true)
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.Forward30, height = 36.dp)
                        }
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            BandwidthChip(10_000, hist) {}
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.Audiotrack, height = 30.dp)
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.ClosedCaption, height = 30.dp)
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.HighQuality, height = 30.dp)
                            GlassChip(null, {}, icon = androidx.compose.material.icons.Icons.Outlined.Tune, height = 30.dp)
                        }
                    }
                }
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        val out = File("build/media-shots").apply { mkdirs() }
        File(out, "79-leiste-rauchglas.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
