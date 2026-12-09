// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class LauncherStateTest {
    @get:Rule val rule = createComposeRule()

    private val sampleApps = listOf("Mediathek", "Musik", "Nachrichten", "Podcasts", "Sport", "Videos",
        "Wetter", "YouTube-ähnlich", "Dateien", "Fotos", "Kalender", "Spiele")
        .mapIndexed { i, n -> AppEntry("demo.app$i", "demo.app$i.Main", n, isTvApp = true) }

    private fun newState(): LauncherState {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("launcher", 0).edit().clear().commit()
        return LauncherState(LauncherPrefs(ctx)).apply { setAppsForTest(sampleApps) }
    }

    @Test
    fun favoritesAndHidingWork() {
        val s = newState()
        s.toggleFavorite("demo.app3"); s.toggleFavorite("demo.app0"); s.toggleFavorite("demo.app5")
        s.moveFavorite("demo.app5", -2)
        assertEquals(listOf("Videos", "Podcasts", "Mediathek"), s.favoriteApps().map { it.label })
        s.setHidden("demo.app1", true)
        assertEquals(11, s.visibleApps().size)
        assertEquals(listOf("Musik"), s.hiddenApps().map { it.label })
    }

    @Test
    fun youtubeIsAddedFirstOnlyOnce() {
        val s = newState()
        s.toggleFavorite("demo.app3")
        val yt = AppEntry("com.google.android.youtube.tv", "Main", "YouTube", isTvApp = true)
        s.onAppsLoaded(sampleApps + yt)
        assertEquals(listOf("YouTube", "Podcasts"), s.favoriteApps().map { it.label })
        s.toggleFavorite(yt.packageName)  // Nutzer entfernt YouTube ...
        s.onAppsLoaded(sampleApps + yt)   // ... und es kommt nicht zurück
        assertEquals(listOf("Podcasts"), s.favoriteApps().map { it.label })
    }

    @Test
    fun dockHoldsAtMostFiveFavorites() {
        val s = newState()
        (0 until 5).forEach { assertEquals(true, s.toggleFavorite("demo.app$it")) }
        assertEquals(true, s.favoritesFull())
        assertEquals(false, s.toggleFavorite("demo.app7"))
        assertEquals(5, s.favoriteApps().size)
        assertEquals(true, s.toggleFavorite("demo.app2")) // Entfernen geht immer
        assertEquals(true, s.toggleFavorite("demo.app7"))
    }

    @Test
    fun dockSlotsAreAdjustableFrom3To8() {
        val s = newState()
        assertEquals(5, s.dockSlots)
        (0 until 7).forEach { s.toggleFavorite("demo.app$it") }   // nur 5 passen hinein
        assertEquals(5, s.favoriteApps().size)
        s.chooseDockSlots(8)
        assertEquals(8, s.dockSlots)
        (5 until 8).forEach { s.toggleFavorite("demo.app$it") }
        assertEquals(8, s.favoriteApps().size)
        s.chooseDockSlots(3)
        assertEquals(3, s.dockSlots)
        assertEquals(3, s.favoriteApps().size)
        s.chooseDockSlots(8)
        assertEquals(8, s.favoriteApps().size)                      // nichts ging verloren
    }
}
