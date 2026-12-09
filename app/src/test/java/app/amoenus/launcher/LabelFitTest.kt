package app.amoenus.launcher

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Misst, ob die Texte des Lang-Drücken-Menüs in eine Zeile passen (172 dp Platz neben dem Symbol). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class LabelFitTest {
    @get:Rule val rule = createComposeRule()
    @Test fun measure() {
        val labels = (System.getProperty("labels") ?: "").split("|").filter { it.isNotBlank() }.ifEmpty {
            listOf("Ansehen", "Als gesehen markieren", "Als ungesehen markieren", "Zur Watchlist hinzufügen", "Von der Watchlist entfernen",
                "Serie auf die Watchlist setzen", "Serie von Watchlist entfernen", "Dateiinfo",
                "Mark as watched", "Mark as unwatched", "Add to Watchlist", "Remove from Watchlist", "Add series to Watchlist", "Remove series from Watchlist", "File info",
                "Oznacz jako obejrzane", "Oznacz jako nieobejrzane", "Dodaj do Watchlist", "Usuń z Watchlist", "Dodaj serial do Watchlist", "Usuń serial z Watchlist", "Informacje o pliku",
                "Segna come visto", "Segna come non visto", "Aggiungi alla Watchlist", "Rimuovi dalla Watchlist", "Aggiungi serie alla Watchlist", "Rimuovi serie dalla Watchlist", "Info file",
                "Marquer comme vu", "Marquer comme non vu", "Ajouter à la Watchlist", "Retirer de la Watchlist", "Ajouter la série à la Watchlist", "Retirer la série de la Watchlist", "Infos fichier",
                "Marcar como visto", "Marcar como no visto", "Añadir a la Watchlist", "Quitar de la Watchlist", "Añadir la serie a la Watchlist", "Quitar la serie de la Watchlist", "Información del archivo",
                // Vorschläge
                "Als gesehen markieren", "Als ungesehen markieren", "Auf die Watchlist", "Von der Watchlist", "Serie auf die Watchlist", "Serie von der Watchlist",
                "Serie von Watchlist entfernen", "Serie zur Watchlist", "Mark series as watched", "Add series to list", "Remove series", "Remove series from list",
                "Oznacz jako nieobejrzany", "Usuń serial z listy", "Segna non visto", "Rimuovi serie", "Aggiungi serie", "Marquer non vu", "Ajouter la série", "Retirer la série",
                "Aggiungi serie alla Watchlist", "Rimuovi serie dalla Watchlist", "Serie in Watchlist", "Serie von Watchlist entfernen", "Serie zur Watchlist hinzu", "Serie auf Watchlist setzen", "Serie auf die Watchlist setzen")
        }
        rule.setContent {
            val m = rememberTextMeasurer(); val d = LocalDensity.current
            val style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
            labels.forEach { l ->
                val w = with(d) { m.measure(l, style).size.width.toDp() }
                println("FIT %-40s %6.1f dp %s".format(l, w.value, if (w <= 172.dp) "ok" else "ZU LANG"))
            }
        }
        rule.waitForIdle()
    }
}
