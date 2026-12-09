// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.GridView

import androidx.compose.material.icons.outlined.BookmarkAdd

import androidx.compose.material.icons.outlined.BookmarkRemove

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ================================================================================== Navigation

sealed interface MediaRoute {
    val id: String
    data object Home : MediaRoute { override val id = "home" }
    data object Search : MediaRoute { override val id = "search" }
    data object Watchlist : MediaRoute { override val id = "watchlist" }
    data object History : MediaRoute { override val id = "history" }
    data object Account : MediaRoute { override val id = "account" }
    data class Settings(val page: String) : MediaRoute { override val id = "set:$page" }
    data class Section(val section: PlexSection) : MediaRoute { override val id = "sec:${section.key}" }
    /** Alle zuletzt hinzugefügten Titel einer Mediathek, neueste zuerst („Alle anzeigen“ auf der Startseite). */
    data class Recent(val section: PlexSection) : MediaRoute { override val id = "recent:${section.key}" }
    data class Detail(val item: PlexMediaItem, val focusEpisode: String? = null) : MediaRoute { override val id = "det:${item.ratingKey}" }
}

/** Merkt sich pro Seite die zuletzt gewählte Kachel, damit „Zurück“ dort weitermacht. */
class FocusMemory {
    private val requesters = HashMap<String, FocusRequester>()
    var last: String? = null
    fun req(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun restore(fallback: String?): Boolean {
        val k = last ?: fallback ?: return false
        return runCatching { req(k).requestFocus() }.isSuccess
    }
}

/** Zuletzt gewählte Kachel bzw. Knopf über alle Seiten – z. B. für „Abbrechen“ im Fenster „Zum Launcher zurück?“. */
internal object LastFocused { var req: FocusRequester? = null }

/** Kachel-Modifier: Fokus merken + gezielt wiederherstellen. */
fun Modifier.remembered(mem: FocusMemory, key: String): Modifier = this
    .focusRequester(mem.req(key))
    .onFocusChanged { if (it.isFocused) { mem.last = key; LastFocused.req = mem.req(key) } }

internal val LocalMedia = staticCompositionLocalOf<MediaEnv> { error("MediaEnv fehlt") }

/** Alles, was die Seiten brauchen. */
class MediaEnv(
    val source: MediaSource,
    val images: ImageSource,
    val actions: MediaActions,
    val open: (MediaRoute) -> Unit,
    val setBackdrop: (String?) -> Unit,
    val memory: (String) -> FocusMemory,
    val refreshTick: Int,
    /** Geladene Daten je Seite – damit „Zurück“ sofort und an derselben Stelle wieder da ist. */
    val cache: MutableMap<String, Any?>,
    /** Nach Benutzer- oder Serverwechsel: alles neu laden und zur Startseite. */
    val reset: () -> Unit = {},
)

/**
 * Dasselbe Fenster wie nach langem OK in den Mediatheken – für „Weiterschauen“ auf der Launcher-Startseite.
 * [play] startet einen Titel (ratingKey); nach gesehen/ungesehen meldet [ProgressBus] die Änderung.
 */
@Composable
internal fun LauncherItemMenu(engine: PlexEngine, item: PlexMediaItem, play: (String) -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lib = remember(engine) { PlexLibrary(engine) }
    val images = remember(lib) { PlexImages(ctx, lib) }
    val cache = remember { mutableMapOf<String, Any?>() }
    val env = remember(lib) {
        MediaEnv(lib, images, MediaActions(play = { k, _ -> play(k) }, openInPlex = {}, close = {},
            playTrailer = { PlayerActivity.start(ctx, it, 0) }),
            open = {}, setBackdrop = {}, memory = { FocusMemory() }, refreshTick = 0, cache = cache)
    }
    // Wie in den Mediatheken: Graphit-Glas und die schlichte Schrift (das Launcher-Theme gibt sonst weite
    // Buchstaben und hohe Zeilen vor – „Serie zur Watchlist hinzufügen“ brach dann um)
    CompositionLocalProvider(LocalMedia provides env, LocalPlainGlass provides true,
        androidx.tv.material3.LocalTextStyle provides androidx.compose.ui.text.TextStyle.Default) { ItemMenu(item, onClose) }
}

/** OK lang drücken auf einer Kachel: Fenster mit Ansehen, Watchlist, gesehen/ungesehen, Dateiinfo. */
internal val LocalItemMenu = androidx.compose.runtime.staticCompositionLocalOf<((PlexMediaItem, FocusRequester?) -> Unit)?> { null }

/** Wurzel der Mediatheken: Hintergrund, Seitenmenü links, aktuelle Seite. */
@Composable
fun MediaApp(source: MediaSource, images: ImageSource, refreshTick: Int, actions: MediaActions, startRoute: MediaRoute = MediaRoute.Home) {
    var sections by remember { mutableStateOf<List<PlexSection>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(loadTick) {
        failed = false
        val s = source.sections()
        if (s == null) failed = true else sections = s
    }
    val stack = remember { mutableStateListOf(startRoute) }
    val memories = remember { HashMap<String, FocusMemory>() }
    val cache = remember { HashMap<String, Any?>() }
    var backdrop by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<PlexMediaItem?>(null) }
    val itemMenuReturn = remember { arrayOfNulls<androidx.compose.ui.focus.FocusRequester>(1) }
    val contentFocus = remember { FocusRequester() }
    val holder = rememberSaveableStateHolder()
    /** Zeitpunkt des letzten ◀ – nur dann darf der Fokus ins Seitenmenü wechseln. */
    val leftAt = remember { longArrayOf(0L) }
    /** Zeitpunkt des letzten Seitenwechsels im Seitenfenster (Profil, Server …). */
    val menuSwitchAt = remember { longArrayOf(0L) }
    /** Zeitpunkt des letzten ▶ – nur damit verlässt man das Menü in den Inhalt. */
    val rightAt = remember { longArrayOf(0L) }
    val top = stack.last()

    fun open(r: MediaRoute) {
        // Menü-Ziele (Startseite, Suche, Mediathek) ersetzen den Verlauf, Detailseiten kommen oben drauf
        if (r is MediaRoute.Detail || r is MediaRoute.Settings || r is MediaRoute.Recent) stack.add(r) else { stack.clear(); if (r != MediaRoute.Home) stack.add(MediaRoute.Home); stack.add(r) }
        menuOpen = false
    }

    var resetTick by remember { mutableIntStateOf(0) }
    val env = MediaEnv(source, images, actions, ::open, { backdrop = it }, { memories.getOrPut(it) { FocusMemory() } }, refreshTick + resetTick * 1000, cache,
        reset = {
            cache.clear(); memories.clear(); sections = null; loadTick++; resetTick++
            stack.clear(); stack.add(MediaRoute.Home)
        })

    val leaveScope = rememberCoroutineScope()
    /** Die Kachel, auf der man beim Öffnen des Fensters stand. */
    val leaveReturn = remember { arrayOfNulls<FocusRequester>(1) }
    // Erst nachdem das Fenster weg ist – solange es offen ist, lässt es die Auswahl nicht hinaus
    fun backToContent() = leaveScope.launch {
        delay(60)
        if (leaveReturn[0]?.let { runCatching { it.requestFocus() }.isSuccess } != true) runCatching { contentFocus.requestFocus() }
    }
    /** Zurück auf der obersten Seite: erst fragen, ob es zum Launcher gehen soll. */
    var askLeave by remember { mutableStateOf(false) }
    fun goBack() {
        when {
            askLeave -> { askLeave = false; backToContent() }
            menuOpen -> { menuOpen = false; runCatching { contentFocus.requestFocus() } }
            stack.size > 1 -> stack.removeAt(stack.lastIndex)
            else -> { leaveReturn[0] = LastFocused.req; askLeave = true }
        }
    }
    // Zurück auch dann, wenn gerade nichts den Fokus hat (z. B. leere Watchlist) – sonst schlösse Android die Mediatheken
    androidx.activity.compose.BackHandler { goBack() }

    CompositionLocalProvider(LocalMedia provides env, LocalItemMenu provides { it: PlexMediaItem, from: FocusRequester? -> itemMenuReturn[0] = from; itemMenu = it }) {
        Box(
            Modifier.fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.key == Key.DirectionLeft && e.type == KeyEventType.KeyDown) leftAt[0] = System.currentTimeMillis()
                    if (e.key == Key.DirectionRight && e.type == KeyEventType.KeyDown) rightAt[0] = System.currentTimeMillis()
                    false
                }
                // Zurück erst hier behandeln, wenn kein Fenster (Dialog) davor es schon genommen hat
                .onKeyEvent { e ->
                    if (e.key != Key.Back) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyUp) goBack()
                    true
                }
        ) {
            SoftBackdrop(images, backdrop)
            // Das Menü schließt sich erst, wenn die Auswahl wirklich im Inhalt landet – nicht schon, wenn sie
            // im Menü kurz verloren geht (z. B. während eine Liste lädt)
            Box(Modifier.fillMaxSize().padding(start = MenuCollapsed).focusRequester(contentFocus)
                .onFocusChanged {
                    // Nur ▶ führt aus dem Menü in den Inhalt. Landet die Auswahl sonst kurz dort (Seitenwechsel, Laden einer
                    // Liste), bleibt das Menü offen und die Seite im Fenster holt sie zurück.
                    if (it.hasFocus && menuOpen && System.currentTimeMillis() - rightAt[0] < 800) menuOpen = false
                }) {
                when {
                    failed -> ServerError { loadTick++ }
                    sections == null -> MediaSpinner(Modifier.align(Alignment.Center))
                    else -> holder.SaveableStateProvider(top.id) {
                        when (top) {
                            MediaRoute.Home -> HomePage(sections!!)
                            MediaRoute.Search -> SearchPage()
                            MediaRoute.Watchlist -> WatchlistPage()
                            MediaRoute.History -> HistoryPage()
                            MediaRoute.Account -> AccountPage(env)
                            is MediaRoute.Settings -> SettingsPage(env, top.page)
                            is MediaRoute.Section -> SectionPage(top.section)
                            is MediaRoute.Recent -> RecentPage(top.section)
                            is MediaRoute.Detail -> DetailPage(top.item, top.focusEpisode)
                        }
                    }
                }
            }
            SideMenu(
                env, sections.orEmpty(), top, stack.lastOrNull { it !is MediaRoute.Detail && it !is MediaRoute.Recent }?.id, menuOpen, menuSwitchAt,
                canEnter = { menuOpen || System.currentTimeMillis() - leftAt[0] < 700 },
                onOpenChange = { menuOpen = it },
                onPick = { open(it) },
            )
            if (askLeave) LeaveDialog(onOk = { askLeave = false; actions.close() }, onCancel = { askLeave = false; backToContent() })
            // OK lang gedrückt auf einer Kachel: Fenster links wie die Einstellungen
            itemMenu?.let { m -> ItemMenu(m, onClose = {
                itemMenu = null
                // zurück auf die Kachel; ist sie nicht mehr da (Liste lädt neu), in den Inhalt
                val from = itemMenuReturn[0]; itemMenuReturn[0] = null
                if (from == null || runCatching { from.requestFocus() }.isFailure) runCatching { contentFocus.requestFocus() }
            }) }
        }
    }
}

/** Kleines Fenster: „Zum Launcher zurück?“ – OK verlässt die Mediatheken, Abbrechen oder Zurück bleibt. */
@Composable
internal fun LeaveDialog(onOk: () -> Unit, onCancel: () -> Unit, message: String = tr("Die Mediatheken werden verlassen.")) {
    val ok = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { ok.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
        // Alles mittig: Frage, Hinweis und die beiden Knöpfe
        Column(Modifier.width(400.dp).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Zum Launcher zurück?"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(message, color = MediaUi.Soft, fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                GlassChip(tr("OK"), onOk, icon = Icons.Outlined.Check, height = 40.dp, fontSize = 15f, modifier = Modifier.focusRequester(ok))
                GlassChip(tr("Abbrechen"), onCancel, icon = Icons.Outlined.Close, height = 40.dp, fontSize = 15f)
            }
        }
    }
}

/** „Zuletzt hinzugefügt“: so viele Titel je Reihe, der Rest über „Alle anzeigen“. */
private const val RECENT_ROW = 20

private val MenuCollapsed = 64.dp
/** Aufgeklappt nur so breit wie die Schrift – mit gleichem Abstand links und rechts. */
private val MenuExpanded = 272.dp

// ================================================================================== Seitenmenü

@Composable
private fun SideMenu(env: MediaEnv, sections: List<PlexSection>, current: MediaRoute, menuKey: String?, open: Boolean, switchAt: LongArray, canEnter: () -> Boolean,
                     onOpenChange: (Boolean) -> Unit, onPick: (MediaRoute) -> Unit) {
    // Profil und seine Einstellungen öffnen sich im selben Fenster (Stapel: "account", "users", …)
    val pages = remember { mutableStateListOf<String>() }
    /** Welche Zeile je Fensterseite zuletzt gewählt war – Zurück landet wieder dort. */
    val panelMemory = remember { HashMap<String, String>() }
    LaunchedEffect(open) { if (!open) { pages.clear(); panelMemory.clear() } }
    LaunchedEffect(env.refreshTick) { pages.clear() }
    val page = pages.lastOrNull()
    // Alle Fenster so schmal wie das Hauptmenü – auch die Server-Übersicht (Inhalt untereinander)
    val width by animateDpAsState(if (open) MenuExpanded else MenuCollapsed, tween(180), label = "menu")
    // Vor jedem Seitenwechsel hält ein unsichtbarer Platz im Fenster die Auswahl fest – sonst fiele sie, während die
    // alte Seite verschwindet und die neue noch lädt, auf die Kachel hinter dem Fenster
    val hold = remember { FocusRequester() }
    fun keep() { if (pages.isNotEmpty()) runCatching { hold.requestFocus() } }
    fun push(p: String) { switchAt[0] = System.currentTimeMillis(); keep(); pages.add(p) }
    fun pop() { switchAt[0] = System.currentTimeMillis(); keep(); if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
    val panelEnv = remember(env) {
        MediaEnv(env.source, env.images, env.actions, { r ->
            // Unterseiten (auch die Server-Übersicht) bleiben im Fenster; Zurück führt eine Ebene hoch
            if (r is MediaRoute.Settings) push(r.page) else env.open(r)
        }, env.setBackdrop, env.memory, env.refreshTick, env.cache, env.reset)
    }
    // Markiert und beim Öffnen gewählt wird die Seite, auf der man ist (bei Detailseiten die Mediathek darunter)
    val currentKey = menuKey
    val itemFocus = remember { HashMap<String, FocusRequester>() }
    fun req(id: String) = itemFocus.getOrPut(id) { FocusRequester() }
    LaunchedEffect(open, page) {
        if (!open || page != null) return@LaunchedEffect
        delay(30)
        val target = currentKey?.takeIf { k -> k == MediaRoute.Account.id || k.startsWith("set:") }?.let { "profile" } ?: currentKey ?: MediaRoute.Home.id
        runCatching { req(target).requestFocus() }
    }
    val entries = buildList {
        add(Triple(MediaRoute.Search as MediaRoute, tr("Suche"), MediaGlyph.Search))
        add(Triple(MediaRoute.Home as MediaRoute, tr("Startseite"), MediaGlyph.Home))
        add(Triple(MediaRoute.Watchlist as MediaRoute, tr("Watchlist"), MediaGlyph.Watchlist))
        add(Triple(MediaRoute.History as MediaRoute, tr("Verlauf"), MediaGlyph.History))
        sections.forEach { add(Triple(MediaRoute.Section(it) as MediaRoute, it.title, if (it.isShows) MediaGlyph.Shows else MediaGlyph.Movies)) }
    }
    // Mattglas braucht ein weichgezeichnetes Bild der Seite: aufnehmen, wenn das Menü zu ist und die Seite steht
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(open, currentKey) { if (!open && activity != null) { delay(900); Backdrop.capture(activity) } }
    Box(Modifier.fillMaxHeight().width(width)) {
        // Aufgeklappt: schwebendes Mattglas-Fenster wie im Launcher, mit Abstand zum Rand
        if (open) Box(Modifier.padding(start = 14.dp, top = 18.dp, bottom = 18.dp).fillMaxHeight().width(width - 14.dp)
            .frosted(RoundedCornerShape(24.dp)))
        if (open && page != null) Box(
            Modifier.fillMaxHeight().width(width).padding(start = 26.dp, end = 12.dp, top = 30.dp, bottom = 30.dp)
                .onFocusChanged { if (it.hasFocus) onOpenChange(true) }
                .onKeyEvent { e ->
                    if (e.key != Key.Back) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyUp) pop()
                    true
                }
        ) {
            Box(Modifier.size(1.dp).focusRequester(hold).focusable())
            key(page) {
                CompositionLocalProvider(LocalMedia provides panelEnv, LocalEmbeddedPage provides true, LocalPanelMemory provides panelMemory, LocalPanelPage provides page,
                    LocalMediaPanelBack provides { pop() }) {
                    if (page == "account") AccountPage(panelEnv) else SettingsPage(panelEnv, page)
                }
            }
        }
        if (page == null) Column(
            Modifier.fillMaxHeight().width(width)
                .padding(start = if (open) 24.dp else 8.dp, end = if (open) 10.dp else 8.dp, top = 34.dp, bottom = 34.dp),
            // Wie in Play Me: ◀ bis an den Rand bleibt auf Häuschen oder Profilbild stehen, erst OK klappt das Menü auf
            // Eingeklappt nur Profilbild und Häuschen, mittig am linken Rand
            verticalArrangement = if (open) Arrangement.spacedBy(2.dp) else Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalAlignment = if (open) Alignment.Start else Alignment.CenterHorizontally,
        ) {
            key("profile") { ProfileTile(open, current.id == MediaRoute.Account.id, canEnter, Modifier.focusRequester(req("profile"))) { push("account") } }
            if (open) Spacer(Modifier.height(10.dp))
            entries.forEachIndexed { i, (route, label, glyph) ->
                key(route.id) {
                    if (open && i == 4) Box(Modifier.padding(vertical = 6.dp, horizontal = 10.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.16f)))
                    if (open || route == MediaRoute.Home)
                        MenuItem(label, glyph, open, selected = route.id == currentKey, canEnter = canEnter, modifier = Modifier.focusRequester(req(route.id))) { if (open) onPick(route) else onOpenChange(true) }
                }
            }
        }
    }
}

/** Oben im Menü: Profil (Plex-Konto). OK öffnet Profil wechseln, Server und Einstellungen. */
@Composable
private fun ProfileTile(expanded: Boolean, selected: Boolean, canEnter: () -> Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val env = LocalMedia.current
    var account by remember { mutableStateOf(env.cache["account"] as PlexUser?) }
    // Nach Profilwechsel (reset leert den Speicher, refreshTick ändert sich) Name und Bild neu holen
    LaunchedEffect(env.refreshTick) {
        (env.cache["account"] as PlexUser?)?.let { account = it; return@LaunchedEffect }
        env.source.account()?.let { account = it; env.cache["account"] = it }
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(46.dp)).height(46.dp).glassFocus(focused, RoundedCornerShape(if (expanded) 17.dp else 23.dp))
            // Eingeklappt nicht wählbar: ◀ landet immer auf dem Häuschen, nie auf dem Profilbild
            .focusProperties { canFocus = expanded && (focused || canEnter()) }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(account?.title, 30.dp, focused, account?.thumb)
        if (expanded) {
            Spacer(Modifier.width(10.dp))
            Text(account?.title ?: tr("Profil"), color = if (focused) MediaUi.FocusText else if (selected) MediaUi.Orange else Color.White,
                fontSize = Glass.TitleSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MenuItem(label: String, glyph: MediaGlyph, expanded: Boolean, selected: Boolean, canEnter: () -> Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (focused) MediaUi.FocusText else if (selected) MediaUi.Orange else Color.White
    Row(
        modifier.then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(44.dp)).height(40.dp).glassFocus(focused, RoundedCornerShape(if (expanded) 17.dp else 12.dp))
            // Fokus kommt nur mit ◀ hinein – nicht, wenn beim Seitenwechsel die gewählte Kachel verschwindet
            .focusProperties { canFocus = focused || canEnter() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (expanded) 12.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (expanded) Box(Modifier.size(Glass.IconBox).clip(RoundedCornerShape(8.dp)).background((if (focused) MediaUi.FocusText else Color.White).copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center) { MediaIcon(glyph, if (focused) MediaUi.FocusText else Color.White, Modifier.size(17.dp)) }
        else MediaIcon(glyph, if (focused) MediaUi.FocusText else Color.White, Modifier.size(22.dp))
        if (expanded) {
            Spacer(Modifier.width(10.dp))
            Text(label, color = fg, fontSize = Glass.RowTitle, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ServerError(onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(tr("Der Plex-Server antwortet nicht."), color = Color.White, fontSize = 18.sp)
        Spacer(Modifier.height(14.dp))
        val f = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() } }
        GlassChip(tr("Erneut versuchen"), onRetry, icon = Icons.Outlined.Refresh, modifier = Modifier.focusRequester(f))
    }
}

// ================================================================================== Bausteine

/** Großes Bild oben rechts wie auf der Detailseite (64 % Höhe – 20 % kleiner als auf der Detailseite, links und unten weich auslaufend). */
@Composable
private fun HeroArt(item: PlexMediaItem?, modifier: Modifier = Modifier) {
    val env = LocalMedia.current
    Box(modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight(0.64f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            .featherSides(left = 0.32f, bottom = 0.32f)) {
            AnimatedContent(item?.backdropImage, transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(500)) }, label = "heroArt") { p ->
                if (p != null) PlexImage(env.images, p, 960, 540, Modifier.fillMaxSize(), placeholder = Color.Transparent)
            }
        }
    }
}

/**
 * Fortschritt des gewählten Titels direkt über dem Reihen-Titel – mit demselben Abstand wie zwischen Reihen-Titel
 * und Kacheln. Nimmt keinen Platz ein, damit die Reihe nicht verrutscht.
 */
@Composable
private fun RowProgress(raw: PlexMediaItem?, alpha: Float = 1f) {
    val item = raw?.patched()
    val p = item?.takeIf { (it.viewOffset ?: 0) > 0 && !it.watched }?.progress ?: return
    ProgressBar(p, Modifier.padding(start = 36.dp).width(232.dp).graphicsLayer { this.alpha = alpha }
        .layout { m, c ->
            val pl = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            layout(pl.width, 0) { pl.place(0, -pl.height - 14.dp.roundToPx()) }
        })
}

/** Text oben links wie auf der Detailseite: Art, Titel, Angaben, Technik, Beschreibung und Fortschritt. */
@Composable
private fun HeroInfo(raw: PlexMediaItem, modifier: Modifier = Modifier, kicker: String? = null, top: Dp = 28.dp,
                     extra: @Composable ColumnScope.() -> Unit = {}) {
    val item = raw.patched()
    val env = LocalMedia.current
    // Technik-Angaben (4K, HDR, Ton …) einmal je Titel laden und merken
    var info by remember(item.ratingKey) { mutableStateOf(item.ratingKey?.let { env.cache["info/$it"] as PlexMediaInfo? }) }
    LaunchedEffect(item.ratingKey) {
        val k = item.ratingKey ?: return@LaunchedEffect
        if (info == null && !item.isShow && !item.isSeason) env.source.mediaInfo(k)?.let { info = it; env.cache["info/$k"] = it }
    }
    AnimatedContent(item, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) }, label = "heroInfo",
        modifier = modifier.padding(start = 36.dp, top = top).fillMaxWidth(0.54f)) { it ->
        Column {
            Kicker(kicker ?: if (it.isEpisode) listOfNotNull(it.grandparentTitle, it.parentIndex?.let { n -> tr("Staffel %d").format(n) },
                it.index?.let { n -> tr("Folge %d").format(n) }).joinToString(" · ") else heroKicker(it))
            Spacer(Modifier.height(6.dp))
            // Schriftzug-Logo des Films bzw. der Serie statt Titeltext; bei Folgen steht der Folgentitel darunter
            LogoTitle(it.ratingKey, it.displayTitle ?: it.title, env.source.cachedLogo(it), { env.source.logo(it) }) {
                Text(if (it.isEpisode) it.title else it.displayTitle ?: it.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 31.sp)
            }
            if (it.isEpisode && env.source.cachedLogo(it) != null) Text(it.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(6.dp))
            MetaLine(it, withEpisode = false)
            if (info != null && it.ratingKey == item.ratingKey) { Spacer(Modifier.height(8.dp)); TechBadges(info) }
            it.summary?.takeIf { s -> s.isNotBlank() }?.let { s ->
                Spacer(Modifier.height(8.dp))
                Text(s, color = MediaUi.Soft.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            }
            extra()
        }
    }
}

private fun heroKicker(it: PlexMediaItem) = when {
    it.isEpisode -> listOfNotNull(it.parentIndex?.let { n -> tr("Staffel %d").format(n) }, it.index?.let { n -> tr("Folge %d").format(n) }).joinToString(" · ")
    it.isShow -> tr("Serie") + (it.childCount?.let { n -> " · " + if (n == 1) tr("1 Staffel") else tr("%d Staffeln").format(n) } ?: "")
    it.isSeason -> tr("Staffel")
    else -> tr("Film")
}

/** „2024 · 47 Min. · FSK 16 · ★ 8,1 · Krimi“ */
@Composable
private fun MetaLine(item: PlexMediaItem, withEpisode: Boolean = true) {
    val parts = buildList {
        if (withEpisode) item.episodeLine?.let { add(it) }
        item.year?.let { add(it) }
        item.durationMinutes?.let { add(formatMinutes(it)) }
        if (item.isEpisode) item.duration?.let { add(formatMinutes((it / 60000).toInt())) }
        item.contentRating?.takeIf { it.isNotBlank() }?.let { raw ->
            val v = raw.substringAfterLast('/'); add(if (raw.lowercase().startsWith("de/")) tr("FSK %s").format(v) else v)
        }
        item.rating?.let { add("★ " + String.format(I18n.locale, "%.1f", it)) }
        if (item.genres.isNotEmpty()) add(item.genres.take(2).joinToString(", ") { GenreNames.of(it) })
    }
    Text(parts.joinToString("  ·  "), color = MediaUi.Soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RowTitle(text: String) {
    Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 36.dp, bottom = 8.dp, top = 6.dp))
}

/**
 * Bildkachel mit derselben Karte wie die Favoritenleiste des Launchers: im Fokus 10 % größer und mit dem
 * gleichen Glühen (Amoenus-Glasfarbe, 18 dp), ohne Rand.
 */
@Composable
internal fun DockTile(onClick: () -> Unit, interaction: MutableInteractionSource, modifier: Modifier,
                      glow: androidx.tv.material3.Glow = androidx.tv.material3.Glow(Glass.Glow.copy(alpha = 0.85f), 18.dp),
                      onLong: ((FocusRequester) -> Unit)? = null,
                      content: @Composable BoxScope.() -> Unit) {
    val self = remember { FocusRequester() }
    androidx.tv.material3.Card(
        onClick = onClick,
        modifier = modifier.focusRequester(self).holdOk(onClick, onLong?.let { l -> { l(self) } }),
        interactionSource = interaction,
        shape = androidx.tv.material3.CardDefaults.shape(MediaUi.Card),
        colors = androidx.tv.material3.CardDefaults.colors(containerColor = Color.White.copy(alpha = 0.07f)),
        scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1.1f),
        border = androidx.tv.material3.CardDefaults.border(focusedBorder = androidx.tv.material3.Border.None),
        glow = androidx.tv.material3.CardDefaults.glow(focusedGlow = glow),
    ) { Box(Modifier.fillMaxSize(), content = content) }
}

/** Abstand der untersten Reihe zum Bildschirmrand – die Kacheln hängen nicht ganz unten. */
internal val RowLift = 28.dp

/** Raster, das nicht selbst mitscrollt – die gewählte Zeile rastet über [pinGridLine] oben ein. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StillGrid(content: @Composable () -> Unit) {
    val spec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
        }
    }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec) { content() }
}

/** Gewählte Kachel für das Vorschau-Fenster – wechselt erst nach einer halben Sekunde Verweilen. */
@Composable
private fun rememberHover(): Pair<PlexMediaItem?, (PlexMediaItem) -> Unit> {
    var hovered by remember { mutableStateOf<PlexMediaItem?>(null) }
    var shown by remember { mutableStateOf<PlexMediaItem?>(null) }
    LaunchedEffect(hovered) { val h = hovered ?: return@LaunchedEffect; delay(500); shown = h }
    return shown to { it: PlexMediaItem -> hovered = it }
}

/** Vorschau-Fenster über Rastern (Mediathek, Watchlist, Verlauf): Bild, Titel, Angaben, Beschreibung. */
@Composable
private fun HoverPreview(item: PlexMediaItem?, modifier: Modifier = Modifier, height: Dp? = 150.dp, summaryLines: Int = 3) {
    val env = LocalMedia.current
    LaunchedEffect(item) { item?.let { env.setBackdrop(it.backdropImage) } }
    // height = null: so hoch, wie der Platz es zulässt (Watchlist)
    Box(modifier.padding(horizontal = 36.dp).fillMaxWidth().then(if (height != null) Modifier.height(height) else Modifier.fillMaxHeight())
        .frosted(RoundedCornerShape(20.dp))) {
        if (item == null) return@Box
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().aspectRatio(16f / 9f).featherSides(left = 0.4f)) {
            AnimatedContent(item.backdropImage, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) }, label = "hp") { p ->
                PlexImage(env.images, p, 640, 360, Modifier.fillMaxSize(), placeholder = Color.Transparent)
            }
        }
        val big = height == null
        Column(Modifier.padding(start = 24.dp, top = if (big) 24.dp else 14.dp, bottom = 12.dp).fillMaxWidth(0.66f)) {
            Kicker(if (item.isShow) heroKicker(item) else if (item.isEpisode) (item.grandparentTitle ?: tr("Serie")) else tr("Film"))
            Spacer(Modifier.height(if (big) 6.dp else 3.dp))
            Text(if (item.isEpisode) item.title else item.displayTitle ?: item.title, color = Color.White, fontSize = if (big) 26.sp else 21.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            MetaLine(item)
            item.summary?.let {
                Spacer(Modifier.height(5.dp))
                Spacer(Modifier.height(if (big) 5.dp else 0.dp))
                Text(it, color = MediaUi.Soft.copy(alpha = 0.85f), fontSize = if (big) 13.sp else 12.sp, maxLines = summaryLines, overflow = TextOverflow.Ellipsis,
                    lineHeight = if (big) 18.sp else 17.sp)
            }
        }
    }
}

/** Hochformat-Poster mit Titel; Haken bei gesehen, Zahl der ungesehenen Folgen bei Serien. */
@Composable
private fun PosterCard(raw: PlexMediaItem, width: Dp, modifier: Modifier = Modifier, bare: Boolean = true, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    val item = raw.patched()
    val env = LocalMedia.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    Column(modifier.width(width)) {
        val menu = LocalItemMenu.current
        DockTile(onClick, interaction, Modifier.fillMaxWidth().aspectRatio(2f / 3f), onLong = menu?.let { m -> { from -> m(item, from) } }) {
            PlexImage(env.images, item.thumb ?: item.grandparentThumb, 240, 360, Modifier.fillMaxSize())
            WatchBadge(item, Modifier.align(Alignment.TopEnd).padding(6.dp))
            item.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) }
        }
        // Titel nur im Mediathek-Raster (bare = false), sonst überall nackte Kacheln
        if (!bare) Text(item.title, color = if (focused) Color.White else MediaUi.Soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp))
    }
}

@Composable
private fun WatchBadge(item: PlexMediaItem, modifier: Modifier) {
    when {
        (item.isShow || item.isSeason) && (item.unwatchedLeaves ?: 0) > 0 ->
            Text("${item.unwatchedLeaves}", color = MediaUi.FocusText, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = modifier.clip(RoundedCornerShape(7.dp)).background(MediaUi.Orange).padding(horizontal = 6.dp, vertical = 1.dp))
        item.watched -> Box(modifier.size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, tr("Gesehen"), tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

/** Querformat-Kachel (Weiterschauen, Folgen) mit Fortschritt. */
@Composable
private fun LandscapeCard(raw: PlexMediaItem, width: Dp, label: String?, sub: String?, modifier: Modifier = Modifier, bare: Boolean = true, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    val item = raw.patched()
    val env = LocalMedia.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    Column(modifier.width(width)) {
        val menu = LocalItemMenu.current
        DockTile(onClick, interaction, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onLong = menu?.let { m -> { from -> m(item, from) } }) {
            PlexImage(env.images, item.landscapeImage, 400, 225, Modifier.fillMaxSize())
            if (item.isEpisode && item.watched && item.progress == null) WatchBadge(item, Modifier.align(Alignment.TopEnd).padding(6.dp))
            if (!bare) item.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) }
        }
        // „Nackte“ Kachel (Weiterschauen/Fortsetzen): kein Text, kein Balken – der Fortschritt steht über der Reihe
        if (!bare && label != null) Text(label, color = if (focused) Color.White else MediaUi.Soft, fontSize = 12.sp, fontWeight = if (focused) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
        if (!bare) sub?.let { Text(it, color = MediaUi.Dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp)) }
    }
}

/**
 * Weiterschauen/Fortsetzen: spielt sofort an der gemerkten Stelle weiter. Darunter liegt schon die Detailseite –
 * nach Stopp oder Zurück im Player landet man dort.
 */
private fun MediaEnv.resume(item: PlexMediaItem) {
    openItem(item)
    item.ratingKey?.let { actions.play(it, -1) }
}

/** OK auf einem Titel: Filme/Serien → Detailseite, Folgen → Detailseite der Serie bei dieser Folge. */
private fun MediaEnv.openItem(item: PlexMediaItem) {
    if (item.isEpisode) {
        val show = item.grandparentRatingKey
        if (show != null) open(MediaRoute.Detail(item.copy(ratingKey = show, type = "show", title = item.grandparentTitle ?: item.title,
            thumb = item.grandparentThumb, art = item.grandparentArt ?: item.art), item.ratingKey))
        else open(MediaRoute.Detail(item))
    } else open(MediaRoute.Detail(item))
}

/** Für die Reihen behalten wir das normale Mitscrollen (nur senkrecht wird eingerastet). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val LocalRowSpec = staticCompositionLocalOf<androidx.compose.foundation.gestures.BringIntoViewSpec?> { null }

/** Rollt die Liste so, dass die Reihe mit diesem Index oben steht (von [PinnedRows] bereitgestellt). */
private val LocalPinRow = staticCompositionLocalOf<((Int) -> Unit)?> { null }

/**
 * Senkrechte Liste aus Reihen, die beim Wechsel der Reihe immer an derselben Stelle einrastet: Die gewählte Reihe
 * steht oben und füllt den Platz, die Reihen darüber und darunter sind nicht zu sehen. Wischen innerhalb einer
 * Reihe bewegt die Liste nicht – nichts springt.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PinnedRows(state: androidx.compose.foundation.lazy.LazyListState, content: @Composable () -> Unit) {
    val default = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val scope = rememberCoroutineScope()
    // Senkrecht nie selbst mitscrollen – das übernimmt allein das Einrasten der Reihe
    val spec = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
        }
    }
    val pin: (Int) -> Unit = remember(state) { { i -> scope.launch { state.animateScrollToItem(i) } } }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec,
        LocalRowSpec provides default, LocalPinRow provides pin) { content() }
}

/** Diese Reihe rastet oben ein, sobald etwas darin gewählt wird. */
@Composable
private fun Modifier.pinRow(index: Int): Modifier {
    val pin = LocalPinRow.current ?: return this
    return this.onFocusChanged { if (it.hasFocus) pin(index) }
}

/** Reihe aus Postern oder Querformat-Kacheln. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ItemRow(title: String, items: List<PlexMediaItem>, mem: FocusMemory, rowKey: String, landscape: Boolean, onFocusItem: (PlexMediaItem) -> Unit,
                    modifier: Modifier = Modifier, compact: Boolean = false, bare: Boolean = true, onShowAll: (() -> Unit)? = null,
                    onClick: (PlexMediaItem) -> Unit) {
    if (items.isEmpty()) return
    Column(modifier) {
        RowTitle(title)
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (LocalRowSpec.current ?: androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current)) {
        // ▲/▼ in eine Reihe landet immer auf der ersten Kachel links. Verlässt man die Reihe nach oben oder unten,
        // rollt sie (unsichtbar) an den Anfang zurück – „Zurück“ von der Detailseite landet weiter auf der gewählten Kachel.
        val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
        // Bilder der ganzen Reihe schon vorab holen, damit beim Durchblättern keine leeren Kacheln kommen
        val env0 = LocalMedia.current
        LaunchedEffect(items.firstOrNull()?.ratingKey, items.size) {
            delay(400)
            if (landscape) env0.images.prefetch(items.mapNotNull { it.patched().landscapeImage }, 400, 225)
            else env0.images.prefetch(items.mapNotNull { it.thumb ?: it.grandparentThumb }, 240, 360)
        }
        val first = remember { SafeFocus() }
        val vertical = remember { booleanArrayOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        LazyRow(
            Modifier
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown) vertical[0] = e.key == Key.DirectionUp || e.key == Key.DirectionDown
                    false
                }
                .onFocusChanged { if (!it.hasFocus && vertical[0] && rowState.firstVisibleItemIndex > 0) scope.launch { rowState.scrollToItem(0) } }
                .focusProperties {
                    @Suppress("DEPRECATION")
                    enter = { d -> if (d == FocusDirection.Down || d == FocusDirection.Up) first.target else FocusRequester.Default }
                }
                .focusGroup(),
            state = rowState,
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = if (compact) 12.dp else 26.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(items, key = { _, it -> it.ratingKey ?: it.key }) { i, it ->
                val k = "$rowKey/${it.ratingKey}"
                val m = Modifier.remembered(mem, k).then(if (i == 0) Modifier.safeFocus(first) else Modifier)
                if (landscape) LandscapeCard(it, 232.dp, it.displayTitle, it.episodeLine ?: it.remainingMinutes?.let { r -> tr("noch %s").format(formatMinutes(r)) },
                    m, bare = bare, onFocus = { onFocusItem(it) }) { onClick(it) }
                else PosterCard(it, 116.dp, m, bare = bare, onFocus = { onFocusItem(it) }) { onClick(it) }
            }
            // Hinter der letzten Kachel: alle Titel im Raster
            onShowAll?.let { all -> item(key = "__all__") {
                // Bis ganz ans Ende rollen, damit rechts derselbe Rand bleibt wie links (sonst klebt die Kachel am Rand)
                ShowAllCard(if (landscape) 232.dp else 116.dp, landscape, Modifier.remembered(mem, "$rowKey/all")
                    .onFocusChanged { if (it.isFocused) scope.launch { delay(40); rowState.animateScrollBy(4000f) } }, all)
            } }
        }
        }
    }
}

// ================================================================================== Startseite

@Composable
private fun HomePage(sections: List<PlexSection>) {
    val env = LocalMedia.current
    val mem = env.memory("home")
    @Suppress("UNCHECKED_CAST")
    var cont by remember { mutableStateOf(env.cache["home.cont"] as List<PlexMediaItem>?) }
    @Suppress("UNCHECKED_CAST")
    val recent = remember { mutableStateMapOf<String, List<PlexMediaItem>>().apply { (env.cache["home.recent"] as Map<String, List<PlexMediaItem>>?)?.let { putAll(it) } } }
    var focusedItem by remember { mutableStateOf<PlexMediaItem?>(null) }
    // Das große Bild wechselt erst nach einer halben Sekunde auf einer Kachel
    var hoveredItem by remember { mutableStateOf<PlexMediaItem?>(null) }
    LaunchedEffect(hoveredItem) { val h = hoveredItem ?: return@LaunchedEffect; delay(500); focusedItem = h }
    // Oben eine Empfehlung wie in den Mediatheken – reihum aus einer der Mediatheken; erst in den Reihen zeigen
    // Bild und Text die gewählte Kachel
    @Suppress("UNCHECKED_CAST")
    var rec by remember { mutableStateOf(env.cache["home.rec"] as Pair<PlexMediaItem, String>?) }
    var recTried by remember { mutableStateOf(rec != null) }
    var inRows by remember { mutableStateOf(false) }
    LaunchedEffect(inRows) { if (!inRows) { hoveredItem = null; focusedItem = null } }
    LaunchedEffect(env.refreshTick) {
        if (env.cache["home.tick"] == env.refreshTick) return@LaunchedEffect
        coroutineScope {
            launch {
                val order = sections.shuffled()
                rec = order.firstNotNullOfOrNull { s -> env.source.recommendation(s)?.let { it to s.title } }
                env.cache["home.rec"] = rec; recTried = true
            }
            launch { cont = env.source.continueWatching().orEmpty(); env.cache["home.cont"] = cont }
            sections.forEach { s -> launch { env.source.recentlyAdded(s, RECENT_ROW)?.let { recent[s.key] = it; env.cache["home.recent"] = HashMap(recent) } } }
        }
        env.cache["home.tick"] = env.refreshTick
    }
    // Gesehen/ungesehen geändert (Fenster nach langem OK, Detailseite): Kachel sofort raus, dann neu laden
    LaunchedEffect(ProgressBus.tick) {
        if (ProgressBus.tick == 0) return@LaunchedEffect
        val before = cont.orEmpty()
        val after = before.without(ProgressBus.lastKey)
        if (after.size != before.size) { cont = after; env.cache["home.cont"] = after; mem.reselect("cont", before, after, ProgressBus.lastKey) }
        env.source.continueWatching()?.let { fresh -> val cur = cont.orEmpty(); cont = fresh; env.cache["home.cont"] = fresh; mem.reselect("cont", cur, fresh, null) }
    }
    // Ohne Empfehlung (Server liefert keine): wie bisher die erste Kachel zeigen
    LaunchedEffect(cont, recent.size, recTried) {
        if (focusedItem == null && recTried && rec == null) focusedItem = cont?.firstOrNull() ?: sections.firstNotNullOfOrNull { recent[it.key]?.firstOrNull() }
    }
    val recItem = rec?.first
    val shown = if (inRows || recItem == null) focusedItem ?: hoveredItem ?: recItem else recItem
    LaunchedEffect(shown) { env.setBackdrop(shown?.backdropImage) }
    // Fokus beim Öffnen: auf „Info“ der Empfehlung; beim Zurückkommen dort, wo man war
    LaunchedEffect(cont != null, recTried) {
        if (cont == null || !recTried) return@LaunchedEffect
        delay(120)
        val first = if (recItem != null) "rec/info" else cont?.firstOrNull()?.let { "cont/${it.ratingKey}" }
            ?: sections.firstOrNull()?.let { s -> recent[s.key]?.firstOrNull()?.let { "${s.key}/${it.ratingKey}" } }
        mem.restore(first)
    }
    val heroAlpha by androidx.compose.animation.core.animateFloatAsState(if (inRows || recItem == null) 1f else 0f, tween(250), label = "homeHero")
    val rowFocus = Modifier.onFocusChanged { if (it.hasFocus) inRows = true }

    // Wie die Mediatheken: großes Bild oben rechts, Text oben links, die gewählte Reihe ganz unten
    Box(Modifier.fillMaxSize()) {
        HeroArt(shown)
        if (inRows || recItem == null) shown?.let { HeroInfo(it, Modifier.graphicsLayer { alpha = heroAlpha }) }
        if (cont == null || !recTried) MediaSpinner(Modifier.align(Alignment.Center))
        else { val homeList = androidx.compose.foundation.lazy.rememberLazyListState()
        PinnedRows(homeList) { LazyColumn(Modifier.fillMaxSize(), state = homeList) {
            item(key = "cont") {
                Column(Modifier.fillParentMaxHeight().pinRow(0)) {
                    // Oben die Empfehlung mit „Info“ – blendet aus, sobald es in die Reihen geht
                    recItem?.let { r ->
                        Box(Modifier.graphicsLayer { alpha = 1f - heroAlpha }.onFocusChanged { if (it.hasFocus) inRows = false }) {
                            HeroInfo(r, kicker = tr("Empfehlung") + " · " + rec!!.second) {
                                Spacer(Modifier.height(12.dp))
                                GlassChip(tr("Info"), { env.openItem(r) }, icon = Icons.Outlined.Info, modifier = Modifier.remembered(mem, "rec/info"))
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    RowProgress(if (inRows) shown else null)
                    ItemRow(tr("Weiterschauen"), cont.orEmpty(), mem, "cont", landscape = true, onFocusItem = { hoveredItem = it }, compact = true, bare = true,
                        modifier = rowFocus) { env.resume(it) }
                    Spacer(Modifier.height(RowLift))
                }
            }
            sections.forEachIndexed { si, s ->
                item(key = "sec${s.key}") {
                    Column(Modifier.fillParentMaxHeight().pinRow(si + 1).then(rowFocus)) {
                        Spacer(Modifier.weight(1f))
                        RowProgress(focusedItem)
                        ItemRow(tr("Zuletzt hinzugefügt in %s").format(s.title), recent[s.key].orEmpty(), mem, s.key, landscape = false,
                            onFocusItem = { hoveredItem = it }, compact = true, bare = true, onShowAll = { env.open(MediaRoute.Recent(s)) }) { env.openItem(it) }
                        Spacer(Modifier.height(RowLift))
                    }
                }
            }
        } } }
    }
}

// ================================================================================== Mediathek-Seite

/** Startansicht (Empfehlungen, ohne eigenen Knopf) und die drei Knöpfe oben: Für dich, Mediathek, Kategorien. */
private enum class SectionTab(val label: String) { Recommended("Empfehlungen"), ForYou("Für dich"), Library("Mediathek"), Categories("Kategorien") }

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SectionPage(section: PlexSection) {
    val env = LocalMedia.current
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SectionTab.Recommended) }
    var genreKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var genreTitle by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val genre = genreKey?.let { PlexGenre(it, genreTitle) }
    val tabFocus = remember { FocusRequester() }
    // Steht die Auswahl in den Empfehlungen auf einer Reihe, zeigt die Seite Bild und Text wie die Detailseite –
    // der Kopf mit den Reitern blendet dann aus und kommt zurück, sobald es wieder nach oben geht
    var heroMode by remember { mutableStateOf(false) }
    // ▼ von den Reitern springt in den Empfehlungen direkt in die erste Reihe (über die Empfehlungs-Kachel hinweg)
    val firstRowFocus = remember { SafeFocus() }
    var hasFirstRow by remember { mutableStateOf(false) }
    val heroTab = tab == SectionTab.Recommended || tab == SectionTab.ForYou
    val headerAlpha by androidx.compose.animation.core.animateFloatAsState(if (heroMode && heroTab) 0f else 1f, tween(250), label = "head")
    val density = androidx.compose.ui.platform.LocalDensity.current
    var headerH by remember { mutableStateOf(66.dp) }
    // Zurück aus „Für dich“, „Mediathek“ oder „Kategorien“: erst zur Startansicht der Mediathek, dann hinaus
    Box(Modifier.fillMaxSize().onKeyEvent { e ->
        if (e.key != Key.Back || tab == SectionTab.Recommended) return@onKeyEvent false
        if (e.type == KeyEventType.KeyUp) { tab = SectionTab.Recommended; genreKey = null; heroMode = false }
        true
    }) {
    // Empfehlungen zuerst zeichnen – das große Bild liegt dann unter der Kopfzeile mit den Reitern
    if (heroTab) androidx.compose.runtime.key(tab) { RecommendedTab(section, headerH, firstRowFocus, { hasFirstRow = it }, forYou = tab == SectionTab.ForYou) { heroMode = it } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = headerAlpha }
            .onSizeChanged { headerH = with(density) { it.height.toDp() } }
            .padding(start = 36.dp, end = 36.dp, top = 22.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Row(Modifier.focusProperties { enter = { tabFocus } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // In der Startansicht ist kein Knopf markiert; ▲ landet dann auf dem ersten („Für dich“)
                SectionTab.entries.filter { it != SectionTab.Recommended }.forEach { t ->
                    val target = tab == t || (tab == SectionTab.Recommended && t == SectionTab.ForYou)
                    GlassChip(tr(t.label), { tab = t; if (t != SectionTab.Library) genreKey = null }, selected = tab == t,
                        modifier = (if (target) Modifier.focusRequester(tabFocus) else Modifier)
                            .focusProperties { if (heroTab && hasFirstRow) down = firstRowFocus.target })
                }
            }
        }
        if (!heroTab) Box(Modifier.fillMaxSize()) {
            when (tab) {
                SectionTab.Library -> LibraryTab(section, genre, onClearGenre = { genreKey = null })
                else -> CategoriesTab(section) { g -> genreKey = g.key; genreTitle = g.title; tab = SectionTab.Library }
            }
        }
    }
    }
}

@Composable
private fun RecommendedTab(section: PlexSection, topInset: Dp, firstRowFocus: SafeFocus, onHasFirstRow: (Boolean) -> Unit,
                           forYou: Boolean = false, onHeroMode: (Boolean) -> Unit) {
    val env = LocalMedia.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val mem = env.memory((if (forYou) "foryou:" else "rec:") + section.key)
    val ck = (if (forYou) "foryou:" else "rec:") + section.key
    // „Für dich“: Reihen aus dem eigenen Geschmack (ForYou), auf dem Gerät berechnet
    @Suppress("UNCHECKED_CAST")
    var personal by remember { mutableStateOf(env.cache["$ck.rows"] as List<Triple<String, String, List<PlexMediaItem>>>?) }
    @Suppress("UNCHECKED_CAST")
    val cached = env.cache[ck] as Triple<PlexMediaItem?, List<PlexMediaItem>, List<PlexMediaItem>>?
    var rec by remember { mutableStateOf(cached?.first) }
    var prog by remember { mutableStateOf(cached?.second) }
    var recent by remember { mutableStateOf(cached?.third) }
    var loaded by remember { mutableStateOf(cached != null) }
    LaunchedEffect(section.key, env.refreshTick) {
        if (cached != null && env.cache["$ck.tick"] == env.refreshTick) return@LaunchedEffect
        if (forYou) {
            val all = env.source.allItems(section).orEmpty()
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                ForYou.compute(all, WatchHistory.entries(ctx).filter { it.section == null || it.section == section.key })
            }
            rec = r.hero; prog = emptyList(); recent = emptyList(); personal = r.rows
            env.cache["$ck.rows"] = r.rows
            env.cache[ck] = Triple(rec, prog.orEmpty(), recent.orEmpty()); env.cache["$ck.tick"] = env.refreshTick
            loaded = true
            return@LaunchedEffect
        }
        coroutineScope {
            val a = async { rec ?: env.source.recommendation(section) }
            val b = async { env.source.inProgress(section) }
            val c = async { env.source.recentlyAdded(section, RECENT_ROW) }
            rec = a.await(); prog = b.await().orEmpty(); recent = c.await().orEmpty()
        }
        env.cache[ck] = Triple(rec, prog.orEmpty(), recent.orEmpty()); env.cache["$ck.tick"] = env.refreshTick
        loaded = true
    }
    LaunchedEffect(ProgressBus.tick) {
        if (ProgressBus.tick == 0 || !loaded || forYou) return@LaunchedEffect
        val before = prog.orEmpty()
        val after = before.without(ProgressBus.lastKey)
        if (after.size != before.size) { prog = after; mem.reselect("prog", before, after, ProgressBus.lastKey) }
        env.source.inProgress(section)?.let { fresh -> val cur = prog.orEmpty(); prog = fresh; mem.reselect("prog", cur, fresh, null) }
        env.cache[ck] = Triple(rec, prog.orEmpty(), recent.orEmpty())
    }
    // Oben die Empfehlung im selben Aufbau wie die Reihen (großes Bild, schwebender Text) mit einem Info-Knopf.
    // Geht es nach unten in eine Reihe, zeigen Bild und Text den gewählten Titel, die Reihe steht ganz unten. Beim Wischen wechselt beides erst nach einer
    // halben Sekunde, damit beim schnellen Durchwischen nicht jedes Bild geladen wird
    var inRows by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf<PlexMediaItem?>(null) }
    var preview by remember { mutableStateOf<PlexMediaItem?>(null) }
    LaunchedEffect(hovered) { val h = hovered ?: return@LaunchedEffect; if (preview != null) delay(500); preview = h }
    LaunchedEffect(inRows) { onHeroMode(inRows); if (!inRows) { preview = null; hovered = null } }
    DisposableEffect(Unit) { onDispose { onHeroMode(false) } }
    val shown = if (inRows) preview ?: hovered ?: rec else rec
    LaunchedEffect(shown) { env.setBackdrop(shown?.backdropImage) }
    LaunchedEffect(loaded) { if (loaded) { delay(120); mem.restore("rec/info") } }
    if (!loaded) { Box(Modifier.fillMaxSize()) { MediaSpinner(Modifier.align(Alignment.Center)) }; return }
    if (forYou && rec == null && personal.isNullOrEmpty()) {
        Text(tr("Noch keine persönlichen Empfehlungen. Schau ein paar Titel – dann lernt die Mediathek deinen Geschmack."),
            color = MediaUi.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 36.dp, top = topInset + 24.dp).fillMaxWidth(0.6f))
        return
    }
    val heroAlpha by androidx.compose.animation.core.animateFloatAsState(if (inRows) 1f else 0f, tween(250), label = "hero")
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(prog, recent) { onHasFirstRow(!prog.isNullOrEmpty() || !recent.isNullOrEmpty()) }
    val rowFocus = Modifier.onFocusChanged { if (it.hasFocus) inRows = true }
    // „Fortsetzen“ spielt sofort an der gemerkten Stelle weiter, alles andere öffnet die Detailseite
    val open = { row: String, it: PlexMediaItem -> if (row == "prog") env.resume(it) else env.openItem(it) }
    Box(Modifier.fillMaxSize()) {
        HeroArt(shown)
        if (inRows) shown?.let { HeroInfo(it, Modifier.graphicsLayer { alpha = heroAlpha }) }
        PinnedRows(listState) { LazyColumn(Modifier.fillMaxSize(), state = listState) {
            // „Für dich“: der beste Treffer steht vorn in der ersten Reihe, das Banner oben zeigt diesen ersten Film
            val rows = (if (forYou) personal.orEmpty().map { r -> (if (r.first == "foryou" && rec != null && r.third.none { it.ratingKey == rec!!.ratingKey }) Triple(r.first, r.second, listOf(rec!!) + r.third) else r) to false }
                else listOf(Triple("prog", tr("Fortsetzen"), prog.orEmpty()) to true, Triple("recent", tr("Zuletzt hinzugefügt"), recent.orEmpty()) to false))
                .filter { it.first.third.isNotEmpty() }
            // Hinter der letzten Kachel von „Zuletzt hinzugefügt“: alle Titel der Mediathek im Raster, neueste oben
            val showAll: () -> Unit = { env.open(MediaRoute.Recent(section)) }
            val firstRow = if (rec != null) rows.firstOrNull() else null
            // Erste Seite: Empfehlungs-Kachel unter dem Kopf, die erste Reihe ganz unten
            if (rec != null) item(key = "top") {
                Column(Modifier.fillParentMaxHeight().pinRow(0).padding(top = topInset)) {
                    Box(Modifier.graphicsLayer { alpha = 1f - heroAlpha }.onFocusChanged { if (it.hasFocus) inRows = false }) {
                        // In „Für dich“ einfach der erste Film groß – ohne erneutes „Für dich“-Schild (keine Werbung in der Werbung)
                        HeroInfo(rec!!, kicker = if (forYou) null else tr("Empfehlung"), top = 6.dp) {
                            Spacer(Modifier.height(12.dp))
                            GlassChip(tr("Info"), { env.openItem(rec!!) }, icon = Icons.Outlined.Info, modifier = Modifier.remembered(mem, "rec/info"))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    firstRow?.let { (r, landscape) ->
                        RowProgress(shown, heroAlpha)
                        ItemRow(r.second, r.third, mem, r.first, landscape = landscape, onFocusItem = { hovered = it }, compact = true, bare = true,
                            onShowAll = if (r.first == "recent") showAll else null,
                            modifier = rowFocus.safeFocus(firstRowFocus).focusGroup()) { open(r.first, it) }
                    }
                    Spacer(Modifier.height(RowLift))
                }
            }
            // Weitere Reihen: jede eine eigene Seite, die Reihe ganz unten
            rows.filter { it != firstRow }.forEachIndexed { i, (r, landscape) ->
                val index = (if (rec != null) 1 else 0) + i
                item(key = r.first) {
                    Column(Modifier.fillParentMaxHeight().pinRow(index).then(rowFocus)) {
                        Spacer(Modifier.weight(1f))
                        RowProgress(shown)
                        ItemRow(r.second, r.third, mem, r.first, landscape = landscape, onFocusItem = { hovered = it }, compact = true, bare = true,
                            onShowAll = if (r.first == "recent") showAll else null,
                            modifier = if (firstRow == null && i == 0) Modifier.safeFocus(firstRowFocus).focusGroup() else Modifier) { open(r.first, it) }
                        Spacer(Modifier.height(RowLift))
                    }
                }
            }
        } }
    }
}

/** „Alle anzeigen“ der Startseite: alle Titel einer Mediathek im Raster, oben der zuletzt hinzugefügte. */
@Composable
private fun RecentPage(section: PlexSection) {
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Text(tr("Zuletzt hinzugefügt in %s").format(section.title), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 36.dp, bottom = 12.dp))
        LibraryTab(section, null, {}, fixedSort = if (section.isShows) SortMode.NewEpisodes else SortMode.Added)
    }
}

/** Letzte Kachel einer Reihe: öffnet alle Titel. */
@Composable
private fun ShowAllCard(width: Dp, landscape: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    DockTile(onClick, interaction, modifier.width(width).aspectRatio(if (landscape) 16f / 9f else 2f / 3f)) {
        Column(Modifier.fillMaxSize().background(if (focused) MediaUi.Focus else Color.Transparent), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.GridView, null, tint = if (focused) MediaUi.FocusText else Color.White, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(10.dp))
            Text(tr("Alle anzeigen"), color = if (focused) MediaUi.FocusText else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

private enum class SortMode(val label: String, val sort: String) {
    Title("Titel", "titleSort"), Added("Neu hinzugefügt", "addedAt:desc"), Year("Jahr", "year:desc"), Rating("Bewertung", "audienceRating:desc"),
    /** Serien nach der zuletzt hinzugefügten Folge – wie die Reihe „Zuletzt hinzugefügt“ (nur für „Alle anzeigen“). */
    NewEpisodes("Neu hinzugefügt", "episode.addedAt:desc"),
}

@Composable
private fun LibraryTab(section: PlexSection, genre: PlexGenre?, onClearGenre: () -> Unit, fixedSort: SortMode? = null) {
    val env = LocalMedia.current
    val mem = env.memory("lib:${section.key}:${genre?.key}:${fixedSort?.name}")
    var sort by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(fixedSort ?: SortMode.Title) }
    var unwatched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ck = "lib:${section.key}:${sort.name}:$unwatched:${genre?.key}"
    @Suppress("UNCHECKED_CAST")
    val items = remember(ck) { mutableStateListOf<PlexMediaItem>().apply { (env.cache[ck] as List<PlexMediaItem>?)?.let { addAll(it) } } }
    var total by remember(ck) { mutableIntStateOf((env.cache["$ck.total"] as Int?) ?: -1) }
    var loading by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    suspend fun loadMore() {
        if (loading || (total >= 0 && items.size >= total)) return
        loading = true
        env.source.page(section, items.size, 60, sort.sort, unwatched, genre?.key)?.let { (list, t) -> items.addAll(list); total = t }
            ?: run { if (total < 0) total = 0 }
        env.cache[ck] = items.toList(); env.cache["$ck.total"] = total
        loading = false
    }
    LaunchedEffect(ck) { if (items.isEmpty()) loadMore() }
    LaunchedEffect(items.size > 0) { if (items.isNotEmpty()) { delay(120); mem.restore("p/${items.first().ratingKey}") } }

    // Buchstaben-Leiste (nur bei Sortierung nach Titel): Plex nennt je Anfangsbuchstabe die Zahl der Titel –
    // daraus ergibt sich die Stelle im Raster, ohne alles vorher laden zu müssen
    val letters by produceState<List<Pair<String, Int>>?>(null, ck) {
        value = if (sort == SortMode.Title) env.source.firstCharacters(section, unwatched, genre?.key) else null
    }
    var jump by remember(ck) { mutableStateOf<Int?>(null) }
    // Zum gewählten Buchstaben: fehlende Titel bis dahin in größeren Stücken nachladen, dann hinscrollen
    LaunchedEffect(jump) {
        val target = jump ?: return@LaunchedEffect
        delay(250)
        while (items.size <= target && (total < 0 || items.size < total) && !loading) {
            loading = true
            val got = env.source.page(section, items.size, (target - items.size + 60).coerceAtMost(300), sort.sort, unwatched, genre?.key)
            loading = false
            if (got == null || got.first.isEmpty()) break
            items.addAll(got.first); total = got.second
            env.cache[ck] = items.toList(); env.cache["$ck.total"] = total
        }
        if (target < items.size) grid.animateScrollToItem(target - target % 7)
    }
    // OK/◀ in der Leiste: zum ersten Titel des Buchstabens – wartet, bis er geladen und im Bild ist
    var enterTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(enterTick) {
        if (enterTick == 0) return@LaunchedEffect
        val t = jump ?: return@LaunchedEffect
        var n = 0
        while (items.size <= t && n++ < 50) delay(100)
        val it = items.getOrNull(t) ?: return@LaunchedEffect
        grid.scrollToItem(t - t % 7)
        delay(80)
        runCatching { mem.req("p/${it.ratingKey}").requestFocus() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 36.dp, end = 36.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (fixedSort == null) {
                SortMode.entries.filter { it != SortMode.NewEpisodes }.forEach { m -> GlassChip(tr(m.label), { sort = m }, selected = sort == m, height = 30.dp, fontSize = 12f) }
                Spacer(Modifier.width(10.dp))
            }
            GlassChip(tr("Ungesehen"), { unwatched = !unwatched }, selected = unwatched, icon = Icons.Outlined.VisibilityOff, height = 30.dp, fontSize = 12f)
            genre?.let { g -> GlassChip(GenreNames.of(g.title), onClearGenre, selected = true, icon = Icons.Outlined.Close, height = 30.dp, fontSize = 12f) }
            Spacer(Modifier.weight(1f))
            if (total >= 0) Text(if (total == 1) tr("1 Titel") else tr("%d Titel").format(total), color = MediaUi.Dim, fontSize = 12.sp)
        }
        if (total == 0) Text(tr("Keine Titel gefunden."), color = MediaUi.Soft, fontSize = 15.sp, modifier = Modifier.padding(36.dp))
        Row(Modifier.fillMaxSize()) {
        // Hintergrund einmal aus den sichtbaren Postern (7 × 3) – beim Wischen durchs Raster bleibt er, wie er ist
        val mosaicFirst = items.firstOrNull()?.ratingKey
        LaunchedEffect(mosaicFirst) {
            if (mosaicFirst != null) env.setBackdrop(AmbientLight.MOSAIC + items.take(21).mapNotNull { it.thumb ?: it.grandparentThumb }.joinToString("|"))
        }
        LazyVerticalGrid(
            GridCells.Fixed(7), state = grid, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 36.dp, end = if (letters.isNullOrEmpty()) 36.dp else 10.dp, top = 6.dp, bottom = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.ratingKey ?: it.key }) { i, it ->
                if (i >= items.size - 14) LaunchedEffect(items.size) { scope.launch { loadMore() } }
                // Raster: die nächsten drei Zeilen vorab holen
                if (i % 7 == 0) LaunchedEffect(i) { env.images.prefetch(items.subList(minOf(i + 21, items.size), minOf(i + 42, items.size)).mapNotNull { p -> p.thumb ?: p.grandparentThumb }, 240, 360) }
                PosterCard(it, Dp.Unspecified, Modifier.fillMaxWidth().remembered(mem, "p/${it.ratingKey}"), bare = false) { env.openItem(it) }
            }
        }
        letters?.takeIf { it.size > 1 }?.let { l -> AlphabetBar(l, onLetter = { jump = it }, onEnter = { enterTick++ }) }
        }
    }
}

/**
 * Buchstaben ganz rechts neben dem Raster: mit ▶ von der rechten Kachelreihe hinein, ▲ ▼ wählt den Buchstaben
 * (das Raster springt mit), OK oder ◀ geht zum ersten Titel mit diesem Buchstaben. Dezent, solange sie nicht gewählt ist.
 */
@Composable
private fun AlphabetBar(letters: List<Pair<String, Int>>, onLetter: (Int) -> Unit, onEnter: () -> Unit) {
    var active by remember { mutableStateOf(false) }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (active) 1f else 0.35f, tween(200), label = "abc")
    val starts = remember(letters) { letters.runningFold(0) { acc, p -> acc + p.second }.dropLast(1) }
    Column(
        Modifier.width(34.dp).fillMaxHeight().padding(end = 8.dp, top = 6.dp, bottom = 24.dp).graphicsLayer { this.alpha = alpha }
            .onFocusChanged { active = it.hasFocus }.focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEachIndexed { i, (l, _) ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            LaunchedEffect(focused) { if (focused) onLetter(starts[i]) }
            Box(
                Modifier.weight(1f).aspectRatio(1f, matchHeightConstraintsFirst = true).clip(CircleShape)
                    .background(if (focused) MediaUi.Focus else Color.Transparent)
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.DirectionLeft)) { onEnter(); true }
                        else e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.DirectionLeft
                    }
                    .focusable(interactionSource = interaction),
                contentAlignment = Alignment.Center,
            ) {
                Text(l, color = if (focused) MediaUi.FocusText else Color.White, fontSize = 11.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CategoriesTab(section: PlexSection, onPick: (PlexGenre) -> Unit) {
    val env = LocalMedia.current
    val mem = env.memory("cat:${section.key}")
    var genres by remember { mutableStateOf<List<PlexGenre>?>(null) }
    LaunchedEffect(section.key) { genres = env.source.genres(section).orEmpty() }
    LaunchedEffect(genres) { genres?.firstOrNull()?.let { delay(120); mem.restore("g/${it.key}") } }
    val g = genres ?: run { Box(Modifier.fillMaxSize()) { MediaSpinner(Modifier.align(Alignment.Center)) }; return }
    LazyVerticalGrid(
        GridCells.Fixed(4), contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 6.dp, bottom = 30.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        itemsIndexed(g, key = { _, it -> it.key }) { _, it ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(
                Modifier.fillMaxWidth().height(70.dp).remembered(mem, "g/${it.key}")
                    .then(if (focused) Modifier.clip(RoundedCornerShape(16.dp)).background(MediaUi.Focus) else Modifier.mediaGlass(RoundedCornerShape(16.dp)))
                    .clickable(interactionSource = interaction, indication = null) { onPick(it) },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(GenreNames.of(it.title), color = if (focused) MediaUi.FocusText else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

// ================================================================================== Detailseite

@Composable
private fun DetailPage(start: PlexMediaItem, focusEpisode: String?) {
    val env = LocalMedia.current
    val mem = env.memory("det:${start.ratingKey}")
    val scope = rememberCoroutineScope()
    val ctxW = androidx.compose.ui.platform.LocalContext.current
    var main by remember { mutableStateOf(start) }
    var seasons by remember { mutableStateOf<List<PlexMediaItem>>(emptyList()) }
    var season by remember { mutableStateOf<PlexMediaItem?>(null) }
    var episodes by remember { mutableStateOf<List<PlexMediaItem>?>(null) }
    var focused by remember { mutableStateOf<PlexMediaItem?>(null) }
    var similar by remember { mutableStateOf<List<PlexMediaItem>>(emptyList()) }
    var info by remember { mutableStateOf<PlexMediaInfo?>(null) }
    var moreOpen by remember { mutableStateOf(false) }
    // Nach einer Änderung: alle Kacheln und Seiten zeigen sie sofort (ProgressBus), Reihen laden neu
    fun dropProgressCaches(k: String, w: Boolean) { env.dropProgressCaches(); ProgressBus.changed(k, w) }
    var onWatchlist by remember { mutableStateOf<Boolean?>(null) }
    val isShowPage = start.isShow || start.isSeason || start.isEpisode

    // Laden: Serie mit Staffeln und der passenden Folge – oder Film mit ähnlichen Titeln
    LaunchedEffect(start.ratingKey, env.refreshTick) {
        val key = start.ratingKey ?: return@LaunchedEffect
        env.source.item(key)?.let { main = it }
        if (isShowPage) {
            val ss = env.source.children(key).orEmpty().filter { (it.index ?: 0) >= 0 }
            seasons = ss
            val target = focusEpisode?.let { fk -> env.source.item(fk) } ?: env.source.onDeck(key)
            val chosen = ss.firstOrNull { it.ratingKey == target?.parentRatingKey } ?: season?.let { s -> ss.firstOrNull { it.ratingKey == s.ratingKey } }
                ?: ss.firstOrNull { (it.index ?: 0) >= 1 } ?: ss.firstOrNull()
            season = chosen
            val eps = chosen?.ratingKey?.let { env.source.children(it) }.orEmpty()
            episodes = eps
            focused = eps.firstOrNull { it.ratingKey == (mem.last?.substringAfter("e/") ?: target?.ratingKey) } ?: eps.firstOrNull { it.ratingKey == target?.ratingKey } ?: eps.firstOrNull()
        } else {
            episodes = emptyList()
            focused = main
            similar = env.source.similar(key).orEmpty()
        }
    }
    // Staffel gewechselt → Folgen laden
    fun pickSeason(s: PlexMediaItem) {
        if (s.ratingKey == season?.ratingKey) return
        season = s
        scope.launch {
            episodes = null
            val eps = s.ratingKey?.let { env.source.children(it) }.orEmpty()
            episodes = eps
            focused = eps.firstOrNull { !it.watched } ?: eps.firstOrNull()
        }
    }
    val current = (focused ?: main).patched()
    // Steht der Film bzw. die Serie auf der Watchlist?
    LaunchedEffect(main.guid) {
        val g = main.guid ?: return@LaunchedEffect
        @Suppress("UNCHECKED_CAST")
        val set = (env.cache["watchlist.guids"] as Set<String>?) ?: env.source.watchlistGuids()?.also { env.cache["watchlist.guids"] = it }
        onWatchlist = set?.contains(g)
    }
    // Technik der gewählten Folge bzw. des Films (kurz verzögert, damit schnelles Blättern nicht bremst)
    LaunchedEffect(current.ratingKey) {
        info = null
        delay(350)
        current.ratingKey?.let { info = env.source.mediaInfo(it) }
    }
    LaunchedEffect(main.backdropImage) { env.setBackdrop(main.backdropImage) }
    val epState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(episodes != null) {
        val eps = episodes ?: return@LaunchedEffect
        // Gewählte Folge links ins Bild holen (eine davor bleibt sichtbar)
        val idx = eps.indexOfFirst { it.ratingKey == (mem.last?.substringAfter("e/") ?: focused?.ratingKey) }
        if (idx > 0) epState.scrollToItem((idx - 1).coerceAtLeast(0))
        delay(150)
        if (!mem.restore(null)) {
            val k = if (isShowPage) focused?.ratingKey?.let { "e/$it" } else "btn/play"
            k?.let { runCatching { mem.req(it).requestFocus() } }
        }
    }

    val watched = current.watched
    val resumable = (current.viewOffset ?: 0) > 0 && current.progress != null && !watched

    Box(Modifier.fillMaxSize()) {
        // Großes Bild oben rechts: bei Serien das Standbild der gewählten Folge, bei Filmen das Filmbild
        val bigArt = if (isShowPage) current.thumb ?: main.backdropImage else main.backdropImage
        // Gleiche Größe wie überall in den Mediatheken (64 % der Höhe)
        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight(0.64f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            .featherSides(left = 0.32f, bottom = 0.32f)) {
            AnimatedContent(bigArt, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(250)) }, label = "art") { p ->
                PlexImage(env.images, p, 960, 540, Modifier.fillMaxSize(), placeholder = Color.Transparent)
            }
        }
        Column(Modifier.fillMaxSize()) {
            // Serien: Staffeln ganz oben in einer Leiste (wie in der Plex-App)
            val seasonBar = isShowPage && seasons.size > 1
            if (seasonBar) SeasonBar(seasons, season, mem) { pickSeason(it) }
            // Text oben links
            Column(Modifier.padding(start = 36.dp, top = if (seasonBar) 14.dp else 28.dp).fillMaxWidth(0.54f)) {
                Kicker(if (isShowPage && current.isEpisode) listOfNotNull(main.title, current.parentIndex?.let { tr("Staffel %d").format(it) }, current.index?.let { tr("Folge %d").format(it) }).joinToString(" · ")
                    else if (main.isShow) heroKicker(main) else tr("Film"))
                Spacer(Modifier.height(6.dp))
                LogoTitle(main.ratingKey, main.title, env.source.cachedLogo(main), { env.source.logo(main) }) {
                    Text(if (isShowPage && current.isEpisode) current.title else main.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 31.sp)
                }
                if (isShowPage && current.isEpisode && env.source.cachedLogo(main) != null) Text(current.title, color = Color.White, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(6.dp))
                MetaLine(if (isShowPage && current.isEpisode) current.copy(genres = main.genres, contentRating = current.contentRating ?: main.contentRating) else main, withEpisode = false)
                Spacer(Modifier.height(8.dp))
                TechBadges(info)
                (if (isShowPage && current.isEpisode) current.summary ?: main.summary else main.summary)?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MediaUi.Soft.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            // Unten, bündig mit den Staffeln: fester Platz für den Fortschritt (springt nicht, auch wenn er fehlt),
            // darunter die Knöpfe – beides mit demselben Abstand
            Column(Modifier.padding(start = 36.dp)) {
                Box(Modifier.width(232.dp).height(4.dp)) { if (resumable) ProgressBar(current.progress ?: 0f, Modifier.fillMaxSize()) }
                Spacer(Modifier.height(14.dp))
                // Die Knöpfe dürfen breiter sein als die Textspalte – sonst wird der letzte abgeschnitten (eckig) oder fehlt
                Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val key = current.ratingKey
                    // Nur runde Knöpfe wie „⋯“ – die Bedeutung steht in der Beschreibung (Bedienungshilfe)
                    GlassChip(null, { key?.let { env.actions.play(it, if (resumable) -1 else 0) } },
                        icon = Icons.Outlined.PlayArrow, description = if (resumable) tr("Fortsetzen") else tr("Abspielen"), modifier = Modifier.remembered(mem, "btn/play"))
                    if (resumable) GlassChip(null, { key?.let { env.actions.play(it, 0) } }, icon = Icons.Outlined.RestartAlt, description = tr("Von vorne"), modifier = Modifier.remembered(mem, "btn/restart"))
                    GlassChip(null, {
                        val k = key ?: return@GlassChip
                        if (!watched) scope.launch {
                            if (env.source.setWatched(k, true)) dropProgressCaches(k, true)
                        }
                    }, icon = Icons.Outlined.Check, selected = watched, description = tr("Gesehen"), modifier = Modifier.remembered(mem, "btn/watched"))
                    GlassChip(null, {
                        val k = key ?: return@GlassChip
                        // Auch bei angefangenen Titeln: als ungesehen markieren und den Fortschritt auf den Anfang setzen
                        if (watched || resumable) scope.launch {
                            if (env.source.setWatched(k, false)) dropProgressCaches(k, false)
                        }
                    }, icon = Icons.Outlined.VisibilityOff, selected = !watched && !resumable, description = tr("Ungesehen"), modifier = Modifier.remembered(mem, "btn/unwatched"))
                    if (main.guid != null) GlassChip(null, {
                        val on = onWatchlist != true
                        scope.launch {
                            if (!env.source.setWatchlist(main, on)) {
                                android.widget.Toast.makeText(ctxW, tr("Watchlist: Plex hat die Änderung nicht angenommen."), android.widget.Toast.LENGTH_LONG).show()
                            } else {
                                onWatchlist = on
                                @Suppress("UNCHECKED_CAST")
                                val set = (env.cache["watchlist.guids"] as Set<String>?).orEmpty()
                                env.cache["watchlist.guids"] = if (on) set + main.guid!! else set - main.guid!!
                                env.cache.remove("watchlist.items")
                            }
                        }
                    }, icon = if (onWatchlist == true) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, selected = onWatchlist == true,
                        description = tr("Watchlist"), modifier = Modifier.remembered(mem, "btn/watchlist"))
                    GlassChip(null, { moreOpen = true }, icon = Icons.Outlined.MoreHoriz, description = tr("Mehr"), modifier = Modifier.remembered(mem, "btn/more"))
                }
            }
            Spacer(Modifier.height(14.dp))
            // Unten: Folgen bzw. ähnliche Filme
            if (isShowPage) {
                val eps = episodes
                if (eps == null) Box(Modifier.fillMaxWidth().height(170.dp)) { MediaSpinner(Modifier.align(Alignment.Center)) }
                else LazyRow(state = epState, contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 6.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(eps, key = { it.ratingKey ?: it.key }) { ep ->
                        val shown = ep.patched()
                        LandscapeCard(shown, 220.dp, listOfNotNull(ep.index?.let { tr("F%d").format(it) }, ep.title).joinToString(" · "),
                            ep.duration?.let { formatMinutes((it / 60000).toInt()) },
                            Modifier.remembered(mem, "e/${ep.ratingKey}"), bare = true, onFocus = { focused = ep }) {
                            ep.ratingKey?.let { k -> env.actions.play(k, if (shown.progress != null) -1 else 0) }
                        }
                    }
                }
            } else if (similar.isNotEmpty()) {
                RowTitle(tr("Ähnliche Filme"))
                LazyRow(contentPadding = PaddingValues(start = 36.dp, end = 36.dp, bottom = 24.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(similar, key = { it.ratingKey ?: it.key }) { m ->
                        PosterCard(m, 112.dp, Modifier.remembered(mem, "m/${m.ratingKey}"), bare = true) { env.openItem(m) }
                    }
                }
            } else Spacer(Modifier.height(30.dp))
        }
        if (moreOpen) ItemMenu(current, onClose = {
            moreOpen = false; runCatching { mem.req("btn/more").requestFocus() }
            // gesehen/ungesehen aus dem Fenster zeigt die Seite über ProgressBus sofort
        }) { MoreExtras(current, main) { moreOpen = false } }
    }
}

/**
 * Staffeln oben auf der Serienseite – im Design der Knöpfe der Detailseite. Sichtbar sind immer genau fünf Staffeln;
 * mit ▶ über die fünfte hinaus rollt die Leiste um eine Staffel weiter (keine angeschnittenen Knöpfe).
 * Die Folgen darunter wechseln, sobald eine Staffel kurz gewählt bleibt (oder sofort mit OK).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SeasonBar(seasons: List<PlexMediaItem>, selected: PlexMediaItem?, mem: FocusMemory, onPick: (PlexMediaItem) -> Unit) {
    val chipW = 34.dp; val gap = 8.dp; val visible = 5
    var hovered by remember { mutableStateOf<PlexMediaItem?>(null) }
    LaunchedEffect(hovered) { val h = hovered ?: return@LaunchedEffect; delay(400); if (h.ratingKey != selected?.ratingKey) onPick(h) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    // Beim Öffnen die gewählte Staffel ins Bild holen
    LaunchedEffect(selected?.ratingKey) {
        val i = seasons.indexOfFirst { it.ratingKey == selected?.ratingKey }
        if (i >= 0 && (i < state.firstVisibleItemIndex || i >= state.firstVisibleItemIndex + visible)) state.scrollToItem((i - visible + 1).coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        modifier = Modifier.padding(start = 36.dp, top = 18.dp).width(chipW * visible + gap * (visible - 1))
            // Hinein (▲) immer auf die gewählte Staffel
            .focusProperties { @Suppress("DEPRECATION") enter = {
                val key = selected?.let { it.ratingKey ?: it.key }
                if (key != null && state.layoutInfo.visibleItemsInfo.any { it.key == key }) mem.req("s/${selected.ratingKey}") else FocusRequester.Default
            } }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(seasons, key = { it.ratingKey ?: it.key }) { s ->
            GlassChip((s.index ?: (seasons.indexOf(s) + 1)).toString(), { onPick(s) }, selected = s.ratingKey == selected?.ratingKey, round = true, description = s.title,
                modifier = Modifier.width(chipW).remembered(mem, "s/${s.ratingKey}").onFocusChanged { if (it.isFocused) hovered = s }
                    // nach der letzten Staffel geht es nicht weiter nach rechts
                    .then(if (s == seasons.last()) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier))
        }
    }
}

/** Nach „gesehen/ungesehen“: Reihen (Weiterschauen, Fortsetzen, Mediathek) beim nächsten Öffnen neu laden. */
/**
 * Meldet „gesehen/ungesehen geändert“ an alle Seiten: „Weiterschauen“ und „Fortsetzen“ nehmen die Kachel sofort heraus
 * und laden danach im Hintergrund neu.
 */
internal object ProgressBus {
    var tick by androidx.compose.runtime.mutableIntStateOf(0)
    var lastKey: String? = null
    /** Gesehen/ungesehen je Titel (Film, Folge, Staffel, Serie) mit laufender Nummer – die neueste Änderung gilt. */
    val marks = androidx.compose.runtime.mutableStateMapOf<String, Pair<Boolean, Int>>()
    private var seq = 0
    fun changed(key: String?, watched: Boolean? = null) {
        if (key != null && watched != null) marks[key] = watched to ++seq
        lastKey = key; tick++
    }
}

/**
 * Titel mit der zuletzt gemachten Markierung zeigen – sofort, ohne auf Plex zu warten: „gesehen“ setzt das Häkchen,
 * „ungesehen“ nimmt Häkchen und Fortschrittsbalken weg. Gilt auch für Folgen einer markierten Staffel oder Serie.
 */
internal fun PlexMediaItem.patched(): PlexMediaItem {
    if (ProgressBus.marks.isEmpty()) return this
    val m = listOfNotNull(ratingKey, parentRatingKey, grandparentRatingKey).mapNotNull { ProgressBus.marks[it] }.maxByOrNull { it.second }
        ?: return this
    val w = m.first
    return copy(viewCount = if (w) maxOf(viewCount, 1) else 0, viewOffset = null,
        viewedLeafCount = leafCount?.let { if (w) it else 0 } ?: viewedLeafCount)
}

/** Kachel [key] (Film, Folge, Staffel oder Serie) aus einer Fortsetzen-Liste nehmen. */
internal fun List<PlexMediaItem>.without(key: String?) =
    if (key == null) this else filterNot { it.ratingKey == key || it.parentRatingKey == key || it.grandparentRatingKey == key }

/**
 * Nach dem Herausnehmen die Auswahl auf die Nachbar-Kachel derselben Reihe setzen (sonst fiele sie ins Leere).
 */
internal suspend fun FocusMemory.reselect(row: String, before: List<PlexMediaItem>, after: List<PlexMediaItem>, key: String?) {
    val gone = before.indexOfFirst { it !in after }
    if (gone < 0 || last != "$row/${before[gone].ratingKey}") return
    val next = after.getOrNull(gone.coerceAtMost(after.lastIndex)) ?: return
    repeat(10) { if (runCatching { req("$row/${next.ratingKey}").requestFocus() }.isSuccess) return; delay(40) }
}

internal fun MediaEnv.dropProgressCaches() { cache.keys.removeAll { it == "home.tick" || it.endsWith(".tick") || it.startsWith("lib:") } }

/**
 * Fenster nach langem OK auf einer Kachel – im Design der Einstellungen (Mattglas links):
 * Ansehen, Watchlist, gesehen/ungesehen und Dateiinfo (nur Filme und Folgen).
 */
@Composable
internal fun ItemMenu(raw: PlexMediaItem, onClose: () -> Unit, extra: (@Composable ColumnScope.() -> Unit)? = null) {
    val item = raw.patched()
    val env = LocalMedia.current
    val scope = rememberCoroutineScope()
    var showInfo by remember { mutableStateOf(false) }
    var showTrailer by remember { mutableStateOf(false) }
    // Watchlist gilt bei Folgen und Staffeln für die ganze Serie
    val seriesKey = when { item.isEpisode -> item.grandparentRatingKey; item.isSeason -> item.parentRatingKey; else -> null }
    var target by remember { mutableStateOf<PlexMediaItem?>(if (seriesKey == null) item else null) }
    LaunchedEffect(seriesKey) { if (seriesKey != null) target = env.source.item(seriesKey) }
    var onList by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(target?.guid) {
        val g = target?.guid ?: return@LaunchedEffect
        val set = (env.cache["watchlist.guids"] as Set<String>?) ?: env.source.watchlistGuids()?.also { env.cache["watchlist.guids"] = it }
        onList = set?.contains(g)
    }
    val fullyWatched = if (item.isShow || item.isSeason) (item.leafCount ?: 0) > 0 && (item.viewedLeafCount ?: 0) >= (item.leafCount ?: 0) else item.watched
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var trailerKey by remember { mutableStateOf<String?>(null) }
    var trailerChecked by remember { mutableStateOf(false) }
    val hasYoutube = remember { youtubeApp(ctx) != null || YoutubeForTests.on }
    LaunchedEffect(item.ratingKey) { trailerKey = runCatching { env.source.trailer(item) }.getOrNull(); trailerChecked = true }
    val first = remember { FocusRequester() }
    LaunchedEffect(showInfo, showTrailer) { delay(80); runCatching { first.requestFocus() } }
    val okDown = remember { booleanArrayOf(false) }
    // Gleich groß wie das aufgeklappte Seitenmenü, aber am rechten Rand
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .onPreviewKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                when {
                    // Das Loslassen von OK nach dem langen Druck gehört noch zur Kachel – nicht „Ansehen“ auslösen
                    // Wiederholte KeyDown der noch gehaltenen Taste zählen nicht als neuer Druck
                    ok && e.type == KeyEventType.KeyDown -> { if (e.nativeKeyEvent.repeatCount == 0) okDown[0] = true; !okDown[0] }
                    ok && e.type == KeyEventType.KeyUp && !okDown[0] -> true
                    e.key == Key.Back -> { if (e.type == KeyEventType.KeyUp) { if (showInfo) showInfo = false else if (showTrailer) showTrailer = false else onClose() }; true }
                    else -> false
                }
            },
    ) {
        Column(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 18.dp, bottom = 18.dp).fillMaxHeight().width(MenuExpanded - 14.dp)
            .frosted(RoundedCornerShape(24.dp)).trapFocus().padding(horizontal = 12.dp, vertical = 14.dp)) {
            val title = if (item.isEpisode) item.grandparentTitle ?: item.title else item.title
            val sub = when {
                item.isEpisode -> listOfNotNull(item.parentIndex?.let { "S$it" }, item.index?.let { "E$it" }).joinToString(" · ").ifBlank { null }?.let { "$it  ·  ${item.title}" }
                item.isSeason -> item.parentTitle
                else -> item.year?.toString()
            }
            FrostTitle(if (showInfo) tr("Dateiinfo") else if (showTrailer) tr("Trailer") else title)
            if (showTrailer) {
                // Zweite Seite im selben Fenster: Quelle des Trailers wählen
                Text(title, color = Glass.TextDim, fontSize = Glass.RowValue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) {
                    val tk = trailerKey
                    if (tk != null) GlassRow(tr("Plex-Trailer"), { onClose(); env.actions.playTrailer?.invoke(tk) ?: env.actions.play(tk, 0) },
                        Modifier.focusRequester(first), icon = Icons.Outlined.Theaters, value = tr("im Player"))
                    if (hasYoutube) GlassRow(tr("YouTube"), { onClose(); openYoutubeTrailer(ctx, item) },
                        if (tk == null) Modifier.focusRequester(first) else Modifier, icon = Icons.Outlined.Search, value = tr("Suche öffnen"))
                    if (tk == null) Text(tr("Plex hat zu diesem Titel keinen Trailer."), color = Glass.TextDim, fontSize = Glass.RowValue,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp))
                }
            } else if (!showInfo) {
                sub?.let { Text(it, color = Glass.TextDim, fontSize = Glass.RowValue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)) }
                Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) {
                    GlassRow(tr("Ansehen"), {
                        onClose()
                        when {
                            item.isShow -> scope.launch { item.ratingKey?.let { env.source.onDeck(it) }?.let { env.resume(it) } ?: env.openItem(item) }
                            item.isSeason -> scope.launch { item.parentRatingKey?.let { env.source.onDeck(it) }?.let { env.resume(it) } ?: env.openItem(item) }
                            else -> env.resume(item)
                        }
                    }, Modifier.focusRequester(first), icon = Icons.Outlined.PlayArrow)
                    // Trailer: von Plex (Extras), sonst als Ersatz die YouTube-Suche
                    // Trailer: öffnet im selben Fenster die Auswahl Plex-Trailer / YouTube
                    // Ohne Plex-Trailer und ohne YouTube-App gibt es nichts zu wählen – dann keine Zeile
                    if (trailerChecked && (trailerKey != null || hasYoutube)) GlassRow(tr("Trailer"), { showTrailer = true }, icon = Icons.Outlined.Theaters, chevron = true)
                    val series = item.isEpisode || item.isSeason || item.isShow
                    if (target?.guid != null) GlassRow(
                        when {
                            onList == true -> if (series) tr("Serie von Watchlist entfernen") else tr("Von der Watchlist entfernen")
                            else -> if (series) tr("Serie auf die Watchlist setzen") else tr("Zur Watchlist hinzufügen")
                        }, {
                            val t = target ?: return@GlassRow
                            val on = onList != true
                            scope.launch {
                                if (env.source.setWatchlist(t, on)) {
                                    onList = on
                                    val g = t.guid
                                    val set = (env.cache["watchlist.guids"] as Set<String>?).orEmpty()
                                    if (g != null) env.cache["watchlist.guids"] = if (on) set + g else set - g
                                    env.cache.remove("watchlist")
                                }
                            }
                        }, icon = if (onList == true) androidx.compose.material.icons.Icons.Outlined.BookmarkRemove else androidx.compose.material.icons.Icons.Outlined.BookmarkAdd)
                    // Angefangen (Fortschritt bzw. einige Folgen gesehen): beide Möglichkeiten anbieten
                    val started = if (item.isShow || item.isSeason) (item.viewedLeafCount ?: 0) > 0 else (item.viewOffset ?: 0) > 0
                    fun mark(w: Boolean) {
                        val k = item.ratingKey ?: return
                        scope.launch {
                            if (env.source.setWatched(k, w)) { env.dropProgressCaches(); ProgressBus.changed(k, w) }
                            onClose()
                        }
                    }
                    if (!fullyWatched) GlassRow(tr("Als gesehen markieren"), { mark(true) }, icon = androidx.compose.material.icons.Icons.Outlined.CheckCircle)
                    if (fullyWatched || started) GlassRow(tr("Als ungesehen markieren"), { mark(false) }, icon = Icons.Outlined.VisibilityOff)
                    if (!item.isShow && !item.isSeason) GlassRow(tr("Dateiinfo"), { showInfo = true }, icon = Icons.Outlined.Info, chevron = true)
                    extra?.invoke(this)
                }
            } else ItemFileInfo(item, first)
        }
    }
}

/** Dateiinfo wie in der Plex-App: Pfad, Server, Mediathek, Dauer, Bitrate, Auflösung, Teile, Größe, Spuren. */
@Composable
private fun ItemFileInfo(item: PlexMediaItem, first: FocusRequester) {
    val env = LocalMedia.current
    val info by produceState(item.ratingKey?.let { env.cache["info/$it"] as PlexMediaInfo? }, item.ratingKey) {
        if (value == null) item.ratingKey?.let { k -> env.source.mediaInfo(k)?.let { value = it; env.cache["info/$k"] = it } }
    }
    val i = info
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)) {
        item {
            // Pfad der Datei: fokussierbar, damit sich die Liste mit ▲ ▼ bewegen lässt
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Text(i?.file ?: if (i == null) tr("Lädt …") else "—", color = Color.White, fontSize = Glass.RowTitle, fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().focusRequester(first).focusable(interactionSource = interaction)
                    .border(if (focused) 1.5.dp else 1.dp, Color.White.copy(alpha = if (focused) 0.95f else 0.16f), RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 8.dp))
        }
        if (i != null) {
            item {
                val dur = (i.durationMs ?: item.duration)?.let { ms -> val t = ms / 1000; "%d:%02d:%02d".format(t / 3600, (t % 3600) / 60, t % 60) }
                val cells = listOf(
                    tr("Server") to (env.source.serverLabel().first ?: "—"), tr("Mediathek") to (i.library ?: "—"), tr("Dauer") to (dur ?: "—"),
                    tr("Bitrate") to (i.bitrate?.let { String.format(I18n.locale, "%,d kbit/s", it) } ?: "—"),
                    tr("Auflösung") to listOfNotNull(i.resolutionLabel, i.hdr).joinToString(" · ").ifBlank { "—" },
                    tr("Teile") to i.parts.toString(),
                    tr("Größe") to (i.size?.let { String.format(I18n.locale, "%,.2f MB", it / 1048576.0) } ?: "—"),
                    tr("Container") to (i.container?.uppercase() ?: "—"),
                )
                Column(Modifier.padding(top = 4.dp)) {
                    cells.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            row.forEach { (k, v) ->
                                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                    Text(k, color = Glass.TextDim, fontSize = Glass.RowSub)
                                    Text(v, color = Color.White, fontSize = Glass.RowValue, fontWeight = FontWeight.Medium, maxLines = 2)
                                }
                            }
                            repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            fun section(t: String) = item { Text(t, color = Color.White, fontSize = Glass.RowTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 8.dp)); GlassDivider() }
            section(tr("Videospuren"))
            item {
                val v = i.videoStream
                GlassRow(listOfNotNull(i.resolutionLabel, i.videoCodec?.uppercase()?.let { "($it)" }).joinToString(" ").ifBlank { "—" }, {},
                    subtitle = listOfNotNull(v?.profile, v?.bitDepth?.let { "$it Bit" }, i.hdr, v?.frameRate?.let { String.format(I18n.locale, "%.3f fps", it) }).joinToString(" · ").ifBlank { null })
            }
            section(tr("Tonspuren"))
            if (i.audio.isEmpty()) item { Text("—", color = Glass.TextDim, fontSize = Glass.RowValue, modifier = Modifier.padding(start = 6.dp)) }
            items(i.audio.size) { n ->
                val a = i.audio[n]
                GlassRow(listOfNotNull(languageName(a.languageCode) ?: a.language, listOfNotNull(codecName(a.codec), channelsName(a.channels)).joinToString(" ").takeIf { it.isNotBlank() }?.let { "($it)" }).joinToString(" "), {},
                    subtitle = a.title, leading = if (a.selected) { { Icon(Icons.Outlined.Check, null, tint = androidx.tv.material3.LocalContentColor.current, modifier = Modifier.size(16.dp)) } } else null)
            }
            section(tr("Untertitel"))
            if (i.subtitles.isEmpty()) item { Text(tr("keine"), color = Glass.TextDim, fontSize = Glass.RowValue, modifier = Modifier.padding(start = 6.dp)) }
            items(i.subtitles.size) { n ->
                val st = i.subtitles[n]
                GlassRow(listOfNotNull(languageName(st.languageCode) ?: st.language, codecName(st.codec)?.let { "($it)" }).joinToString(" "), {},
                    subtitle = listOfNotNull(st.title, if (st.forced) tr("erzwungen") else null, if (st.external) tr("extern") else null).joinToString(" · ").ifBlank { null })
            }
        }
    }
}

/** „4K · HDR10 · HEVC · Dolby Digital+ 5.1 · DE · EN · UT: DE, EN“ */
@Composable
private fun TechBadges(info: PlexMediaInfo?) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(20.dp)) {
        if (info == null) return@Row
        info.resolutionLabel?.let { TechBadge(it) }
        info.hdr?.let { TechBadge(it) }
        info.videoCodec?.let { TechBadge(it.uppercase()) }
        (info.audio.firstOrNull { it.selected } ?: info.audio.firstOrNull())?.let { a ->
            TechBadge(listOfNotNull(codecName(a.codec), channelsName(a.channels)).joinToString(" "))
        }
        val langs = info.audio.mapNotNull { normLang(it.languageCode)?.uppercase() }.distinct()
        if (langs.isNotEmpty()) TechBadge(langs.take(4).joinToString(" · "))
        val subs = info.subtitles.mapNotNull { normLang(it.languageCode)?.uppercase() }.distinct()
        if (subs.isNotEmpty()) TechBadge(tr("UT: %s").format(subs.take(4).joinToString(", ")))
    }
}

/** Zusätzlich im „⋯“-Fenster der Detailseite: Player für diesen Titel, in der Plex-App öffnen. */
@Composable
private fun MoreExtras(current: PlexMediaItem, main: PlexMediaItem, onClose: () -> Unit) {
    val env = LocalMedia.current
    val ctx = LocalContext.current
    val titleKey = current.grandparentRatingKey ?: main.ratingKey ?: current.ratingKey ?: ""
    var engine by remember { mutableStateOf(PlayerSettings.titleEngine(ctx, titleKey) ?: PlayerSettings.ENGINE_AUTO) }
    val engines = listOf(PlayerSettings.ENGINE_AUTO, PlayerSettings.ENGINE_MPV, PlayerSettings.ENGINE_MEDIA3).filter { it != PlayerSettings.ENGINE_MPV || PlayerSettings.mpvSupported }
    GlassRow(tr("Player für diesen Titel"), {
        engine = engines[(engines.indexOf(engine) + 1) % engines.size]
        PlayerSettings.setTitleEngine(ctx, titleKey, engine.takeIf { it != PlayerSettings.ENGINE_AUTO })
    }, icon = Icons.Outlined.Tune, value = when (engine) { PlayerSettings.ENGINE_MPV -> "mpv"; PlayerSettings.ENGINE_MEDIA3 -> "Android"; else -> tr("Automatisch") })
    GlassRow(tr("In der Plex-App öffnen"), { onClose(); env.actions.openInPlex(current) }, icon = Icons.Outlined.OpenInNew)
}

// ================================================================================== Watchlist

@Composable
private fun WatchlistPage() {
    val env = LocalMedia.current
    val mem = env.memory("watchlist")
    @Suppress("UNCHECKED_CAST")
    var data by remember { mutableStateOf(env.cache["watchlist.items"] as Pair<List<PlexMediaItem>, Int>?) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(env.refreshTick) {
        if (data != null) return@LaunchedEffect
        val d = env.source.watchlist()
        if (d == null) failed = true else { data = d; env.cache["watchlist.items"] = d }
    }
    LaunchedEffect(data) { data?.first?.firstOrNull()?.let { delay(120); mem.restore("w/${it.ratingKey}") } }
    val (shownW, hoverW) = rememberHover()
    val wScope = rememberCoroutineScope()
    val d = data
    when {
        failed -> Column { WatchlistHeader(null); EmptyNote(tr("Die Watchlist konnte nicht geladen werden.") + (env.source.watchlistError()?.let { " ($it)" } ?: "")) }
        d == null -> Box(Modifier.fillMaxSize()) { MediaSpinner(Modifier.align(Alignment.Center)) }
        d.first.isEmpty() -> Column { WatchlistHeader(d); EmptyNote(tr("Noch nichts auf der Watchlist. Auf der Seite eines Films oder einer Serie „Watchlist“ wählen.")) }
        // Wie „Weiterschauen“: großes Bild, schwebender Text, Fortschritt über der Reihe, nackte Kacheln unten.
        // OK spielt Filme sofort ab (darunter liegt die Detailseite); Serien öffnen ihre Seite.
        else -> {
            val shown = shownW ?: d.first.first()
            LaunchedEffect(shown) { env.setBackdrop(shown.backdropImage) }
            Box(Modifier.fillMaxSize()) {
                HeroArt(shown)
                HeroInfo(shown)
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(1f))
                    RowProgress(shown)
                    ItemRow(tr("Watchlist") + "  ·  " + watchlistCount(d), d.first, mem, "w", landscape = false, onFocusItem = { hoverW(it) }, compact = true) {
                        if (it.isShow) wScope.launch {
                            // Serie: die angefangene bzw. nächste Folge (wie „Weiterschauen“), sonst die Serienseite
                            val ep = it.ratingKey?.let { k -> env.source.onDeck(k) }
                            if (ep != null) env.resume(ep) else env.openItem(it)
                        } else if (it.isSeason) env.openItem(it) else env.resume(it)
                    }
                    Spacer(Modifier.height(RowLift))
                }
            }
        }
    }
}

private fun watchlistCount(d: Pair<List<PlexMediaItem>, Int>) = listOfNotNull(
    if (d.first.size == 1) tr("1 Titel") else tr("%d Titel").format(d.first.size),
    if (d.second > 0) tr("%d nicht auf deinem Server").format(d.second) else null).joinToString(" · ")

@Composable
private fun WatchlistHeader(d: Pair<List<PlexMediaItem>, Int>?) {
    Row(Modifier.fillMaxWidth().padding(start = 36.dp, end = 36.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Watchlist"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        d?.let { Text(watchlistCount(it), color = MediaUi.Dim, fontSize = 12.sp) }
    }
}

/** Hinweis auf leerer Seite – fokussierbar, damit ◀ (Menü) und Zurück funktionieren. */
@Composable
private fun EmptyNote(text: String) {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); runCatching { f.requestFocus() } }
    Text(text, color = MediaUi.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 36.dp, end = 36.dp).focusRequester(f).focusable())
}

// ================================================================================== Verlauf

/** Zuletzt Geschautes des aktiven Benutzers, nach Tagen gruppiert. */
@Composable
private fun HistoryPage() {
    val env = LocalMedia.current
    val mem = env.memory("history")
    @Suppress("UNCHECKED_CAST")
    var data by remember { mutableStateOf(env.cache["history.items"] as List<HistoryEntry>?) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(env.refreshTick) {
        if (data != null) return@LaunchedEffect
        val d = env.source.history(80)
        if (d == null) failed = true else { data = d; env.cache["history.items"] = d }
    }
    LaunchedEffect(data) { data?.firstOrNull()?.let { delay(120); mem.restore("h/0") } }
    val (shownH, hoverH) = rememberHover()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 36.dp, end = 36.dp, top = 26.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Verlauf"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        (env.cache["account"] as PlexUser?)?.let {
            Text(tr("Zuletzt geschaut von %s").format(it.title), color = MediaUi.Dim, fontSize = 12.sp, modifier = Modifier.padding(start = 36.dp, bottom = 8.dp))
        }
        val d = data
        when {
            failed -> Text(tr("Der Verlauf konnte nicht geladen werden."), color = MediaUi.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 36.dp))
            d == null -> Box(Modifier.fillMaxSize()) { MediaSpinner(Modifier.align(Alignment.Center)) }
            d.isEmpty() -> EmptyNote(tr("Noch nichts geschaut."))
            else -> {
                HoverPreview(shownH ?: d.firstOrNull()?.item, Modifier.padding(bottom = 6.dp))
                val groups = d.withIndex().groupBy { dayLabel(it.value.viewedAt) }
                LazyVerticalGrid(
                    GridCells.Fixed(5), contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 18.dp, bottom = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    groups.forEach { (label, entries) ->
                        item(key = "hdr$label", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        }
                        entries.forEach { (i, e) ->
                            item(key = "h$i") {
                                val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, I18n.locale).format(java.util.Date(e.viewedAt))
                                val sub = listOfNotNull(e.item.episodeLine, clock).joinToString(" · ")
                                LandscapeCard(e.item, Dp.Unspecified, e.item.grandparentTitle ?: e.item.title, sub,
                                    Modifier.fillMaxWidth().remembered(mem, "h/$i"), onFocus = { hoverH(e.item) }) { env.openItem(e.item) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(ms: Long): String {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long) = java.util.Calendar.getInstance().apply { timeInMillis = t }.let { it.get(java.util.Calendar.YEAR) * 400 + it.get(java.util.Calendar.DAY_OF_YEAR) }
    val diff = dayIndex(cal.timeInMillis) - dayIndex(ms)
    return when {
        diff <= 0 -> tr("Heute")
        diff == 1 -> tr("Gestern")
        diff < 7 -> java.text.SimpleDateFormat("EEEE", I18n.locale).format(java.util.Date(ms))
        else -> java.text.SimpleDateFormat("d. MMMM yyyy", I18n.locale).format(java.util.Date(ms))
    }
}

// ================================================================================== Suche

@Composable
private fun SearchPage() {
    val env = LocalMedia.current
    val mem = env.memory("search")
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlexHub>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); if (!mem.restore(null)) runCatching { field.requestFocus() } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = null; return@LaunchedEffect }
        delay(450)
        searching = true
        results = env.source.search(query.trim()).orEmpty()
        searching = false
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 36.dp, end = 36.dp, top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = Color.White, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(520.dp).mediaGlass(RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                GlassTextField(query, { query = it }, tr("Filme, Serien, Folgen …"), onSearch = {}, modifier = Modifier.fillMaxWidth().focusRequester(field))
            }
            if (searching) MediaSpinner(Modifier.padding(start = 16.dp), 26.dp)
        }
        val r = results
        when {
            r == null -> Text(tr("Mindestens zwei Buchstaben eingeben."), color = MediaUi.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 74.dp))
            r.isEmpty() && !searching -> Text(tr("Nichts gefunden."), color = MediaUi.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 74.dp))
            else -> { val searchList = androidx.compose.foundation.lazy.rememberLazyListState()
            PinnedRows(searchList) { LazyColumn(state = searchList, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                itemsIndexed(r, key = { _, h -> h.id }) { hi, h ->
                    ItemRow(h.title, h.items, mem, "s-${h.id}", landscape = h.id == "episode", onFocusItem = { env.setBackdrop(it.backdropImage) }, modifier = Modifier.fillParentMaxHeight().pinRow(hi)) { item ->
                        env.openItem(item)
                    }
                }
            } } }
        }
    }
}


private val YOUTUBE_APPS = listOf("com.google.android.youtube.tv", "com.google.android.youtube.googletv", "com.amazon.firetv.youtube", "com.google.android.youtube")

/** Die installierte YouTube-App (Fernseher-Fassung bevorzugt) – null, wenn keine da ist; dann keine YouTube-Zeile. */
internal fun youtubeApp(ctx: android.content.Context): String? = YOUTUBE_APPS.firstOrNull { p ->
    runCatching { ctx.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)
}

/** Trailer-Suche auf YouTube: Titel, Jahr und das Wort für „Trailer“ in der Sprache der App. */
internal fun openYoutubeTrailer(ctx: android.content.Context, item: PlexMediaItem) {
    val title = if (item.isEpisode || item.isSeason) item.grandparentTitle ?: item.parentTitle ?: item.title else item.title
    openYoutubeTrailer(ctx, title, item.year?.takeIf { !item.isEpisode })
}

/** Trailer-Suche auf YouTube nach Titel (und Jahr) – auch für Play Me (Dateien ohne Plex). */
internal fun openYoutubeTrailer(ctx: android.content.Context, title: String, year: String?) {
    val word = when (I18n.lang) {
        "de" -> "Trailer deutsch"; "pl" -> "zwiastun"; "it" -> "trailer italiano"; "fr" -> "bande annonce"; "es" -> "tráiler español"; else -> "trailer"
    }
    val q = listOfNotNull(title, year, word).joinToString(" ")
    val pkg = youtubeApp(ctx) ?: return
    val search = android.content.Intent(android.content.Intent.ACTION_SEARCH).setPackage(pkg)
        .putExtra(android.app.SearchManager.QUERY, q).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    // Manche Fassungen kennen die Suche nicht – dann die Ergebnisseite als Link in derselben App
    val link = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/results?search_query=" + android.net.Uri.encode(q)))
        .setPackage(pkg).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(search) }.recoverCatching { ctx.startActivity(link) }
}

/** Nur für Tests: so tun, als wäre die YouTube-App installiert. */
internal object YoutubeForTests { @Volatile var on = false }
