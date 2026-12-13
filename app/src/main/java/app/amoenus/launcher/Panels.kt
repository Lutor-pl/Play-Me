// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.Input
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue

/** Alle Fenster; `parentName` ist das Fenster, zu dem Zurück führt (null = Startseite). */
enum class Panel(val parentName: String?) {
    None(null), Settings(null), Interface("Settings"), InterfaceApps("Interface"), Weather("Interface"),
    WeatherLocation("Weather"), DockCount("Interface"), Wallpaper("Interface"),
    StatusBar("Interface"), Language("Settings"),
    AppsDesign("Interface"), PlexChannels("InterfaceApps"), PlexConnect("PlexChannels"), PlayerApps("InterfaceApps"),
    Info("Settings"), Users("Settings"), UserSwitch("Users"), UserCreate("Users"), UserManage("Users"), UserEdit("UserManage"), UserMenu(null),
    System("Settings"), HomeButton("System"), Apps("Settings"), AllApps(null), Inputs(null);

    val parent: Panel get() = parentName?.let { valueOf(it) } ?: None
}
enum class AppsTab(val title: String) { All("Alle Apps"), Favorites("Favoriten"), Hidden("Ausgeblendete Apps") }

/** Was die Zurück-Taste in einem Fenster tut (von der Activity gesetzt). */
val LocalPanelBack = compositionLocalOf<() -> Unit> { {} }

/** Zurück abfangen, bevor Compose sie zum Verlassen des Fokus nutzt; Fokus bleibt im Fenster. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.panelKeys(back: () -> Unit, holdFocus: Boolean = true): Modifier = this
    .onPreviewKeyEvent {
        if (it.key != Key.Back) return@onPreviewKeyEvent false
        if (it.type == KeyEventType.KeyUp) back()
        true
    }
    // Reihenfolge wichtig: focusProperties gilt für das nächste Fokus-Ziel danach. Steht es VOR focusGroup,
    // sperrt es nur das Verlassen des Fensters. Stand es dahinter, landete die Sperre auf der ersten Liste
    // bzw. dem Raster im Fenster – dann kam man von dort nie zu den Reitern darüber.
    .focusProperties {
        @Suppress("DEPRECATION")
        // Liegt ein Unterfenster darüber (holdFocus = false), darf der Fokus dorthin wechseln.
        exit = { if (holdFocus) FocusRequester.Cancel else FocusRequester.Default }
    }
    .focusGroup()

/** ▲ führt gezielt zu [target] (zuverlässiger als die automatische Suche, z. B. aus Listen und Rastern). */
fun Modifier.upTo(target: FocusRequester): Modifier = onPreviewKeyEvent { e ->
    if (e.key != Key.DirectionUp) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown) runCatching { target.requestFocus() }
    true
}

/**
 * Fokus auf ein Element einer Lazy-Liste/-Rasters setzen; ist es nicht im Bild, erst hinscrollen.
 * (Die automatische Suche findet aus dem Bild gescrollte Elemente nicht zuverlässig.)
 */
fun focusLazyItem(scope: kotlinx.coroutines.CoroutineScope, index: Int, requester: FocusRequester, visible: Boolean, scrollTo: suspend (Int) -> Unit) {
    if (visible) runCatching { requester.requestFocus() }
    else scope.launch {
        scrollTo(index)
        androidx.compose.runtime.withFrameNanos { }
        runCatching { requester.requestFocus() }
    }
}

/** Feste Ziele für ▲/▼ (null = Taste hier nicht weitergeben). */
fun Modifier.verticalKeys(up: FocusRequester?, down: FocusRequester?): Modifier = onPreviewKeyEvent { e ->
    val target = when (e.key) { Key.DirectionUp -> up; Key.DirectionDown -> down; else -> return@onPreviewKeyEvent false }
    if (e.type == KeyEventType.KeyDown) target?.let { runCatching { it.requestFocus() } }
    true
}

/** Auswahl darf diesen Bereich nicht betreten (z. B. Startseite, solange ein Fenster offen ist). */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.blockEnter(blocked: Boolean): Modifier = focusProperties {
    @Suppress("DEPRECATION")
    enter = { if (blocked) FocusRequester.Cancel else FocusRequester.Default }
}

/** Einstellungs-Fenster: schmal, mit Titel und Trennlinie. */
@Composable
fun GlassPanel(title: String, content: @Composable () -> Unit) {
    val back = LocalPanelBack.current
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        // Mattglas-Fenster mit durchscheinenden Zeilen
        Column(
            Modifier
                // rechts neben der Statusleiste (26 dp Rand + 30 dp Symbol + 16 dp Abstand), damit sie sichtbar bleibt
                .padding(start = 72.dp, top = 50.dp, bottom = 20.dp)
                .width(Glass.PanelWidth)
                .glass(RoundedCornerShape(24.dp))
                .padding(horizontal = 12.dp, vertical = 14.dp)
                // ◀ geht eine Ebene zurück (wie die Zurück-Taste), außer es liegt links im Fenster noch etwas
                .onKeyEvent {
                    if (it.key != Key.DirectionLeft) return@onKeyEvent false
                    if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0 &&
                        !fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)) back()
                    true
                }
                .panelKeys(back),
        ) {
            Text(title, fontFamily = Figtree, fontSize = Glass.TitleSize, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 4.dp),
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 10f)))
            GlassDivider(Modifier.padding(top = 4.dp, bottom = 4.dp))
            content()
        }
    }
}

@Composable
fun rememberFirstFocus(): FocusRequester {
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { r.requestFocus() } }
    return r
}

/** Liste in einem Fenster: gleicher Abstand wie auf den Fotos. */
@Composable
private fun PanelList(content: LazyListScope.() -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 6.dp), content = content)
}

@Composable
private fun ToggleRow(title: String, toggle: LauncherState.Toggle, modifier: Modifier = Modifier, subtitle: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    GlassRow(title, toggle::toggle, modifier, icon = icon, subtitle = subtitle, trailing = { GlassSwitch(toggle.on) })
}

@Composable
private fun RadioRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null) {
    GlassRow(title, onClick, modifier, subtitle = subtitle, trailing = { CheckMark(selected) })
}

@Composable
private fun AppsGridIconBox() {
    Box(Modifier.size(Glass.IconBox).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        AppsGridIcon(14.dp)
    }
}

// ---------------------------------------------------------------- Einstellungen

@Composable
fun SettingsPanel(
    homeButtonReady: Boolean,
    versionName: String,
    onOpen: (Panel) -> Unit,
    onSystemSettings: () -> Unit,
) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Einstellungen")) {
        PanelList {
            item { GlassRow(tr("Apps"), { onOpen(Panel.Apps) }, Modifier.focusRequester(first), leading = { AppsGridIconBox() }, chevron = true) }
            item { GlassRow(tr("Interface"), { onOpen(Panel.Interface) }, icon = Icons.Outlined.SpaceDashboard, chevron = true) }
            item {
                GlassRow(tr("Benutzer"), { onOpen(Panel.Users) }, icon = Icons.Outlined.Group,
                    value = Profiles.active?.firstName, chevron = true)
            }
            item { GlassRow(tr("Sprache"), { onOpen(Panel.Language) }, icon = Icons.Outlined.Language, value = if (I18n.followSystem) tr("Wie Fernseher") else I18n.name(), chevron = true) }
            item { GlassDivider() }
            // Home-Taste und Android-Einstellungen zusammen in einem Untermenü
            item { GlassRow(tr("System und Home-Taste"), { onOpen(Panel.System) }, icon = Icons.Outlined.Settings, chevron = true) }
            item { GlassRow(tr("Info"), { onOpen(Panel.Info) }, icon = Icons.Outlined.Info, subtitle = tr("Über Amoenus"), chevron = true) }
            item {
                Text("Amoenus Launcher $versionName  ·  Lutor", style = MaterialTheme.typography.bodySmall, color = Glass.TextDim, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
            }
        }
    }
}

/** Untermenü „System und Home-Taste“: Home-Taste (Häkchen = aktiv) und die Einstellungen des Fernsehers. */
@Composable
fun SystemPanel(homeButtonReady: Boolean, onOpen: (Panel) -> Unit, onSystemSettings: () -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("System und Home-Taste")) {
        PanelList {
            item {
                GlassRow(tr("Home-Taste"), { onOpen(Panel.HomeButton) }, Modifier.focusRequester(first), icon = Icons.Filled.Home,
                    subtitle = if (homeButtonReady) tr("Home-Taste öffnet Amoenus") else tr("Home-Taste öffnet den Original-Launcher"),
                    trailing = { CheckMark(homeButtonReady) })
            }
            item { GlassRow(tr("Systemeinstellungen"), onSystemSettings, icon = Icons.Outlined.Tv, subtitle = tr("Einstellungen des Fernsehers")) }
        }
    }
}

@Composable
fun LanguagePanel() {
    val first = rememberFirstFocus()
    GlassPanel(tr("Sprache")) {
        PanelList {
            // Wie Fernseher: folgt der Sprache des Fernsehers (falls übersetzt, sonst Englisch)
            item {
                RadioRow(tr("Wie Fernseher"), selected = I18n.followSystem, onClick = { I18n.chooseSystem() },
                    modifier = if (I18n.followSystem) Modifier.focusRequester(first) else Modifier, subtitle = I18n.name(I18n.systemLanguage()))
            }
            item { GlassDivider() }
            I18n.LANGUAGES.forEach { (code, name, en) ->
                item {
                    RadioRow(name, selected = !I18n.followSystem && code == I18n.lang, onClick = { I18n.choose(code) },
                        modifier = if (!I18n.followSystem && code == I18n.lang) Modifier.focusRequester(first) else Modifier, subtitle = en)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Interface

@Composable
fun InterfacePanel(state: LauncherState, onOpen: (Panel) -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Interface")) {
        PanelList {
            item { GlassRow(tr("Player"), { onOpen(Panel.InterfaceApps) }, Modifier.focusRequester(first), leading = { AppsGridIconBox() }, chevron = true) }
            item { GlassRow(tr("Wetter"), { onOpen(Panel.Weather) }, icon = Icons.Outlined.Cloud, chevron = true) }
            item { GlassRow(tr("Apps-Design"), { onOpen(Panel.AppsDesign) }, icon = Icons.Outlined.Contrast, value = tr(state.appsDesign.title), chevron = true) }
            item {
                GlassRow(tr("Favoriten-Anzahl"), { onOpen(Panel.DockCount) }, icon = Icons.Outlined.StarBorder,
                    subtitle = tr("%d Apps in der Favoritenleiste").format(state.dockSlots), chevron = true)
            }
            item { GlassRow(tr("Hintergrundbild"), { onOpen(Panel.Wallpaper) }, icon = Icons.Outlined.Image, chevron = true) }
            item { GlassRow(tr("Statusleiste"), { onOpen(Panel.StatusBar) }, icon = Icons.Outlined.TipsAndUpdates, chevron = true) }
        }
    }
}

/** Interface → Apps-Design: Standard oder Monochrome Apps; Lupe wirkt zusätzlich auf die gewählte Variante. */
@Composable
fun AppsDesignPanel(state: LauncherState) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Apps-Design")) {
        PanelList {
            AppsDesign.entries.forEach { d ->
                item {
                    RadioRow(tr(d.title), d == state.appsDesign, { state.chooseAppsDesign(d) },
                        if (d == state.appsDesign) Modifier.focusRequester(first) else Modifier, subtitle = tr(d.subtitle))
                }
            }
            item { GlassDivider() }
            item { ToggleRow(tr("Lupe"), state.waterdropApps, subtitle = tr("App-Kacheln wölben sich beim Auswählen"), icon = Icons.Outlined.ZoomIn) }
        }
    }
}

@Composable
fun DockCountPanel(state: LauncherState) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Favoriten-Anzahl")) {
        PanelList {
            for (n in LauncherState.MIN_SLOTS..LauncherState.MAX_SLOTS) {
                item {
                    RadioRow(tr("%d Apps").format(n), n == state.dockSlots, { state.chooseDockSlots(n) },
                        if (n == state.dockSlots) Modifier.focusRequester(first) else Modifier,
                        subtitle = if (n == 5) tr("Standard") else null)
                }
            }
        }
    }
}

/**
 * Interface → Player: Plex Player und Play Me jeweils mit Schalter. Aus heißt ganz aus – die Kachel verschwindet aus
 * Leiste und „Alle Apps“, beim Plex Player auch „Neu bei Plex“ und „Plex Weiterschauen“. Die Plex-Einstellungen stehen
 * direkt darunter, solange der Plex Player an ist.
 */
@Composable
fun InterfaceAppsPanel(state: LauncherState, plex: PlexEngine, onConnectFor: (LauncherState.Toggle) -> Unit, onOpen: (Panel) -> Unit) {
    val first = rememberFirstFocus()
    fun flip(t: LauncherState.Toggle) { if (!t.on && !plex.configured) onConnectFor(t) else t.toggle() }
    GlassPanel(tr("Player")) {
        PanelList {
            item {
                // Kein Schalter mehr hier: „Plex Player“ öffnet eine eigene Seite (Schalter, Kacheln, Player-Auswahl)
                GlassRow(tr("Amoenus Kino"), { onOpen(Panel.PlexChannels) }, Modifier.focusRequester(first), leading = { PlayerGlyphBox(MediaGlyph.PlexPlayer) },
                    subtitle = if (!plex.configured) tr("Nicht verbunden") else null,
                    value = if (state.plexPlayerOn.on && plex.configured) tr("Ein") else tr("Aus"), chevron = true)
            }
            item { GlassDivider() }
            item {
                val installed = state.playMeInstalled
                GlassRow("Play Me", { if (installed) state.playMeOn.toggle() }, leading = { PlayerGlyphBox(MediaGlyph.PlayFolder) },
                    subtitle = if (installed) tr("USB und Netzwerkfreigaben") else tr("Nicht installiert"), enabled = installed,
                    trailing = { GlassSwitch(installed && state.playMeOn.on) })
            }
            item { GlassDivider() }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                GlassRow(tr("Player-Auswahl"), { onOpen(Panel.PlayerApps) }, icon = Icons.Outlined.Apps,
                    subtitle = tr("Andere installierte Apps"),
                    value = PlayerApps.label(ctx, PlayerSettings.externalApp(ctx)) ?: tr("Aus"), chevron = true)
            }
        }
    }
}

/** Eigenes Symbol (weißer Umriss, oranger Akzent) im Kästchen der Glas-Zeilen. */
@Composable
private fun PlayerGlyphBox(g: MediaGlyph) {
    val c = androidx.tv.material3.LocalContentColor.current
    Box(Modifier.size(Glass.IconBox).clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        MediaIcon(g, c, Modifier.size(Glass.IconSize))
    }
}

/**
 * Interface → Kanäle → Plex-Kanäle. Einschalten von „Neu bei Plex“ oder „Plex Weiterschauen“
 * ohne Verbindung öffnet „Plex verbinden“; erst nach erfolgreicher Verbindung wird der Schalter eingeschaltet.
 */
@Composable
fun PlexChannelsPanel(state: LauncherState, plex: PlexEngine, onConnectFor: (LauncherState.Toggle) -> Unit, onOpen: (Panel) -> Unit) {
    val first = rememberFirstFocus()
    fun flip(t: LauncherState.Toggle) { if (!t.on && !plex.configured) onConnectFor(t) else t.toggle() }
    GlassPanel(tr("Amoenus Kino")) {
        PanelList {
            item {
                GlassRow(tr("Amoenus Kino"), { flip(state.plexPlayerOn) }, Modifier.focusRequester(first), leading = { PlayerGlyphBox(MediaGlyph.PlexPlayer) },
                    subtitle = if (!plex.configured) tr("Nicht verbunden") else null,
                    trailing = { GlassSwitch(state.plexPlayerOn.on && plex.configured) })
            }
            item { GlassDivider() }
            item {
                GlassRow(tr("Neu bei Plex"), { flip(state.showNewOnPlex) }, icon = Icons.Outlined.ViewCarousel,
                    enabled = state.plexPlayerOn.on,
                    trailing = { GlassSwitch(state.plexPlayerOn.on && state.showNewOnPlex.on && plex.configured) })
            }
            item {
                GlassRow(tr("Plex Weiterschauen"), { flip(state.showContinueWatching) }, icon = Icons.Outlined.PlayCircleOutline,
                    enabled = state.plexPlayerOn.on,
                    trailing = { GlassSwitch(state.plexPlayerOn.on && state.showContinueWatching.on && plex.configured) })
            }
        }
    }
}

/** Plex Player → Player-Auswahl: auf dem Fernseher gefundene Apps, die Videos vom Server abspielen. */
@Composable
fun PlayerAppsPanel() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val apps = remember { PlayerApps.find(ctx) }
    var chosen by remember { mutableStateOf(PlayerSettings.externalApp(ctx)) }
    val first = rememberFirstFocus()
    fun pick(p: String?) { chosen = p; PlayerSettings.setExternalApp(ctx, p) }
    GlassPanel(tr("Player-Auswahl")) {
        PanelList {
            item {
                Text(if (apps.size == 1) tr("Auf diesem Fernseher gefunden · 1 App") else tr("Auf diesem Fernseher gefunden · %d Apps").format(apps.size),
                    color = LocalContentColor.current.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
            }
            item {
                RadioRow(tr("Aus"), chosen == null, { pick(null) }, if (chosen == null) Modifier.focusRequester(first) else Modifier,
                    subtitle = tr("Nur Amoenus-Player (empfohlen)"))
            }
            apps.forEach { app ->
                item {
                    RadioRow(app.label, chosen == app.pkg, { pick(app.pkg) }, if (chosen == app.pkg) Modifier.focusRequester(first) else Modifier,
                        subtitle = if (app.isPlex) tr("Öffnet den Titel in der Plex-App") else tr("Spielt die Originaldatei vom Server"))
                }
            }
            item {
                Text(tr("Fremde Apps melden keinen Fortschritt an Plex – Weiterschauen bleibt dann stehen."),
                    color = LocalContentColor.current.copy(alpha = 0.55f), fontSize = 12.sp, modifier = Modifier.padding(6.dp))
            }
        }
    }
}

/** Fenster in der Mitte (Dialoge) – Mattglas wie alle anderen. */
@Composable
fun CenterWindow(width: androidx.compose.ui.unit.Dp, scrim: Boolean = true, focusable: Boolean = true,
                 top: androidx.compose.ui.unit.Dp? = null, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val back = LocalPanelBack.current
    // top: Fenster oben statt mittig (z. B. mit Eingabefeldern, damit die Bildschirmtastatur darunter Platz hat)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (scrim) 0.45f else 0.25f)),
        contentAlignment = if (top != null) Alignment.TopCenter else Alignment.Center) {
        Column(
            Modifier.padding(top = top ?: 0.dp).width(width).glass(RoundedCornerShape(22.dp)).padding(16.dp)
                .blockEnter(!focusable)
                .panelKeys(back, holdFocus = focusable),
            content = content,
        )
    }
}

// ---------------------------------------------------------------- Wetter

@Composable
fun WeatherPanel(state: LauncherState, weather: WeatherController, onOpen: (Panel) -> Unit) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Wetter")) {
        PanelList {
            item {
                ToggleRow(tr("Wetter anzeigen"), state.showWeather, Modifier.focusRequester(first), icon = Icons.Outlined.Cloud)
            }
            item { GlassRow(tr("Ort"), { onOpen(Panel.WeatherLocation) }, icon = Icons.Outlined.Place, value = weather.locationName ?: tr("Nicht festgelegt"), chevron = true) }
            item { GlassRow(tr("Einheit"), weather::toggleUnits, icon = Icons.Outlined.Thermostat, value = if (weather.imperial) "°F · mph" else "°C · km/h") }
        }
        // Quellenangabe (verlangt von DWD und MET Norway); auf der Startseite ausgeblendet
        Text(
            tr("Wetterdaten: Deutscher Wetterdienst (Deutschland) · MET Norway (weltweit)"),
            fontSize = 8.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)),
        )
    }
}

/** Ort suchen: Stadt oder Postleitzahl eingeben (Bildschirmtastatur), Treffer auswählen. */
@Composable
fun WeatherLocationPanel(weather: WeatherController, onDone: () -> Unit) {
    val first = rememberFirstFocus()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WeatherPlace>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    fun search() = scope.launch {
        if (query.isBlank()) return@launch
        message = tr("Suche …")
        val r = weather.search(query)
        results = r.getOrDefault(emptyList())
        message = when {
            r.isFailure -> tr("Suche fehlgeschlagen. Bitte Verbindung prüfen.")
            results.isEmpty() -> tr("Keine Orte gefunden")
            else -> null
        }
    }
    GlassPanel(tr("Ort")) {
        GlassTextField(query, { query = it }, tr("Stadt oder Postleitzahl"), onSearch = { search() }, modifier = Modifier.focusRequester(first))
        GlassRow(tr("Suchen"), { search() }, Modifier.padding(top = 10.dp), icon = Icons.Outlined.Place)
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Glass.TextDim, modifier = Modifier.padding(8.dp)) }
        PanelList {
            items(results, key = { "${it.lat},${it.lon}" }) { place ->
                GlassRow(place.name, { weather.choosePlace(place); onDone() }, subtitle = place.region)
            }
        }
        // Quellenangabe der Ortssuche (OpenStreetMap, ODbL)
        Text(tr("Ortssuche: © OpenStreetMap-Mitwirkende"), fontSize = 8.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
    }
}

// ---------------------------------------------------------------- Statusleiste & Darstellung

@Composable
fun StatusBarPanel(state: LauncherState) {
    val first = rememberFirstFocus()
    GlassPanel(tr("Statusleiste")) {
        PanelList {
            item { ToggleRow(tr("Sprachsuche anzeigen"), state.showVoiceSearch, Modifier.focusRequester(first), icon = Icons.Outlined.Mic) }
            item { ToggleRow(tr("Eingänge anzeigen"), state.showInputs, icon = Icons.AutoMirrored.Outlined.Input) }
            item { ToggleRow(tr("Datum"), state.showDate, icon = Icons.Outlined.CalendarToday) }
            item { ToggleRow(tr("Uhrzeit"), state.showTime, icon = Icons.Outlined.Schedule) }
            item { ToggleRow(tr("Netzwerkanzeige"), state.showNetwork, icon = Icons.Filled.Wifi) }
        }
    }
}

/** TV-Eingänge (HDMI, Antenne …), falls das Gerät welche hat. */
@Composable
fun InputsPanel(onOpenInput: (String) -> Unit) {
    val first = rememberFirstFocus()
    val context = androidx.compose.ui.platform.LocalContext.current
    val inputs = remember {
        runCatching {
            (context.getSystemService(android.content.Context.TV_INPUT_SERVICE) as android.media.tv.TvInputManager)
                .tvInputList
                // Nur echte Anschlüsse des Geräts, auf jedem Android-TV (Philips, Sony, TCL …):
                //  - Anschluss-Typen, die nur von Hardware kommen (HDMI, SCART, Composite, Component, VGA, DVI, DisplayPort, S-Video)
                //  - eingebauter Empfänger (Antenne/Kabel/Satellit): Android hängt bei Hardware-Eingängen „/HW<Nr.>“ an die Kennung
                // Eingänge von Apps (z. B. 1&1 TV, Google Play Filme, Internet-TV) haben Typ „Tuner“/„Sonstiges“ ohne „/HW“
                // und werden ausgeblendet; ebenso per HDMI-CEC gemeldete Geräte hinter einem Anschluss (nur der Anschluss zählt).
                .filter { info ->
                    val hardwareType = info.type != android.media.tv.TvInputInfo.TYPE_TUNER && info.type != android.media.tv.TvInputInfo.TYPE_OTHER
                    (hardwareType || Regex("/HW\\d+$").containsMatchIn(info.id)) && info.parentId == null
                }
                .map { it.id to (it.loadLabel(context)?.toString() ?: it.id) }
        }.getOrDefault(emptyList())
    }
    GlassPanel(tr("Eingänge")) {
        if (inputs.isEmpty()) {
            GlassRow(tr("Keine Eingänge gefunden"), {}, Modifier.focusRequester(first), icon = Icons.AutoMirrored.Outlined.Input)
        }
        PanelList {
            inputs.forEachIndexed { i, (id, label) ->
                item(key = id) { GlassRow(label, { onOpenInput(id) }, if (i == 0) Modifier.focusRequester(first) else Modifier, icon = Icons.AutoMirrored.Outlined.Input) }
            }
        }
    }
}

// ---------------------------------------------------------------- Home-Taste

@Composable
fun HomeButtonPanel(isDefault: Boolean, serviceOn: Boolean, onOpenAccessibility: () -> Unit) {
    // Vor dem Einschalten: deutlicher Hinweis mit Zustimmung (Richtlinie von Google Play für Bedienungshilfen)
    var disclosure by remember { mutableStateOf(false) }
    if (disclosure) {
        HomeButtonDisclosure(onAccept = { disclosure = false; onOpenAccessibility() }, onDecline = { disclosure = false })
        return
    }
    val first = rememberFirstFocus()
    GlassPanel(tr("Home-Taste")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            Text(
                when {
                    isDefault -> tr("✓ Eingerichtet: Amoenus ist der Standard-Launcher.")
                    serviceOn -> tr("✓ Eingerichtet: Die Bedienungshilfe leitet die Home-Taste zu Amoenus.")
                    else -> tr("Die Home-Taste öffnet noch den Original-Launcher.")
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (isDefault || serviceOn) Color(0xFF8BE0B0) else Color(0xFFFFC37A),
            )
            GlassRow(
                tr("Bedienungshilfe „Amoenus Home-Taste“"), { if (serviceOn) onOpenAccessibility() else disclosure = true }, Modifier.focusRequester(first),
                subtitle = if (serviceOn) tr("Ein") else tr("Aus. Auswählen öffnet die Bedienungshilfen (falls vorhanden)."),
                trailing = { GlassSwitch(serviceOn) },
            )
            Text(
                tr("Ein- und ausschalten kannst du sie jederzeit in den Geräteeinstellungen unter „Bedienungshilfen“ → „Amoenus Home-Taste“."),
                style = MaterialTheme.typography.bodyMedium, color = Glass.TextDim, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Hinweis vor dem Einschalten der Bedienungshilfe: was sie tut, was sie nicht tut, Zustimmung oder Ablehnung. */
@Composable
private fun HomeButtonDisclosure(onAccept: () -> Unit, onDecline: () -> Unit) {
    val first = rememberFirstFocus()
    CompositionLocalProvider(LocalPanelBack provides onDecline) {
        CenterWindow(width = 520.dp) {
            Text(tr("Bedienungshilfe für die Home-Taste"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
            GlassDivider(Modifier.padding(top = 6.dp, bottom = 10.dp))
            listOf(
                "Amoenus nutzt die Bedienungshilfen von Android (Accessibility Service), damit die Home-Taste der Fernbedienung Amoenus öffnet – auch auf Geräten, bei denen man den Standard-Launcher nicht ändern kann.",
                "Dafür erkennt der Dienst nur die Home-Taste und die „Alle Apps“-Taste sowie, ob gerade der Original-Launcher im Vordergrund ist.",
                "Er liest keine Bildschirminhalte und keine anderen Tasten oder Eingaben. Es wird nichts gespeichert und nichts weitergegeben.",
                "Die Funktion ist freiwillig. Du kannst sie in den Bedienungshilfen jederzeit wieder ausschalten.",
            ).forEach { t ->
                Text(tr(t), fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.88f), lineHeight = 15.sp, modifier = Modifier.padding(bottom = 7.dp))
            }
            Text(tr("Nach „Zustimmen“ öffnen sich die Einstellungen. Dort unter „Bedienungshilfen“ „Amoenus Home-Taste“ einschalten."),
                fontSize = 9.5.sp, color = Glass.TextDim, lineHeight = 14.sp, modifier = Modifier.padding(top = 2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 14.dp).align(Alignment.CenterHorizontally)) {
                GlassButton(tr("Ablehnen"), onDecline)
                GlassButton(tr("Zustimmen"), onAccept, Modifier.focusRequester(first), primary = true)
            }
        }
    }
}

// ---------------------------------------------------------------- Alle Apps

@Composable
fun AppsPanel(
    state: LauncherState,
    tab: AppsTab,
    onTab: (AppsTab) -> Unit,
    onMenu: (AppEntry) -> Unit,
    menuOpen: Boolean = false,
) {
    val tabFocus = remember { AppsTab.entries.associateWith { FocusRequester() } }
    var lastRow by remember(tab) { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { runCatching { tabFocus.getValue(tab).requestFocus() } }
    GlassPanel(tr(tab.title)) {
        // Reiter: Alle / Favoriten / Ausgeblendet
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(18.dp))
                .padding(4.dp),
        ) {
            AppsTab.entries.forEach { t ->
                TabButton(selected = t == tab, onClick = { onTab(t) }, modifier = Modifier.weight(1f).focusRequester(tabFocus.getValue(t))) {
                    when (t) {
                        AppsTab.All -> AppsGridIcon(15.dp)
                        AppsTab.Favorites -> Icon(Icons.Filled.Star, contentDescription = tr(t.title), modifier = Modifier.size(17.dp))
                        AppsTab.Hidden -> Icon(Icons.Filled.VisibilityOff, contentDescription = tr(t.title), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }

        val apps = when (tab) {
            AppsTab.All -> state.visibleApps()
            AppsTab.Favorites -> state.favoriteApps()
            AppsTab.Hidden -> state.hiddenApps()
        }
        if (apps.isEmpty()) {
            Text(
                when (tab) {
                    AppsTab.Favorites -> tr("Noch keine Favoriten. Halte OK auf einer App gedrückt, um sie anzuheften.")
                    AppsTab.Hidden -> tr("Keine ausgeblendeten Apps.")
                    AppsTab.All -> tr("Apps werden geladen …")
                },
                fontSize = Glass.RowValue, color = Glass.TextDim, modifier = Modifier.padding(6.dp),
            )
        }
        // ▲ fest verdrahtet: vorherige Zeile (bei Bedarf erst hinscrollen), aus der ersten Zeile zu den Reitern.
        // Die automatische Suche verlor nach längerem Scrollen den Weg nach oben.
        val listState = remember(tab) { LazyListState() }
        val scope = rememberCoroutineScope()
        val rowFocus = remember(tab, apps.size) { List(apps.size) { FocusRequester() } }
        // Nach dem App-Menü die Auswahl zurückholen: Wurde die App ausgeblendet/eingeblendet/abgeheftet,
        // ist ihre Zeile weg – dann die nächste Zeile nehmen, bei leerer Liste den aktiven Reiter.
        LaunchedEffect(menuOpen) {
            if (menuOpen || lastRow < 0) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
            if (rowFocus.isEmpty()) runCatching { tabFocus.getValue(tab).requestFocus() }
            else {
                val i = lastRow.coerceAtMost(rowFocus.lastIndex)
                focusLazyItem(scope, i, rowFocus[i], listState.layoutInfo.visibleItemsInfo.any { it.index == i }) { listState.scrollToItem(it) }
            }
        }
        fun goUp(i: Int) {
            if (i <= 0) { runCatching { tabFocus.getValue(tab).requestFocus() }; return }
            val prev = i - 1
            focusLazyItem(scope, prev, rowFocus[prev], listState.layoutInfo.visibleItemsInfo.any { it.index == prev }) { listState.scrollToItem(it) }
        }
        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
            itemsIndexed(apps, key = { _, it -> tab.name + it.packageName }) { i, app ->
                GlassRow(
                    title = app.label,
                    // Kurzer Druck öffnet das App-Menü (ohne „Neu anordnen“), startet die App nicht
                    onClick = { onMenu(app) },
                    onLongClick = { onMenu(app) },
                    leading = { AppIcon(app) },
                    modifier = Modifier.focusRequester(rowFocus[i]).onFocusChanged { if (it.isFocused) lastRow = i }.onPreviewKeyEvent { e ->
                        if (e.key != Key.DirectionUp) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) goUp(i)
                        true
                    },
                )
            }
        }
    }
}

@Composable
private fun TabButton(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.height(38.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White.copy(alpha = 0.34f),
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.8f)), shape = shape)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}
