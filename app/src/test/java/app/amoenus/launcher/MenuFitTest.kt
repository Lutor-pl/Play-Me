package app.amoenus.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Prüft in allen Sprachen, ob die Zeilen der Menüfenster der Mediatheken einzeilig bleiben. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class MenuFitTest {
    init { YoutubeForTests.on = true }
    @get:Rule val rule = createComposeRule()

    @Test fun allLanguages() {
        I18n.init(ApplicationProvider.getApplicationContext())
        val src = FakeSource()
        val env = MediaEnv(src, FakeImages(), MediaActions(play = { _, _ -> }, openInPlex = {}, close = {}), open = {}, setBackdrop = {},
            memory = { FocusMemory() }, refreshTick = 0, cache = mutableMapOf())
        val ep = src.episode(2, 4); val movie = src.movies[1]; val show = src.shows[0]
        val screens = listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
            "Profil" to { AccountPage(env) },
            "users" to { SettingsPage(env, "users") }, "servers" to { SettingsPage(env, "servers") }, "video" to { SettingsPage(env, "video") },
            "remote" to { SettingsPage(env, "remote") }, "output" to { SettingsPage(env, "output") }, "playback" to { SettingsPage(env, "playback") },
            "intro" to { SettingsPage(env, "intro") },
            "menu-film" to { ItemMenu(movie, {}) }, "menu-folge" to { ItemMenu(ep, {}) }, "menu-serie" to { ItemMenu(show, {}) },
        )
        var lang by mutableStateOf("de"); var idx by mutableStateOf(0)
        rule.setContent {
            key(lang, idx) {
                CompositionLocalProvider(LocalMedia provides env, LocalEmbeddedPage provides (idx < 8)) {
                    // Wie im Seitenfenster: 272 dp breit, Inhalt mit 26 dp links und 12 dp rechts Abstand
                    Box(Modifier.width(272.dp).fillMaxHeight().padding(start = if (idx < 8) 26.dp else 0.dp, end = if (idx < 8) 12.dp else 0.dp, top = 30.dp)) {
                        screens[idx].second()
                    }
                }
            }
        }
        val found = sortedSetOf<String>()
        for (l in listOf("de", "en", "pl", "it", "fr", "es")) for (i in screens.indices) {
            I18n.choose(l); lang = l; idx = i
            TextFit.log = mutableListOf()
            rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
            TextFit.log!!.distinct().forEach { found += "$l | ${screens[i].first} | $it" }
        }
        TextFit.log = null
        found.forEach { println("PASST NICHT: $it") }
        println("MENUFIT fertig, ${found.size} Funde")
    }
}
