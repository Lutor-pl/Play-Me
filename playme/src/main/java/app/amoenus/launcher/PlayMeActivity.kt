// Play Me – Videos von USB und Netzwerkfreigaben
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Play Me: Videos von USB-Datenträgern und Netzwerkfreigaben, im Glas-Stil des Amoenus Launchers, abgespielt im
 * selben Player wie die Mediatheken. Startet der Launcher die App, gibt er Sprache und Hintergrund mit; sonst
 * Systemsprache und „Gletscher“.
 */
class PlayMeActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LANG = "amoenus.lang"
        const val EXTRA_BACKGROUND = "amoenus.background"
    }

    private val tick = mutableIntStateOf(0)
    private val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { tick.intValue++ } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        I18n.init(this)
        // Vorschaubilder nach alter Regel einmalig verwerfen – werden bei 30 % neu geholt
        val prefs = getSharedPreferences("playme", MODE_PRIVATE)
        if (prefs.getInt("preview_rule", 0) < 7) {
            // Regel 3: Vorschau bei 30 %; Standbilder kurz angeschauter Filme (Vorspann) ebenfalls neu
            listOf("previews", "thumbs").forEach { d -> java.io.File(filesDir, d).listFiles()?.forEach { it.delete() } }
            prefs.edit().putInt("preview_rule", 7).apply()
        }
        // Wartung (nur über ADB): alle gespeicherten Kachelbilder löschen, damit sie neu geholt werden
        if (intent.getBooleanExtra("clearImages", false)) {
            listOf("thumbs", "previews", "chapters").forEach { d -> java.io.File(filesDir, d).listFiles()?.forEach { it.delete() } }
            android.util.Log.i("PlayMeThumb", "Kachelbilder gelöscht")
        }
        // Bilder-Speicher klein halten (höchstens 10 MB)
        Thread({ runCatching { LocalProgress.trimImages(applicationContext) } }, "trim").apply { isDaemon = true }.start()
        applyLanguage(intent)
        // Play Me zeigt immer den Hintergrund „Gletscher“ (unabhängig von der Einstellung im Launcher)
        val bg = Backgrounds[DefaultBackgroundIndex]
        askStorage()
        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED); addAction(Intent.ACTION_MEDIA_REMOVED); addDataScheme("file")
        })
        setContent { PlayMeApp(bg, tick.intValue) { finish() } }
        // Mattglas der Fenster: einmal den Hintergrund aufnehmen, sobald er gezeichnet ist
        window.decorView.postDelayed({ Backdrop.capture(this) }, 350)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyLanguage(intent)
        tick.intValue++
    }

    /**
     * Sprache: Ist der Amoenus Launcher installiert und der Startbildschirm, gilt seine Sprache (er gibt sie beim Start mit
     * und meldet jede Änderung); sonst die Sprache des Fernsehers.
     */
    private fun applyLanguage(i: Intent?) {
        val p = getSharedPreferences("playme", MODE_PRIVATE)
        val given = i?.getStringExtra(EXTRA_LANG)
        given?.let { p.edit().putString("amoenus_lang", it).apply() }
        val amoenus = given ?: if (amoenusIsHome()) p.getString("amoenus_lang", null) else null
        val code = amoenus?.takeIf { c -> I18n.LANGUAGES.any { it.first == c } } ?: I18n.systemLanguageAll()
        if (code != I18n.lang) I18n.choose(code)
    }

    private fun amoenusIsHome(): Boolean = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == "app.amoenus.launcher"
    }.getOrDefault(false)

    override fun onResume() { super.onResume(); applyLanguage(null); tick.intValue++ }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val ok = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            event.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && OkGuard.holding) {
            if (event.action == android.view.KeyEvent.ACTION_UP) OkGuard.holding = false
            if (event.action == android.view.KeyEvent.ACTION_UP || event.repeatCount > 0) return true
            OkGuard.holding = false  // neuer Druck: Sperre vorbei
        }
        return super.dispatchKeyEvent(event)
    }
    // Play Me verlassen (Home, andere App): Musik aus – ein Film aus Play Me heraus beendet sie ohnehin selbst
    override fun onStop() { super.onStop(); PmMusic.stop() }
    override fun onDestroy() { runCatching { unregisterReceiver(receiver) }; super.onDestroy() }

    private fun askStorage() {
        val perms = if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf("android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_IMAGES")
            else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        if (android.os.Build.VERSION.SDK_INT >= 23 && perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(perms, 7)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        tick.intValue++
    }
}

private sealed class PmScreen {
    data object Start : PmScreen()
    data class Folder(val source: PmSource, val path: String) : PmScreen()
    data object Search : PmScreen()
}

/** Quellen → Browser (Netzwerk-Verbindungen bleiben offen, solange die App läuft). */
/** Vorschaubilder beim Durchsuchen: eins nach dem anderen holen, Fehlschläge nicht wiederholen. */
private object PmPreviews { val gate = Semaphore(1); val failed = HashSet<String>() }

/** Zuletzt gewählter Eintrag je Ordner – damit Zurück wieder dort landet. */
private object PmFocus { val last = HashMap<String, String>() }

private object PmBrowsers {
    private val open = HashMap<String, PmBrowser>()
    fun get(c: Context, s: PmSource): PmBrowser = open.getOrPut(s.id) {
        when (s.kind) {
            "usb" -> UsbBrowser(java.io.File(s.root))
            "nfs" -> NfsBrowser(s)
            "dlna" -> DlnaBrowser(s)
            else -> SmbBrowser(s, PmSources.password(c, s.id))
        }
    }
}

/** Datei abspielen; Kennung „Quelle|Pfad“ für Weiterschauen. */
private fun play(c: Context, s: PmSource, e: PmEntry, fromStart: Boolean = false) {
    // Nach dem Stoppen auf der Startseite (Vorschau mit „Weiterschauen“) landen, nicht in der Ordnerliste
    PmBackToStart = true
    PmMusic.stop()  // ein Film beendet die Musik
    val b = PmBrowsers.get(c, s)
    Thread {
        val url = runCatching { b.url(e.path).let { if (s.isUsb) SmbStream.register(java.io.File(it)) else it } }.getOrNull() ?: return@Thread
        PlayerActivity.startLocal(c, url, e.base, "${s.id}|${e.path}", if (fromStart) 0 else -1, s.name)
    }.start()
}

@Volatile private var PmBackToStart = false

/** Langer Druck auf eine Filmdatei beim Durchsuchen: Menü öffnen (Kennung „Quelle|Pfad“). */
private val LocalPmFileMenu = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }
/** Musik-Ansicht öffnen (aus der Ordnerliste). */
private val LocalPmOpenMusic = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }
/** Zählt Änderungen aus dem Menü (gesehen/ungesehen), damit die Ordnerliste neu liest. */
private val PmMenuTick = mutableIntStateOf(0)

@Composable
private fun PlayMeApp(bg: BackgroundOption, tick: Int, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val stack = remember { mutableStateListOf<PmScreen>(PmScreen.Start) }
    // Zurück vom Player (onResume erhöht tick): auf die Startseite springen
    LaunchedEffect(tick) {
        if (PmBackToStart && tick > 0) { PmBackToStart = false; stack.clear(); stack += PmScreen.Start }
    }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PmSource?>(null) }
    val rmScope = rememberCoroutineScope()
    // Nach Hinzufügen/Entfernen einer Freigabe die Startseite neu einlesen
    var changes by remember { mutableIntStateOf(0) }
    // Seitenfenster links (Quellen) und Fenster nach langem OK auf „Weiterschauen“
    var menuOpen by remember { mutableStateOf(false) }
    var contMenu by remember { mutableStateOf<String?>(null) }
    var musicOpen by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    // Namensverzeichnis für die Suche im Hintergrund auffrischen (nicht gleich beim Start – da laden Bilder)
    LaunchedEffect(changes) { delay(20_000); PmIndex.refresh(ctx, PmSources.usbCache + PmSources.saved(ctx)) { PmBrowsers.get(ctx, it) } }
    /** Zurück auf der Startseite: erst fragen, ob Play Me verlassen werden soll (wie in den Mediatheken). */
    var askLeave by remember { mutableStateOf(false) }
    /** Zeitpunkt des letzten ◀ – nur damit öffnet sich das Seitenfenster (nicht, wenn der Fokus nur zufällig dort landet). */
    val leftAt = remember { longArrayOf(0L) }
    /** Ordner öffnen; „..“ (eine Ebene hoch) geht im Verlauf zurück statt einen neuen Schritt anzulegen. */
    fun openDir(src: PmSource, sub: String) {
        val prev = stack.getOrNull(stack.size - 2)
        if (prev is PmScreen.Folder && prev.source.id == src.id && prev.path == sub) stack.removeAt(stack.lastIndex)
        else stack += PmScreen.Folder(src, sub)
    }
    // Kategorie wechseln (Häuschen-Menü) beendet die Musik
    fun openSource(src: PmSource) {
        if (src.isOffline) { android.widget.Toast.makeText(ctx, tr("Bitte „%s“ wieder anschließen.").format(src.name), android.widget.Toast.LENGTH_LONG).show(); return }
        PmMusic.stop(); menuOpen = false; stack.clear(); stack += PmScreen.Start; stack += PmScreen.Folder(src, "") }
    BackHandler {
        when {
            showInfo -> showInfo = false
            musicOpen -> musicOpen = false
            askLeave -> askLeave = false
            contMenu != null -> contMenu = null
            menuOpen -> menuOpen = false
            adding -> adding = false
            removing != null -> removing = null
            stack.size > 1 -> stack.removeAt(stack.lastIndex)
            else -> askLeave = true
        }
    }
    Box(Modifier.fillMaxSize().launcherBackground(bg).onPreviewKeyEvent { e ->
        if (e.key == Key.DirectionLeft && e.type == KeyEventType.KeyDown) leftAt[0] = System.currentTimeMillis()
        // Stopp-Taste der Fernbedienung beendet die Musik überall in Play Me
        if (e.key == Key.MediaStop && PmMusic.active) { if (e.type == KeyEventType.KeyDown) { PmMusic.stop(); musicOpen = false }; return@onPreviewKeyEvent true }
        false
    }) {
        val top = stack.last()
        when (val s = top) {
            PmScreen.Start -> StartPage(tick * 1000 + changes, onOpen = { stack += PmScreen.Folder(it, "") }, onAdd = { adding = true }, onRemove = { removing = it },
                onContinueMenu = { contMenu = it.id })
            PmScreen.Search -> SearchPage(onOpenFolder = { src, p, focus -> if (focus != null) PmFocus.last[src.id + "|" + p] = focus; stack += PmScreen.Folder(src, p) })
            is PmScreen.Folder -> key(s) { CompositionLocalProvider(LocalPmFileMenu provides { contMenu = it }, LocalPmOpenMusic provides { musicOpen = true }) { FolderPage(s.source, s.path) { sub -> openDir(s.source, sub) } } }
        }
        val sideSources = remember(tick, changes, menuOpen) { PmSources.usbCache + PmSources.offlineUsb(ctx) + PmSources.saved(ctx) }
        // Startseite ohne Weiterschauen: gleich das Seitenfenster mit den Quellen öffnen (sonst gäbe es nichts zu wählen)
        val nothingStarted = top == PmScreen.Start && remember(tick, changes) { LocalProgress.continueList(ctx).isEmpty() }
        LaunchedEffect(nothingStarted, adding) { if (nothingStarted && !adding) { delay(300); menuOpen = true } }
        PmSideMenu(sideSources, (top as? PmScreen.Folder)?.source?.id, menuOpen,
            canOpen = { System.currentTimeMillis() - leftAt[0] < 700 },
            onOpenChange = { menuOpen = it },
            onHome = { PmMusic.stop(); menuOpen = false; stack.clear(); stack += PmScreen.Start },
            onSearch = { PmMusic.stop(); menuOpen = false; stack.clear(); stack += PmScreen.Start; stack += PmScreen.Search },
            onPick = { openSource(it) },
            onAdd = { PmMusic.stop(); menuOpen = false; adding = true },
            onRemove = { menuOpen = false; removing = it },
            onInfo = { menuOpen = false; showInfo = true })
        // Läuft Musik: kleine Leiste unten (OK öffnet die große Ansicht)
        if (!musicOpen && !menuOpen && top is PmScreen.Folder) MusicBar(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)) { musicOpen = true }
        if (musicOpen) MusicView { musicOpen = false }
        if (showInfo) CompositionLocalProvider(LocalPanelBack provides { showInfo = false }) {
            CenterWindow(520.dp) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FrostTitle(tr("Über Play Me")) }
                val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
                Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Play Me spielt Filme und Musik von USB, SMB-, NFS- und DLNA-Freigaben – mit Weiterschauen, Vorschaubildern und Kapiteln."),
                        color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                    Text(tr("Entstanden, weil mir kein anderer Player gefallen hat oder so funktioniert hat, wie ich es wollte."),
                        color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 19.sp)
                    Text(tr("USB-Sticks und Festplatten"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Gelesen wird, was der Fernseher einbindet: FAT32 und exFAT fast überall, NTFS je nach Hersteller (auf vielen TVs nur lesen). Linux-Formate (ext4) und Apple-Formate (HFS+, APFS) bindet Android TV meist nicht ein. Für große Platten am besten exFAT mit GPT."),
                        color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 18.sp)
                    Text(tr("Entwickelt von Lutor") + " · " + tr("Version %s").format(version), color = Glass.TextDim, fontSize = 12.sp)
                }
                val first = rememberFirstFocus()
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    GlassButton(tr("Schließen"), { showInfo = false }, Modifier.focusRequester(first))
                }
            }
        }
        contMenu?.let { id ->
            ContinueMenu(id, onClose = { contMenu = null }, onChanged = { changes++; PmMenuTick.intValue++ })
        }
        // Wie in den Mediatheken: alles mittig – Frage, Hinweis und die beiden Knöpfe
        if (askLeave) LeaveDialog(onOk = { askLeave = false; onExit() }, onCancel = { askLeave = false }, message = tr("Play Me wird verlassen."))
        if (adding) CompositionLocalProvider(LocalPanelBack provides { adding = false }) { AddShareWindow { added -> adding = false; changes++; stack.clear(); stack += PmScreen.Start; stack += PmScreen.Folder(added, "") } }
        removing?.let { r ->
            CompositionLocalProvider(LocalPanelBack provides { removing = null }) {
                CenterWindow(380.dp) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FrostTitle(tr("Quelle entfernen?")) }
                    Text(r.name, color = Glass.TextDim, fontSize = Glass.RowValue, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
                    Text(tr("Begonnene Filme dieser Quelle verschwinden auch aus „Weiterschauen“."), color = Glass.TextDim, fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
                    // Fokus erst nach dem Schließen des Seitenmenüs holen – das gibt ihn sonst nach 40 ms an den Inhalt dahinter zurück
                    val first = remember { FocusRequester() }
                    var inside by remember { mutableStateOf(false) }
                    LaunchedEffect(r.id) { repeat(5) { delay(80); if (!inside) runCatching { first.requestFocus() } } }
                    DisposableEffect(r.id) { onDispose { rmScope.launch { delay(60); PmLast.req?.let { runCatching { it.requestFocus() } } } } }
                    // Der lange Druck, der das Fenster geöffnet hat, darf nicht gleich „Entfernen“ auslösen:
                    // OK zählt erst nach neuem Drücken (Loslassen und wieder drücken)
                    val okDown = remember { booleanArrayOf(false) }
                    Row(Modifier.onFocusChanged { inside = it.hasFocus }.onPreviewKeyEvent { k ->
                        val ok = k.key == Key.DirectionCenter || k.key == Key.Enter || k.key == Key.NumPadEnter
                        when {
                            ok && k.type == KeyEventType.KeyDown -> { if (k.nativeKeyEvent.repeatCount == 0) okDown[0] = true; !okDown[0] }
                            ok && k.type == KeyEventType.KeyUp -> !okDown[0]
                            else -> false
                        }
                    }.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                        GlassButton(tr("Entfernen"), {
                            if (r.isUsb) PmSources.forgetUsb(ctx, r.id) else PmSources.remove(ctx, r.id); PmIndex.forget(ctx, r.id)
                            // Weiterschauen dieser Quelle mit entfernen – ohne die Freigabe lassen sich die Filme nicht mehr öffnen
                            LocalProgress.all(ctx).filter { it.id.startsWith(r.id + "|") }.forEach { LocalProgress.remove(ctx, it.id) }
                            removing = null; changes++; PmMenuTick.intValue++
                            // War man gerade in dieser Quelle: zurück zur Startseite
                            if ((stack.last() as? PmScreen.Folder)?.source?.id == r.id) { stack.clear(); stack += PmScreen.Start }
                        }, Modifier.focusRequester(first), danger = true)
                        GlassButton(tr("Abbrechen"), { removing = null })
                    }
                }
            }
        }
    }
}

/** Weicher Schatten, damit Schrift ohne Fenster auf jedem Hintergrund lesbar bleibt. */
private val PmShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)

/** Seite ohne Fenster: Titel, Inhalt und Kacheln schweben direkt auf dem Hintergrund. */
@Composable
private fun PmWindow(title: String, icon: ImageVector, right: String, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize()
        // leicht abgedunkelt nach oben und unten, wie hinter der Favoritenleiste des Launchers
        .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.30f), 0.35f to Color.Transparent, 0.75f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.30f)))
        .padding(horizontal = 56.dp, vertical = 22.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(shadow = PmShadow),
                    modifier = Modifier.padding(start = 12.dp).widthIn(max = 900.dp))
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    actions()
                    Text(right, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.85f),
                        style = androidx.compose.ui.text.TextStyle(shadow = PmShadow))
                }
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable private fun Label(t: String) =
    Text(t, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, style = androidx.compose.ui.text.TextStyle(shadow = PmShadow),
        modifier = Modifier.padding(start = 4.dp, bottom = 0.dp, top = 2.dp))

// ---------------------------------------------------------------- Start

@Composable
private fun StartPage(tick: Int, onOpen: (PmSource) -> Unit, onAdd: () -> Unit, onRemove: (PmSource) -> Unit, onContinueMenu: (LocalProgress.Entry) -> Unit) {
    val ctx = LocalContext.current
    // USB im Hintergrund suchen; bis dahin die zuletzt gefundenen zeigen
    val usb by produceState(PmSources.usbCache, tick) {
        value = withContext(Dispatchers.IO) { runCatching { PmSources.usb(ctx) }.getOrDefault(emptyList()) }
    }
    val saved = remember(tick) { PmSources.saved(ctx) }
    val sources = usb + saved
    // Weiterschauen einer abgezogenen USB-Platte ausblenden (nicht löschen) – steckt sie wieder, ist die Reihe wieder da
    val all = remember(tick) { LocalProgress.continueList(ctx) }
    val cont = remember(all, usb) { all.filter { e -> !e.id.startsWith("usb:") || usb.any { e.id.startsWith(it.id + "|") } }.take(20) }
    val first = rememberFirstFocus()
    // Taucht die Platte erst nach dem Öffnen auf, springt der Fokus auf sie
    LaunchedEffect(sources.firstOrNull()?.id) { if (cont.isEmpty() && sources.isNotEmpty()) runCatching { first.requestFocus() } }
    StartView(cont, sources, usb.size, saved.size, first,
        onPlay = { src, path -> play(ctx, src, PmEntry(path.substringAfterLast('/'), path, false, 0, 0)) },
        onOpen = onOpen, onAdd = onAdd, onRemove = onRemove, onContinueMenu = onContinueMenu)
}

/** Startseite ohne Daten-Zugriff (auch für die Vorschau). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun StartView(cont: List<LocalProgress.Entry>, sources: List<PmSource>, usbCount: Int, savedCount: Int, first: FocusRequester,
                       onPlay: (PmSource, String) -> Unit, onOpen: (PmSource) -> Unit, onAdd: () -> Unit, onRemove: (PmSource) -> Unit,
                       onContinueMenu: (LocalProgress.Entry) -> Unit = {}) {
    val ctx = LocalContext.current
    // Wie die Mediatheken: gewählte Kachel bestimmt Bild oben rechts, Text oben links und den Hintergrund; Reihen unten
    val groups = cont.groupBy { it.id.substringBefore('|') }.toList().sortedByDescending { (_, l) -> l.maxOf { it.time } }
    var sel by remember(cont) { mutableStateOf(groups.firstOrNull()?.second?.firstOrNull()) }
    val thumbPath = sel?.let { e -> LocalProgress.image(ctx, e.id)?.absolutePath }
    Box(Modifier.fillMaxSize()) {
        // Unscharfer Hintergrund mit den Farben des Standbilds; ohne Standbild bleibt „Gletscher“ darunter sichtbar
        Crossfade(thumbPath != null, animationSpec = tween(500), label = "pmBackdrop") { has ->
            if (has) SoftBackdrop(LocalImages, thumbPath) else Box(Modifier.fillMaxSize())
        }
        // Großes Standbild oben rechts, links und unten weich auslaufend
        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight(0.64f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            .featherSides(left = 0.32f, bottom = 0.32f)) {
            AnimatedContent(thumbPath, transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(500)) }, label = "pmHero") { p ->
                val img = remember(p) { p?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        sel?.let { e ->
            AnimatedContent(e, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) }, label = "pmHeroInfo",
                modifier = Modifier.align(Alignment.TopStart).padding(start = 56.dp, top = 44.dp).fillMaxWidth(0.5f)) { HeroText(it, sources) }
        }
        if (cont.isEmpty()) Text(tr("Noch nichts angefangen. Mit ◀ öffnest du die Quellen."),
            fontSize = 14.sp, color = Color.White.copy(alpha = 0.85f), style = androidx.compose.ui.text.TextStyle(shadow = PmShadow),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 64.dp))
        // Weiterschauen je Quelle, ganz unten; bei vielen Reihen wird gescrollt
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 18.dp)) {
            // Fortschritt der gewählten Kachel fest über den Reihen (wie in den Mediatheken) – springt nicht mit dem Text oben;
            // darüber die Restzeit (die Kacheln selbst sind ohne Text)
            Text(sel?.takeIf { it.dur > 0 }?.let { tr("noch %d Min").format(((it.dur - it.pos) / 60_000).coerceAtLeast(1)) } ?: "",
                fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f), style = androidx.compose.ui.text.TextStyle(shadow = PmShadow),
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            Box(Modifier.padding(start = 4.dp, bottom = 12.dp).height(4.dp).width(232.dp)) {
                sel?.takeIf { it.dur > 0 }?.let { ProgressBar((it.pos.toFloat() / it.dur).coerceIn(0.02f, 1f), Modifier.fillMaxSize()) }
            }
        // Immer genau zwei ganze Reihen sichtbar. Alle Reihen sind da (nicht „lazy“), damit der Fokus mit ▼ auch
        // in die dritte, vierte … Reihe kommt; die Spalte rutscht dann um ganze Reihen nach oben (nie halb sichtbar).
        var focusedRow by remember { mutableIntStateOf(0) }
        val top = (focusedRow - 1).coerceIn(0, (groups.size - 2).coerceAtLeast(0))
        val shift by animateDpAsState(PmRowH * top, tween(260), label = "pmRows")
        val still = remember {
            object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
            }
        }
        // Nur die senkrechte Spalte darf nicht von selbst scrollen; die Reihen selbst scrollen waagerecht ganz normal
        val rowSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides still) {
        // Nur oben und unten abschneiden – seitlich muss das Leuchten/Vergrößern der Kacheln Platz haben
        Box(Modifier.fillMaxWidth().height(PmRowH * minOf(2, groups.size.coerceAtLeast(1)))
            .drawWithContent { clipRect(left = -size.width, top = 0f, right = size.width * 2, bottom = size.height) { this@drawWithContent.drawContent() } }) {
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -shift.roundToPx()) }) {
            groups.forEachIndexed { gi, (srcId, list) -> key(srcId) { CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowSpec) {
                // Jede Reihe gleich hoch, damit immer genau zwei ganz hineinpassen
                Column(Modifier.fillMaxWidth().height(PmRowH).onFocusChanged { if (it.hasFocus) focusedRow = gi }) {
                val src = sources.firstOrNull { it.id == srcId }
                val isUsb = srcId.startsWith("usb:")
                val saved = remember(srcId) { PmSources.saved(ctx).firstOrNull { it.id == srcId } }
                val kind = when { isUsb -> "USB"; (src ?: saved)?.isNfs == true -> "NFS"; (src ?: saved)?.isDlna == true -> "DLNA"; else -> "SMB" }
                // Abgezogene USB-Platte: Reihe bleibt mit ihrem Namen stehen; steckt dieselbe Platte wieder, geht es weiter
                val usbName = remember(srcId) { if (isUsb) PmSources.usbName(ctx, srcId) else null }
                val shareName = src?.let { if (it.isUsb) it.name else it.share.ifBlank { it.name } }
                    ?: ((usbName ?: tr("Festplatte")) + " · " + tr("nicht angeschlossen"))
                Label(tr("Weiterschauen") + ": " + kind + " · " + shareName)
                TileRow {
                    items(list, key = { it.id }) { e ->
                        val path = e.id.substringAfter('|')
                        val name = path.substringAfterLast('/').substringBeforeLast('.')
                        val where = path.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { null } ?: shareName
                        val left = ((e.dur - e.pos) / 60_000).coerceAtLeast(1)
                        // Fehlt das Standbild (oder war es schwarz), im Hintergrund neu holen
                        var fresh by remember(e.id) { mutableIntStateOf(0) }
                        LaunchedEffect(e.id) {
                            if (src == null || LocalProgress.image(ctx, e.id) != null) return@LaunchedEffect
                            delay(400)
                            val ok = PmPreviews.gate.withPermit {
                                withContext(Dispatchers.IO) { runCatching { LocalProgress.grabThumb(ctx, e.id, PmBrowsers.get(ctx, src).url(path), e.pos) }.getOrDefault(false) }
                            }
                            if (ok) fresh++
                        }
                        ContinueCard(e, name, tr("noch %d Min").format(left) + " · " + where,
                            if (gi == 0 && list.first() == e) Modifier.focusRequester(first) else Modifier,
                            onLong = { onContinueMenu(e) }, onFocused = { sel = e }, stamp = fresh) {
                            if (src != null) onPlay(src, path)
                            else android.widget.Toast.makeText(ctx, tr("Bitte „%s“ wieder anschließen.").format(usbName ?: tr("Festplatte")), android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                }
            } } }
        }
        }
        }
        }
    }
}

/** Höhe einer Weiterschauen-Reihe (Überschrift + Kacheln mit Platz fürs Leuchten). */
private val PmRowH = 138.dp

/** Text oben links: Quelle, Titel (aus dem Dateinamen geraten), bei Serien die Folge, Restzeit und Fortschritt. */
@Composable
private fun HeroText(e: LocalProgress.Entry, sources: List<PmSource>) {
    val srcId = e.id.substringBefore('|'); val path = e.id.substringAfter('|')
    val src = sources.firstOrNull { it.id == srcId }
    val (title, year) = remember(path) { titleFromPath(path) }
    val episode = remember(path) { episodeFromPath(path) }
    val shadow = androidx.compose.ui.text.TextStyle(shadow = PmShadow)
    Column {
        Kicker(listOfNotNull(if (srcId.startsWith("usb:")) "USB" else "SMB", src?.let { if (it.isUsb) it.name else it.share.ifBlank { it.name } }).joinToString(" · "))
        Spacer(Modifier.height(6.dp))
        Text(title.ifBlank { path.substringAfterLast('/').substringBeforeLast('.') }, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 31.sp, style = shadow)
        episode?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = shadow, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(6.dp))
        val left = ((e.dur - e.pos) / 60_000).coerceAtLeast(1)
        Text(listOfNotNull(year?.toString(), tr("noch %d Min").format(left), path.substringAfterLast('.', "").uppercase().ifBlank { null }).joinToString("  ·  "),
            color = MediaUi.Soft, fontSize = 13.sp, maxLines = 1, style = shadow)
    }
}

/** Zuletzt gewählte Kachel bzw. Zeile – dorthin kehrt der Fokus zurück, wenn das Seitenfenster schließt. */
internal object PmLast { var req: FocusRequester? = null }

/**
 * Kachelreihe, deren Leuchten beim Fokus nicht abgeschnitten wird: die Reihe ragt links und rechts
 * um den Rand des Leuchtens über den Inhalt hinaus, die Kacheln bleiben trotzdem bündig mit der Überschrift.
 */
@Composable
private fun TileRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(Modifier.bleed(GlowRoom), horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = GlowRoom, vertical = 10.dp), content = content)
}

/** Breite der Kacheln auf der Startseite (Weiterschauen und Quellen gleich groß). */
internal val PmTileW = 150.dp

/** Platz für das Leuchten um eine fokussierte Kachel. */
internal val GlowRoom = 28.dp

/** Element seitlich um [x] breiter als der Platz, den es bekommt – ohne die Ausrichtung zu verschieben. */
internal fun Modifier.bleed(x: androidx.compose.ui.unit.Dp) = layout { m, c ->
    val e = x.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = if (c.hasBoundedWidth) c.maxWidth + 2 * e else c.maxWidth))
    val w = if (c.hasBoundedWidth) c.maxWidth else p.width - 2 * e
    layout(w, p.height) { p.place(-e, 0) }
}

@Composable
private fun ContinueCard(e: LocalProgress.Entry, name: String, info: String, modifier: Modifier, onLong: (() -> Unit)? = null,
                         onFocused: () -> Unit = {}, stamp: Int = 0, onClick: () -> Unit) {
    val own = remember { FocusRequester() }
    val ctx = LocalContext.current
    val thumb = remember(e.id, e.time, stamp) { LocalProgress.loadImage(ctx, e.id)?.asImageBitmap() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // Gleiche Größe und Aufteilung wie die Kacheln der Quellen; mit Standbild als Hintergrund
    DockTile(onClick, interaction, modifier.focusRequester(own).onFocusChanged { if (it.isFocused) { PmLast.req = own; onFocused() } }
        .width(PmTileW).aspectRatio(16f / 10f), onLong = onLong?.let { l -> { _: FocusRequester -> l() } }) {
        // Nur das Bild – kein Text in der Kachel (Titel steht oben links, Restzeit über dem Fortschrittsbalken)
        if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().background(if (focused) Color.White.copy(alpha = 0.88f) else Color.Transparent), contentAlignment = Alignment.Center) {
            Box(Modifier.size(34.dp).background(MediaUi.Orange.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = MediaUi.Orange, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun SourceCard(icon: ImageVector, name: String, sub: String, modifier: Modifier = Modifier, accent: Boolean = false,
                       onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    DockTile(onClick, interaction, modifier.width(PmTileW).aspectRatio(16f / 10f), onLong = onLong?.let { l -> { _: FocusRequester -> l() } }) {
        Column(Modifier.fillMaxSize().background(if (focused) Color.White.copy(alpha = 0.88f) else Color.Transparent).padding(12.dp)) {
            Box(Modifier.size(34.dp).background(if (accent) MediaUi.Orange.copy(alpha = 0.25f) else if (focused) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (accent) MediaUi.Orange else if (focused) Color(0xFF222222) else Color.White, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (focused) Color(0xFF222222) else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 10.sp, color = if (focused) Color(0xFF555555) else Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------------------------------------------------------- Ordner

/** Bilder für Kacheln: höchstens zwei gleichzeitig laden, einmal Geladenes im Speicher behalten. */
private object PmImages {
    val cache = object : android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    val miss = HashSet<String>()
    val gate = Semaphore(2)
}

@Composable
private fun rememberPoster(source: PmSource, candidates: List<String>): Bitmap? {
    val ctx = LocalContext.current
    val key = source.id + "|" + candidates.firstOrNull()
    var bmp by remember(key) { mutableStateOf(PmImages.cache.get(key)) }
    LaunchedEffect(key) {
        if (bmp != null || key in PmImages.miss || candidates.isEmpty()) return@LaunchedEffect
        delay(120) // beim schnellen Durchwischen nichts laden
        val b = PmImages.gate.withPermit { candidates.firstNotNullOfOrNull { p -> runCatching { PmBrowsers.get(ctx, source).image(p, 240) }.getOrNull() } }
        if (b != null) { PmImages.cache.put(key, b); bmp = b } else PmImages.miss += key
    }
    return bmp
}

@Composable
internal fun FolderPage(source: PmSource, path: String, onOpenDir: (String) -> Unit) {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf<List<PmEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(path) {
        runCatching { PmBrowsers.get(ctx, source).list(path) }
            .onSuccess { all -> entries = all.sortedWith(compareBy<PmEntry>({ !it.dir }, { it.name.lowercase() })) }
            .onFailure { android.util.Log.w("PlayMeSmb", "list '$path' failed", it); error = tr("Ordner lässt sich nicht öffnen: %s").format(it.message ?: it.javaClass.simpleName) }
    }
    val all = entries.orEmpty()
    val images = all.filter { it.isImage }.associateBy { it.base.lowercase() }
    val shown = all.filter { it.dir || it.isVideo || it.isAudio }
    val crumbs = listOf(source.name) + PmBrowsers.get(ctx, source).crumbs(path)
    var focused by remember { mutableStateOf<PmEntry?>(null) }
    PmWindow(crumbs.joinToString("  ›  "), if (source.isUsb) Icons.Outlined.Usb else Icons.Outlined.Dns,
        if (entries != null) tr("%d Einträge").format(shown.size) else "") {
        when {
            error != null -> Text(error!!, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
            entries == null -> Box(Modifier.fillMaxSize()) { MediaSpinner(Modifier.align(Alignment.Center)) }
            shown.isEmpty() -> Text(tr("Keine Videos oder Musik in diesem Ordner."), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, modifier = Modifier.padding(8.dp))
            // Nur die Doppelliste (Ordner links, Dateien in der Mitte, Bild und Details rechts)
            else -> FolderList(source, path, all, images, onOpenDir) { focused = it }
        }
    }
}

private fun posterCandidates(e: PmEntry, images: Map<String, PmEntry>): List<String> =
    if (e.dir) listOf("${e.path}/poster.jpg", "${e.path}/folder.jpg", "${e.path}/cover.jpg")
    else listOfNotNull(images[e.base.lowercase()]?.path, images[e.base.lowercase() + "-poster"]?.path, images["poster"]?.path, images["folder"]?.path)

@Composable
private fun ListRow(icon: ImageVector, name: String, right: String, modifier: Modifier = Modifier, dim: Boolean = false, accent: Boolean = false,
                    onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    androidx.tv.material3.Surface(onClick = onClick, interactionSource = interaction,
        modifier = modifier.fillMaxWidth().height(34.dp).holdOk(onClick, onLong),
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.07f), focusedContainerColor = Color.White.copy(alpha = 0.9f)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.02f)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val c = if (focused) Color(0xFF222222) else Color.White.copy(alpha = if (dim) 0.6f else 1f)
            Icon(icon, null, tint = if (accent && !focused) MediaUi.Orange else c, modifier = Modifier.size(16.dp))
            Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).weight(1f))
            Text(right, fontSize = 10.sp, color = c.copy(alpha = 0.7f))
        }
    }
}

/** Doppelliste: links Ordner, Mitte Dateien (mit Gesehen-Häkchen und Restzeit), rechts Bild und Details. */
@Composable
private fun FolderList(source: PmSource, path: String, all: List<PmEntry>, images: Map<String, PmEntry>, onOpenDir: (String) -> Unit, onFocus: (PmEntry) -> Unit) {
    val ctx = LocalContext.current
    val dirs = all.filter { it.dir }
    val files = all.filter { it.isVideo || it.isSubtitle || it.isAudio }
    val songs = files.filter { it.isAudio }
    val openMusic = LocalPmOpenMusic.current
    fun playSongs(startAt: Int, shuffled: Boolean) {
        PmMusic.start(ctx, { PmBrowsers.get(ctx, it) }, songs.map { PmMusic.Track(source, it) }, startAt, shuffled)
        openMusic()
    }
    val memKey = source.id + "|" + path
    val remembered = PmFocus.last[memKey]
    val target = (dirs + files).firstOrNull { it.path == remembered } ?: files.firstOrNull { it.isVideo || it.isAudio } ?: dirs.firstOrNull()
    val first = rememberFirstFocus()
    var sel by remember { mutableStateOf(files.firstOrNull { it.isVideo }) }
    // Vorschaubilder für den ganzen Ordner gleich beim Öffnen der Reihe nach holen (ab der gewählten Datei),
    // damit beim Durchblättern schon fertige Bilder da sind und man nicht auf einer Zeile warten muss
    var batch by remember(path) { mutableIntStateOf(0) }
    LaunchedEffect(source.id, path) {
        delay(300)
        val videos = files.filter { it.isVideo }
        val start = videos.indexOf(sel).coerceAtLeast(0)
        for (f in videos.drop(start) + videos.take(start)) {
            val id = "${source.id}|${f.path}"
            if (id in PmPreviews.failed || LocalProgress.image(ctx, id) != null) continue
            val ok = PmPreviews.gate.withPermit {
                if (LocalProgress.image(ctx, id) != null) return@withPermit true
                withContext(Dispatchers.IO) { runCatching { LocalProgress.makePreview(ctx, id, PmBrowsers.get(ctx, source).url(f.path)) }.getOrDefault(false) }
            }
            if (ok) batch++ else PmPreviews.failed += id
        }
    }
    val dirsFocus = remember(path) { FocusRequester() }
    val fileMenu = LocalPmFileMenu.current
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // ◀ in der Ordnerspalte geht wie Zurück eine Ebene hoch (erst ganz oben in der Freigabe öffnet ◀ das Seitenfenster)
        LazyColumn(Modifier.weight(0.3f).onPreviewKeyEvent { ev ->
            if (path.isNotEmpty() && ev.key == androidx.compose.ui.input.key.Key.DirectionLeft) {
                if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) onOpenDir(path.substringBeforeLast('/', ""))
                true
            } else false
        }, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
            if (path.isNotEmpty()) item { ListRow(Icons.Outlined.ArrowUpward, "..", "", dim = true) { onOpenDir(path.substringBeforeLast('/', "")) } }
            items(dirs, key = { it.path }) { d ->
                ListRow(Icons.Outlined.Folder, d.name, "", (if (d == target) Modifier.focusRequester(first) else Modifier)
                    .then(if (d == dirs.first()) Modifier.focusRequester(dirsFocus) else Modifier)
                    .onFocusChanged { if (it.isFocused) PmFocus.last[memKey] = d.path }) { onOpenDir(d.path) }
            }
        }
        // ◀ in der Dateiliste: gibt es Unterordner, zu ihnen springen; sonst eine Ebene hoch.
        // Das Seitenfenster öffnet ◀ nur ganz oben in der Freigabe (nie aus tieferen Ordnern).
        LazyColumn(Modifier.weight(0.42f).onPreviewKeyEvent { ev ->
            if (path.isEmpty() || ev.key != androidx.compose.ui.input.key.Key.DirectionLeft) return@onPreviewKeyEvent false
            if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                if (dirs.isNotEmpty()) runCatching { dirsFocus.requestFocus() } else onOpenDir(path.substringBeforeLast('/', ""))
            }
            true
        }, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
            // Musikordner: oben „Alle abspielen“ und „Zufällig“
            if (songs.isNotEmpty()) {
                item(key = "playall") { ListRow(Icons.Outlined.PlayArrow, tr("Alle abspielen"), tr("%d Titel").format(songs.size), accent = true) { playSongs(0, false) } }
                item(key = "shuffle") { ListRow(Icons.Outlined.Shuffle, tr("Zufällig"), "") { playSongs(0, true) } }
            }
            items(files, key = { it.path }) { f ->
                if (f.isAudio) {
                    ListRow(Icons.Outlined.MusicNote, f.base, formatSize(f.size), (if (f == target) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { if (it.isFocused) PmFocus.last[memKey] = f.path }, accent = true) { playSongs(songs.indexOf(f), false) }
                    return@items
                }
                val p = remember(f.path, PmMenuTick.intValue) { if (f.isVideo) LocalProgress.get(ctx, "${source.id}|${f.path}") else null }
                val right = when {
                    f.isSubtitle -> tr("Untertitel")
                    p?.watched == true -> tr("Gesehen")
                    p != null && p.pos > 0 && p.dur > 0 -> tr("noch %d Min").format(((p.dur - p.pos) / 60_000).coerceAtLeast(1))
                    else -> formatSize(f.size)
                }
                ListRow(if (f.isSubtitle) Icons.Outlined.Subtitles else if (p?.watched == true) Icons.Outlined.CheckCircle else Icons.Outlined.Movie,
                    f.name, right, (if (f == target) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { if (it.isFocused) PmFocus.last[memKey] = f.path; if (it.isFocused && f.isVideo) { sel = f; onFocus(f) } },
                    dim = f.isSubtitle || p?.watched == true, accent = f.isVideo && p?.watched != true,
                    onLong = if (f.isVideo) ({ fileMenu("${source.id}|${f.path}") }) else null) { if (f.isVideo) play(ctx, source, f) }
            }
        }
        Column(Modifier.weight(0.28f).padding(top = 4.dp)) {
            sel?.let { f ->
                // Standbild bzw. Vorschaubild; fehlt beides, nach kurzem Verweilen ein Bild aus der Mitte der Datei holen
                val id = "${source.id}|${f.path}"
                var made by remember(f.path) { mutableIntStateOf(0) }
                val thumb = remember(f.path, made, batch) { LocalProgress.loadImage(ctx, id) }
                LaunchedEffect(f.path) {
                    if (thumb != null || id in PmPreviews.failed) return@LaunchedEffect
                    delay(250)
                    android.util.Log.i("PlayMeThumb", "preview start $id")
                    val ok = PmPreviews.gate.withPermit {
                        if (LocalProgress.image(ctx, id) != null) return@withPermit true
                        withContext(Dispatchers.IO) { runCatching { LocalProgress.makePreview(ctx, id, PmBrowsers.get(ctx, source).url(f.path)) }.getOrDefault(false) }
                    }
                    if (ok) made++ else PmPreviews.failed += id
                }
                val poster = rememberPoster(source, posterCandidates(f, images))
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    val b = thumb ?: poster
                    if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().background(Color.Black, RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop)
                    else MediaIcon(MediaGlyph.PlayFolder, Color.White.copy(alpha = 0.85f), Modifier.size(44.dp))
                }
                Text(f.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                val p = remember(f.path) { LocalProgress.get(ctx, "${source.id}|${f.path}") }
                val subs = files.filter { it.isSubtitle && it.base.startsWith(f.base, ignoreCase = true) }
                Text(listOfNotNull(formatSize(f.size) + " · " + f.ext.uppercase(),
                    if (subs.isNotEmpty()) tr("Untertitel: %d Datei(en)").format(subs.size) else null,
                    p?.takeIf { it.pos > 0 && it.dur > 0 && !it.watched }?.let { tr("noch %d Min").format(((it.dur - it.pos) / 60_000).coerceAtLeast(1)) }).joinToString("\n"),
                    fontSize = 10.sp, color = Color.White.copy(alpha = 0.75f), lineHeight = 15.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- Suche

@Composable
private fun SearchPage(onOpenFolder: (PmSource, String, String?) -> Unit) {
    val ctx = LocalContext.current
    val sources = remember { PmSources.usbCache + PmSources.saved(ctx) }
    LaunchedEffect(Unit) { PmIndex.refresh(ctx, sources) { PmBrowsers.get(ctx, it) } }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<PmIndex.Hit>>(emptyList()) }
    LaunchedEffect(query) { delay(250); hits = withContext(Dispatchers.IO) { PmIndex.search(ctx, sources, query) } }
    val first = rememberFirstFocus()
    PmWindow(tr("Suche"), Icons.Outlined.Search, if (query.length >= 2) tr("%d Treffer").format(hits.size) else "") {
        GlassTextField(query, { query = it }, tr("Film, Interpret, Album oder Ordner"), {}, Modifier.fillMaxWidth().focusRequester(first))
        Spacer(Modifier.height(10.dp))
        val byId = sources.associateBy { it.id }
        val groups = listOf('v' to tr("Filme"), 'a' to tr("Musik"), 'd' to tr("Ordner"))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
            groups.forEach { (k, label) ->
                val list = hits.filter { it.kind == k }
                if (list.isEmpty()) return@forEach
                item(key = "h$k") { Text(label, color = Glass.TextDim, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp)) }
                items(list, key = { "$k${it.sourceId}|${it.path}" }) { h ->
                    val src = byId[h.sourceId] ?: return@items
                    val icon = when (k) { 'v' -> Icons.Outlined.Movie; 'a' -> Icons.Outlined.MusicNote; else -> Icons.Outlined.Folder }
                    val name = if (k == 'd') h.name else h.name.substringBeforeLast('.')
                    ListRow(icon, name, src.name, accent = k != 'd') {
                        val parent = h.path.substringBeforeLast('/', "")
                        when (k) {
                            'v' -> play(ctx, src, PmEntry(h.name, h.path, false, 0, 0))
                            'a' -> onOpenFolder(src, parent, h.path)  // Musik: in den Ordner, dort „Alle abspielen“ oder der Titel
                            else -> onOpenFolder(src, h.path, null)
                        }
                    }
                }
            }
            if (query.length >= 2 && hits.isEmpty()) item { Text(tr("Nichts gefunden. Neue Freigaben werden im Hintergrund eingelesen – kurz warten."),
                color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(6.dp)) }
        }
    }
}

// ---------------------------------------------------------------- Freigabe hinzufügen

@Composable
internal fun AddShareWindow(onDone: (PmSource) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Reiter oben: SMB (Windows/Samba), NFS (Linux/Unraid/NAS), DLNA (Medienserver, findet sich von selbst)
    var kind by remember { mutableStateOf("smb") }
    val found = remember { mutableStateListOf<Pair<String, String>>() }
    DisposableEffect(Unit) {
        val d = SmbDiscovery(ctx) { name, host -> android.os.Handler(android.os.Looper.getMainLooper()).post { if (found.none { it.second == host || it.first == name }) found += name to host } }
        d.start(); onDispose { d.stop() }
    }
    val servers = remember { mutableStateListOf<DlnaServer>() }
    var dlnaSearching by remember { mutableStateOf(false) }
    LaunchedEffect(kind) {
        if (kind != "dlna" || dlnaSearching) return@LaunchedEffect
        dlnaSearching = true
        withContext(Dispatchers.IO) {
            Dlna.discover(ctx, 4000) { srv -> android.os.Handler(android.os.Looper.getMainLooper()).post { if (servers.none { it.control == srv.control }) servers += srv } }
        }
        dlnaSearching = false
    }
    var step by remember { mutableIntStateOf(0) }  // 0 Server, 1 Anmeldung/Adresse, 2 Freigaben
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var nfsPath by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun connect() {
        error = null; busy = true
        scope.launch {
            runCatching {
                if (kind == "nfs") withContext(Dispatchers.IO) { NfsClient.exports(host.trim()) } else Smb.shares(host.trim(), user.trim(), pass, "")
            }
                .onSuccess { shares = it; step = 2 }
                .onFailure { android.util.Log.w("PlayMeSmb", "connect ${host.trim()} failed", it); error = tr("Keine Verbindung: %s").format(it.message ?: it.javaClass.simpleName) }
            busy = false
        }
    }
    fun saveNfs(export: String) {
        val e = export.trim().ifEmpty { return }
        val name = (label.ifBlank { host }).replaceFirstChar { it.uppercase() } + " · " + e.trimEnd('/').substringAfterLast('/').ifBlank { e }
        val src = PmSource("nfs:${host.trim().lowercase()}$e", "nfs", name, host.trim(), e)
        PmSources.add(ctx, src, null)
        onDone(src)
    }
    CenterWindow(440.dp) {
        // Titel mittig über den Reitern
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FrostTitle(tr("Freigabe hinzufügen")) }
        val first = remember(step) { FocusRequester() }
        val userF = remember { FocusRequester() }; val passF = remember { FocusRequester() }; val connectF = remember { FocusRequester() }
        // Reiter wechseln schon beim Darüberfahren (◀ ▶); der Fokus springt dabei nicht weg, erst ▼ geht in die Liste
        LaunchedEffect(step, found.isEmpty()) { delay(60); runCatching { first.requestFocus() } }
        LaunchedEffect(error) { if (error != null) runCatching { connectF.requestFocus() } }
        if (step == 0) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("smb" to "SMB", "nfs" to "NFS", "dlna" to "DLNA").forEach { (k, l) ->
                GlassChip(l, { kind = k; error = null }, selected = kind == k, height = 36.dp, fontSize = 14f,
                    modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) { kind = k; error = null } })
            }
        }
        when {
            kind == "dlna" -> {
                Text(tr("Medienserver gefunden"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    servers.forEachIndexed { i, srv ->
                        GlassRow(srv.name, {
                            val src = PmSource("dlna:" + srv.control, "dlna", srv.name, java.net.URL(srv.location).host, srv.control, root = srv.location)
                            PmSources.add(ctx, src, null)
                            onDone(src)
                        }, if (i == 0) Modifier.focusRequester(first) else Modifier, value = java.net.URL(srv.location).host, icon = Icons.Outlined.Dns)
                    }
                    if (servers.isEmpty()) Text(if (dlnaSearching) tr("Suche …") else tr("Keine Medienserver gefunden."), fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp))
                }
                Text(tr("Wird von selbst gefunden – nichts eintippen"), fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            }
            step == 0 -> {
                Text(tr("Im Netzwerk gefunden"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    found.forEachIndexed { i, (name, h) ->
                        GlassRow(name.uppercase(), { label = name; host = h; if (kind == "nfs") connect() else step = 1 },
                            if (i == 0) Modifier.focusRequester(first) else Modifier, value = h, icon = Icons.Outlined.Dns)
                    }
                    if (found.isEmpty()) Text(tr("Suche …"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp))
                    GlassRow(tr("Adresse von Hand eingeben …"), { label = ""; host = ""; step = 1 }, if (found.isEmpty()) Modifier.focusRequester(first) else Modifier, icon = Icons.Outlined.Edit)
                }
                Text(if (kind == "nfs") tr("Linux · Unraid · NAS – ohne Passwort") else tr("Windows · Samba · Benutzer und Passwort"),
                    fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            }
            step == 1 && kind == "nfs" -> {
                Text(tr("NFS-Server und Freigabe-Pfad"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(host, { host = it }, tr("Adresse, z. B. 192.168.1.10"), { runCatching { userF.requestFocus() } }, Modifier.fillMaxWidth().focusRequester(first))
                    GlassTextField(nfsPath, { nfsPath = it }, tr("Pfad, z. B. /mnt/user/Medien – leer: Liste holen"), { runCatching { connectF.requestFocus() } }, Modifier.fillMaxWidth().focusRequester(userF))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(if (busy) tr("Verbinde …") else tr("Verbinden"), {
                            if (!busy && host.isNotBlank()) { if (nfsPath.isNotBlank()) saveNfs(nfsPath) else connect() }
                        }, Modifier.focusRequester(connectF), primary = true)
                        GlassButton(tr("Zurück"), { step = 0; error = null })
                    }
                }
            }
            step == 1 -> {
                Text(tr("Anmeldung – für Gastzugang leer lassen"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // OK auf der Tastatur: weiter zum nächsten Feld, erst beim Passwort verbinden
                    val hostMod = Modifier.fillMaxWidth()
                    GlassTextField(host, { host = it }, tr("Adresse, z. B. 192.168.1.10"), { runCatching { userF.requestFocus() } },
                        if (host.isEmpty()) hostMod.focusRequester(first) else hostMod)
                    GlassTextField(user, { user = it }, tr("Benutzer"), { runCatching { passF.requestFocus() } },
                        Modifier.fillMaxWidth().focusRequester(userF).let { if (host.isNotEmpty()) it.focusRequester(first) else it })
                    GlassTextField(pass, { pass = it }, tr("Passwort"), { if (!busy && host.isNotBlank()) connect() else runCatching { connectF.requestFocus() } },
                        Modifier.fillMaxWidth().focusRequester(passF), password = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(if (busy) tr("Verbinde …") else tr("Verbinden"), { if (!busy && host.isNotBlank()) connect() }, Modifier.focusRequester(connectF), primary = true)
                        GlassButton(tr("Zurück"), { step = 0; error = null })
                    }
                }
                Text(tr("Passwörter werden verschlüsselt auf dem Gerät gespeichert."), fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            }
            else -> {
                Text(tr("Freigabe wählen"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp))
                LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shares.orEmpty()) { sh ->
                        GlassRow(sh, {
                            if (kind == "nfs") { saveNfs(sh); return@GlassRow }
                            val name = (label.ifBlank { host }).replaceFirstChar { it.uppercase() } + " · " + sh
                            // Freigabe speichern und gleich öffnen
                            val src = PmSource("smb:${host.trim().lowercase()}/$sh", "smb", name, host.trim(), sh, user.trim())
                            PmSources.add(ctx, src, pass.ifEmpty { null })
                            onDone(src)
                        }, if (sh == shares!!.first()) Modifier.focusRequester(first) else Modifier, icon = Icons.Outlined.FolderOpen)
                    }
                }
                if (shares.isNullOrEmpty()) Text(if (kind == "nfs") tr("Keine NFS-Freigaben gefunden – ist NFS auf dem Server eingeschaltet?") else tr("Keine Freigaben gefunden."),
                    fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
            }
        }
        if (busy && step == 0) Text(tr("Verbinde …"), fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        error?.let { Text(it, fontSize = 11.sp, color = Color(0xFFFF9A8A), modifier = Modifier.padding(start = 4.dp, top = 10.dp)) }
    }
}

// ---------------------------------------------------------------- Seitenfenster (Quellen)

/**
 * Links mittig ein Knopf wie in den Mediatheken. Mit ◀ öffnet sich daraus das Fenster mit allen Quellen:
 * Startseite, eingesteckte Laufwerke, Netzwerkfreigaben und „Freigabe hinzufügen“. ▶ oder Zurück schließen es.
 */
@Composable
internal fun PmSideMenu(sources: List<PmSource>, current: String?, open: Boolean, canOpen: () -> Boolean, onOpenChange: (Boolean) -> Unit,
                        onHome: () -> Unit, onPick: (PmSource) -> Unit, onAdd: () -> Unit, onSearch: () -> Unit = {}, onRemove: (PmSource) -> Unit = {}, onInfo: () -> Unit = {}) {
    val first = remember { FocusRequester() }
    val btn = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var wasOpen by remember { mutableStateOf(false) }
    val passing = remember { booleanArrayOf(false) }
    LaunchedEffect(open) {
        if (open) { wasOpen = true; delay(40); runCatching { first.requestFocus() } }
        else if (wasOpen) {
            // Geschlossen: über den Knopf zurück in den Inhalt rechts daneben
            wasOpen = false; delay(40)
            if (PmLast.req?.let { runCatching { it.requestFocus() }.isSuccess } != true) {
                // Nur durchreichen – dabei das Fenster nicht gleich wieder öffnen
                passing[0] = true
                runCatching { btn.requestFocus(); focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }
                passing[0] = false
            }
        }
    }
    if (!open) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        Box(Modifier.fillMaxHeight().width(56.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(44.dp).focusRequester(btn).glassFocus(focused, RoundedCornerShape(14.dp))
                // ◀ bis an den Rand bleibt auf dem Häuschen stehen; erst OK öffnet das Fenster
                .focusProperties { canFocus = focused || canOpen() || !wasOpen || passing[0] }
                .clickable(interactionSource = interaction, indication = null) { onOpenChange(true) },
                contentAlignment = Alignment.Center) {
                MediaIcon(MediaGlyph.Home, if (focused) MediaUi.FocusText else Color.White, Modifier.size(24.dp))
            }
        }
        return
    }
    // Graphit-Glas wie in den Mediatheken (gut lesbar über Kacheln und Bildern)
    CompositionLocalProvider(LocalPlainGlass provides true) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        Column(Modifier.padding(start = 14.dp, top = 18.dp, bottom = 18.dp).fillMaxHeight().width(272.dp)
            .background(Color(0xFF0E171E).copy(alpha = 0.88f), RoundedCornerShape(24.dp)).frosted(RoundedCornerShape(24.dp)).trapFocusExceptRight()
            .onPreviewKeyEvent { e ->
                if ((e.key == Key.DirectionRight || e.key == Key.Back) && e.type == KeyEventType.KeyUp) { onOpenChange(false); true }
                else e.key == Key.DirectionRight || e.key == Key.Back
            }
            .padding(horizontal = 12.dp, vertical = 14.dp)) {
            // Titel mittig, daneben ein kleiner runder Info-Knopf
            FrostTitle(tr("Play Me"), center = true, trailing = {
                val infoI = remember { MutableInteractionSource() }
                val infoF by infoI.collectIsFocusedAsState()
                Box(Modifier.padding(start = 10.dp).size(30.dp).clip(CircleShape).background(if (infoF) Color.White else Color.White.copy(alpha = 0.18f))
                    .clickable(interactionSource = infoI, indication = null) { onInfo() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Info, null, tint = if (infoF) Color(0xFF111111) else Color.White, modifier = Modifier.size(18.dp))
                }
            })
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 2.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                GlassRow(tr("Suche"), onSearch, leading = { GlyphBox(MediaGlyph.Search) })
                GlassRow(tr("Startseite"), onHome, if (current == null) Modifier.focusRequester(first) else Modifier, leading = { GlyphBox(MediaGlyph.Home) })
                if (sources.isNotEmpty()) Text(tr("Quellen"), color = Glass.TextDim, fontSize = Glass.RowValue, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
                sources.forEach { s ->
                    // Langer Druck (1 s) auf eine gespeicherte Freigabe: kleines Fenster zum Entfernen (USB lässt sich nicht entfernen)
                    GlassRow(s.name, { onPick(s) }, if (s.id == current) Modifier.focusRequester(first) else Modifier,
                        onLongClick = if (s.isUsb && !s.isOffline) null else ({ onRemove(s) }),
                        leading = { GlyphBox(if (s.isUsb) MediaGlyph.Usb else MediaGlyph.Server) },
                        subtitle = if (s.isOffline) "USB · " + tr("nicht angeschlossen") else if (s.isUsb) listOfNotNull("USB", s.domain.ifBlank { null }?.let { tr("%s frei").format(it) }).joinToString(" · ") else s.address)
                }
                Box(Modifier.padding(vertical = 4.dp, horizontal = 8.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.16f)))
                GlassRow(tr("Freigabe hinzufügen"), onAdd, leading = { GlyphBox(MediaGlyph.Plus) }, subtitle = "SMB · NFS · DLNA")
            }
        }
    }
    }
}

// ---------------------------------------------------------------- Weiterschauen: langes OK

/** Fenster rechts wie in den Mediatheken: weiterspielen, von vorn, als gesehen markieren, aus der Liste nehmen. */
@Composable
internal fun ContinueMenu(id: String, onClose: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    // Menü für „Weiterschauen“ und für Filmdateien beim Durchsuchen (langer Druck)
    val e = remember(id) { LocalProgress.get(ctx, id) }
    val srcId = id.substringBefore('|'); val path = id.substringAfter('|')
    val src = remember(srcId) { (PmSources.usbCache + PmSources.saved(ctx)).firstOrNull { it.id == srcId } }
    val name = path.substringAfterLast('/').substringBeforeLast('.')
    val started = e != null && !e.watched && e.pos > 0
    val left = if (e != null && e.dur > 0) ((e.dur - e.pos) / 60_000).coerceAtLeast(1) else null
    val hasYoutube = remember { youtubeApp(ctx) != null || YoutubeForTests.on }
    val guess = remember(path) { titleFromPath(path) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    val okDown = remember { booleanArrayOf(false) }
    fun entry() = PmEntry(path.substringAfterLast('/'), path, false, 0, 0)
    CompositionLocalProvider(LocalPlainGlass provides true) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .onPreviewKeyEvent { k ->
                val ok = k.key == Key.DirectionCenter || k.key == Key.Enter || k.key == Key.NumPadEnter
                when {
                    // Das Loslassen von OK nach dem langen Druck gehört noch zur Kachel
                    ok && k.type == KeyEventType.KeyDown -> { if (k.nativeKeyEvent.repeatCount == 0) okDown[0] = true; !okDown[0] }
                    ok && k.type == KeyEventType.KeyUp && !okDown[0] -> true
                    k.key == Key.Back -> { if (k.type == KeyEventType.KeyUp) onClose(); true }
                    else -> false
                }
            },
    ) {
        Column(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 18.dp, bottom = 18.dp).fillMaxHeight().width(258.dp)
            .background(Color(0xFF0E171E).copy(alpha = 0.88f), RoundedCornerShape(24.dp)).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(horizontal = 12.dp, vertical = 14.dp)) {
            FrostTitle(name)
            Text(listOfNotNull(src?.name ?: tr("nicht verbunden"), if (started && left != null) tr("noch %d Min").format(left) else if (e?.watched == true) tr("Gesehen") else null).joinToString(" · "),
                color = Glass.TextDim, fontSize = Glass.RowValue, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)) {
                if (started) GlassRow(tr("Weiterschauen"), { onClose(); if (src != null) play(ctx, src, entry()) }, Modifier.focusRequester(first),
                    icon = Icons.Outlined.PlayArrow, value = left?.let { tr("noch %d Min").format(it) }, enabled = src != null)
                GlassRow(tr("Von vorn abspielen"), { onClose(); if (src != null) play(ctx, src, entry(), fromStart = true) },
                    if (started) Modifier else Modifier.focusRequester(first), icon = Icons.Outlined.Replay, enabled = src != null)
                if (hasYoutube) GlassRow(tr("Trailer · YouTube"), { onClose(); openYoutubeTrailer(ctx, guess.first, guess.second?.toString()) },
                    icon = Icons.Outlined.Theaters)
                if (e?.watched == true) GlassRow(tr("Als ungesehen markieren"), { LocalProgress.setWatched(ctx, id, false); onChanged(); onClose() }, icon = Icons.Outlined.RemoveCircleOutline)
                else GlassRow(tr("Als gesehen markieren"), { LocalProgress.setWatched(ctx, id, true); onChanged(); onClose() }, icon = Icons.Outlined.CheckCircle)
                if (started) GlassRow(tr("Aus Weiterschauen entfernen"), { LocalProgress.remove(ctx, id); onChanged(); onClose() }, icon = Icons.Outlined.RemoveCircleOutline)
            }
        }
    }
    }
}

/**
 * Titel (und Jahr) aus Ordner- und Dateinamen raten – für die Trailer-Suche.
 * „Dune Part Two (2024)/Dune.Part.Two.mkv“ → Dune Part Two, 2024; „1670/1670.S01E01.Die.Versammlung.mkv“ → 1670.
 */
internal fun titleFromPath(path: String): Pair<String, Int?> {
    val parts = path.split('/').filter { it.isNotEmpty() }
    val file = parts.lastOrNull()?.substringBeforeLast('.') ?: ""
    val folder = parts.getOrNull(parts.size - 2)
    fun clean(t: String) = t.replace('.', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
    val yearRe = Regex("[\\(\\[ .]((19|20)\\d{2})[\\)\\] .]?")
    // Serie: alles vor SxxEyy; fehlt es, der Ordner (ohne „Staffel 1“ o. Ä.)
    Regex("(?i)[ ._-]*S\\d{1,2}E\\d{1,3}").find(file)?.let { m ->
        val name = clean(file.substring(0, m.range.first)).ifBlank { clean(parts.getOrNull(0) ?: "") }
        return name to null
    }
    folder?.let { f -> yearRe.find("$f ")?.let { m -> return clean(f.substring(0, m.range.first)) to m.groupValues[1].toInt() } }
    val f = "$file "
    yearRe.find(f)?.let { m -> if (m.range.first > 0) return clean(f.substring(0, m.range.first)) to m.groupValues[1].toInt() }
    // ohne Jahr: vor den üblichen Angaben zu Auflösung und Quelle abschneiden
    val cut = Regex("(?i)[ ._-](2160p|1080p|720p|4k|uhd|bluray|blu-ray|web-?dl|webrip|hdtv|german|english|x264|x265|h264|h265|hevc|remux)").find(file)?.range?.first ?: file.length
    return clean(file.substring(0, cut)) to null
}

/** „1670/1670.S01E01.Die.Versammlung.GERMAN.mkv“ → „S01E01 · Die Versammlung“ (null, wenn es keine Folge ist). */
internal fun episodeFromPath(path: String): String? {
    val file = path.substringAfterLast('/').substringBeforeLast('.')
    val m = Regex("(?i)S(\\d{1,2})E(\\d{1,3})").find(file) ?: return null
    val rest = file.substring(m.range.last + 1)
    val cut = Regex("(?i)[ ._-](2160p|1080p|720p|4k|uhd|bluray|web-?dl|webrip|hdtv|german|english|x264|x265|h264|h265|hevc|remux|dl)\\b").find(rest)?.range?.first ?: rest.length
    val name = rest.substring(0, cut).replace('.', ' ').replace('_', ' ').trim(' ', '-')
    val code = "S%02dE%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt())
    return if (name.isBlank()) code else "$code · $name"
}

/** Eigenes Symbol (weißer Umriss, oranger Akzent) im selben Kästchen wie die Symbole der Glas-Zeilen. */
@Composable
private fun GlyphBox(g: MediaGlyph) {
    val c = androidx.tv.material3.LocalContentColor.current
    Box(Modifier.size(Glass.IconBox).clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        MediaIcon(g, c, Modifier.size(Glass.IconSize))
    }
}

/** Der Amoenus Launcher meldet hier seine Sprache (beim Start und bei jeder Änderung). */
class PmLanguageReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val l = i.getStringExtra(PlayMeActivity.EXTRA_LANG) ?: return
        c.getSharedPreferences("playme", Context.MODE_PRIVATE).edit().putString("amoenus_lang", l).apply()
    }
}
