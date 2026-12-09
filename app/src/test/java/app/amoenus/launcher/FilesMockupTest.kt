package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Nur Entwürfe (Vorschaubilder) für eine Dateien-App – kein echter Code der App. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
class FilesMockupTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val photo by lazy { BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("ambient-photo.jpg")) }
    private val photo2 by lazy { BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("ambient-photo2.jpg")) }
    private fun crop(b: Bitmap, x: Float, w: Float, ar: Float): ImageBitmap {
        val cw = (b.width * w).toInt(); val ch = (cw / ar).toInt().coerceAtMost(b.height)
        return Bitmap.createBitmap(b, (b.width * x).toInt().coerceAtMost(b.width - cw), (b.height - ch) / 2, cw, ch).asImageBitmap()
    }

    private val bgFile = File("build/media-shots/_gletscher.png")
    /** Zuerst den Launcher-Hintergrund „Gletscher“ als Bild – das Mattglas der Fenster spiegelt ihn wie auf dem TV. */
    @Test fun a0_gletscher() {
        rule.setContent { Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) }
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs(); bgFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        val bg = BitmapFactory.decodeFile(bgFile.path).asImageBitmap()
        Backdrop::class.java.getDeclaredField("image\$delegate").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST") (it.get(Backdrop) as androidx.compose.runtime.MutableState<ImageBitmap?>).value = bg
        }
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Image(bg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                content()
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable private fun Window(title: String, icon: ImageVector, right: String, content: @Composable ColumnScope.() -> Unit) {
        Box(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 22.dp).glass(RoundedCornerShape(28.dp)).padding(horizontal = 26.dp, vertical = 16.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 10.dp))
                    Spacer(Modifier.weight(1f))
                    Text(right, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f))
                }
                GlassDivider(Modifier.padding(top = 2.dp, bottom = 10.dp))
                content()
            }
        }
    }

    @Composable private fun Label(t: String) = Text(t, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = 4.dp))

    @Composable private fun Card(w: Dp, ar: Float, focused: Boolean = false, content: @Composable BoxScope.() -> Unit) {
        val shape = RoundedCornerShape(14.dp)
        Box(Modifier.width(w).aspectRatio(ar).then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
            .clip(shape).background(Color.White.copy(alpha = 0.12f)), content = content)
    }

    @Composable private fun Source(icon: ImageVector, name: String, sub: String, focused: Boolean = false, accent: Boolean = false) {
        Card(150.dp, 16f / 10f, focused) {
            Column(Modifier.fillMaxSize().background(if (focused) Color.White.copy(alpha = 0.85f) else Color.Transparent).padding(12.dp)) {
                Box(Modifier.size(34.dp).background(if (accent) MediaUi.Orange.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = if (accent) MediaUi.Orange else if (focused) Color(0xFF222222) else Color.White, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (focused) Color(0xFF222222) else Color.White, maxLines = 1)
                Text(sub, fontSize = 10.sp, color = if (focused) Color(0xFF555555) else Color.White.copy(alpha = 0.7f), maxLines = 1)
            }
        }
    }

    @Composable private fun Continue(img: ImageBitmap, name: String, info: String, progress: Float, focused: Boolean = false) {
        Column(Modifier.width(200.dp)) {
            Card(200.dp, 16f / 9f, focused) {
                Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.align(Alignment.BottomStart).padding(8.dp).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MediaUi.Orange, CircleShape))
                }
            }
            Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
            Text(info, fontSize = 10.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 2.dp))
        }
    }

    /** Entwurf A: Startseite der Dateien-App – Weiterschauen, Quellen, angeheftete Ordner. */
    @Test fun a_start() = shot("dateien-a-start") {
        Window(tr("Dateien"), Icons.Outlined.FolderOpen, "USB · 2 Freigaben") {
            Label("Weiterschauen")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Continue(crop(photo, 0.2f, 0.7f, 16 / 9f), "Nordwind.2024.2160p.mkv", "noch 48 Min · Unraid › Filme", 0.55f, focused = true)
                Continue(crop(photo2, 0.1f, 0.7f, 16 / 9f), "Grauzone S01E04.mkv", "noch 12 Min · USB SanDisk", 0.8f)
                Continue(crop(photo, 0.0f, 0.5f, 16 / 9f), "Urlaub Kroatien 2025.mp4", "noch 1 Std. 5 Min · Unraid › Videos", 0.2f)
            }
            Spacer(Modifier.height(16.dp))
            Label("Quellen")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Source(Icons.Outlined.Usb, "SanDisk 128 GB", "USB · 87 GB frei")
                Source(Icons.Outlined.Dns, "Unraid · Filme", "\\\\192.168.1.10\\Filme")
                Source(Icons.Outlined.Dns, "Unraid · Serien", "\\\\192.168.1.10\\Serien")
                Source(Icons.Outlined.Add, "Freigabe hinzufügen", "SMB · NFS · WebDAV", accent = true)
            }
            Spacer(Modifier.weight(1f))
            Text("Steuerkreuz: navigieren  •  OK: öffnen  •  OK 1 s halten: Menü  •  Zurück: schließen", fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }

    @Composable private fun Folder(img: ImageBitmap?, name: String, sub: String, focused: Boolean = false) {
        Column(Modifier.width(118.dp)) {
            Card(118.dp, 2f / 3f, focused) {
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Folder, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(40.dp)) }
            }
            Text(name, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 2.dp))
            Text(sub, fontSize = 9.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 2.dp))
        }
    }

    /** Entwurf B: Ordner als Poster-Raster (Bild aus folder.jpg/poster.jpg im Ordner, sonst Ordner-Symbol oder Standbild). */
    @Test fun b_raster() = shot("dateien-b-raster") {
        Window("Unraid  ›  Filme  ›  2024", Icons.Outlined.Dns, "Name A–Z · 14 Einträge") {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Folder(crop(photo, 0.45f, 0.35f, 2 / 3f), "Nordwind (2024)", "2160p · 2 Std. 4 Min", focused = true)
                Folder(crop(photo2, 0.2f, 0.35f, 2 / 3f), "Grauzone (2024)", "1080p · 1 Std. 52 Min")
                Folder(crop(photo, 0.05f, 0.35f, 2 / 3f), "Kaltes Ufer (2024)", "2160p · 1 Std. 48 Min")
                Folder(null, "Extras", "Ordner · 6 Dateien")
                Folder(crop(photo2, 0.6f, 0.35f, 2 / 3f), "Sturmnacht (2024)", "1080p · 1 Std. 37 Min")
                Folder(crop(photo, 0.65f, 0.35f, 2 / 3f), "Der stille Hafen", "720p · 1 Std. 41 Min")
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Movie, null, tint = MediaUi.Orange, modifier = Modifier.size(18.dp))
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text("Nordwind.2024.2160p.UHD.HDR.mkv", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text("58,3 GB · HEVC HDR10 · DE Dolby TrueHD 7.1 · EN · UT: DE, EN (+ externe .srt)", fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f))
                }
                Text("OK: abspielen", fontSize = 10.sp, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }

    @Composable private fun ListRow(icon: ImageVector, name: String, right: String, focused: Boolean = false, dim: Boolean = false) {
        Row(Modifier.fillMaxWidth().height(34.dp).background(if (focused) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val c = if (focused) Color(0xFF222222) else Color.White.copy(alpha = if (dim) 0.6f else 1f)
            Icon(icon, null, tint = if (icon == Icons.Outlined.Movie && !focused) MediaUi.Orange else c, modifier = Modifier.size(16.dp))
            Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).weight(1f))
            Text(right, fontSize = 10.sp, color = c.copy(alpha = 0.7f))
        }
    }

    /** Entwurf C: Doppelliste wie ein Datei-Manager – links Ordner, rechts Dateien mit Details und Vorschau. */
    @Test fun c_liste() = shot("dateien-c-liste") {
        Window("Unraid  ›  Serien  ›  Grauzone", Icons.Outlined.Dns, "Name A–Z") {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(0.32f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ListRow(Icons.Outlined.ArrowUpward, "..", "", dim = true)
                    ListRow(Icons.Outlined.Folder, "Staffel 1", "8")
                    ListRow(Icons.Outlined.Folder, "Staffel 2", "8")
                    ListRow(Icons.Outlined.Folder, "Extras", "3")
                }
                Column(Modifier.weight(0.4f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ListRow(Icons.Outlined.CheckCircle, "S01E01 Ankunft.mkv", "52 Min", dim = true)
                    ListRow(Icons.Outlined.CheckCircle, "S01E02 Nebel.mkv", "49 Min", dim = true)
                    ListRow(Icons.Outlined.CheckCircle, "S01E03 Die Fähre.mkv", "51 Min", dim = true)
                    ListRow(Icons.Outlined.Movie, "S01E04 Rückkehr.mkv", "noch 12 Min", focused = true)
                    ListRow(Icons.Outlined.Movie, "S01E05 Schweigen.mkv", "47 Min")
                    ListRow(Icons.Outlined.Movie, "S01E06 Fremde.mkv", "50 Min")
                    ListRow(Icons.Outlined.Subtitles, "S01E04 Rückkehr.de.srt", "Untertitel", dim = true)
                }
                Column(Modifier.weight(0.28f)) {
                    Card(220.dp, 16f / 9f) { Image(crop(photo2, 0.15f, 0.7f, 16 / 9f), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text("S01E04 Rückkehr.mkv", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(top = 8.dp))
                    Text("1080p · H.264 · 2,1 GB\nDE · EN · UT: DE (extern)\nnoch 12 Min von 49 Min", fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f), lineHeight = 15.sp)
                }
            }
        }
    }

    /** Freigabe hinzufügen: gefundene Server im Netzwerk oder Adresse von Hand. */
    @Test fun d_freigabe() = shot("dateien-d-freigabe") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(Modifier.width(420.dp).glass(RoundedCornerShape(26.dp)).padding(22.dp)) {
                Text("Freigabe hinzufügen", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Im Netzwerk gefunden", fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ListRow(Icons.Outlined.Dns, "UNRAID", "192.168.1.10 · SMB", focused = true)
                    ListRow(Icons.Outlined.Dns, "BACKUP", "192.168.1.11 · SMB")
                    ListRow(Icons.Outlined.Computer, "MACBOOK-AIR", "SMB")
                    ListRow(Icons.Outlined.Edit, "Adresse von Hand eingeben …", "", dim = true)
                }
                Text("Danach: Ordner wählen, bei Bedarf Benutzer und Passwort (verschlüsselt gespeichert).", fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}
