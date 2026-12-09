// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.Check
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.runtime.setValue

private enum class PickerTab(val title: String) { All("Alle"), Standard("Standard"), Own("Eigene"), Browse("Durchsuchen") }

/** Ein Eintrag im Raster: eingebauter Verlauf oder eigenes Bild. */
private sealed class PickItem(val key: String, val name: String) {
    abstract val shown: String
    class BuiltIn(val index: Int) : PickItem("b$index", Backgrounds[index].name) { override val shown get() = tr(name) }
    class Own(val file: File) : PickItem("f" + file.path, file.nameWithoutExtension) { override val shown get() = name }
}

/** „Bild auswählen“: großes Glasfenster mit Reitern und Bildraster wie im Plex Launcher. */
@Composable
fun WallpaperPicker(state: LauncherState, wallpapers: Wallpapers, onBack: () -> Unit, requestStorage: (() -> Unit) -> Unit) {
    var tab by remember { mutableStateOf(PickerTab.All) }
    var ownVersion by remember { mutableIntStateOf(0) } // nach Import/Löschen neu einlesen
    var browseDir by remember { mutableStateOf<File?>(null) }
    // Fokus auf die Reiter: beim Öffnen „Alle“, nach Zurück aus „Durchsuchen“ wieder „Durchsuchen“
    val chipFocus = remember { PickerTab.entries.associateWith { FocusRequester() } }
    var focusChip by remember { mutableStateOf(PickerTab.All) }
    var focusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusTick) { runCatching { chipFocus.getValue(focusChip).requestFocus() } }

    DisposableEffect(Unit) { onDispose { wallpapers.clearThumbs() } }
    val own = remember(ownVersion) { wallpapers.ownImages() }
    val items: List<PickItem> = when (tab) {
        PickerTab.All -> Backgrounds.indices.map { PickItem.BuiltIn(it) } + own.map { PickItem.Own(it) }
        PickerTab.Standard -> Backgrounds.indices.map { PickItem.BuiltIn(it) }
        PickerTab.Own -> own.map { PickItem.Own(it) }
        PickerTab.Browse -> emptyList()
    }
    fun isCurrent(i: PickItem) = when (i) {
        is PickItem.BuiltIn -> state.customWallpaper == null && state.background == i.index
        is PickItem.Own -> state.customWallpaper == i.file.path
    }

    // Zurück: im Ordner eine Ebene hoch, sonst Fenster schließen
    // Eigene: Auswahl zum Löschen (null = aus). Start mit OK 2 s halten auf einem Foto.
    var deleteSel by remember { mutableStateOf<Set<String>?>(null) }
    val deleteButton = remember { FocusRequester() }
    LaunchedEffect(tab) { deleteSel = null }
    val back: () -> Unit = {
        val dir = browseDir
        when {
            deleteSel != null -> deleteSel = null
            tab == PickerTab.Browse && dir != null ->
                browseDir = if (wallpapers.storageRoots().any { it.second == dir }) null else dir.parentFile
            tab == PickerTab.Browse -> { tab = PickerTab.All; focusChip = PickerTab.Browse; focusTick++ }
            else -> onBack()
        }
    }

    // Großes Mattglas-Fenster über der Startseite
    Box(Modifier.fillMaxSize().blurredScreen().padding(horizontal = 40.dp, vertical = 22.dp).glass(RoundedCornerShape(28.dp)).padding(horizontal = 26.dp, vertical = 16.dp)) {
        Column(
            Modifier.fillMaxSize().panelKeys(back),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                Text(tr("Bild auswählen"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 18.dp))
                Spacer(Modifier.weight(1f))
                if (tab != PickerTab.Browse) Text(tr("%d Einträge").format(items.size), style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            GlassDivider(Modifier.padding(vertical = 8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                PickerTab.entries.forEach { t ->
                    Chip(
                        tr(t.title), selected = t == tab, folder = t == PickerTab.Browse,
                        modifier = Modifier.focusRequester(chipFocus.getValue(t)),
                    ) {
                        if (t == PickerTab.Browse) requestStorage { tab = t; browseDir = null } else tab = t
                    }
                }
            }

            Box(Modifier.weight(1f)) {
                if (tab == PickerTab.Browse) {
                    // key: bei jedem Ordnerwechsel neu, damit die Auswahl im Fenster bleibt
                    val pickScope = rememberCoroutineScope()
                    key(browseDir) {
                        Browser(wallpapers, browseDir, upTo = chipFocus.getValue(PickerTab.Browse), onOpenDir = { browseDir = it }, onImport = { files ->
                            // Kopieren im Hintergrund (große Fotos vom USB-Stick); danach Reiter „Eigene“ zeigen
                            pickScope.launch {
                                withContext(Dispatchers.IO) { files.forEach { f -> runCatching { wallpapers.import(f) } } }
                                ownVersion++
                                tab = PickerTab.Own; focusChip = PickerTab.Own; focusTick++
                            }
                        })
                    }
                } else if (items.isEmpty()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(tr("Noch keine eigenen Bilder"), style = MaterialTheme.typography.titleLarge, color = Color.White)
                        Text(tr("Über „Durchsuchen“ Bilder vom Fernseher oder USB-Stick importieren – sie erscheinen dann hier."),
                            style = MaterialTheme.typography.bodyLarge, color = Glass.TextDim, modifier = Modifier.padding(top = 6.dp))
                    }
                } else Column {
                    if (tab == PickerTab.Own && deleteSel != null) {
                    // Knöpfe über den Fotos, wie bei „Durchsuchen“
                    val sel = deleteSel.orEmpty()
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                        GlassButton(
                            tr("Löschen (%d)").format(sel.size),
                            {
                                if (sel.isNotEmpty()) {
                                    if (state.customWallpaper in sel) state.chooseBackground(state.background)
                                    own.filter { it.path in sel }.forEach { wallpapers.delete(it) }
                                    deleteSel = null; ownVersion++
                                }
                            },
                            Modifier.focusRequester(deleteButton), icon = Icons.Outlined.Delete, danger = sel.isNotEmpty(),
                        )
                        GlassButton(
                            if (sel.size == own.size) tr("Auswahl aufheben") else tr("Alle auswählen"),
                            { deleteSel = if (sel.size == own.size) emptySet() else own.map { it.path }.toSet() },
                        )
                        GlassButton(tr("Abbrechen"), { deleteSel = null })
                        Text(tr("OK: Foto auswählen / abwählen · „Löschen“ entfernt die markierten Fotos aus „Eigene“"), style = MaterialTheme.typography.bodySmall, color = Glass.TextDim)
                    }
                    }
                    // ▲ fest verdrahtet: eine Reihe höher (bei Bedarf hinscrollen), aus der ersten Reihe zu den Reitern
                    val gridState = remember(tab) { LazyGridState() }
                    val scope = rememberCoroutineScope()
                    val tileFocus = remember(tab, items.size) { List(items.size) { FocusRequester() } }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(5),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
                            PickTile(
                                item, wallpapers, current = isCurrent(item),
                                modifier = Modifier.focusRequester(tileFocus[i]).onPreviewKeyEvent { e ->
                                    if (e.key != Key.DirectionUp) return@onPreviewKeyEvent false
                                    if (e.type == KeyEventType.KeyDown) {
                                        if (i < 5) runCatching { if (deleteSel != null && tab == PickerTab.Own) deleteButton.requestFocus() else chipFocus.getValue(tab).requestFocus() }
                                        else focusLazyItem(scope, i - 5, tileFocus[i - 5], gridState.layoutInfo.visibleItemsInfo.any { it.index == i - 5 }) { gridState.scrollToItem(it) }
                                    }
                                    true
                                },
                                checked = item is PickItem.Own && deleteSel?.contains(item.file.path) == true,
                                onClick = {
                                    val sel = deleteSel
                                    when {
                                        // in der Löschauswahl: markieren / abwählen
                                        sel != null && item is PickItem.Own ->
                                            deleteSel = if (item.file.path in sel) sel - item.file.path else sel + item.file.path
                                        item is PickItem.BuiltIn -> state.chooseBackground(item.index)
                                        item is PickItem.Own -> state.chooseCustomWallpaper(item.file.path)
                                    }
                                },
                                // Eigene: OK 2 s halten startet die Auswahl zum Löschen (mit diesem Foto markiert)
                                onLongClick = (item as? PickItem.Own)?.takeIf { tab == PickerTab.Own }?.let { o -> {
                                    deleteSel = (deleteSel ?: emptySet()) + o.file.path
                                } },
                            )
                        }
                    }
                }
            }

            Text(
                when (tab) {
                    PickerTab.Browse -> tr("OK: Ordner öffnen / Foto auswählen  •  Zurück: Ordner zurück")
                    PickerTab.Own -> tr(if (deleteSel != null) "OK: auswählen / abwählen  •  Zurück: Auswahl beenden" else "OK: als Hintergrund festlegen  •  OK 2 s halten: Fotos zum Löschen auswählen")
                    else -> tr("Steuerkreuz: navigieren  •  OK: als Hintergrund festlegen  •  Zurück: abbrechen")
                },
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, folder: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = Color.White.copy(alpha = 0.4f), focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape),
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (folder) Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(22.dp).padding(end = 4.dp))
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun PickTile(item: PickItem, wallpapers: Wallpapers, current: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier, checked: Boolean = false) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        onClick = onClick,
        modifier = modifier.aspectRatio(1.45f).okKeys(onClick, onLongClick),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = Color(0xFF1B2430)),
        scale = CardDefaults.scale(focusedScale = 1.06f),
        border = CardDefaults.border(
            border = if (current || checked) Border(BorderStroke(3.dp, if (checked) Glass.Accent else Color.White), shape = shape) else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, Glass.Accent), shape = shape),
        ),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (item) {
                    is PickItem.BuiltIn -> Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[item.index]))
                    is PickItem.Own -> {
                        val bmp by produceState<android.graphics.Bitmap?>(null, item.file) { value = withContext(Dispatchers.IO) { wallpapers.thumbnail(item.file) } }
                        bmp?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                }
                if (checked) {
                    // Haken: für den Import ausgewählt
                    Box(
                        Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).background(Glass.Accent, androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF0E1A22), modifier = Modifier.size(18.dp)) }
                }
                if (current) {
                    Text(
                        tr("Aktuell"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                item.shown, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

/** Speicher durchsuchen: Ordner öffnen, Bild importieren. */
@Composable
private fun Browser(wallpapers: Wallpapers, dir: File?, upTo: FocusRequester, onOpenDir: (File) -> Unit, onImport: (List<File>) -> Unit) {
    val entries: List<Triple<String, File, Boolean>> = remember(dir) {
        if (dir == null) wallpapers.storageRoots().map { Triple(if (it.first.startsWith("TV")) tr(it.first) else it.first, it.second, true) }
        else wallpapers.list(dir).map { Triple(it.name, it, it.isDirectory) }
    }
    val first = rememberFirstFocus()
    if (entries.isEmpty()) {
        GlassRow(if (dir == null) tr("Kein Speicher gefunden") else tr("Keine Bilder oder Ordner hier"), {}, Modifier.focusRequester(first))
        return
    }
    val folders = entries.filter { it.third }
    val images = entries.filter { !it.third }
    // Mehrfachauswahl: OK markiert/entmarkiert ein Foto, „Importieren“ kopiert alle markierten nach „Eigene“
    var selected by remember(dir) { mutableStateOf(setOf<String>()) }
    // Ordner als Zeilen (volle Breite), Bilder als Vorschau-Kacheln wie bei den Standard-Hintergründen
    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(6.dp),
    ) {
        dir?.let { d -> item(span = { GridItemSpan(maxLineSpan) }) { Text(d.path, style = MaterialTheme.typography.bodyMedium, color = Glass.TextDim, modifier = Modifier.padding(4.dp)) } }
        // ▲ aus dem ersten Eintrag führt zum Reiter „Durchsuchen“
        val upFirst = Modifier.focusRequester(first).onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionUp) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) runCatching { upTo.requestFocus() }
            true
        }
        if (images.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val n = selected.size
                GlassButton(
                    if (n == 0) tr("Importieren") else tr("Importieren (%d)").format(n),
                    { if (n > 0) { onImport(images.map { it.second }.filter { it.path in selected }); selected = emptySet() } },
                    Modifier.focusRequester(first).onPreviewKeyEvent { e ->
                        if (e.key != Key.DirectionUp) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) runCatching { upTo.requestFocus() }
                        true
                    },
                    primary = n > 0, icon = Icons.Outlined.Download,
                )
                GlassButton(
                    if (n == images.size) tr("Auswahl aufheben") else tr("Alle auswählen"),
                    { selected = if (n == images.size) emptySet() else images.map { it.second.path }.toSet() },
                )
                Text(tr("OK auf ein Foto: auswählen · dann „Importieren“ → kommt nach „Eigene“"), style = MaterialTheme.typography.bodySmall, color = Glass.TextDim)
            }
        }
        folders.forEachIndexed { i, (name, file, _) ->
            item(key = "d" + file.path, span = { GridItemSpan(maxLineSpan) }) {
                GlassRow(
                    name, { onOpenDir(file) }, if (i == 0 && images.isEmpty()) upFirst else Modifier,
                    icon = if (dir == null && name.startsWith("USB")) Icons.Outlined.Usb else Icons.Outlined.FolderOpen,
                    chevron = true,
                )
            }
        }
        images.forEachIndexed { i, (_, file, _) ->
            item(key = "f" + file.path) {
                PickTile(
                    PickItem.Own(file), wallpapers, current = false,
                    onClick = { selected = if (file.path in selected) selected - file.path else selected + file.path }, onLongClick = null,
                    checked = file.path in selected,
                )
            }
        }
    }
}
