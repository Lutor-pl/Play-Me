package app.amoenus.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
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

/** Vorschaubilder von Play Me (ohne Fenster, Kacheln auf dem Hintergrund). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class PlayMePreviewTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val usb = PmSource("usb:6D1C", "usb", "Serien", root = "/storage/6D1C", domain = "33,8 GB")
    private val smb = PmSource("smb:1", "smb", "Medien-Server · HD Filme", host = "192.168.1.10", share = "HD Filme")

    private fun poster(w: Int, h: Int, hue: Float, seed: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = android.graphics.Paint()
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.75f)),
            android.graphics.Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.8f, 0.18f)), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null; p.color = android.graphics.Color.argb(90, 255, 255, 255)
        c.drawCircle(w * (0.3f + (seed % 5) * 0.1f), h * 0.35f, w * 0.22f, p)
        return b
    }

    private fun save(name: String) {
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        File("build/media-shots").mkdirs()
        File("build/media-shots/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun start(name: String, withThumb: Boolean, overlay: Int = 0) {
        val ctx = rule.activity
        val p = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("ambient-photo.jpg"))
        val cont = listOf(
            LocalProgress.Entry("smb:1|Dune Part Two (2024)/Dune.Part.Two.mkv", 4_000_000, 9_960_000, false, 9),
            LocalProgress.Entry("smb:1|Oppenheimer (2023)/Oppenheimer.mkv", 2_000_000, 10_800_000, false, 8),
            LocalProgress.Entry("smb:1|Arrival (2016)/Arrival.mkv", 5_500_000, 6_960_000, false, 7),
            LocalProgress.Entry("usb:6D1C|1670/1670.S01E01.Die.Versammlung.GERMAN.mkv", 300_000, 2_220_000, false, 6),
            LocalProgress.Entry("usb:6D1C|Dark/Dark.S02E04.mkv", 1_300_000, 3_300_000, false, 5),
        )
        cont.forEachIndexed { i, e ->
            val f = LocalProgress.thumb(ctx, e.id)
            if (withThumb) f.outputStream().use {
                Bitmap.createScaledBitmap(Bitmap.createBitmap(p, (p.width / 6) * (i % 3), 0, p.width / 2, p.height), 480, 270, true).compress(Bitmap.CompressFormat.JPEG, 90, it)
            } else f.delete()
        }
        rule.setContent {
            Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) {
                StartView(cont, listOf(usb, smb), 1, 1, rememberFirstFocus(), { _, _ -> }, {}, {}, {})
                PmSideMenu(listOf(usb, smb), null, overlay == 1, { false }, {}, {}, {}, {})
                if (overlay == 2) ContinueMenu(cont[0].id, {}, {})
            }
        }
        save(name)
    }

    @Test fun startMitStandbild() = start("playme-start-bild", true)
    @Test fun startOhneStandbild() = start("playme-start-ohne", false)
    @Test fun seitenfenster() { PmSources.usbCache = listOf(usb); start("playme-seitenfenster", true, 1) }
    @Test fun weiterschauenMenue() { PmSources.usbCache = listOf(usb); YoutubeForTests.on = true; start("playme-langes-ok", true, 2) }

    @Test fun ordnerListe() {
        val root = File(rule.activity.cacheDir, "HD Filme").apply { deleteRecursively(); mkdirs() }
        val names = listOf("Arrival (2016)", "Blade Runner 2049 (2017)", "Dune (2021)", "Dune Part Two (2024)", "Heat (1995)", "Inception (2010)",
            "Interstellar (2014)", "Joker (2019)", "Mad Max Fury Road (2015)", "Oppenheimer (2023)", "Parasite (2019)", "Prisoners (2013)",
            "Sicario (2015)", "Tenet (2020)", "The Batman (2022)", "The Dark Knight (2008)", "Top Gun Maverick (2022)", "Whiplash (2014)",
            "Zodiac (2007)", "1917 (2019)", "Ford v Ferrari (2019)", "Gravity (2013)", "Her (2013)", "Drive (2011)")
        names.forEachIndexed { i, n ->
            val d = File(root, n).apply { mkdirs() }
            if (i == 3) { File(d, "Dune.Part.Two.2024.German.2160p.mkv").writeBytes(ByteArray(10)); File(d, "Dune.Part.Two.2024.German.srt").writeText("1") }
            if (i % 7 != 5) File(d, "poster.jpg").outputStream().use { poster(300, 450, (i * 37f) % 360, i).compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        val src = PmSource("usb:test", "usb", "Medien-Server · HD Filme", root = root.absolutePath)
        rule.setContent {
            Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])) { FolderPage(src, "") {} }
        }
        rule.waitForIdle()
        repeat(6) { Thread.sleep(400); rule.mainClock.advanceTimeBy(400); rule.waitForIdle() }
        save("playme-ordner")
    }
}
