// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/** „Alle Apps“ aus der Favoritenleiste: großes Fenster wie „Bild auswählen“, alle installierten Apps in 6 Spalten. */
@Composable
fun AllAppsScreen(state: LauncherState, onLaunch: (AppEntry) -> Unit, onMenu: (AppEntry) -> Unit, onBack: () -> Unit, menuOpen: Boolean = false) {
    val apps = state.visibleApps()
    val first = rememberFirstFocus()
    // Nach dem App-Menü die Auswahl zurückholen (z. B. wenn die App ausgeblendet wurde und verschwunden ist)
    val gridState = androidx.compose.runtime.remember { androidx.compose.foundation.lazy.grid.LazyGridState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val tileFocus = androidx.compose.runtime.remember(apps.size) { List(apps.size) { if (it == 0) first else FocusRequester() } }
    var lastTile by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(menuOpen) {
        if (menuOpen || lastTile < 0 || tileFocus.isEmpty()) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val i = lastTile.coerceAtMost(tileFocus.lastIndex)
        focusLazyItem(scope, i, tileFocus[i], gridState.layoutInfo.visibleItemsInfo.any { it.index == i }) { gridState.scrollToItem(it) }
    }
    // Großes Mattglas-Fenster über der Startseite
    Box(Modifier.fillMaxSize().blurredScreen().padding(horizontal = 40.dp, vertical = 22.dp).glass(RoundedCornerShape(28.dp)).padding(horizontal = 26.dp, vertical = 16.dp)) {
        Column(
            Modifier.fillMaxSize().panelKeys(onBack),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppsGridIcon(16.dp)
                Text(tr("Alle Apps"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 10.dp))
                Spacer(Modifier.weight(1f))
                Text(tr("%d Einträge").format(apps.size), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f))
            }
            GlassDivider(Modifier.padding(top = 2.dp))
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(apps, key = { _, it -> it.packageName }) { i, app ->
                    AppCard(
                        app = app,
                        onClick = { onLaunch(app) },
                        onMenu = { onMenu(app) },
                        modifier = Modifier.focusRequester(tileFocus[i]).onFocusChanged { if (it.isFocused) lastTile = i },
                    )
                }
            }
            Text(
                tr("Steuerkreuz: navigieren  •  OK: öffnen  •  OK 2 s halten: Menü  •  Zurück: schließen"),
                fontSize = 10.sp, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}
