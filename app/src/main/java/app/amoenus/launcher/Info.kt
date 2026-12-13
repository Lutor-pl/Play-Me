// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

private val InfoText = Color(0xFFB9C0C6)

/** Einstellungen › Info: was Amoenus kann. */
@Composable
fun InfoPanel(versionName: String) {
    val first = rememberFirstFocus()
    val back = LocalPanelBack.current
    CenterWindow(width = 480.dp) {
        Text(tr("Info"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        GlassDivider(Modifier.padding(top = 6.dp, bottom = 10.dp))
        Row(Modifier.fillMaxWidth()) {
                // ---------------- links: über Amoenus
                Column(Modifier.fillMaxWidth()) {
                    Text("Amoenus Launcher", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(tr("lateinisch für „lieblich, anmutig“") + "  ·  " + tr("Version") + " $versionName", fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 2.dp))
                    Text(tr("Entwickelt von %s").format("Lutor"), fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 1.dp))
                    Text(tr("Für alle, die mit ihrem Launcher unzufrieden sind."), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 12.dp))
                    Text(tr("Entstanden, weil mir die üblichen Startseiten zu voll, zu langsam und zu werbelastig waren: schön, einfach zu bedienen und nur das, was du wirklich schauen willst."),
                        fontSize = 9.5.sp, color = InfoText, lineHeight = 14.sp, modifier = Modifier.padding(top = 3.dp))
                    Text(tr("Mit besonderem Fokus auf Plex."), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Glass.PlexOrange, modifier = Modifier.padding(top = 10.dp))
                    Text(tr("Neue Filme und Serien groß auf der Startseite, Weiterschauen mit einem Druck auf OK – direkt an der richtigen Stelle."),
                        fontSize = 9.5.sp, color = InfoText, lineHeight = 14.sp, modifier = Modifier.padding(top = 3.dp))
                    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            "Mediatheken mit eigenem Plex-Player",
                            "Amoenus Kino: Neu bei Plex und Plex Weiterschauen",
                            "Favoritenleiste mit 3 bis 8 Apps",
                            "Benutzerprofile für die ganze Familie, mit PIN",
                            "Eigene Fotos als Hintergrund (TV oder USB)",
                            "Wetter für heute und morgen",
                            "Eingänge wie HDMI und Antenne",
                            "Zehn Sprachen · ohne Werbung, ohne Datensammeln",
                        ).forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(Glass.Accent))
                                Text(tr(f), fontSize = 10.sp, color = Color.White.copy(alpha = 0.88f), modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    Text(tr("Viel Freude beim Schauen!") + "   – Lutor", fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 14.dp))
                    GlassButton(tr("Schließen"), back, Modifier.padding(top = 12.dp).focusRequester(first))
                }
        }
    }
}
