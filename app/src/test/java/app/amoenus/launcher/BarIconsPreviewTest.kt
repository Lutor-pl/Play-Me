package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.Text
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau: wählbare Symbole links über dem Fortschritt und das Menü „Symbole in der Leiste“. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class BarIconsPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun save(name: String) {
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun scene(menu: Int) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        I18n.init(ctx); I18n.choose("de")
        rule.setContent {
            FigtreeText {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF2B4A6B), 0.55f to Color(0xFF6B4A35), 1f to Color(0xFF151515)))) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(220.dp)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 48.dp, end = 48.dp, bottom = 22.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                BarIcon(MediaGlyph.PFormat, {})
                                BarIcon(MediaGlyph.PPicture, {})
                                BarIcon(MediaGlyph.PFlow, {}, highlight = menu == 3)
                                BarIcon(MediaGlyph.PTest, {})
                                BarIcon(MediaGlyph.PDecoder, {})
                            }
                            Spacer(Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                BarIcon(MediaGlyph.SkipBack, {}); BarIcon(MediaGlyph.SkipNext, {})
                                BarIcon(MediaGlyph.Subtitles, {}); BarIcon(MediaGlyph.Audio, {})
                                BarIcon(MediaGlyph.Gear, {}, highlight = menu in 1..2)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f))) {
                            Box(Modifier.fillMaxWidth(0.35f).fillMaxHeight().background(Pop.Gold))
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text("0:42:10", color = Color.White, fontSize = 13.sp); Spacer(Modifier.weight(1f))
                            Text("-1:18:05", color = Color.White, fontSize = 13.sp)
                        }
                    }
                    if (menu == 3) BandwidthPanel(List(40) { 20f + (it % 7) * 6f + (it % 3) * 4f }, 48_000_000L, 31_000_000L, 0.62f, false, false,
                        Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 170.dp))
                    if (menu == 1) PopPanel(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 100.dp).width(330.dp)) {
                        PopRow("Qualität", {}, subtitle = "Original · 4K", chevron = true)
                        PopRow("Anzeigemodus", {}, subtitle = "Einpassen", chevron = true)
                        PopRow("Decoder", {}, subtitle = "Android-Player + Zeitreparatur · Automatisch", chevron = true)
                        PopRow("Symbole in der Leiste", {}, subtitle = "4 von 5 · links über dem Fortschritt", chevron = true)
                        PopLine()
                        PopRow("Datenfluss", {}, subtitle = "Fenster unten links", checked = false)
                        PopRow("Automatische Wiedergabe", {}, subtitle = "Nächste Folge startet von selbst", checked = true, gold = true)
                    }
                    if (menu == 2) PopPanel(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 100.dp).width(330.dp)) {
                        PopHeader("Symbole in der Leiste", {})
                        PopRow("Anzeigemodus", {}, subtitle = "Bildformat und Zoom", checked = true, gold = true)
                        PopRow("Bild", {}, subtitle = "Nur bei „Software mit mpv“ und Chip (außer Xvid)", checked = true, gold = true)
                        PopRow("Datenfluss", {}, subtitle = "Fenster unten links an/aus", checked = true, gold = true)
                        PopRow("Testanzeige", {}, subtitle = "Messwerte im Bild an/aus", checked = true, gold = true)
                        PopRow("Decoder", {}, subtitle = "Decoder wechseln", checked = false)
                    }
                }
            }
        }
        save("bar-icons-$menu")
    }

    @Test fun a_bar() = scene(0)
    @Test fun b_settings() = scene(1)
    @Test fun c_submenu() = scene(2)
    @Test fun d_flow() = scene(3)
}
