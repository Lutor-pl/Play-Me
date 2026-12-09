package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Vorschau: Kachel „Play Me“ neben „Mediatheken“ in der Favoritenleiste – drei Symbol-Entwürfe. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class PlayMeTileTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun preview() {
        val state = LauncherState(LauncherPrefs(ApplicationProvider.getApplicationContext()))
        rule.setContent {
            CompositionLocalProvider(LocalLook provides state.look()) {
                Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) {
                    Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                        listOf("A" to MediaGlyph.PlayFolder, "B" to MediaGlyph.PlayCircle, "C" to MediaGlyph.PlayDrive).forEach { (l, g) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                Text(l, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MediaUi.Orange, modifier = Modifier.width(24.dp))
                                LauncherDockTile({}, Modifier.width(150.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Outlined.VideoLibrary, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                        Text("Mediatheken", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                                LauncherDockTile({}, Modifier.width(150.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        MediaIcon(g, Color.White, Modifier.size(26.dp))
                                        Text("Play Me", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                                LauncherDockTile({}, Modifier.width(150.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        AppsGridIcon(24.dp)
                                        Text("Alle Apps", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                                MediaIcon(g, Color.White, Modifier.size(72.dp))
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/playme-kachel.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
