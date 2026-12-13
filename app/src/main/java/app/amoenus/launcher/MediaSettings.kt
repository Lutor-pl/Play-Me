// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ================================================================================== Bausteine

/** Rundes Profilbild (Anfangsbuchstabe auf Plex-Orange; das Konto-Bild, wenn vorhanden). */
@Composable
fun Avatar(name: String?, size: androidx.compose.ui.unit.Dp, focused: Boolean = false, thumb: String? = null) {
    Box(Modifier.size(size).clip(CircleShape).background(if (focused) MediaUi.FocusText else MediaUi.Orange), contentAlignment = Alignment.Center) {
        Text((name?.firstOrNull() ?: '?').uppercase(), color = if (focused) MediaUi.Focus else MediaUi.FocusText,
            fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold)
        // Bild des Plex-Benutzers über den Anfangsbuchstaben legen, sobald es geladen ist
        if (thumb != null) PlexImage(LocalMedia.current.images, thumb, 96, 96, Modifier.matchParentSize(), placeholder = androidx.compose.ui.graphics.Color.Transparent)
    }
}

/** Zeile in den Einstellungen: Titel, Untertitel, Wert/Schalter/Auswahlpunkt, Pfeil. */
@Composable
private fun SetRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    toggle: Boolean? = null,
    radio: Boolean? = null,
    chevron: Boolean = false,
) {
    // Gleiche Zeile wie in den Fenstern des Launchers (Mattglas, Symbol im Kästchen, ausgewählt fast weiß)
    // Im Seitenfenster: gewählte Zeile merken und nach „Zurück“ wieder auswählen
    val memory = LocalPanelMemory.current; val pageId = LocalPanelPage.current
    val self = remember { FocusRequester() }
    // Gemerkte Zeile (Stand beim Öffnen der Seite) sofort wählen – ohne Umweg über die erste Zeile
    val restore = LocalRestoreRow.current?.takeIf { it.title == title }
    LaunchedEffect(Unit) { if (restore != null) runCatching { self.requestFocus() } }
    GlassRow(
        title, onClick,
        modifier.then(if (restore != null) Modifier.safeFocus(restore.focus) else Modifier).focusRequester(self).onFocusChanged { if (it.isFocused && memory != null && pageId != null) memory[pageId] = title },
        icon = icon, value = value, subtitle = subtitle, chevron = false, // ohne › – ◀ und OK reichen
        trailing = toggle?.let { on -> { Spacer(Modifier.width(8.dp)); GlassSwitch(on) } } ?: radio?.let { r -> { Spacer(Modifier.width(8.dp)); CheckMark(r) } },
    )
}

@Composable
private fun SetSection(text: String) {
    Text(text.uppercase(I18n.locale), color = MediaUi.Dim, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp))
}

/** Rahmen einer Einstellungsseite: Glasfenster links, Titel, Liste. Der erste Eintrag bekommt den Fokus. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SetPage(title: String, subtitle: String? = null, focusKey: Any? = null, content: androidx.compose.foundation.lazy.LazyListScope.(first: FocusRequester) -> Unit) {
    val first = remember { FocusRequester() }
    val header = remember { FocusRequester() }
    val embedded = LocalEmbeddedPage.current
    val remembered = LocalPanelMemory.current?.get(LocalPanelPage.current ?: "")
    val restore = remember { RestoreRow(remembered, SafeFocus()) }
    val back = LocalMediaPanelBack.current
    var headerFocused by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf(false) }
    // Hat schon eine Zeile die Auswahl (gemerkte Zeile nach „Zurück“), ist der Titel nicht mehr wählbar
    var settled by remember { mutableStateOf(false) }
    // Die Kopfzeile hält die Auswahl nur fest, solange noch keine Zeile da ist (Lade-Kreis), damit sie nicht aus
    // dem Fenster fällt. Die erste Zeile wird nur gewählt, wenn keine gemerkte Zeile sich die Auswahl schon geholt hat –
    // sonst blitzte nach „Zurück“ kurz „Profil wechseln“ auf, bevor „Server“ kam.
    LaunchedEffect(focusKey) {
        if (embedded && !inside) runCatching { header.requestFocus() }
        delay(if (remembered != null) 250 else 60)
        if (embedded && inside && !headerFocused) return@LaunchedEffect
        if (runCatching { first.requestFocus() }.isFailure && embedded) runCatching { header.requestFocus() }
    }
    if (LocalEmbeddedPage.current) {
        // Im Seitenfenster: ohne eigenes Glas, mit Pfeil für „Zurück“. Alle Richtungen bleiben im Fenster
        // (wie im Server-Fenster); „Zurück“ führt eine Ebene hoch.
        // Verschwindet beim Seitenwechsel die gewählte Zeile, holt Android den Fokus selbst zurück und nähme die
        // erste Zeile – hier landet er stattdessen gleich auf der gemerkten Zeile
        Column(Modifier.fillMaxSize()
            .focusProperties { enter = { restore.focus.target } }
            .onFocusChanged { inside = it.hasFocus; if (it.hasFocus && !headerFocused) settled = true }
            // Erst nach den Zeilen: Zeilen mit ◀ ▶-Wert (z. B. Mbit/s im Fernzugriff) bekommen die Pfeile zuerst
            .onKeyEvent { e -> panelArrows(e, inside, back) }
            .trapFocus()) {
            FrostTitle(title, Modifier.focusProperties { canFocus = !settled }.focusRequester(header)
                .onFocusChanged { headerFocused = it.isFocused }.focusable(), leading = {
                Icon(Icons.Outlined.ChevronLeft, null, tint = MediaUi.Dim, modifier = Modifier.size(18.dp))
            })
            subtitle?.let { Text(it, color = Glass.TextDim, fontSize = Glass.RowSub, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) }
            androidx.compose.runtime.CompositionLocalProvider(LocalRestoreRow provides restore) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) { content(first) }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().padding(start = 30.dp, top = 24.dp, bottom = 24.dp)) {
        Column(Modifier.width(Glass.PanelWidth + 60.dp).fillMaxHeight()
            .frosted(RoundedCornerShape(24.dp)).trapFocus().padding(horizontal = 12.dp, vertical = 14.dp)) {
            FrostTitle(title)
            subtitle?.let { Text(it, color = Glass.TextDim, fontSize = Glass.RowSub, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) { content(first) }
        }
    }
}

/** Pfeile im Seitenfenster: ▶ bleibt im Fenster, ◀ geht eine Ebene zurück (wie die Zurück-Taste). */
private fun panelArrows(e: androidx.compose.ui.input.key.KeyEvent, inside: Boolean, back: (() -> Unit)?): Boolean {
    if (!inside) return false
    return when (e.key) {
        androidx.compose.ui.input.key.Key.DirectionRight -> true
        androidx.compose.ui.input.key.Key.DirectionLeft -> {
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) back?.invoke()
            back != null
        }
        else -> false
    }
}

/** Eine Ebene zurück im Seitenfenster (wie die Zurück-Taste). */
internal val LocalMediaPanelBack = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** Die beim Öffnen einer Seite gemerkte Zeile: sie holt sich die Auswahl sofort. */
internal class RestoreRow(val title: String?, val focus: SafeFocus)
internal val LocalRestoreRow = androidx.compose.runtime.staticCompositionLocalOf<RestoreRow?> { null }

/** Seitenfenster: zuletzt gewählte Zeile je Seite (Seite → Zeilentitel) und die aktuelle Seite. */
internal val LocalPanelMemory = androidx.compose.runtime.staticCompositionLocalOf<MutableMap<String, String>?> { null }
internal val LocalPanelPage = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/** true, wenn eine Einstellungsseite im Seitenfenster der Mediatheken steht. */
internal val LocalEmbeddedPage = androidx.compose.runtime.staticCompositionLocalOf { false }

// ================================================================================== Profil (Benutzerkachel)

@Composable
fun AccountPage(env: MediaEnv) {
    var account by remember { mutableStateOf(env.cache["account"] as PlexUser?) }
    LaunchedEffect(env.refreshTick) { if (account == null) env.source.account()?.let { account = it; env.cache["account"] = it } }
    val local = env.source.serverLabel().second
    val where = if (local) tr("Im Heimnetz") else tr("Fernzugriff")
    SetPage(tr("Einstellungen")) { first ->
        // Nur das Profilbild, ohne Namen
        item {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                Avatar(account?.title, 48.dp, thumb = account?.thumb)
            }
        }
        item { SetRow(tr("Profil wechseln"), { env.open(MediaRoute.Settings("users")) }, Modifier.focusRequester(first), icon = Icons.Outlined.People, chevron = true) }
        item { SetRow(tr("Server"), { env.open(MediaRoute.Settings("servers")) }, subtitle = where, icon = Icons.Outlined.Dns, chevron = true) }
        item { SetRow(tr("Video und Audio"), { env.open(MediaRoute.Settings("video")) }, icon = Icons.Outlined.Tune, chevron = true) }
        item { SetRow(tr("Wiedergabe"), { env.open(MediaRoute.Settings("playback")) }, subtitle = tr("Player, Vorspann"), icon = Icons.Outlined.PlayCircleOutline, chevron = true) }
    }
}

// ================================================================================== Einstellungsseiten

@Composable
fun SettingsPage(env: MediaEnv, page: String) {
    when (page) {
        "users" -> UsersPage(env)
        "servers" -> ServersPage(env)
        "video" -> VideoAudioPage(env)
        "remote" -> RemotePage(env)
        "output" -> AudioOutputPage()
        "playback" -> PlaybackPage(env)
        "intro" -> IntroPage()
        else -> if (page.startsWith("server:")) ServerDashboardPage(env, page.removePrefix("server:"))
    }
}

@Composable
private fun UsersPage(env: MediaEnv) {
    var users by remember { mutableStateOf<List<PlexUser>?>(null) }
    var pinFor by remember { mutableStateOf<PlexUser?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { users = env.source.homeUsers().orEmpty() }
    fun switch(u: PlexUser, pin: String?) {
        busy = true; error = null
        scope.launch {
            val e = env.source.switchUser(u.uuid, pin)
            busy = false
            if (e == null) { pinFor = null; env.reset() } else error = e
        }
    }
    SetPage(tr("Profil wechseln"), focusKey = users != null) { first ->
        val list = users
        when {
            list == null -> item { MediaSpinner(Modifier.padding(16.dp), 30.dp) }
            list.isEmpty() -> item {
                Text(tr("Dieses Plex-Konto hat kein Plex Home – es gibt nur einen Benutzer."), color = MediaUi.Soft, fontSize = 13.sp,
                    modifier = Modifier.padding(8.dp).focusRequester(first).clickable { })
            }
            else -> list.forEachIndexed { i, u ->
                item {
                    SetRow(u.title, { if (!u.current) { if (u.protected) pinFor = u else switch(u, null) } },
                        if (i == 0) Modifier.focusRequester(first) else Modifier,
                        subtitle = listOfNotNull(if (u.current) tr("angemeldet") else null).joinToString(" · ").ifBlank { null },
                        icon = if (u.protected) Icons.Outlined.Lock else null, radio = u.current)
                }
            }
        }
        if (busy) item { MediaSpinner(Modifier.padding(12.dp), 26.dp) }
        error?.let { e -> item { Text(e, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(8.dp)) } }
        pinFor?.let { u ->
            item {
                var pin by remember(u) { mutableStateOf("") }
                val f = remember { FocusRequester() }
                LaunchedEffect(u) { delay(80); runCatching { f.requestFocus() } }
                Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f)).padding(12.dp)) {
                    Text(tr("PIN für %s").format(u.title), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().mediaGlass(RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        GlassTextField(pin, { v -> pin = v.filter(Char::isDigit).take(4); if (pin.length == 4) switch(u, pin) }, "••••",
                            onSearch = { if (pin.isNotEmpty()) switch(u, pin) }, modifier = Modifier.fillMaxWidth().focusRequester(f), password = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServersPage(env: MediaEnv) {
    var servers by remember { mutableStateOf<List<PlexServerInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { servers = env.source.servers().orEmpty().also { env.cache["servers"] = it } }
    SetPage(tr("Server"), focusKey = servers != null) { first ->
        val list = servers
        when {
            list == null -> item { MediaSpinner(Modifier.padding(16.dp), 30.dp) }
            list.isEmpty() -> item { Text(tr("Keine Server gefunden."), color = MediaUi.Soft, fontSize = 13.sp, modifier = Modifier.padding(8.dp).focusRequester(first).clickable { }) }
            else -> list.forEachIndexed { i, sv ->
                item {
                    SetRow(sv.name, { env.open(MediaRoute.Settings("server:${sv.id}")) }, if (i == 0) Modifier.focusRequester(first) else Modifier,
                        icon = Icons.Outlined.Dns, value = if (sv.active) tr("aktiv") else null, chevron = true)
                }
            }
        }
        if (busy) item { MediaSpinner(Modifier.padding(12.dp), 26.dp) }
    }
}

@Composable
private fun VideoAudioPage(env: MediaEnv) {
    // Qualität und Direct Play gibt es nicht mehr als Schalter: immer zuerst Original, Direct Stream fest an.
    val ctx = LocalContext.current
    var pass by remember { mutableStateOf(PlayerSettings.passthrough(ctx)) }
    val output = remember(env.refreshTick) { PlayerSettings.audioOutput(ctx) }
    val down = remember(env.refreshTick) { PlayerSettings.netDown(ctx) }
    val up = remember(env.refreshTick) { PlayerSettings.netUp(ctx) }
    SetPage(tr("Video und Audio")) { first ->
        item { SetSection(tr("Verbindung")) }
        item {
            SetRow(tr("Fernzugriff"), { env.open(MediaRoute.Settings("remote")) }, Modifier.focusRequester(first), icon = Icons.Outlined.Public,
                value = if (down == 0 && up == 0) null else "${if (down > 0) down else "–"} / ${if (up > 0) up else "–"}", chevron = true)
        }
        item { SetSection(tr("Ton")) }
        item { SetRow(tr("Ton durchreichen"), { pass = !pass; PlayerSettings.setPassthrough(ctx, pass) },
            subtitle = tr("Dolby, DTS unverändert an Receiver"), toggle = pass) }
        item {
            SetRow(tr("Ausgang"), { env.open(MediaRoute.Settings("output")) }, subtitle = outputName(output), chevron = true)
        }
    }
}

/** Fernzugriff: Messen (zählt), Download von Hand, Upload vom Plex-Server – beides von Hand korrigierbar. */
@Composable
private fun RemotePage(env: MediaEnv) {
    val ctx = LocalContext.current
    var down by remember { mutableIntStateOf(PlayerSettings.netDown(ctx)) }
    var up by remember { mutableIntStateOf(PlayerSettings.netUp(ctx)) }
    var upSrc by remember { mutableStateOf(PlayerSettings.netUpSource(ctx)) }
    var remoteMeasured by remember { mutableFloatStateOf(PlayerSettings.netRemoteMeasured(ctx)) }
    var lastHome by remember { mutableFloatStateOf(0f) }
    var measuring by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Upload vom Plex-Server vorbelegen, solange er nicht von Hand gesetzt wurde
    LaunchedEffect(Unit) {
        if (upSrc == "hand") return@LaunchedEffect
        env.source.serverUploadMbit()?.let { v -> up = v; upSrc = "server"; PlayerSettings.setNetUp(ctx, v); PlayerSettings.setNetUpSource(ctx, "server") }
    }
    val steps = PlayerSettings.NET_STEPS
    fun stepOf(v: Int, dir: Int): Int {
        val i = steps.indexOfFirst { it >= v }.let { if (it < 0) steps.lastIndex else it }
        return steps[(i + dir).coerceIn(0, steps.lastIndex)]
    }
    fun mbit(v: Int) = if (v == 0) "–" else "$v"
    fun adjust(get: () -> Int, set: (Int) -> Unit) = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (ev.key) {
            androidx.compose.ui.input.key.Key.DirectionLeft -> { set(stepOf(get(), -1)); true }
            androidx.compose.ui.input.key.Key.DirectionRight -> { set(stepOf(get(), 1)); true }
            else -> false
        }
    }
    SetPage(tr("Fernzugriff")) { first ->
        item {
            SetRow(tr("Jetzt messen"), {
                if (measuring) return@SetRow
                measuring = true; failed = false
                scope.launch {
                    val r = env.source.measureSpeed()
                    measuring = false
                    when {
                        r == null -> failed = true
                        // Im Heimnetz misst das nur das lokale Netz – zählt nicht für unterwegs
                        env.source.serverLabel().second -> lastHome = r
                        else -> {
                            remoteMeasured = r; PlayerSettings.setNetRemoteMeasured(ctx, r)
                        }
                    }
                }
            }, Modifier.focusRequester(first), subtitle = when {
                measuring -> tr("Messe die Verbindung zum Server …")
                failed -> tr("Messen hat nicht geklappt")
                lastHome > 0f -> tr("Heimnetz: %d Mbit/s – zählt nicht").format(lastHome.toInt())
                remoteMeasured > 0f -> tr("Unterwegs: %d Mbit/s").format(remoteMeasured.toInt())
                else -> tr("Nur unterwegs sinnvoll")
            }, icon = Icons.Outlined.Speed)
        }
        item { SetSection(tr("Fernseher")) }
        item {
            SetRow(tr("Download"), {}, adjust({ down }) { down = it; PlayerSettings.setNetDown(ctx, it) },
                subtitle = tr("Von Hand · Mbit/s"), icon = Icons.Outlined.Download, value = "◀ " + mbit(down) + " ▶")
        }
        item { SetSection(tr("Plex-Server")) }
        item {
            SetRow(tr("Upload"), {}, adjust({ up }) { up = it; upSrc = "hand"; PlayerSettings.setNetUp(ctx, it); PlayerSettings.setNetUpSource(ctx, "hand") },
                subtitle = when (upSrc) {
                    "server" -> tr("Vom Plex-Server · Mbit/s")
                    else -> tr("Von Hand · Mbit/s")
                }, icon = Icons.Outlined.Upload, value = "◀ " + mbit(up) + " ▶")
        }
        item {
            val vals = listOf(down.toFloat(), up.toFloat(), remoteMeasured).filter { it > 0f }
            val usable = vals.minOrNull()?.let { (it * 0.8f).toInt() } ?: 0
            val basis = when {
                remoteMeasured > 0f && vals.minOrNull() == remoteMeasured -> tr("Grundlage: Messung unterwegs.")
                else -> tr("Grundlage: eingetragene Werte.")
            }
            Text(
                if (usable == 0) tr("Noch keine Werte: Original, bei Stocken ein Vorschlag.")
                else tr("Unterwegs nutzbar: ca. %d Mbit/s. Größere Filme: Vorschlag beim Start.").format(usable) + "\n" + basis,
                color = Color.White, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(MediaUi.Orange.copy(alpha = 0.14f)).border(1.dp, MediaUi.Orange.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp))
        }
    }
}

private fun outputName(o: String) = when (o) { "hdmi" -> "HDMI (eARC)"; "optical" -> tr("Optisch (S/PDIF)"); else -> tr("Automatisch") }

@Composable
private fun AudioOutputPage() {
    val ctx = LocalContext.current
    var sel by remember { mutableStateOf(PlayerSettings.audioOutput(ctx)) }
    val found = remember { PlayerSettings.availableOutputs(ctx) }
    SetPage(tr("Ausgang"), tr("Gilt für den Android-Player; mpv nutzt den Ausgang des Fernsehers")) { first ->
        listOf("auto" to tr("Automatisch (wie TV)"), "hdmi" to "HDMI (ARC/eARC)", "optical" to tr("Optisch (S/PDIF)")).forEach { (k, label) ->
            val available = k == "auto" || k in found
            item {
                SetRow(label, { if (available) { sel = k; PlayerSettings.setAudioOutput(ctx, k) } },
                    if (k == sel) Modifier.focusRequester(first) else Modifier,
                    subtitle = if (!available) tr("Meldet dieser Fernseher nicht") else null, radio = k == sel)
            }
        }
    }
}

@Composable
private fun PlaybackPage(env: MediaEnv) {
    val ctx = LocalContext.current
    var engine by remember { mutableStateOf(PlayerSettings.engine(ctx)) }
    var xvid by remember { mutableStateOf(PlayerSettings.xvidMode(ctx)) }
    val intro = remember(env.refreshTick) { PlayerSettings.introMode(ctx) }
    SetPage(tr("Wiedergabe")) { first ->
        item { SetSection(tr("Abspielen mit")) }
        val engines = buildList {
            add(PlayerSettings.ENGINE_AUTO to (tr("Automatisch") to null))
            if (PlayerSettings.mpvSupported) add(PlayerSettings.ENGINE_MPV to ("mpv" to tr("Alle Formate")))
            add(PlayerSettings.ENGINE_MEDIA3 to ("Android" to tr("Decoder des Fernsehers")))
        }
        engines.forEach { (k, t) ->
            item { SetRow(t.first, { engine = k; PlayerSettings.setEngine(ctx, k) }, if (k == engine) Modifier.focusRequester(first) else Modifier, t.second, radio = k == engine) }
        }
        // Xvid/DivX/AVI in mpv: Bild per Prozessor oder über den Chip des Fernsehers (gilt für dieses Gerät)
        if (PlayerSettings.mpvSupported) {
            item { SetSection(tr("Decoder")) }
            item { SetRow(tr("Automatisch"), { xvid = PlayerSettings.XVID_AUTO; PlayerSettings.setXvidMode(ctx, PlayerSettings.XVID_AUTO) },
                subtitle = tr("Wählt je Film das Beste für dieses Gerät"), radio = xvid == PlayerSettings.XVID_AUTO) }
            item {
                var rem by remember { mutableStateOf(PlayerSettings.rememberDecoder(ctx)) }
                SetRow(tr("Pro Film bzw. Serie merken"), { rem = !rem; PlayerSettings.setRememberDecoder(ctx, rem) },
                    subtitle = tr("Im Player gewählter Decoder gilt für den ganzen Film bzw. die ganze Serie"), toggle = rem)
            }
            item {
                androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(1.dp)
                    .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f)))
            }
            PlayerSettings.XVID_MODES.forEach { k ->
                // Leichte Linie vor den Software-Decodern (Prozessor statt Chip)
                if (k == PlayerSettings.XVID_MEDIA3_SOFT) item {
                    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(1.dp)
                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f)))
                }
                item { SetRow(PlayerSettings.xvidLabel(k), { xvid = k; PlayerSettings.setXvidMode(ctx, k) }, radio = xvid == k) }
            }
        }
        item { SetSection(tr("Weiteres")) }
        item { SetRow(tr("Vorspann überspringen"), { env.open(MediaRoute.Settings("intro")) },
            subtitle = when (intro) { "off" -> tr("Aus"); "auto" -> tr("Automatisch"); else -> tr("Knopf anzeigen") }, chevron = true) }
    }
}

@Composable
private fun IntroPage() {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(PlayerSettings.introMode(ctx)) }
    SetPage(tr("Vorspann überspringen")) { first ->
        listOf("off" to (tr("Aus") to tr("Vorspann immer ansehen")), "button" to (tr("Knopf anzeigen") to tr("Knopf „Vorspann überspringen“ einblenden")),
            "auto" to (tr("Automatisch") to tr("Vorspann ohne Nachfrage überspringen"))).forEach { (k, t) ->
            item { SetRow(t.first, { mode = k; PlayerSettings.setIntroMode(ctx, k) }, if (k == mode) Modifier.focusRequester(first) else Modifier, t.second, radio = k == mode) }
        }
        item { Text(tr("Funktioniert bei Serien, deren Vorspann der Plex-Server erkannt hat (Plex Pass, „Intro-Erkennung“)."), color = MediaUi.Dim, fontSize = 11.5.sp, modifier = Modifier.padding(8.dp)) }
    }
}

// ================================================================================== Server-Dashboard

/**
 * Ein Server im Detail – wie das Dashboard der Plex-App: Auslastung (CPU, Arbeitsspeicher, Bandbreite) und wer
 * gerade was schaut. Zahlen gibt Plex nur dem Besitzer und nur für den Server heraus, mit dem man verbunden ist.
 */
@Composable
private fun ServerDashboardPage(env: MediaEnv, id: String) {
    @Suppress("UNCHECKED_CAST")
    val info = (env.cache["servers"] as List<PlexServerInfo>?)?.firstOrNull { it.id == id }
    var stats by remember { mutableStateOf<ServerStats?>(null) }
    var sessions by remember { mutableStateOf<List<ServerSession>?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val active = info?.active != false
    if (active) LaunchedEffect(Unit) {
        while (true) {
            coroutineScope {
                launch { stats = env.source.serverStats() }
                launch { sessions = env.source.serverSessions() }
            }
            loaded = true
            delay(5000)
        }
    }
    val first = remember { FocusRequester() }
    // Jede Kachel ist auswählbar (ohne Funktion), damit die Auswahl im Fenster bleibt. Beim Aktualisieren alle 5 s
    // werden Kacheln neu gebaut – dann kommt der Fokus auf dieselbe Kachel zurück (oder die erste).
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    val last = remember { arrayOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    fun tile(k: String) = Modifier.focusRequester(req(k)).onFocusChanged { if (it.isFocused) last[0] = k }
    val st = stats
    val list = sessions
    val order = buildList {
        if (st != null) addAll(listOf("cpu", "ram", "bw")) else if (loaded) add("owner")
        when {
            list == null && !loaded -> add("spin")
            list.isNullOrEmpty() -> add("none")
            else -> list.forEachIndexed { i, se -> add("s/${se.user}/${se.item.ratingKey}/$i") }
        }
    }
    val header = remember { FocusRequester() }
    val back = LocalMediaPanelBack.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Sofort die Kopfzeile wählen, solange die Auswahl noch im Fenster ist – sonst fällt sie beim Seitenwechsel
    // auf die Kachel dahinter und lässt sich von dort nicht mehr zurückholen
    LaunchedEffect(Unit) { runCatching { header.requestFocus() } }
    LaunchedEffect(order, active) {
        delay(150)
        if (!active) { runCatching { first.requestFocus() }; return@LaunchedEffect }
        // Die gewählte Kachel (oder, wenn sie weg ist, die erste) wieder wählen – auch wenn die Auswahl beim Umbau
        // schon hinter das Fenster gefallen ist
        val k = last[0]?.takeIf { it in order } ?: order.firstOrNull() ?: return@LaunchedEffect
        // Die Liste baut ihre Zeilen erst beim Messen – bis zu 1 s lang erneut versuchen
        if (!inside || last[0] != k) repeat(20) {
            // Neue Kacheln oben schieben die Liste sonst nach unten weg (sie bleibt an der Überschrift stehen)
            if (k == order.first()) runCatching { listState.scrollToItem(0) }
            if (runCatching { req(k).requestFocus() }.isSuccess && last[0] == k) return@LaunchedEffect
            delay(50)
        }
    }
    val embedded = LocalEmbeddedPage.current
    Box(Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.padding(start = 30.dp, end = 30.dp, top = 24.dp, bottom = 24.dp))) {
        // Im Seitenfenster bleiben alle Richtungen im Fenster (Zurück-Taste führt eine Ebene hoch)
        Column(Modifier.fillMaxSize().onFocusChanged { inside = it.hasFocus }
            .onKeyEvent { e -> embedded && panelArrows(e, inside, back) }
            .then(if (embedded) Modifier.trapFocus() else Modifier.clip(RoundedCornerShape(20.dp))
            .frosted(RoundedCornerShape(24.dp)).trapFocus().padding(18.dp))) {
            // Schmal wie die anderen Fenster: Kopf, Auslastung und Wiedergaben untereinander, alles scrollt mit
            Row(Modifier.focusRequester(header).focusable(), verticalAlignment = Alignment.CenterVertically) {
                if (embedded) { Icon(Icons.Outlined.ChevronLeft, null, tint = MediaUi.Dim, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(4.dp)) }
                Text(info?.name ?: env.source.serverLabel().first ?: tr("Server"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val n = sessions?.size
            Text(listOfNotNull(
                if (info?.owned == false) tr("geteilt") else tr("eigener Server"),
                if (active) tr("online") else null,
                n?.let { if (it == 1) tr("1 Wiedergabe") else tr("%d Wiedergaben").format(it) },
            ).joinToString(" · "), color = MediaUi.Dim, fontSize = 12.sp, modifier = Modifier.padding(start = if (embedded) 24.dp else 0.dp, top = 2.dp))
            Spacer(Modifier.height(10.dp))
            if (!active) {
                Text(tr("Auslastung und Wiedergaben gibt es nur für den Server, mit dem du gerade verbunden bist."), color = MediaUi.Soft, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                GlassChip(tr("Diesen Server verwenden"), {
                    busy = true; scope.launch { val ok = env.source.chooseServer(id); busy = false; if (ok) env.reset() }
                }, Modifier.focusRequester(first), icon = Icons.Outlined.Dns)
                if (busy) MediaSpinner(Modifier.padding(top = 10.dp), 26.dp)
                return@Column
            }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp, start = 2.dp, end = 2.dp)) {
                if (st != null) {
                    item(key = "cpu") { StatCard(tr("CPU"), st.cpu.lastOrNull()?.let { "%d %%".format(it.toInt()) }, st.cpuPlex.lastOrNull()?.let { tr("davon Plex %d %%").format(it.toInt()) },
                        st.cpu, st.cpuPlex, 100f, tile("cpu").fillMaxWidth()) }
                    item(key = "ram") { StatCard(tr("Arbeitsspeicher"), st.ram.lastOrNull()?.let { "%d %%".format(it.toInt()) }, st.ramPlex.lastOrNull()?.let { tr("davon Plex %d %%").format(it.toInt()) },
                        st.ram, st.ramPlex, 100f, tile("ram").fillMaxWidth()) }
                    item(key = "bw") {
                        val total = st.bwLocal.zip(st.bwRemote) { a, b -> a + b }
                        StatCard(tr("Bandbreite"), total.lastOrNull()?.let { "%.1f Mbit/s".format(I18n.locale, it) },
                            tr("Lokal %1\$.1f · Fern %2\$.1f").format(I18n.locale, st.bwLocal.lastOrNull() ?: 0f, st.bwRemote.lastOrNull() ?: 0f),
                            st.bwLocal, st.bwRemote, null, tile("bw").fillMaxWidth())
                    }
                } else if (loaded) item(key = "owner") { InfoTile(tr("Auslastung gibt Plex nur dem Besitzer des Servers heraus."), tile("owner")) }
                item(key = "head") {
                    Text(tr("Läuft gerade").uppercase(I18n.locale) + if (active) "  ·  " + tr("aktualisiert alle 5 s") else "",
                        color = MediaUi.Dim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 6.dp))
                }
                when {
                    list == null && !loaded -> item(key = "spin") { MediaSpinner(Modifier.padding(12.dp).then(tile("spin")).focusable(), 28.dp) }
                    list.isNullOrEmpty() -> item(key = "none") { InfoTile(tr("Gerade schaut niemand."), tile("none")) }
                    else -> itemsIndexed(list, key = { i, it -> "s/${it.user}/${it.item.ratingKey}/$i" }) { i, se ->
                        SessionRow(env, se, tile("s/${se.user}/${se.item.ratingKey}/$i"))
                    }
                }
            }
        }
    }
}

/** Auswählbare Hinweis-Kachel ohne Funktion – hält die Auswahl im Fenster. */
@Composable
private fun InfoTile(text: String, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text(text, color = if (focused) MediaUi.FocusText else MediaUi.Soft, fontSize = 14.sp,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.06f))
            .focusable(interactionSource = interaction).padding(horizontal = 12.dp, vertical = 11.dp))
}

@Composable
private fun StatCard(title: String, value: String?, sub: String?, a: List<Float>, b: List<Float>, max: Float?, modifier: Modifier) {
    // Kompakt für das schmale Fenster: links Name, Wert und Zusatz, rechts der Verlauf. Auswählbar wie die Zeilen.
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.07f))
        .focusable(interactionSource = interaction).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title.uppercase(I18n.locale), color = if (focused) MediaUi.FocusText.copy(alpha = 0.7f) else MediaUi.Dim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(value ?: "–", color = if (focused) MediaUi.FocusText else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            sub?.let { Text(it, color = if (focused) MediaUi.FocusText.copy(alpha = 0.7f) else MediaUi.Soft, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        androidx.compose.foundation.Canvas(Modifier.width(84.dp).height(34.dp)) {
            val top = max ?: ((a + b).maxOrNull() ?: 0f).coerceAtLeast(1f) * 1.15f
            fun line(v: List<Float>, c: Color, w: Float) {
                if (v.size < 2) return
                val dx = size.width / (v.size - 1)
                val p = androidx.compose.ui.graphics.Path()
                v.forEachIndexed { i, x -> val y = size.height - size.height * (x / top).coerceIn(0f, 1f); if (i == 0) p.moveTo(0f, y) else p.lineTo(i * dx, y) }
                drawPath(p, c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w))
            }
            line(b, Color(0xFF7FB6D6), 1.dp.toPx())
            line(a, MediaUi.Orange, 1.8.dp.toPx())
        }
    }
}

/**
 * Eine laufende Wiedergabe, kompakt für das schmale Fenster: wer und auf welchem Gerät, was läuft, wie es läuft
 * (Direkt/Umwandeln, Qualität, Lokal/Fern) und wie weit. OK klappt Einzelheiten auf (Grund fürs Umwandeln, Datenrate).
 */
@Composable
private fun SessionRow(env: MediaEnv, se: ServerSession, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var open by remember { mutableStateOf(false) }
    val fg = if (focused) MediaUi.FocusText else Color.White
    val dim = if (focused) MediaUi.FocusText.copy(alpha = 0.7f) else MediaUi.Soft
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.06f))
        .clickable(interactionSource = interaction, indication = null) { open = !open }.padding(10.dp)) {
        // Wer, auf welchem Gerät, Status
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(se.user, 26.dp, focused, se.userThumb)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(se.user, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(se.player, if (se.local) tr("Lokal") else tr("Fernzugriff")).joinToString(" · "), color = dim, fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (se.state == "paused") Text(tr("pausiert"), color = dim, fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))
        // Was läuft
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlexImage(env.images, se.item.thumb ?: se.item.grandparentThumb, 80, 120, Modifier.width(28.dp).height(42.dp).clip(RoundedCornerShape(4.dp)))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(se.item.displayTitle ?: se.item.title, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                se.item.episodeLine?.let { Text(it, color = dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Spacer(Modifier.height(7.dp))
        // Wie es läuft: erstes Kästchen orange, wenn umgewandelt wird
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            se.tags.forEachIndexed { i, t ->
                val warn = i == 0 && se.transcoding
                Text(t, color = if (warn && !focused) MediaUi.Orange else fg, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    modifier = Modifier.border(1.dp, if (warn && !focused) MediaUi.Orange else fg.copy(alpha = 0.45f), RoundedCornerShape(5.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
            }
            se.kbps?.let { Text("%.1f Mbit/s".format(I18n.locale, it / 1000f), color = dim, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp)) }
        }
        Spacer(Modifier.height(7.dp))
        // Wie weit
        ProgressBar(if (se.duration > 0) se.viewOffset.toFloat() / se.duration else 0f, Modifier.fillMaxWidth())
        Text(fmtTime(se.viewOffset) + " / " + fmtTime(se.duration), color = dim, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
        if (open) Text(listOfNotNull(
            se.reason?.takeIf { it.isNotBlank() },
            se.kbps?.let { tr("Datenrate: %s").format("%.1f Mbit/s".format(I18n.locale, it / 1000f)) },
        ).joinToString("\n"), color = dim, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun fmtTime(ms: Long): String {
    val t = ms / 1000; val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
