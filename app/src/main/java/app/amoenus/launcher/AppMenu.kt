// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** App-Menü als Glasfenster links, wie im Plex Launcher. */
@Composable
fun AppMenu(
    app: AppEntry,
    state: LauncherState,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onReorder: () -> Unit,
    allowReorder: Boolean = true,
    onAppInfo: () -> Unit,
    onUninstall: () -> Unit,
) {
    val isFavorite = state.isFavorite(app.packageName) && state.favoriteApps().any { it.packageName == app.packageName }
    val isHidden = app.packageName in state.hidden
    val full = !isFavorite && state.favoritesFull()
    val context = LocalContext.current
    val version = remember(app.packageName) {
        runCatching { context.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    // Das Menü öffnet sich, während OK noch gehalten wird. Das Loslassen darf hier nichts auslösen:
    // OK zählt erst, wenn der Druck im Menü selbst begonnen hat.
    val okArmed = remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            Column(
                Modifier
                    .padding(start = 26.dp, top = 50.dp, bottom = 20.dp)
                    .width(Glass.PanelWidth)
                    .glass(RoundedCornerShape(22.dp))
                    .onPreviewKeyEvent { e ->
                        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                        when {
                            !ok -> false
                            e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { okArmed.value = true; false }
                            !okArmed.value -> true
                            else -> false
                        }
                    }
                    // Falls der Bildschirm doch zu niedrig ist: Fokus scrollt mit
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                    AppIcon(app)
                    Text(app.label, fontSize = Glass.TitleSize, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
                }
                Text(
                    (if (app.packageName == PLEX_PLAYER_PKG) tr("Im Launcher eingebaut") else app.packageName) + (version?.let { "\nv$it" } ?: ""),
                    fontSize = 9.sp, color = Glass.TextDim,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
                GlassDivider(Modifier.padding(vertical = 6.dp))

                MenuItem(Icons.AutoMirrored.Filled.OpenInNew, tr("Öffnen"), Modifier.focusRequester(first)) { onDismiss(); onOpen() }
                if (isFavorite && allowReorder) MenuItem(Icons.Filled.OpenWith, tr("Neu anordnen")) { onDismiss(); onReorder() }
                MenuItem(
                    if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    when {
                        isFavorite -> tr("Aus Favoriten entfernen")
                        full -> tr("Leiste voll (%d Plätze)").format(state.dockSlots)
                        else -> tr("Zu Favoriten hinzufügen")
                    },
                    enabled = !full,
                ) { state.toggleFavorite(app.packageName); onDismiss() }
                MenuItem(
                    if (isHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    if (isHidden) tr("Einblenden") else tr("Ausblenden"),
                ) { state.setHidden(app.packageName, !isHidden); onDismiss() }

                // Plex Player ist keine eigene App (kein App-Info); Plex Player und Play Me ohne „Deinstallieren“ –
                // ausschalten geht unter Einstellungen → Player
                if (app.packageName != PLEX_PLAYER_PKG) {
                    GlassDivider(Modifier.padding(vertical = 6.dp))
                    MenuItem(Icons.Outlined.Info, tr("App-Info")) { onDismiss(); onAppInfo() }
                    if (!isBuiltinPlayer(app.packageName)) MenuItem(Icons.Outlined.Delete, tr("Deinstallieren")) { onDismiss(); onUninstall() }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Color.White,
            focusedContainerColor = Color.White.copy(alpha = 0.22f), focusedContentColor = Color.White,
            disabledContainerColor = Color.Transparent, disabledContentColor = Color.White.copy(alpha = 0.4f),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
        }
    }
}
