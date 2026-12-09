// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun UserList(content: LazyListScope.() -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 6.dp), content = content)
}

// ---------------------------------------------------------------- Profilkreis

/** Dunkle Fläche hinter Texten in Fenstern ohne eigene Kachel, damit sie auf jedem Hintergrundbild lesbar sind. */
private val Plate = Modifier.background(Color(0xF0202226), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 8.dp)

/** Runder Profilkreis: Foto oder Anfangsbuchstaben auf der Profilfarbe. */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    val bmp by produceState<android.graphics.Bitmap?>(null, profile.photo) {
        value = profile.photo?.let { p -> withContext(Dispatchers.IO) { Profiles.avatarBitmap(p) } }
    }
    Box(modifier.size(size).clip(CircleShape).background(Color(profile.color)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), contentDescription = profile.fullName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(profile.initials, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** Profilkreis auf der Startseite (oben links): fokussierbar, OK öffnet das Benutzer-Menü. */
@Composable
fun ProfileCircleButton(profile: Profile, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Glass.Accent), shape = CircleShape)),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Glass.Glow.copy(alpha = 0.6f), 8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        modifier = modifier.size(36.dp),
    ) { ProfileAvatar(profile, 36.dp) }
}

// ---------------------------------------------------------------- Einstellungen › Benutzer

@Composable
fun UsersPanel(onOpen: (Panel) -> Unit, onEnableFirst: () -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Benutzer")) {
        UserList {
            item {
                GlassRow(tr("Benutzerprofile"), {
                    if (Profiles.enabled) Profiles.switchEnabled(false)
                    else if (Profiles.list.isEmpty()) onEnableFirst() else Profiles.switchEnabled(true)
                }, Modifier.focusRequester(first), icon = Icons.Outlined.Group,
                    subtitle = if (Profiles.enabled) null else tr("Ein Profil für alle"),
                    trailing = { GlassSwitch(Profiles.enabled) })
            }
            if (Profiles.enabled) {
                Profiles.active?.let { p ->
                    item {
                        GlassRow(tr("Aktueller Benutzer"), { onOpen(Panel.UserSwitch) }, leading = { ProfileAvatar(p, Glass.IconBox) },
                            value = p.firstName, chevron = true)
                    }
                }
                item { GlassRow(tr("Benutzer anlegen"), { onOpen(Panel.UserCreate) }, icon = Icons.Outlined.PersonAdd, chevron = true) }
                item { GlassRow(tr("Benutzer verwalten"), { onOpen(Panel.UserManage) }, icon = Icons.Outlined.ManageAccounts, subtitle = tr("Name, Bild, PIN, löschen"), chevron = true) }
                item {
                    GlassRow(tr("Auswahl beim Einschalten"), { Profiles.switchPickOnStart(!Profiles.pickOnStart) }, icon = Icons.Outlined.PowerSettingsNew,
                        subtitle = tr("Beim Einschalten erst „Wer schaut gerade?“"), trailing = { GlassSwitch(Profiles.pickOnStart) })
                }
            }
        }
    }
}

/** Liste aller Benutzer zum Wechseln (aus Einstellungen oder dem Profilkreis). */
@Composable
fun UserSwitchPanel(onPick: (Profile) -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Benutzer wechseln")) {
        UserList {
            itemsIndexed(Profiles.list, key = { _, p -> p.id }) { i, p ->
                GlassRow(p.firstName.ifEmpty { p.fullName }, { onPick(p) }, if (p.id == Profiles.activeId) Modifier.focusRequester(first) else Modifier,
                    leading = { ProfileAvatar(p, Glass.IconBox) },
                    value = if (p.id == Profiles.activeId) tr("aktiv") else null,
                    trailing = if (p.hasPin) ({ Icon(Icons.Outlined.Lock, null, tint = Glass.TextDim, modifier = Modifier.size(14.dp)) }) else null)
            }
        }
    }
}

@Composable
fun UserManagePanel(onEdit: (Profile) -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Benutzer verwalten")) {
        UserList {
            itemsIndexed(Profiles.list, key = { _, p -> p.id }) { i, p ->
                GlassRow(p.fullName.ifEmpty { "?" }, { onEdit(p) }, if (i == 0) Modifier.focusRequester(first) else Modifier,
                    leading = { ProfileAvatar(p, Glass.IconBox) }, chevron = true,
                    subtitle = if (p.hasPin) tr("mit PIN") else null)
            }
        }
    }
}

/** Ein Benutzer: Name und Bild ändern, PIN, löschen. */
@Composable
fun UserEditPanel(profile: Profile, onEditDetails: () -> Unit, onSetPin: () -> Unit, onDeleted: () -> Unit) {
    val first = rememberFirstFocus()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    val p = Profiles.list.firstOrNull { it.id == profile.id } ?: profile
    GlassPanel(p.fullName.ifEmpty { tr("Benutzer") }) {
        UserList {
            item { GlassRow(tr("Name und Bild ändern"), onEditDetails, Modifier.focusRequester(first), icon = Icons.Outlined.Edit, chevron = true) }
            item { GlassRow(if (p.hasPin) tr("PIN ändern") else tr("PIN festlegen"), onSetPin, icon = Icons.Outlined.Lock, chevron = true) }
            if (p.hasPin) item { GlassRow(tr("PIN entfernen"), { Profiles.setPin(p.id, null) }, icon = Icons.Outlined.LockOpen) }
            if (p.id != Profiles.activeId) item {
                GlassRow(if (confirmDelete) tr("Wirklich löschen? Nochmals OK") else tr("Benutzer löschen"), {
                    if (!confirmDelete) confirmDelete = true else { Profiles.delete(context, p.id); onDeleted() }
                }, icon = Icons.Outlined.Delete, subtitle = tr("Einstellungen und Plex-Verbindung dieses Benutzers werden entfernt"))
            } else item {
                Text(tr("Der aktive Benutzer kann nicht gelöscht werden."), fontSize = Glass.RowSub, color = Glass.TextDim, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Benutzer anlegen / bearbeiten

/**
 * Benutzer anlegen (oder Name/Bild ändern, wenn [editing] gesetzt ist).
 * Schritt 1: Vorname, Nachname (optional), Profilbild (Farbe mit Anfangsbuchstaben oder Foto vom TV-Speicher/USB-Stick).
 * Schritt 2 (nur beim Anlegen): PIN festlegen oder überspringen.
 */
@Composable
fun UserCreatePanel(
    editing: Profile?,
    wallpapers: Wallpapers,
    requestStorage: (() -> Unit) -> Unit,
    onDone: (Profile?) -> Unit,
) {
    var firstName by remember { mutableStateOf(editing?.firstName.orEmpty()) }
    var lastName by remember { mutableStateOf(editing?.lastName.orEmpty()) }
    var color by remember { mutableStateOf(editing?.color ?: ProfileColors[Profiles.list.size % ProfileColors.size]) }
    var photo by remember { mutableStateOf(editing?.photo) }
    var draftPhoto by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf(1) } // 1 Name/Bild, 2 PIN-Auswahl, 3 Foto suchen, 4 PIN eingeben
    var message by remember { mutableStateOf<String?>(null) }
    val preview = Profile(editing?.id ?: 0, firstName, lastName, color, draftPhoto ?: photo, null)

    fun finish(pin: String?) {
        if (editing != null) {
            val newPhoto = draftPhoto?.let { Profiles.adoptDraft(editing.id, it) } ?: photo
            Profiles.update(editing.copy(firstName = firstName.trim(), lastName = lastName.trim(), color = color, photo = newPhoto))
            onDone(Profiles.list.firstOrNull { it.id == editing.id })
        } else {
            val p = Profiles.create(firstName, lastName, color, null, pin)
            val adopted = Profiles.adoptDraft(p.id, draftPhoto)
            if (adopted != null) Profiles.update(p.copy(photo = adopted))
            onDone(Profiles.list.firstOrNull { it.id == p.id })
        }
    }

    val back = LocalPanelBack.current
    CompositionLocalProvider(LocalPanelBack provides { when (step) { 3 -> step = 1; 4 -> step = 2; 2 -> step = 1; else -> back() } }) {
        when (step) {
            3 -> AvatarPhotoBrowser(wallpapers, onPicked = { f ->
                draftPhoto = Profiles.saveDraftAvatar(f); step = 1
            }, onCancel = { step = 1 })
            4 -> PinDialog(tr("PIN festlegen"), confirm = true, onDone = { pin -> finish(pin) }, onCancel = { step = 2 })
            2 -> {
                val first = rememberFirstFocus()
                GlassPanel(tr("PIN")) {
                    Text(tr("Schritt 2 von 2 · optional"), fontSize = Glass.RowSub, color = Glass.TextDim, modifier = Modifier.padding(bottom = 4.dp).then(Plate))
                    UserList {
                        item { GlassRow(tr("PIN festlegen"), { step = 4 }, Modifier.focusRequester(first), icon = Icons.Outlined.Lock, subtitle = tr("4 Ziffern"), chevron = true) }
                        item { GlassRow(tr("Überspringen"), { finish(null) }, icon = Icons.Outlined.SkipNext) }
                    }
                }
            }
            else -> {
                val first = rememberFirstFocus()
                GlassPanel(if (editing != null) tr("Name und Bild ändern") else tr("Benutzer anlegen")) {
                    if (editing == null) Text(tr("Schritt 1 von 2"), fontSize = Glass.RowSub, color = Glass.TextDim, modifier = Modifier.padding(bottom = 4.dp).then(Plate))
                    UserList {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().then(Plate)) {
                                ProfileAvatar(preview, 44.dp)
                                Column(Modifier.padding(start = 10.dp)) {
                                    Text(preview.fullName.ifEmpty { tr("Neuer Benutzer") }, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    Text(if (preview.photo != null) tr("Foto") else tr("Anfangsbuchstaben"), fontSize = Glass.RowSub, color = Glass.TextDim)
                                }
                            }
                        }
                        item {
                            Column(Modifier.fillMaxWidth().then(Plate), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                GlassTextField(firstName, { firstName = it; message = null }, tr("Vorname"), onSearch = {}, modifier = Modifier.focusRequester(first))
                                GlassTextField(lastName, { lastName = it }, tr("Nachname (optional)"), onSearch = {})
                            }
                        }
                        item {
                          Column(Modifier.fillMaxWidth().then(Plate)) {
                            Text(tr("Farbe"), fontSize = Glass.RowSub, color = Glass.TextDim, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                                items(ProfileColors) { c ->
                                    ColorDot(c, selected = c == color && preview.photo == null) { color = c; draftPhoto = null; photo = null }
                                }
                            }
                          }
                        }
                        item {
                            GlassRow(tr("Foto wählen"), { requestStorage { step = 3 } }, icon = Icons.Outlined.Image,
                                subtitle = tr("TV-Speicher oder USB-Stick"), chevron = true)
                        }
                        message?.let { m -> item { Text(m, fontSize = 9.sp, color = Color(0xFFFFC37A), modifier = Plate) } }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                GlassButton(tr("Abbrechen"), { onDone(null) })
                                GlassButton(if (editing != null) tr("Speichern") else tr("Weiter"), {
                                    if (firstName.isBlank()) message = tr("Bitte einen Vornamen eingeben")
                                    else if (editing != null) finish(null) else step = 2
                                }, primary = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorDot(c: Long, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(c), focusedContainerColor = Color(c)),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White), shape = CircleShape) else Border.None,
            focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Glass.Accent), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.15f),
        modifier = Modifier.size(24.dp),
    ) {}
}

/** Foto für den Profilkreis suchen: TV-Speicher oder USB-Stick, Ordner und Bilder (wie bei „Bild auswählen“). */
@Composable
private fun AvatarPhotoBrowser(wallpapers: Wallpapers, onPicked: (File) -> Unit, onCancel: () -> Unit) {
    var dir by remember { mutableStateOf<File?>(null) }
    val roots = remember { wallpapers.storageRoots() }
    val entries by produceState(emptyList<File>(), dir) { value = dir?.let { d -> withContext(Dispatchers.IO) { wallpapers.list(d) } }.orEmpty() }
    val first = remember(dir) { FocusRequester() }
    LaunchedEffect(dir, entries.size) { delay(60); runCatching { first.requestFocus() } }
    CompositionLocalProvider(LocalPanelBack provides { val d = dir; if (d == null) onCancel() else dir = if (roots.any { it.second == d }) null else d.parentFile }) {
        GlassPanel(tr("Foto wählen")) {
            Text(dir?.path ?: tr("Speicher auswählen"), fontSize = Glass.RowSub, color = Glass.TextDim, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp).then(Plate))
            UserList {
                if (dir == null) {
                    if (roots.isEmpty()) item { Text(tr("Kein Speicher gefunden"), fontSize = Glass.RowSub, color = Glass.TextDim) }
                    itemsIndexed(roots) { i, (name, file) ->
                        GlassRow(tr(name.substringBefore(" (")) + name.substringAfter(" (", "").let { if (it.isEmpty()) "" else " ($it" },
                            { dir = file }, if (i == 0) Modifier.focusRequester(first) else Modifier,
                            icon = if (name.startsWith("USB")) Icons.Outlined.Usb else Icons.Outlined.Folder, chevron = true)
                    }
                } else {
                    if (entries.isEmpty()) item { Text(tr("Keine Bilder oder Ordner hier"), fontSize = Glass.RowSub, color = Glass.TextDim, modifier = Modifier.focusRequester(first)) }
                    itemsIndexed(entries, key = { _, f -> f.path }) { i, f ->
                        val mod = if (i == 0) Modifier.focusRequester(first) else Modifier
                        if (f.isDirectory) GlassRow(f.name, { dir = f }, mod, icon = Icons.Outlined.Folder, chevron = true)
                        else {
                            val thumb by produceState<android.graphics.Bitmap?>(null, f) { value = withContext(Dispatchers.IO) { wallpapers.thumbnail(f) } }
                            GlassRow(f.name, { onPicked(f) }, mod, leading = {
                                Box(Modifier.size(Glass.IconBox).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                                    thumb?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                }
                            })
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- PIN

/**
 * PIN-Eingabe (4 Ziffern) mit Zahlenfeld; Zifferntasten der Fernbedienung gehen auch.
 * Mit [confirm] wird die PIN zur Bestätigung ein zweites Mal abgefragt.
 */
@Composable
fun PinDialog(title: String, confirm: Boolean, onDone: (String) -> Unit, onCancel: () -> Unit, check: ((String) -> Boolean)? = null) {
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val firstKey = rememberFirstFocus()
    fun complete(p: String) {
        when {
            check != null -> if (check(p)) onDone(p) else { message = tr("Falsche PIN"); pin = "" }
            confirm && firstPin == null -> { firstPin = p; pin = ""; message = tr("PIN zur Bestätigung wiederholen") }
            confirm && firstPin != p -> { firstPin = null; pin = ""; message = tr("PINs stimmen nicht überein – bitte neu eingeben") }
            else -> onDone(p)
        }
    }
    fun type(d: Char) { if (pin.length < 4) { pin += d; if (pin.length == 4) complete(pin) } }
    CompositionLocalProvider(LocalPanelBack provides onCancel) {
        CenterWindow(width = 260.dp) {
            Column(
                Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    if (code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                        if (e.type == KeyEventType.KeyDown) type('0' + (code - android.view.KeyEvent.KEYCODE_0))
                        true
                    } else false
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                    repeat(4) { i ->
                        Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) Color.White else Color.White.copy(alpha = 0.2f)))
                    }
                }
                message?.let { Text(it, fontSize = 9.sp, color = Color(0xFFFFC37A), textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp)) }
                val rows = listOf("123", "456", "789")
                rows.forEachIndexed { r, digits ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        digits.forEachIndexed { c, d ->
                            GlassButton(d.toString(), { type(d) }, (if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier).width(56.dp))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(tr("Abbrechen"), onCancel, Modifier.width(56.dp))
                    GlassButton("0", { type('0') }, Modifier.width(56.dp))
                    GlassButton("⌫", { pin = pin.dropLast(1) }, Modifier.width(56.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Menü am Profilkreis, Anmeldeseite

/** Kleines Menü am Profilkreis: Benutzer wechseln oder abmelden. */
@Composable
fun UserMenuPanel(profile: Profile, onSwitch: () -> Unit, onLogout: () -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(profile.firstName.ifEmpty { profile.fullName }) {
        UserList {
            item { GlassRow(tr("Benutzer wechseln"), onSwitch, Modifier.focusRequester(first), icon = Icons.Outlined.SwapHoriz) }
            item { GlassRow(tr("Abmelden"), onLogout, icon = Icons.AutoMirrored.Outlined.Logout) }
        }
    }
}

/** Anmeldeseite „Wer schaut gerade?“ – immer mit dem Hintergrund „Gletscher“. */
@Composable
fun ProfilePickerScreen(onPick: (Profile) -> Unit, onAdd: () -> Unit, active: Boolean = true) {
    val first = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // Nach dem Aufwachen aus dem Standby ist das Fenster oft noch nicht bereit – deshalb die Auswahl so lange
    // setzen, bis sie wirklich sitzt (höchstens 5 s). Auch nach „Benutzer anlegen“, der PIN-Abfrage
    // und jedes Mal, wenn das Fenster wieder aktiv wird.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(active, windowFocused) {
        if (!active) return@LaunchedEffect
        repeat(50) {
            delay(100)
            if (hasFocus) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    Box(
        Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])
            .onFocusChanged { hasFocus = it.hasFocus }.focusGroup()
            // Zurück bleibt auf der Anmeldeseite
            .onPreviewKeyEvent { e -> e.key == Key.Back },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Wer schaut gerade?"), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 28.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp)) {
                itemsIndexed(Profiles.list, key = { _, p -> p.id }) { i, p ->
                    PickerTile(p.firstName.ifEmpty { p.fullName }, locked = p.hasPin, onClick = { onPick(p) },
                        modifier = if (p.id == Profiles.activeId || (i == 0 && Profiles.list.none { it.id == Profiles.activeId })) Modifier.focusRequester(first) else Modifier) {
                        ProfileAvatar(p, 84.dp)
                    }
                }
                item {
                    PickerTile(tr("Hinzufügen"), locked = false, onClick = onAdd) {
                        Box(Modifier.size(84.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                            contentAlignment = Alignment.Center) { Text("+", fontSize = 34.sp, color = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerTile(label: String, locked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, avatar: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = CircleShape)),
            glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Glass.Glow.copy(alpha = 0.7f), 14.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            modifier = modifier.onFocusChanged { focused = it.isFocused },
        ) { avatar() }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal, color = if (focused) Color.White else Glass.TextDim)
            if (locked) Icon(Icons.Outlined.Lock, null, tint = Glass.TextDim, modifier = Modifier.padding(start = 4.dp).size(12.dp))
        }
    }
}

// ---------------------------------------------------------------- Plex verbinden (plex.tv/link)

/** „Mit Plex anmelden“: Code anzeigen und warten, bis er unter plex.tv/link eingegeben wurde. */
@Composable
fun PlexLinkDialog(plex: PlexEngine, onConnected: () -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf(tr("Code wird geholt …")) }
    var attempt by remember { mutableStateOf(0) }
    val first = rememberFirstFocus()
    LaunchedEffect(attempt) {
        code = null; status = tr("Code wird geholt …")
        val pin = plex.requestLinkPin()
        if (pin == null) { status = tr("plex.tv nicht erreichbar – bitte später erneut versuchen"); return@LaunchedEffect }
        code = pin.second; status = tr("Wartet auf Anmeldung …")
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 10 * 60_000L) {
            delay(2_000)
            val token = plex.checkLinkPin(pin.first)
            if (token != null) {
                status = tr("Verbinde …")
                if (plex.configure(token)) onConnected()
                else status = if (plex.serverUnreachable) tr("Plex-Server gerade nicht erreichbar – ist der Server-Rechner eingeschaltet?") else tr("Plex: %s").format(plex.error ?: "")
                return@LaunchedEffect
            }
        }
        code = null; status = tr("Der Code ist abgelaufen.")
    }
    CompositionLocalProvider(LocalPanelBack provides onCancel) {
        CenterWindow(width = 330.dp) {
            Text(tr("Mit Plex anmelden"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(tr("1. Öffne am Handy oder Computer"), fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 10.dp))
            Text("plex.tv/link", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Glass.PlexOrange, modifier = Modifier.padding(top = 2.dp))
            Text(tr("2. Melde dich mit deinem Plex-Konto an und gib diesen Code ein:"), fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 8.dp))
            Box(Modifier.padding(top = 8.dp).fillMaxWidth().background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(10.dp)).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                Text(code ?: "····", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 10.sp, color = Color.White)
            }
            Text(status, fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp).align(Alignment.End)) {
                GlassButton(tr("Neuer Code"), { attempt++ })
                GlassButton(tr("Abbrechen"), onCancel, Modifier.focusRequester(first))
            }
        }
    }
}

// ---------------------------------------------------------------- Erster Start

/** Eigene Seite beim ersten Start nach der Installation: nur Gletscher und das Willkommensfenster. */
@Composable
fun WelcomeScreen(onCreateUser: () -> Unit, onMainUser: () -> Unit, active: Boolean = true) {
    val first = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(active, windowFocused) {
        if (!active) return@LaunchedEffect
        repeat(50) {
            delay(100)
            if (hasFocus) return@LaunchedEffect
            runCatching { first.requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize().launcherBackground(Backgrounds[DefaultBackgroundIndex])
            .onFocusChanged { hasFocus = it.hasFocus }.focusGroup()
            .onPreviewKeyEvent { e -> e.key == Key.Back },
        contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(470.dp).window(RoundedCornerShape(22.dp), opaque = 0.93f).padding(horizontal = 26.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("Willkommen bei Amoenus"), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(tr("Wer nutzt diesen Fernseher?"), fontSize = 13.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                WelcomeTile(tr("Benutzer anlegen"), tr("Mehrere Benutzer, jeder mit eigenem Hintergrund und Favoriten"), onCreateUser, Modifier.focusRequester(first)) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF1D9E75)), contentAlignment = Alignment.Center) {
                        Text("+", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
                WelcomeTile(tr("Als Hauptnutzer"), tr("Ein Profil für alle, Benutzer später unter Einstellungen"), onMainUser) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF5F5E5A)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Group, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
            }
            Text(tr("Das kannst du jederzeit unter Einstellungen › Benutzer ändern."), fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
private fun WelcomeTile(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.10f), focusedContainerColor = Color(0xFFEBF0F3)),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Glass.Accent), shape = RoundedCornerShape(16.dp))),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Glass.Glow.copy(alpha = 0.6f), 12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        modifier = modifier.width(190.dp).onFocusChanged { focused = it.isFocused },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            icon()
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (focused) Color(0xFF14232B) else Color.White, modifier = Modifier.padding(top = 10.dp))
            Text(subtitle, fontSize = 9.5.sp, color = if (focused) Color(0xFF46555F) else Glass.TextDim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
