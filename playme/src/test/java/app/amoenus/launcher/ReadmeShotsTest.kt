package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Bilder für die README: nur erfundene Titel, Quellen und gemalte Standbilder. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class ReadmeShotsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val usb = PmSource("usb:A1B2", "usb", "Filme-Platte", root = "/storage/A1B2", domain = "412 GB")
    private val smb = PmSource("smb:1", "smb", "Wohnzimmer-NAS · Filme", host = "192.168.1.10", share = "Filme")
    private val nfs = PmSource("nfs:1", "nfs", "Heimserver · Serien", host = "192.168.1.20", share = "/mnt/user/Serien")
    private val dlna = PmSource("dlna:1", "dlna", "Musik-Server", host = "192.168.1.30")

    /** Gemalte Landschaft als Standbild – jede Kachel anders. */
    private fun scene(w: Int, h: Int, seed: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val hue = (seed * 53f + 190f) % 360
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.7f, Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.35f)),
            Color.HSVToColor(floatArrayOf((hue + 30) % 360, 0.65f, 0.9f)), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.color = Color.HSVToColor(floatArrayOf((hue + 50) % 360, 0.35f, 1f))
        c.drawCircle(w * (0.25f + (seed % 4) * 0.17f), h * (0.32f + (seed % 3) * 0.06f), h * 0.11f, p)
        for (layer in 0..2) {
            p.color = Color.HSVToColor(floatArrayOf((hue + 200 + layer * 12) % 360, 0.45f, 0.42f - layer * 0.12f))
            val path = Path().apply {
                moveTo(0f, h.toFloat()); var x = 0f; var up = true
                val base = h * (0.55f + layer * 0.12f)
                lineTo(0f, base)
                while (x < w) { x += w * (0.12f + ((seed + layer + x.toInt()) % 5) * 0.03f); lineTo(x, if (up) base - h * (0.18f - layer * 0.04f) else base); up = !up }
                lineTo(w.toFloat(), h.toFloat()); close()
            }
            c.drawPath(path, p)
        }
        return b
    }

    private fun save(name: String) {
        rule.waitForIdle(); repeat(4) { Thread.sleep(300); rule.mainClock.advanceTimeBy(400); rule.waitForIdle() }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/readme-shots").mkdirs()
        File("build/readme-shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val cont = listOf(
        LocalProgress.Entry("usb:A1B2|Nordlicht (2021)/Nordlicht.mkv", 3_100_000, 6_600_000, false, 9),
        LocalProgress.Entry("usb:A1B2|Die Stille der Berge (2019)/Die.Stille.der.Berge.mkv", 1_900_000, 7_200_000, false, 8),
        LocalProgress.Entry("smb:1|Hafenlichter (2022)/Hafenlichter.mkv", 4_400_000, 5_800_000, false, 7),
        LocalProgress.Entry("smb:1|Sternenstaub (2018)/Sternenstaub.mkv", 900_000, 6_100_000, false, 6),
        LocalProgress.Entry("nfs:1|Wellenreiter/Staffel 1/Wellenreiter.S01E03.mkv", 1_200_000, 2_700_000, false, 5),
        LocalProgress.Entry("nfs:1|Wellenreiter/Staffel 1/Wellenreiter.S01E04.mkv", 300_000, 2_650_000, false, 4),
        LocalProgress.Entry("nfs:1|Waldwege/Staffel 2/Waldwege.S02E01.mkv", 1_700_000, 3_000_000, false, 3),
    )

    private fun start(name: String, overlay: Int = 0) {
        val ctx = rule.activity
        cont.forEachIndexed { i, e -> LocalProgress.thumb(ctx, e.id).outputStream().use { scene(480, 270, i).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val sources = listOf(usb, smb, nfs, dlna)
        rule.setContent {
            Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) {
                StartView(cont, sources, 1, 3, rememberFirstFocus(), { _, _ -> }, {}, {}, {})
                PmSideMenu(sources, null, overlay == 1, { false }, {}, {}, {}, {})
                if (overlay == 2) ContinueMenu(cont[0].id, {}, {})
            }
        }
        save(name)
    }

    @Test fun a_start() = start("01-start")
    @Test fun b_quellen() { PmSources.usbCache = listOf(usb); start("02-sources", 1) }
    @Test fun d_menue() { PmSources.usbCache = listOf(usb); YoutubeForTests.on = true; start("04-continue-menu", 2) }

    @Test fun c_ordner() {
        val root = File(rule.activity.cacheDir, "Filme").apply { deleteRecursively(); mkdirs() }
        val names = listOf("Abendrot (2017)", "Am Ende des Tals (2020)", "Bernsteinbucht (2016)", "Die Stille der Berge (2019)", "Eisblumen (2015)",
            "Fernweh (2021)", "Goldener Herbst (2018)", "Hafenlichter (2022)", "Inselsommer (2019)", "Kranichzug (2014)", "Leuchtturm (2020)",
            "Mondscheinfahrt (2017)", "Nordlicht (2021)", "Ostwind (2016)", "Polarstern (2022)", "Regenbogenland (2015)", "Sternenstaub (2018)",
            "Tiefsee (2019)", "Wanderweg (2021)", "Zugvogel (2020)")
        names.forEachIndexed { i, n ->
            val d = File(root, n).apply { mkdirs() }
            File(d, "poster.jpg").outputStream().use { scene(300, 450, i).compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        val src = PmSource("usb:test", "usb", "Filme-Platte", root = root.absolutePath)
        rule.setContent { Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) { FolderPage(src, "") {} } }
        save("03-folder")
    }

    @Test fun e_freigabe() {
        cont.forEachIndexed { i, e -> LocalProgress.thumb(rule.activity, e.id).outputStream().use { scene(480, 270, i).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        rule.setContent {
            Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) {
                StartView(cont, listOf(usb, smb, nfs), 1, 2, rememberFirstFocus(), { _, _ -> }, {}, {}, {})
                AddShareWindow {}
            }
        }
        save("05-add-share")
    }
}
