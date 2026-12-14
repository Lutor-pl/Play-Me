// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * Eingebauter Plex-Player im Amoenus-Glasdesign: spielt Filme und Folgen direkt vom eigenen Server.
 * Immer zuerst das Original (Direct Play) – auch unterwegs. Stockt es, schlägt der Player eine
 * Umwandlung vor (nie automatisch). Meldet den Fortschritt an Plex, damit Weiterschauen überall stimmt.
 */
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_KEY = "rating_key"
        private const val EXTRA_START = "start_ms"
        private const val EXTRA_TO_DETAIL = "to_detail"
        private const val EXTRA_URL = "local_url"
        private const val EXTRA_TITLE = "local_title"
        private const val EXTRA_SUB = "local_sub"
        /** Datei abspielen (Play Me): Adresse, Titel, Kennung für Weiterschauen; startMs -1 = dort weiter, wo man war. */
        fun startLocal(context: Context, url: String, title: String, id: String, startMs: Long = -1, subtitle: String? = null) {
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(EXTRA_KEY, id).putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title).putExtra(EXTRA_SUB, subtitle).putExtra(EXTRA_START, startMs).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        /**
         * Startposition: -1 = dort weiter, wo man aufgehört hat; 0 = von vorne.
         * toDetail: nach Zurück/Stopp die Detailseite des Titels in den Mediatheken öffnen (Start aus dem Launcher).
         */
        fun start(context: Context, ratingKey: String, startMs: Long = -1, toDetail: Boolean = false) {
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(EXTRA_KEY, ratingKey).putExtra(EXTRA_START, startMs)
                .putExtra(EXTRA_TO_DETAIL, toDetail).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private lateinit var plex: PlexEngine
    private val images by lazy { PlexImages(this, PlexLibrary(plex)) }
    private val session = mutableStateOf<PlaybackSession?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MediaProcess.enter(); MediaProcess.players++
        Profiles.init(this)
        I18n.init(this)
        plex = PlexEngine(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val key = intent.getStringExtra(EXTRA_KEY) ?: return finish()
        val start = intent.getLongExtra(EXTRA_START, -1)
        // Fenster im Player immer dunkles Graphit: die Mattglas-Aufnahme stammt von der Mediatheken-Seite und passt nicht
        // zum laufenden Film (helle Serienbilder machen die Schrift unlesbar)
        setContent { FigtreeText { PlayerScreen(key, start) } }
        // Erst nach setContent: vorher gibt es noch kein Fenster-Layout
        runCatching { hideSystemBars() }
    }

    /**
     * Player bewusst verlassen (Zurück, Stopp, Ende): Kam man aus dem Launcher, geht es zur Detailseite des
     * Films bzw. der Serie in den Mediatheken – nicht zurück in den Launcher. (Home-Taste führt weiter zum Launcher.)
     */
    private fun leave() {
        val item = session.value?.info?.item
        if (intent.getBooleanExtra(EXTRA_TO_DETAIL, false) && item != null) {
            val show = item.grandparentRatingKey
            val (key, type) = if (item.isEpisode && show != null) show to "show" else (item.ratingKey ?: "") to (item.type ?: "movie")
            if (key.isNotEmpty()) MediaActivity.openDetail(this, key, type, if (item.isEpisode) item.ratingKey else null)
        }
        finish()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
        else window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    /** Verlassen (Home, anderes Programm, Bildschirm aus): Fortschritt melden und Player schließen. */
    override fun onStop() {
        super.onStop()
        session.value?.finish(this)
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        session.value?.finish(this)
        super.onDestroy()
        MediaProcess.players = (MediaProcess.players - 1).coerceAtLeast(0); MediaProcess.leave()
    }

    // ------------------------------------------------------------------------------------------

    /** Hält Engine, Stream-Art, Bildformat und Fortschritt einer Wiedergabe zusammen. */
    inner class PlaybackSession(val info: PlexPlayback, var engine: VideoEngine, engineName: String, val reason: String, viaServer: Boolean = false) {
        var engineName by mutableStateOf(engineName)
        /** 0 = Original (Direct Play), sonst kbit/s des umgewandelten Streams. */
        var kbps by mutableIntStateOf(if (info.local) 0 else if (viaServer) PlayerSettings.SERVER_KBPS else initialQuality())
        var transcodeSession: String? = null
        /** Beim umgewandelten Stream beginnt die Zeit des Players bei diesem Versatz. */
        var baseMs = 0L
        var finished = false
        var lastReported = -1L
        var frame: VideoFrame? = null
        var fit by mutableStateOf(VideoFit.Original)
        var zoom by mutableFloatStateOf(1f)
        var zoomX by mutableFloatStateOf(1f)
        var zoomY by mutableFloatStateOf(1f)
        /** Bildformat und Bild gelten für die ganze Serie (Plex) bzw. den Ordner (Play Me). */
        val memKey = PlayerSettings.memoryKey(info)
        var picture by mutableStateOf(PictureAdjust())
        var audioDelay by mutableIntStateOf(0)
        /** Wann zuletzt geladen/gesprungen wurde – Puffern direkt danach zählt nicht als Stocken. */
        var settleAt = System.currentTimeMillis()

        init {
            val t = PlayerSettings.titleFit(this@PlayerActivity, memKey)
            fit = t.fit; zoom = t.zoom; zoomX = t.zoomX; zoomY = t.zoomY
            picture = PlayerSettings.titlePicture(this@PlayerActivity, memKey)
            audioDelay = PlayerSettings.titleAudioDelay(this@PlayerActivity, memKey)
            applyPicture()
        }

        /** Bild an den Player geben (auch nach einem Player-Wechsel). */
        fun applyPicture() {
            if (engine.supportsPicture) engine.setPicture(picture)
            if (engine.supportsAudioDelay) engine.setAudioDelay(audioDelay)
        }
        fun changeAudioDelay(ms: Int) {
            audioDelay = ms
            if (engine.supportsAudioDelay) engine.setAudioDelay(ms)
            PlayerSettings.setTitleAudioDelay(this@PlayerActivity, memKey, ms)
        }
        fun changePicture(p: PictureAdjust) {
            picture = p
            applyPicture()
            PlayerSettings.setTitlePicture(this@PlayerActivity, memKey, p)
        }

        fun position(): Long = baseMs + engine.positionMs
        fun duration(): Long = info.duration.takeIf { it > 0 } ?: (baseMs + engine.durationMs)

        fun startAt(ms: Long) {
            settleAt = System.currentTimeMillis()
            val old = transcodeSession
            if (old != null) CoroutineScope(Dispatchers.IO).launch { plex.stopTranscode(old) }
            if (kbps == 0) {
                transcodeSession = null; baseMs = 0
                engine.load(plex.directUrl(info), ms)
            } else {
                val s = UUID.randomUUID().toString()
                transcodeSession = s; baseMs = ms
                engine.load(plex.hlsUrl(info, ms, kbps, s, PlayerSettings.directStream(this@PlayerActivity)), 0)
            }
        }

        /** Springen: im Original sofort, beim umgewandelten Stream neu ab der Stelle anfordern. */
        fun seek(ms: Long) {
            settleAt = System.currentTimeMillis()
            val t = ms.coerceIn(0, (duration() - 2000).coerceAtLeast(0))
            if (transcodeSession == null) engine.seekTo(t) else startAt(t)
        }

        fun applyFit() {
            frame?.let { it.fit = fit; it.zoom = zoom; it.zoomX = zoomX; it.zoomY = zoomY }
            PlayerSettings.setTitleFit(this@PlayerActivity, memKey, fit, zoom, zoomX, zoomY)
        }

        fun report(state: String) {
            val t = position()
            if (state == "playing" && t == lastReported) return
            lastReported = t
            CoroutineScope(Dispatchers.IO).launch { plex.reportTimeline(info, state, t) }
        }

        fun finish(context: Context) {
            if (finished) return
            finished = true
            val t = position(); val d = duration()
            val ts = transcodeSession
            // Datei: Stelle merken und das gerade sichtbare Bild für „Weiterschauen“ festhalten
            if (info.local) {
                val id = info.item.ratingKey!!.removePrefix("local:")
                LocalProgress.save(context, id, t, d)
                // Standbild aus der Datei holen (ein Bildschirmabgriff ist bei Videochip-Wiedergabe schwarz)
                LocalProgress.frameFromFile(context.applicationContext, id, info.partKey, t)
            }
            engine.release()
            // Eigener Verlauf für „Für dich“ (wie weit geschaut – auch abgebrochene Titel zählen)
            if (d > 0 && info.item.type != "clip") WatchHistory.record(context, info.item, t.toFloat() / d)
            MediaProcess.track(CoroutineScope(Dispatchers.IO).launch {
                plex.reportTimeline(info, "stopped", t)
                if (d > 0 && t >= d * 0.9) plex.scrobble(info)
                ts?.let { plex.stopTranscode(it) }
            })
            PlayerSettings.markPlexDirty(context)
        }
    }

    /**
     * Startqualität nach „Video und Audio“: Original, außer Direct Play ist aus (dann umwandeln) oder unterwegs ist
     * eine Höchstqualität gewählt. „Direct Play erzwingen“ gewinnt immer.
     */
    private fun initialQuality(): Int {
        if (PlayerSettings.forceDirectPlay(this)) return 0
        // Immer zuerst Original; die Qualität wählt man beim laufenden Film in der Bedienleiste
        return if (!PlayerSettings.directPlay(this)) 20000 else 0
    }

    private fun createEngine(name: String, hwVideo: Boolean = true, xvid: Boolean = false, avi: Boolean = false,
                             mode: String = PlayerSettings.XVID_MEDIA3): Pair<VideoEngine, String> {
        if (name == PlayerSettings.ENGINE_MPV && PlayerSettings.mpvSupported) {
            runCatching { return MpvEngine(this, PlayerSettings.passthrough(this), hwVideo, xvid) to PlayerSettings.ENGINE_MPV }
        }
        // Eigener AVI-Leser (Farbraum, ggf. Zeitkorrektur) nur bei Xvid/AVI und nicht bei „ohne Korrektur“
        val own = xvid && avi && mode != PlayerSettings.XVID_MEDIA3_RAW
        // Umsortieren der Zeiten nur noch bei „fester Takt“: bei „wie Plex“ verzögerte es das Bild um ~0,4 s (Ton asynchron)
        val reorder = own && mode == PlayerSettings.XVID_MEDIA3_CLOCK
        // Takt, Reparatur und Software-Decoder gelten für jedes Bildmaterial
        val clock = mode == PlayerSettings.XVID_MEDIA3_CLOCK
        val repair = mode == PlayerSettings.XVID_MEDIA3 || mode == PlayerSettings.XVID_MEDIA3_CHIP || mode == PlayerSettings.XVID_MEDIA3_SOFT
        val soft = mode == PlayerSettings.XVID_MEDIA3_SOFT
        val match = mode == PlayerSettings.XVID_MEDIA3_MATCH
        return Media3Engine(this, PlayerSettings.audioOutput(this), own, csd = false, clock = clock, logVideo = true, repair = repair,
            reorder = reorder, preferSoftware = soft, match = match,
            // „Chip mit Android-Player“: nur der Chip, kein Ausweichen auf den Software-Decoder
            decoderFallback = mode != PlayerSettings.XVID_MEDIA3_CHIP) to PlayerSettings.ENGINE_MEDIA3
    }

    // ------------------------------------------------------------------------------------------ Oberfläche

    @Composable
    private fun PlayerScreen(firstKey: String, firstStart: Long) {
        var loadError by remember { mutableStateOf<String?>(null) }
        var s by session
        /** Gerade gespielte Folge bzw. Film und Startposition (wechselt bei „Nächste Folge“). */
        var request by remember { mutableStateOf(firstKey to firstStart) }
        var loadNonce by remember { mutableIntStateOf(0) }
        var viewKey by remember { mutableIntStateOf(0) }

        LaunchedEffect(request, loadNonce) {
            val (key, start) = request
            loadError = null
            val url = intent.getStringExtra(EXTRA_URL)
            val info = if (url != null) localPlayback(url, intent.getStringExtra(EXTRA_TITLE) ?: key, key,
                LocalProgress.position(this@PlayerActivity, key), intent.getStringExtra(EXTRA_SUB)) else plex.playback(key)
            if (info == null) { loadError = tr("Der Plex-Server antwortet nicht."); return@LaunchedEffect }
            val choice = EngineChooser.choose(this@PlayerActivity, info)
            val (engine, name) = createEngine(choice.engine, choice.hwVideo, EngineChooser.softwareVideo(info), EngineChooser.isAvi(info),
                PlayerSettings.decoderFor(this@PlayerActivity, info))
            TestLog.i { "Wiedergabe: ${info.item.title} | Container=${info.container} Video=${info.videoCodec} Ton=${info.audioCodec} " +
                "| Player=$name (${choice.reason}) Decoder=${PlayerSettings.decoderFor(this@PlayerActivity, info)} Chip=${choice.hwVideo}" }
            val ps = PlaybackSession(info, engine, name, choice.reason, choice.viaServer)
            s = ps
            viewKey++
            val resume = info.viewOffset.takeIf { info.duration == 0L || it < info.duration - 30_000 } ?: 0L
            ps.startAt(if (start >= 0) start else resume)
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val cur = s
            if (cur != null && !cur.finished) {
                key(viewKey) {
                    AndroidView(factory = { ctx ->
                        VideoFrame(ctx, cur.engine.createSurface(ctx), cur.engine.createOverlay(ctx)).also { f ->
                            cur.frame = f; f.fit = cur.fit; f.zoom = cur.zoom; f.zoomX = cur.zoomX; f.zoomY = cur.zoomY
                        }
                    }, modifier = Modifier.fillMaxSize())
                }
                key(cur) {
                    Controls(cur,
                        switchEngine = { name ->
                            val pos = cur.position()
                            cur.engine.release()
                            val (e, n) = createEngine(name, EngineChooser.mpvHwVideo(this@PlayerActivity, cur.info), EngineChooser.softwareVideo(cur.info), EngineChooser.isAvi(cur.info),
                                PlayerSettings.decoderFor(this@PlayerActivity, cur.info))
                            cur.engine = e; cur.engineName = n
                            cur.applyPicture()
                            viewKey++
                            cur.startAt(pos)
                        },
                        playNext = { next ->
                            cur.finish(this@PlayerActivity)
                            s = null
                            request = next to 0L
                        },
                        reload = {
                            // Neu starten an derselben Stelle (Player und Stream werden neu gewählt)
                            val pos = cur.position()
                            val key = request.first
                            cur.finish(this@PlayerActivity)
                            s = null
                            // Zähler: auch bei gleicher Position neu laden (vorher hing der Ladekreis nach einem Fehler)
                            request = key to pos; loadNonce++
                        },
                        exit = { leave() })
                }
            } else if (loadError == null) {
                MediaSpinner(Modifier.align(Alignment.Center))
            }
            loadError?.let { ErrorBox(it) { leave() } }
        }
    }

    private enum class Menu { None, Settings, Audio, Subtitles, Quality, Format, Picture, Sync, Engine, DecoderInfo, BarIcons }
    /** Symbol in der Leiste, über dem ein Menü aufgeht (rechte Kante bündig). */
    private enum class Anchor { Subtitles, Audio, Settings }

    /** Bild-Regler nur, wenn der Decoder es kann – und nicht bei 4K mit mpv: dort müsste jedes Bild umkopiert werden, das stockt. */
    private fun pictureOk(s: PlaybackSession) = s.engine.supportsPicture && (s.info.media.width ?: 0) <= 1920


    @Composable
    private fun Controls(s: PlaybackSession, switchEngine: (String) -> Unit, playNext: (String) -> Unit, reload: () -> Unit, exit: () -> Unit) {
        val ctx = this@PlayerActivity
        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(s.duration()) }
        var playing by remember { mutableStateOf(true) }
        var buffering by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }
        var osd by remember { mutableStateOf(true) }
        var menu by remember { mutableStateOf(Menu.None) }
        /** Darunterliegende Ebenen (rutschen nach hinten), oberste = [menu]. */
        val menuBack = remember { androidx.compose.runtime.mutableStateListOf<Menu>() }
        var anchor by remember { mutableStateOf(Anchor.Settings) }
        /** Rechte Kante und Oberkante jedes Leisten-Symbols (Pixel im Fenster) – daran richten sich die Fenster aus. */
        val anchorPos = remember { androidx.compose.runtime.mutableStateMapOf<Anchor, androidx.compose.ui.geometry.Offset>() }
        fun openMenu(m: Menu, a: Anchor) { menuBack.clear(); anchor = a; menu = m }
        fun openSub(m: Menu) { menuBack.add(menu); menu = m }
        fun closeSub() { if (menuBack.isNotEmpty()) menu = menuBack.removeAt(menuBack.lastIndex) else menu = Menu.None }
        /** Play/Pause-Zeichen in der Bildmitte (2 s). */
        var playFlash by remember { mutableStateOf<Boolean?>(null) }
        var playFlashStamp by remember { mutableLongStateOf(0L) }
        var menuRoot by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        var touched by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var seekTarget by remember { mutableStateOf<Long?>(null) }
        var seekStamp by remember { mutableLongStateOf(0L) }
        var autoSwitched by remember { mutableStateOf(false) }
        var tracksApplied by remember { mutableStateOf(false) }
        // Stocken erkennen → Vorschlag „Umwandeln?“
        var stalls by remember { mutableIntStateOf(0) }
        var stallSince by remember { mutableLongStateOf(0L) }
        var suggestQuality by remember { mutableStateOf<Int?>(null) }
        var suggestionDeclined by remember { mutableStateOf(false) }
        // Nächste Folge
        var next by remember { mutableStateOf<PlexMediaItem?>(null) }
        var nextLoaded by remember { mutableStateOf(false) }
        var nextDismissed by remember { mutableStateOf(false) }
        var countdown by remember { mutableIntStateOf(10) }
        var rememberEngine by remember { mutableStateOf(PlayerSettings.titleEngine(ctx, s.info.titleKey) != null) }
        val rootFocus = remember { FocusRequester() }
        val playFocus = remember { FocusRequester() }
        /** Kapitel-Kacheln unter der Bedienleiste (▼ öffnet, ▲ schließt). */
        var chaptersOpen by remember { mutableStateOf(false) }
        LaunchedEffect(osd) { if (!osd) chaptersOpen = false }
        // Dateien (Play Me): eigene Kapitel der Datei, sonst 10 gleich lange Abschnitte; Bilder werden beim ersten Öffnen geholt
        val localId = remember(s) { if (s.info.local) s.info.item.ratingKey!!.removePrefix("local:") else null }
        var localChapters by remember(s) { mutableStateOf<List<PlexChapter>>(emptyList()) }
        LaunchedEffect(s, duration > 0) {
            if (localId != null && duration > 0 && localChapters.isEmpty()) localChapters = LocalProgress.chapters(ctx, localId, s.engine.chapterList(), duration)
        }
        LaunchedEffect(chaptersOpen, localChapters.isNotEmpty()) {
            if (!chaptersOpen || localId == null || localChapters.isEmpty()) return@LaunchedEffect
            // Über die Netzwerkfreigabe nicht gleichzeitig zum Film Bilder lesen – das bremst den Film aus (nur USB)
            if (s.info.partKey.startsWith("http")) return@LaunchedEffect
            withContext(Dispatchers.IO) {
                LocalProgress.makeChapterThumbs(ctx.applicationContext, localId, s.info.partKey, localChapters) { i, path ->
                    runOnUiThread { localChapters = localChapters.map { if (it.index == i) it.copy(thumb = path) else it } }
                }
            }
        }
        // Ohne eigene Kapitel: wie bei Play Me in 10 gleich lange Abschnitte teilen (ohne Vorschaubilder)
        val evenChapters = remember(duration) {
            if (duration <= 0) emptyList() else List(10) { i -> PlexChapter(i, null, duration * i / 10, duration * (i + 1) / 10, null) }
        }
        val chapters = if (localId != null) localChapters else s.info.chapters.takeIf { it.size > 1 } ?: evenChapters
        // Bandbreite: was gerade vom Server ankommt (1× pro Sekunde)
        val bwHistory = remember { androidx.compose.runtime.mutableStateListOf<Float>() }
        var bwNow by remember { mutableStateOf<Long?>(null) }
        var bwStream by remember { mutableStateOf<Long?>(null) }
        var bwBuffer by remember { mutableStateOf<Float?>(null) }
        var bwOpen by remember { mutableStateOf(PlayerSettings.bandwidthOpen(ctx)) }
        var autoplay by remember { mutableStateOf(PlayerSettings.autoplay(ctx)) }
        var testOverlay by remember { mutableStateOf(PlayerSettings.testOverlay(ctx)) }
        var barIcons by remember { mutableStateOf(PlayerSettings.barIcons(ctx)) }
        val toggleBw = { bwOpen = !bwOpen; PlayerSettings.setBandwidthOpen(ctx, bwOpen); TestLog.i { "Datenfluss ${if (bwOpen) "an" else "aus"}" } }
        val toggleTest = { testOverlay = !testOverlay; PlayerSettings.setTestOverlay(ctx, testOverlay); TestLog.i { "Testanzeige ${if (testOverlay) "an" else "aus"}" } }
        val bwLocal = remember { plex.serverIsLocal }
        // Das Datenfluss-Fenster bleibt stehen, auch wenn die Leiste verschwindet – nur die Kachel schließt es wieder
        LaunchedEffect(s) {
            // Gemessen wird, was dieser Prozess wirklich aus dem Netz empfängt – unabhängig vom Player
            // (Media3 meldet bei Direct Play nichts, weil der Film ein einziger Download ohne Ende ist).
            val uid = android.os.Process.myUid()
            var lastRx = android.net.TrafficStats.getUidRxBytes(uid)
            var lastAt = android.os.SystemClock.elapsedRealtime()
            while (true) {
                delay(1000)
                val e = s.engine
                val rx = android.net.TrafficStats.getUidRxBytes(uid)
                val at = android.os.SystemClock.elapsedRealtime()
                val measured = if (rx >= 0 && lastRx >= 0 && at > lastAt) (rx - lastRx).coerceAtLeast(0) * 8_000 / (at - lastAt) else null
                lastRx = rx; lastAt = at
                val now = measured ?: e.inputBps
                bwNow = now
                bwStream = e.streamBps ?: s.info.bitrate?.takeIf { it > 0 }?.times(1000L)
                bwBuffer = e.bufferSec
                bwHistory.add((now ?: 0L) / 1_000_000f)
                if (bwHistory.size > 40) bwHistory.removeAt(0)
            }
        }
        val skipFocus = remember { FocusRequester() }
        val nextFocus = remember { FocusRequester() }

        val introMode = remember { PlayerSettings.introMode(ctx) }
        val forceDirect = remember { PlayerSettings.forceDirectPlay(ctx) }
        var introSkipped by remember { mutableStateOf(false) }
        val intro = s.info.markers.firstOrNull { it.type == "intro" }?.takeIf { introMode != "off" }
        val credits = s.info.markers.firstOrNull { it.type == "credits" }
        // Abgeleitet: die Zeit (4× pro Sekunde) lässt so nicht jedes Mal den ganzen Bildschirm neu aufbauen
        val inIntro by remember(s, introMode) { derivedStateOf { introMode == "button" && intro != null && position >= intro.startMs && position < intro.endMs - 1500 } }
        val showNext by remember(s) { derivedStateOf { next != null && !nextDismissed && duration > 0 &&
            (position >= (credits?.startMs ?: Long.MAX_VALUE) || duration - position <= 30_000) } }

        fun touch() { touched = System.currentTimeMillis() }
        fun seekBy(delta: Long) {
            val base = seekTarget ?: position
            seekTarget = (base + delta).coerceIn(0, (duration - 2000).coerceAtLeast(0))
            seekStamp = System.currentTimeMillis(); osd = true; touch()
        }
        fun togglePlay() {
            if (playing) { s.engine.pause(); playing = false; s.report("paused") } else { s.engine.play(); playing = true; s.report("playing") }
            playFlash = playing; playFlashStamp = System.currentTimeMillis()
            touch()
        }
        fun changeQuality(q: Int) {
            val pos = s.position()
            s.kbps = q
            s.startAt(pos)
            stalls = 0; stallSince = 0; suggestQuality = null
        }

        // Fernzugriff: Ist der Film größer als die Leitung hergibt, vor dem Start eine passende Qualität vorschlagen
        LaunchedEffect(s) {
            val usable = PlayerSettings.remoteUsableKbps(ctx)
            val orig = s.info.media.bitrate ?: 0
            if (usable > 0 && orig > usable && s.kbps == 0 && !withContext(Dispatchers.IO) { plex.serverIsLocal })
                suggestQuality = PlayerSettings.QUALITIES.filter { it in 1..usable }.maxOrNull() ?: PlayerSettings.QUALITIES.last()
        }

        // Zustand des Players abfragen (4× pro Sekunde)
        LaunchedEffect(s) {
            var tick = 0
            var stuckSince = 0L
            var lastPosSeen = -1L
            var audioFixed = false
            var loggedRun: Boolean? = null
            var loggedBuf = false
            var stuckLogged = false
            while (true) {
                val e = s.engine
                position = s.position(); duration = s.duration()
                // Zustandswechsel und stehende Zeit ins Protokoll (ausführlich nur in Testversionen)
                e.responding
                if (e.isPlaying != loggedRun) { loggedRun = e.isPlaying; TestLog.i { "Zustand: ${if (e.isPlaying) "läuft" else "steht"} bei ${position / 1000.0}s (${s.engineName})" } }
                if (e.isBuffering != loggedBuf) { loggedBuf = e.isBuffering; TestLog.i { "Zustand: ${if (loggedBuf) "puffert" else "Puffer voll"} bei ${position / 1000.0}s" } }
                if (playing && position == lastPosSeen && seekTarget == null) {
                    if (!stuckLogged && stuckSince > 0 && System.currentTimeMillis() - stuckSince > 3000) {
                        stuckLogged = true; TestLog.e("Zeit steht seit 3 s bei ${position / 1000.0}s, obwohl abgespielt wird (Menü=$menu, Puffern=${e.isBuffering})")
                    }
                } else if (stuckLogged && position != lastPosSeen) { stuckLogged = false; TestLog.i { "Zeit läuft wieder ab ${position / 1000.0}s" } }
                // Wächter: Wiedergabe soll laufen, aber die Zeit steht (meist hängender Ton) → mpv-Ton zurücksetzen
                val shouldRun = playing && seekTarget == null && menu == Menu.None
                if (shouldRun && position == lastPosSeen && System.currentTimeMillis() - s.settleAt > 4000) {
                    if (stuckSince == 0L) stuckSince = System.currentTimeMillis()
                    if (!audioFixed && System.currentTimeMillis() - stuckSince > 6000) {
                        audioFixed = true
                        (e as? MpvEngine)?.audioFallback()
                        s.settleAt = System.currentTimeMillis()
                    }
                } else if (!(playing && position == lastPosSeen && seekTarget == null)) stuckSince = 0L
                if (playing && position == lastPosSeen && seekTarget == null && stuckSince == 0L) stuckSince = System.currentTimeMillis()
                lastPosSeen = position
                val wasBuffering = buffering
                buffering = e.isBuffering
                if (!buffering) stallSince = 0
                playing = e.isPlaying || (buffering && playing)
                error = e.error
                s.frame?.aspect = e.videoAspect
                // Ton/Untertitel wie in Plex gewählt (Sprache), einmal sobald die Spuren bekannt sind
                if (!tracksApplied && s.kbps == 0) {
                    val audio = e.tracks(TrackKind.Audio)
                    if (audio.isNotEmpty()) {
                        tracksApplied = true
                        s.info.media.audio.firstOrNull { it.selected }?.let { want ->
                            val l = normLang(want.languageCode)
                            // Nur Spuren, die das Gerät abspielen kann (Fury Road: Deutsch TrueHD nein, Deutsch Dolby Digital ja)
                            val cur = audio.firstOrNull { it.selected }
                            if (!(cur != null && cur.lang == l && cur.supported))
                                audio.firstOrNull { it.lang == l && it.supported }?.takeIf { !it.selected }?.let { e.select(TrackKind.Audio, it.id) }
                        }
                        s.info.media.subtitles.firstOrNull { it.selected }?.let { want ->
                            val l = normLang(want.languageCode)
                            val subs = e.tracks(TrackKind.Subtitle)
                            (subs.firstOrNull { it.lang == l && it.forced == want.forced } ?: subs.firstOrNull { it.lang == l })?.let { e.select(TrackKind.Subtitle, it.id) }
                        }
                    }
                }
                // Stocken: Puffern mitten in der Wiedergabe (nicht direkt nach Start/Sprung)
                val settled = System.currentTimeMillis() - s.settleAt > 6000
                if (buffering && !wasBuffering && settled) { stalls++; stallSince = System.currentTimeMillis() }
                val longStall = buffering && settled && stallSince > 0 && System.currentTimeMillis() - stallSince > 6000
                if (s.kbps == 0 && !forceDirect && !suggestionDeclined && suggestQuality == null && (stalls >= 2 || longStall)) {
                    val orig = s.info.media.bitrate ?: 0
                    suggestQuality = when { orig > 30000 -> 20000; orig > 14000 -> 12000; orig > 9000 -> 8000; else -> 4000 }
                }
                // Android-Player scheitert und der Decoder war automatisch gewählt → „Chip mit mpv“ übernimmt an derselben Stelle
                // (nur für diese Wiedergabe; eine eigene Wahl bleibt unangetastet und zeigt den Fehler)
                if (error != null && !autoSwitched) {
                    autoSwitched = true
                    val key = PlayerSettings.decoderKey(s.info)
                    val auto = PlayerSettings.titleDecoder(ctx, key) == null && PlayerSettings.sessionDecoder[key] == null &&
                        PlayerSettings.xvidMode(ctx) == PlayerSettings.XVID_AUTO
                    TestLog.e("Player-Fehler (${s.engineName}): $error" + if (auto && s.engineName == PlayerSettings.ENGINE_MEDIA3) " – Wechsel zu Chip mit mpv" else "")
                    if (auto && s.engineName == PlayerSettings.ENGINE_MEDIA3 && PlayerSettings.mpvSupported) {
                        PlayerSettings.sessionDecoder[key] = PlayerSettings.XVID_CHIP
                        error = null; tracksApplied = false; reload()
                    }
                }
                // Vorspann automatisch überspringen (einmal pro Folge; zurückspulen in den Vorspann bleibt möglich)
                if (introMode == "auto" && !introSkipped && intro != null && position >= intro.startMs && position < intro.endMs - 1500) {
                    introSkipped = true; s.seek(intro.endMs)
                }
                // Nächste Folge gleich zu Beginn laden: das Symbol „Nächste Folge“ steht dann die ganze Folge über in der Leiste
                if (!nextLoaded && s.info.item.isEpisode) {
                    nextLoaded = true
                    launch { next = plex.nextEpisode(s.info) }  // nebenher, die Zeitanzeige läuft weiter
                }
                if (e.isEnded) {
                    val n = next
                    if (n?.ratingKey != null && !nextDismissed) { playNext(n.ratingKey!!); return@LaunchedEffect }
                    s.finish(ctx); exit(); return@LaunchedEffect
                }
                if (++tick % 40 == 0 && e.isPlaying) s.report("playing") // alle 10 s
                // Testversion: Speicher alle 5 s (App und ganzes Gerät)
                if (TestLog.VERBOSE && tick % 20 == 0) TestLog.i {
                    val mi = android.app.ActivityManager.MemoryInfo().also { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }
                    "Speicher: App ${android.os.Debug.getPss() / 1024} MB, Gerät frei ${mi.availMem / 1048576} MB von ${mi.totalMem / 1048576} MB" +
                        (if (mi.lowMemory) " – KNAPP" else "") + " bei ${position / 1000}s (${s.engineName})"
                }
                delay(250)
            }
        }
        LaunchedEffect(menu) { TestLog.i { "Menü: ${menu.name}" }; if (menu == Menu.None) menuBack.clear() }
        LaunchedEffect(playFlashStamp) { if (playFlashStamp == 0L) return@LaunchedEffect; delay(1000); playFlash = null }
        // Countdown „Nächste Folge“
        LaunchedEffect(showNext) {
            if (!showNext) { countdown = 10; return@LaunchedEffect }
            if (!autoplay) return@LaunchedEffect
            while (countdown > 0) { delay(1000); if (playing) countdown-- }
            next?.ratingKey?.let { playNext(it) }
        }
        // Gesammeltes Spulen ausführen
        LaunchedEffect(seekStamp) {
            if (seekTarget == null) return@LaunchedEffect
            delay(700)
            seekTarget?.let { s.seek(it) }
            seekTarget = null
        }
        // Bedienleiste ausblenden
        LaunchedEffect(touched, osd, menu, playing) {
            if (!osd || menu != Menu.None || !playing) return@LaunchedEffect
            delay(5000)
            osd = false
        }
        LaunchedEffect(osd, inIntro, showNext, suggestQuality, menu) {
            if (menu != Menu.None || suggestQuality != null) return@LaunchedEffect
            delay(50) // Knöpfe sind erst ein Bild später da
            runCatching {
                when {
                    osd -> playFocus.requestFocus()
                    showNext -> nextFocus.requestFocus()
                    inIntro -> skipFocus.requestFocus()
                    else -> rootFocus.requestFocus()
                }
            }
        }

        Box(
            Modifier.fillMaxSize()
                .focusRequester(rootFocus).focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    touch()
                    val overlay = suggestQuality != null || (showNext && !osd) || (inIntro && !osd)
                    when (ev.key) {
                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { togglePlay(); osd = true; true }
                        Key.MediaFastForward -> { seekBy(30_000); true }
                        Key.MediaRewind -> { seekBy(-10_000); true }
                        Key.MediaStop -> { exit(); true }
                        Key.MediaNext -> { next?.ratingKey?.let { playNext(it) }; true }
                        Key.Back -> {
                            when {
                                menu != Menu.None -> closeSub()
                                suggestQuality != null -> { suggestQuality = null; suggestionDeclined = true }
                                showNext && !osd -> nextDismissed = true
                                osd -> osd = false
                                else -> exit()
                            }
                            true
                        }
                        else -> if (!osd && menu == Menu.None && !overlay) when (ev.key) {
                            Key.DirectionLeft -> { seekBy(-10_000); true }
                            Key.DirectionRight -> { seekBy(30_000); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { togglePlay(); osd = true; true }
                            Key.DirectionUp, Key.DirectionDown -> { osd = true; true }
                            else -> false
                        } else if (!osd && menu == Menu.None && suggestQuality == null && (ev.key == Key.DirectionUp)) {
                            osd = true; true
                        } else false
                    }
                }
        ) {
            if (buffering && seekTarget == null) MediaSpinner(Modifier.align(Alignment.Center), 56.dp)
            if (testOverlay) TestOverlay(s, Modifier.align(Alignment.TopStart).padding(start = 40.dp, top = 32.dp))

            // Datenfluss-Fenster (Einstellungen → Datenfluss): unten rechts, halb durchsichtig – bleibt, bis man es abschaltet
            if (bwOpen) Box(Modifier.fillMaxSize()) {
                BandwidthPanel(bwHistory, bwNow, bwStream, bwBuffer, bwLocal || s.info.local, s.transcodeSession != null,
                    Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (!osd) 28.dp else if (chaptersOpen) 230.dp else 170.dp),
                    // Play Me spielt eigene Dateien ab, ohne Server
                    title = if (s.info.local) tr("Datenfluss") else tr("Datenfluss vom Server"))
            }
            AnimatedVisibility(osd || seekTarget != null, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    // Weiche Abschattung von unten (ab etwa drei Vierteln der Höhe), damit Leiste und Symbole auch auf hellem Bild lesbar sind
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.75f)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.8f))))
                    TopBar(s, position, duration, Modifier.align(Alignment.TopCenter))
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .focusProperties { canFocus = menu == Menu.None && suggestQuality == null }.focusGroup()
                            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 22.dp)
                    ) {
                        // Symbole rechts über dem Fortschritt (wie Plex); Play/Pause liegt auf OK bzw. der Fernbedienung
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            fun Modifier.anchorAt(a: Anchor) = onGloballyPositioned { c ->
                                val r = c.boundsInRoot(); anchorPos[a] = androidx.compose.ui.geometry.Offset(r.right, r.top)
                            }
                            // Wählbare Symbole links (Einstellungen → Symbole in der Leiste); „Bild“ nur, wenn der Decoder es kann
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val gear = menu != Menu.None && anchor == Anchor.Settings
                                if ("format" in barIcons) BarIcon(MediaGlyph.PFormat, { openMenu(Menu.Format, Anchor.Settings) }, highlight = gear && menuBack.isEmpty() && menu == Menu.Format)
                                if ("picture" in barIcons && pictureOk(s)) BarIcon(MediaGlyph.PPicture, { openMenu(Menu.Picture, Anchor.Settings) }, highlight = gear && menuBack.isEmpty() && menu == Menu.Picture)
                                if ("flow" in barIcons) BarIcon(MediaGlyph.PFlow, { toggleBw(); touch() }, highlight = bwOpen)
                                if ("test" in barIcons) BarIcon(MediaGlyph.PTest, { toggleTest(); touch() }, highlight = testOverlay)
                                if ("decoder" in barIcons) BarIcon(MediaGlyph.PDecoder, { openMenu(Menu.Engine, Anchor.Settings) }, highlight = gear && menuBack.isEmpty() && menu == Menu.Engine)
                            }
                            Spacer(Modifier.weight(1f))
                            // Zum Anfang · nächste Folge (nur bei Serien, wenn es eine gibt)
                            BarIcon(MediaGlyph.SkipBack, { s.seek(0); touch() })
                            if (next != null) BarIcon(MediaGlyph.SkipNext, { next?.ratingKey?.let(playNext) })
                            BarIcon(MediaGlyph.Subtitles, { openMenu(Menu.Subtitles, Anchor.Subtitles) }, Modifier.anchorAt(Anchor.Subtitles),
                                highlight = menu != Menu.None && anchor == Anchor.Subtitles)
                            BarIcon(MediaGlyph.Audio, { openMenu(Menu.Audio, Anchor.Audio) }, Modifier.anchorAt(Anchor.Audio),
                                highlight = menu != Menu.None && anchor == Anchor.Audio)
                            BarIcon(MediaGlyph.Gear, { openMenu(Menu.Settings, Anchor.Settings) }, Modifier.anchorAt(Anchor.Settings),
                                highlight = menu != Menu.None && menu != Menu.DecoderInfo && anchor == Anchor.Settings &&
                                    (menuBack.isNotEmpty() || menu == Menu.Settings))
                        }
                        Spacer(Modifier.height(10.dp))
                        ProgressLine(seekTarget ?: position, duration, seekTarget != null, intro, credits, onSeek = { seekBy(it) },
                            onOk = { togglePlay() },
                            onDown = {
                                if (chapters.size > 1) { chaptersOpen = true; touch() }
                                else android.widget.Toast.makeText(this@PlayerActivity, tr("Dieser Titel hat keine Kapitel."), android.widget.Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.focusRequester(playFocus))
                        if (chaptersOpen && chapters.size > 1) Chapters(chapters, position, if (localId != null) LocalImages else images,
                            onPick = { s.seek(it.startMs); touch() }, onActivity = { touch() },
                            onClose = { chaptersOpen = false; runCatching { playFocus.requestFocus() } })
                    }
                }
            }

            // Play/Pause kurz in der Bildmitte
            AnimatedVisibility(playFlash != null, Modifier.align(Alignment.Center), enter = fadeIn(androidx.compose.animation.core.tween(120)), exit = fadeOut(androidx.compose.animation.core.tween(400))) {
                // Klein und kurz (1 s): feines Pause- bzw. Play-Zeichen mit Akzent
                Box(Modifier.size(64.dp).background(Pop.Bg, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    MediaIcon(if (playFlash == false) MediaGlyph.Pause else MediaGlyph.Play, Color.White, Modifier.size(28.dp))
                }
            }

            // „Vorspann überspringen“ unten rechts
            if (inIntro && !osd && menu == Menu.None) {
                GlassChip(tr("Vorspann überspringen"), { intro?.let { s.seek(it.endMs) } }, icon = Icons.Outlined.SkipNext,
                    height = 44.dp, fontSize = 15f,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 56.dp).focusRequester(skipFocus))
            }

            // „Nächste Folge“ mit Countdown
            val n = next
            if (showNext && n != null && !osd && menu == Menu.None) {
                NextCard(n, if (autoplay) countdown else null, Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp),
                    focus = nextFocus, onPlay = { n.ratingKey?.let(playNext) }, onDismiss = { nextDismissed = true })
            }

            // Vorschlag bei Stocken – nie automatisch umschalten
            suggestQuality?.let { q ->
                SuggestCard(q, Modifier.align(Alignment.TopCenter).padding(top = 40.dp),
                    onAccept = { changeQuality(q) }, onDecline = { suggestQuality = null; suggestionDeclined = true })
            }

            error?.let {
                if (!(s.engineName == PlayerSettings.ENGINE_MEDIA3 && PlayerSettings.mpvSupported)) ErrorBox(tr("Wiedergabe fehlgeschlagen") + " ($it)", exit)
                // Android-Player: Hinweis statt Fenster – die Leiste bleibt bedienbar (Tonspur oder Decoder wechseln)
                else Text(if (it.startsWith("ERROR_")) tr("Wiedergabe fehlgeschlagen") + " ($it)" else it, color = Color.White, fontFamily = Figtree, fontSize = 17.sp,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 160.dp).background(Pop.Bg, RoundedCornerShape(20.dp)).padding(horizontal = 24.dp, vertical = 16.dp))
            }

            // Menüs: über dem Symbol, rechte Kante bündig; tiefere Ebenen liegen als Kante dahinter
            if (menu == Menu.DecoderInfo) DecoderInfo { closeSub() }
            else if (menu != Menu.None) Box(Modifier.fillMaxSize().onGloballyPositioned { menuRoot = it.size }) {
                val dens = androidx.compose.ui.platform.LocalDensity.current
                val ap = anchorPos[anchor]
                val endPad = with(dens) { if (ap != null && menuRoot.width > 0) (menuRoot.width - ap.x).coerceAtLeast(0f).toDp() else 48.dp }
                val bottomPad = with(dens) { if (ap != null && menuRoot.height > 0) (menuRoot.height - ap.y).coerceAtLeast(0f).toDp() + 12.dp else 130.dp }
                Column(Modifier.align(Alignment.BottomEnd).padding(end = endPad, bottom = bottomPad).width(Pop.Width),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    menuBack.forEachIndexed { i, _ ->
                        val depth = menuBack.size - i
                        Box(Modifier.width(Pop.Width - (28 * depth).dp).height(12.dp)
                            .background(Pop.Bg.copy(alpha = (0.55f / depth).coerceAtLeast(0.25f)),
                                RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)))
                    }
                    key(menu) {
                        MenuPage(menu, s, playing = playing, bwOpen = bwOpen, autoplay = autoplay, testOverlay = testOverlay, barIcons = barIcons,
                            toggleBarIcon = { k -> barIcons = if (k in barIcons) barIcons - k else barIcons + k; PlayerSettings.setBarIcons(ctx, barIcons) },
                            close = { menu = Menu.None }, back = { closeSub() }, sub = { openSub(it) },
                            changeQuality = { changeQuality(it) },
                            toggleBw = toggleBw,
                            toggleAutoplay = { autoplay = !autoplay; PlayerSettings.setAutoplay(ctx, autoplay); TestLog.i { "Automatische Wiedergabe ${if (autoplay) "an" else "aus"}" } },
                            toggleTest = toggleTest,
                            pickDecoder = { mode ->
                                menu = Menu.None
                                val before = PlayerSettings.decoderFor(ctx, s.info)
                                val key = PlayerSettings.decoderKey(s.info)
                                // Merken an: gilt für den ganzen Film bzw. die ganze Serie (Play Me: den Ordner); aus: nur für diese Wiedergabe.
                                // „Automatisch“ löscht die eigene Wahl wieder.
                                val pick = mode.takeIf { it != PlayerSettings.XVID_AUTO }
                                if (PlayerSettings.rememberDecoder(ctx)) { PlayerSettings.setTitleDecoder(ctx, key, pick); PlayerSettings.sessionDecoder.remove(key) }
                                else { PlayerSettings.setTitleDecoder(ctx, key, null); if (pick == null) PlayerSettings.sessionDecoder.remove(key) else PlayerSettings.sessionDecoder[key] = pick }
                                TestLog.i { "Decoder gewählt: $mode (${PlayerSettings.decoderSource(ctx, s.info)}) → gilt jetzt ${PlayerSettings.decoderFor(ctx, s.info)}" }
                                PlayerSettings.setTitleEngine(ctx, s.info.titleKey, null); rememberEngine = false
                                if (PlayerSettings.decoderFor(ctx, s.info) != before) { tracksApplied = false; reload() }
                            },
                            toggleRemember = { PlayerSettings.setRememberDecoder(ctx, !PlayerSettings.rememberDecoder(ctx)) })
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- Bausteine

    @Composable
    private fun TopBar(s: PlaybackSession, position: Long, duration: Long, modifier: Modifier) {
        val item = s.info.item
        val now = remember(position / 30_000) { Date() }
        val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT, I18n.locale) }
        Row(
            modifier.fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.6f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent))
                .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 70.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(item.displayTitle, color = Color.White, fontFamily = Figtree, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.episodeLine?.let { Text(it, color = Color(0xFFCFE0EF), fontFamily = Figtree, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(8.dp))
                // Formatangaben als kleine Kapseln (wie Plex)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    techLine(s).split("  ·  ").forEach { t ->
                        Text(t, color = Color.White, fontFamily = Figtree, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.background(Pop.Bg.copy(alpha = 0.8f), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 3.dp))
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(fmt.format(now), color = Color.White, fontFamily = Figtree, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                if (duration > 0) Text(tr("Endet um %s").format(fmt.format(Date(now.time + (duration - position).coerceAtLeast(0)))),
                    color = Color(0xFFCFE0EF), fontFamily = Figtree, fontSize = 14.sp)
            }
        }
    }

    private fun techLine(s: PlaybackSession): String {
        val m = s.info.media
        return listOfNotNull(
            if (s.kbps == 0) "Direct Play" else tr("Umgewandelt") + " · " + PlayerSettings.qualityName(s.kbps),
            listOfNotNull(m.resolutionLabel, m.hdr, m.videoCodec?.uppercase()).joinToString(" ").ifBlank { null },
            (m.audio.firstOrNull { it.selected } ?: m.audio.firstOrNull())?.let { a -> listOfNotNull(codecName(a.codec), channelsName(a.channels)).joinToString(" ") },
            (if (s.engineName == PlayerSettings.ENGINE_MPV) "mpv" else "Media3") + " (${s.reason})",
        ).joinToString("  ·  ")
    }

    @Composable
    private fun ProgressLine(position: Long, duration: Long, seeking: Boolean, intro: PlexMarker?, credits: PlexMarker?, onSeek: (Long) -> Unit,
                             onOk: () -> Unit = {}, onDown: () -> Unit = {}, modifier: Modifier = Modifier) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        Column(
            modifier.fillMaxWidth().focusable(interactionSource = interaction)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> { onSeek(-10_000); true }
                        Key.DirectionRight -> { onSeek(30_000); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onOk(); true }
                        Key.DirectionDown -> { onDown(); true }
                        else -> false
                    }
                }
        ) {
            // Wie Plex: durchgehende Leiste, gespielter Teil gelb, runder heller Griff
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val h = if (focused || seeking) 7.dp.toPx() else 5.dp.toPx()
                val y = size.height / 2
                drawRoundRect(Color(0xFFAAB4BF).copy(alpha = 0.55f), Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
                // Vorspann und Abspann dezent markieren
                if (duration > 0) for (mk in listOfNotNull(intro, credits)) {
                    val x0 = size.width * mk.startMs / duration; val x1 = size.width * mk.endMs.coerceAtMost(duration) / duration
                    drawRect(Color.White.copy(alpha = 0.3f), Offset(x0, y - h / 2), Size((x1 - x0).coerceAtLeast(2f), h))
                }
                drawRoundRect(Pop.Gold, Offset(0f, y - h / 2), Size(size.width * frac, h), CornerRadius(h / 2))
                val r = if (focused || seeking) 11.dp.toPx() else 8.dp.toPx()
                drawCircle(Color(0xFF3A4048), radius = r + 2.dp.toPx(), center = Offset(size.width * frac, y))
                drawCircle(Pop.Focus, radius = r, center = Offset(size.width * frac, y))
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                Text(time(position), color = Color.White, fontFamily = Figtree, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text("-" + time((duration - position).coerceAtLeast(0)), color = Color.White, fontFamily = Figtree, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    /**
     * Kapitel-Kacheln unter der Bedienleiste: Vorschaubild, Name, Startzeit. Das laufende Kapitel ist gewählt und
     * orange markiert; OK springt hin, ▲ schließt die Reihe wieder.
     */
    @Composable
    private fun Chapters(chapters: List<PlexChapter>, position: Long, imgs: ImageSource, onPick: (PlexChapter) -> Unit, onActivity: () -> Unit, onClose: () -> Unit) {
        val currentIdx = chapters.indexOfLast { position >= it.startMs }.coerceAtLeast(0)
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val currentFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            listState.scrollToItem((currentIdx - 1).coerceAtLeast(0))
            delay(60); runCatching { currentFocus.requestFocus() }
        }
        Spacer(Modifier.height(2.dp))
        androidx.compose.foundation.lazy.LazyRow(
            state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp),
            // Luft am Rand: das gewählte Kapitel wird 10 % größer und leuchtet – ohne Rand würde das erste links abgeschnitten
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) { onClose(); true } else false
            },
        ) {
            itemsIndexed(chapters) { i, ch ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                LaunchedEffect(focused) { if (focused) onActivity() }
                // Am ersten Kapitel ◀ und am letzten ▶ bleiben in der Reihe (Fokus springt sonst zu den Knöpfen darüber)
                val edge = Modifier.onPreviewKeyEvent { ev ->
                    (i == 0 && ev.key == Key.DirectionLeft) || (i == chapters.lastIndex && ev.key == Key.DirectionRight)
                }
                DockTile({ onPick(ch) }, interaction, edge.width(104.dp).aspectRatio(2f).then(if (i == currentIdx) Modifier.focusRequester(currentFocus) else Modifier),
                    // Leuchten weiter im Hintergrund: breiter und weicher als in der Favoritenleiste
                    glow = androidx.tv.material3.Glow(Glass.Glow.copy(alpha = 0.45f), 30.dp)) {
                    PlexImage(imgs, ch.thumb, 240, 120, Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                        .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(ch.title ?: tr("Kapitel %d").format(i + 1), color = Color.White, fontSize = 10.sp,
                            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 12.sp)
                        Text(time(ch.startMs), color = Color.White.copy(alpha = 0.75f), fontSize = 9.sp, lineHeight = 11.sp)
                    }
                    if (i == currentIdx) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(MediaUi.Orange))
                }
            }
        }
    }

    /** Kachel in der Bedienleiste: aktuelle Datenrate vom Server mit kleiner Kurve. OK klappt das Detail auf. */
    private fun time(ms: Long): String {
        val t = ms / 1000; val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** Erste Zeile eines Fensters bekommt den Fokus, sobald es aufgeht. */
    @Composable
    private fun rememberFirst(): FocusRequester {
        val f = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(60); runCatching { f.requestFocus() } }
        return f
    }

    private fun fitName(f: VideoFit) = when (f) {
        VideoFit.Original -> tr("Original"); VideoFit.Fill -> tr("Füllen"); VideoFit.Stretch -> tr("Strecken")
        VideoFit.Zoom -> tr("Zoom"); VideoFit.ZoomH -> tr("Breite"); VideoFit.ZoomV -> tr("Höhe")
    }

    /** Inhalt eines Menüfensters (eine Ebene). */
    @Composable
    private fun MenuPage(menu: Menu, s: PlaybackSession, playing: Boolean, bwOpen: Boolean, autoplay: Boolean, testOverlay: Boolean,
                         barIcons: Set<String>, toggleBarIcon: (String) -> Unit,
                         close: () -> Unit, back: () -> Unit, sub: (Menu) -> Unit, changeQuality: (Int) -> Unit,
                         toggleBw: () -> Unit, toggleAutoplay: () -> Unit, toggleTest: () -> Unit, pickDecoder: (String) -> Unit,
                         toggleRemember: () -> Unit) {
        val ctx = this@PlayerActivity
        val scope = rememberCoroutineScope()
        val scopeNote = if (s.info.local) tr("Gilt für alle Dateien in diesem Ordner") else tr("Gilt für diesen Film bzw. die ganze Serie")
        when (menu) {
            Menu.Settings -> PopPanel {
                val first = rememberFirst()
                var firstUsed = false
                fun f(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(first) } else Modifier
                if (!s.info.local) PopRow(tr("Qualität"), { sub(Menu.Quality) }, f(), subtitle = PlayerSettings.qualityName(s.kbps), chevron = true)
                PopRow(tr("Anzeigemodus"), { sub(Menu.Format) }, f(), subtitle = fitName(s.fit), chevron = true)
                PopRow(tr("Decoder"), { sub(Menu.Engine) }, subtitle = PlayerSettings.xvidLabel(PlayerSettings.decoderFor(ctx, s.info)) + " · " + PlayerSettings.decoderSource(ctx, s.info), chevron = true)
                PopRow(tr("Symbole in der Leiste"), { sub(Menu.BarIcons) }, subtitle = tr("Links über dem Fortschritt"), chevron = true)
                PopLine()
                PopRow(tr("Datenfluss"), toggleBw, subtitle = tr("Fenster unten rechts"), checked = bwOpen, gold = bwOpen)
                if (s.info.item.isEpisode) PopRow(tr("Automatische Wiedergabe"), toggleAutoplay,
                    subtitle = if (autoplay) tr("Nächste Folge startet von selbst") else tr("Nächste Folge nur auf Knopfdruck"), checked = autoplay, gold = autoplay)
            }
            Menu.BarIcons -> PopPanel {
                val first = rememberFirst()
                PopHeader(tr("Symbole in der Leiste"), back)
                listOf("format" to tr("Anzeigemodus"), "picture" to tr("Bild"), "flow" to tr("Datenfluss"), "test" to tr("Testanzeige"), "decoder" to tr("Decoder")).forEachIndexed { i, (k, label) ->
                    val on = k in barIcons
                    PopRow(label, { toggleBarIcon(k) }, if (i == 0) Modifier.focusRequester(first) else Modifier,
                        subtitle = if (k == "picture") tr("Nur wenn der Decoder es kann") else null, checked = on, gold = on)
                }
            }
            Menu.Quality -> PopPanel {
                val first = rememberFirst()
                PopHeader(tr("Qualität"), back)
                val orig = s.info.media.bitrate
                PlayerSettings.QUALITIES.filter { it == 0 || orig == null || it < orig }.forEach { q ->
                    val label = if (q == 0) PlayerSettings.qualityName(0) + (orig?.let { " · " + PlayerSettings.qualityName(it).substringBefore(" ·") } ?: "")
                        else PlayerSettings.qualityName(q)
                    PopRow(label, { close(); changeQuality(q) }, if (q == s.kbps) Modifier.focusRequester(first) else Modifier, checked = q == s.kbps)
                }
            }
            Menu.Format -> PopPanel {
                val first = rememberFirst()
                PopHeader(tr("Anzeigemodus"), back)
                PopNote(scopeNote)
                listOf(
                    Triple(VideoFit.Original, tr("Original"), tr("mit Balken")),
                    Triple(VideoFit.Fill, tr("Füllen"), tr("ohne Balken, Rand abgeschnitten")),
                    Triple(VideoFit.Stretch, tr("Strecken"), tr("ganzer Bildschirm, verzerrt")),
                ).forEach { (fit, label, note) ->
                    PopRow(label, { s.fit = fit; s.zoom = 1f; s.zoomX = 1f; s.zoomY = 1f; s.applyFit(); close() },
                        if (s.fit == fit) Modifier.focusRequester(first) else Modifier, subtitle = note, checked = s.fit == fit)
                }
                PopLine()
                for (mode in listOf(VideoFit.Zoom, VideoFit.ZoomH, VideoFit.ZoomV)) {
                    val axesOn = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
                    val active = s.fit == mode || (mode == VideoFit.ZoomH && s.fit == VideoFit.ZoomV && s.zoomX > 1.001f) ||
                        (mode == VideoFit.ZoomV && s.fit == VideoFit.ZoomH && s.zoomY > 1.001f)
                    val shown = when (mode) { VideoFit.ZoomH -> if (axesOn) s.zoomX else 1f; VideoFit.ZoomV -> if (axesOn) s.zoomY else 1f; else -> if (active) s.zoom else 1f }
                    PopSlider(fitName(mode), "%d %%".format((shown * 100 + 0.5f).toInt()), active = active,
                        modifier = if (active) Modifier.focusRequester(first) else Modifier,
                        onStep = { d ->
                            val step = 0.02f * d
                            val axes = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
                            when (mode) {
                                VideoFit.ZoomH -> { if (!axes) { s.zoomX = 1f; s.zoomY = 1f }; s.zoomX = (s.zoomX + step).coerceIn(1f, 1.6f) }
                                VideoFit.ZoomV -> { if (!axes) { s.zoomX = 1f; s.zoomY = 1f }; s.zoomY = (s.zoomY + step).coerceIn(1f, 1.6f) }
                                else -> { val base = if (s.fit == mode) s.zoom else 1f; s.zoom = (base + step).coerceIn(1f, 1.6f) }
                            }
                            s.fit = mode; s.applyFit()
                        },
                        onClick = {
                            if (s.fit != mode) {
                                val axes = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
                                val toAxes = mode == VideoFit.ZoomH || mode == VideoFit.ZoomV
                                if (!(axes && toAxes)) { s.zoom = 1f; s.zoomX = 1f; s.zoomY = 1f }
                                s.fit = mode; s.applyFit()
                            }
                            close()
                        })
                }
            }
            Menu.Engine -> PopPanel(maxHeight = 440.dp) {
                val first = rememberFirst()
                PopHeader(tr("Decoder"), back)
                PopNote(tr("Gilt für diesen Fernseher"))
                PopRow(tr("Info zu den Decodern"), { sub(Menu.DecoderInfo) }, leading = Icons.Outlined.Info, chevron = true)
                PopLine()
                // Gewählt ist: eigene Wahl für diesen Titel (gemerkt oder nur jetzt), sonst Grundeinstellung (meist Automatisch)
                val dKey = PlayerSettings.decoderKey(s.info)
                val own = PlayerSettings.titleDecoder(ctx, dKey) ?: PlayerSettings.sessionDecoder[dKey]
                val cur = own ?: PlayerSettings.xvidMode(ctx)
                var remember by remember { mutableStateOf(PlayerSettings.rememberDecoder(ctx)) }
                PopRow(if (s.info.local) tr("Für diesen Ordner merken") else tr("Für diesen Film bzw. diese Serie merken"), { toggleRemember(); remember = !remember },
                    subtitle = if (!remember) tr("Deine Wahl gilt nur für diese Wiedergabe")
                        else if (s.info.local) tr("Deine Wahl gilt für alle Dateien in diesem Ordner") else tr("Deine Wahl gilt für den ganzen Film bzw. die ganze Serie"),
                    checked = remember, gold = remember)
                PopLine()
                PopRow(tr("Automatisch"), { pickDecoder(PlayerSettings.XVID_AUTO) }, if (cur == PlayerSettings.XVID_AUTO) Modifier.focusRequester(first) else Modifier,
                    subtitle = tr("Für dieses Gerät: %s").format(PlayerSettings.xvidLabel(EngineChooser.autoDecoder(s.info))), checked = cur == PlayerSettings.XVID_AUTO)
                PlayerSettings.XVID_MODES.forEach { m ->
                    if (m == PlayerSettings.XVID_MEDIA3_SOFT) PopLine()
                    PopRow(PlayerSettings.xvidLabel(m), { pickDecoder(m) }, if (m == cur) Modifier.focusRequester(first) else Modifier, checked = m == cur)
                }
                PopLine()
                val picOk = pictureOk(s)
                PopRow(tr("Bild"), { sub(Menu.Picture) }, enabled = picOk, chevron = picOk,
                    subtitle = when {
                        picOk -> tr("Helligkeit, Kontrast, Sättigung, Gamma")
                        s.engine.supportsPicture -> tr("Bei 4K nicht möglich – das Bild würde stocken")
                        s.engineName == PlayerSettings.ENGINE_MPV -> tr("Mit Chip bei Xvid/AVI nicht möglich")
                        else -> tr("Mit dem Android-Player nicht möglich")
                    })
                PopRow(tr("Testanzeige"), toggleTest, subtitle = tr("Messwerte im Bild"), checked = testOverlay, gold = testOverlay)
            }
            Menu.Picture -> PopPanel {
                val first = rememberFirst()
                PopHeader(tr("Bild"), back)
                PopNote(scopeNote)
                val p = s.picture
                fun v(x: Int) = if (x > 0) "+$x" else "$x"
                PopSlider(tr("Helligkeit"), v(p.brightness), { d -> s.changePicture(s.picture.copy(brightness = (s.picture.brightness + 2 * d).coerceIn(PictureAdjust.MIN, PictureAdjust.MAX))) }, close, Modifier.focusRequester(first))
                PopSlider(tr("Kontrast"), v(p.contrast), { d -> s.changePicture(s.picture.copy(contrast = (s.picture.contrast + 2 * d).coerceIn(PictureAdjust.MIN, PictureAdjust.MAX))) }, close)
                PopSlider(tr("Sättigung"), v(p.saturation), { d -> s.changePicture(s.picture.copy(saturation = (s.picture.saturation + 2 * d).coerceIn(PictureAdjust.MIN, PictureAdjust.MAX))) }, close)
                PopSlider(tr("Gamma"), v(p.gamma), { d -> s.changePicture(s.picture.copy(gamma = (s.picture.gamma + 2 * d).coerceIn(PictureAdjust.MIN, PictureAdjust.MAX))) }, close)
                PopLine()
                PopRow(tr("Zurücksetzen"), { s.changePicture(PictureAdjust()) }, enabled = !p.neutral, trailingIcon = Icons.Outlined.RestartAlt)
            }
            Menu.Audio, Menu.Subtitles -> PopPanel {
                val first = rememberFirst()
                val kind = if (menu == Menu.Audio) TrackKind.Audio else TrackKind.Subtitle
                // (id, Name, gewählt) – Direct Play: Spuren des Players; umgewandelt: Spuren des Servers
                val entries: List<Triple<Any?, String, Boolean>> = if (s.kbps == 0) {
                    val tracks = remember(menu) { s.engine.tracks(kind) }
                    buildList {
                        if (kind == TrackKind.Subtitle) add(Triple(null, tr("Aus"), tracks.none { it.selected }))
                        tracks.forEach { add(Triple(it.id, it.label, it.selected)) }
                    }
                } else {
                    val streams = if (kind == TrackKind.Audio) s.info.media.audio else s.info.media.subtitles
                    buildList {
                        if (kind == TrackKind.Subtitle) add(Triple(null, tr("Aus"), streams.none { it.selected }))
                        streams.forEach { add(Triple(it.id, it.extendedDisplayTitle ?: it.displayTitle ?: it.language ?: "?", it.selected)) }
                    }
                }
                PopNote(if (kind == TrackKind.Audio) tr("Tonspur") else tr("Untertitel"))
                if (entries.isEmpty()) Text(tr("Keine Spuren vorhanden"), color = Pop.Dim, fontFamily = Figtree, fontSize = 15.sp,
                    modifier = Modifier.padding(12.dp).focusRequester(first).focusable())
                val start = entries.indexOfFirst { it.third }.coerceAtLeast(0)
                entries.forEachIndexed { i, (id, label, selected) ->
                    if (kind == TrackKind.Subtitle && i == 1) PopLine()
                    // Name · Format: das Format klein darunter
                    val parts = label.split(" · ")
                    PopRow(parts.first(), {
                        close()
                        if (s.kbps == 0) s.engine.select(kind, id as String?)
                        else {
                            val lid = id as Long?
                            val audioId = if (kind == TrackKind.Audio) lid else s.info.media.audio.firstOrNull { it.selected }?.id
                            val subId = if (kind == TrackKind.Subtitle) lid else s.info.media.subtitles.firstOrNull { it.selected }?.id
                            scope.launch { plex.selectStreams(s.info, audioId, subId); s.startAt(s.position()) }
                        }
                    }, if (i == start) Modifier.focusRequester(first) else Modifier,
                        subtitle = parts.drop(1).joinToString(" · ").ifBlank { null }, checked = selected)
                }
                if (kind == TrackKind.Audio) {
                    PopLine()
                    PopRow(tr("Audiosynchronisierung anpassen"), { sub(Menu.Sync) }, chevron = true,
                        subtitle = if (s.engine.supportsAudioDelay) (if (s.audioDelay > 0) "+" else "") + "${s.audioDelay} ms" else tr("Nur mit mpv"))
                }
            }
            Menu.Sync -> PopPanel {
                val first = rememberFirst()
                PopHeader(tr("Audiosynchronisierung"), back, Modifier.then(if (!s.engine.supportsAudioDelay) Modifier.focusRequester(first) else Modifier))
                PopNote(scopeNote)
                if (!s.engine.supportsAudioDelay) {
                    PopNote(tr("Der Android-Player kann den Ton nicht verschieben. Im Decoder-Menü einen mpv-Decoder wählen."))
                    return@PopPanel
                }
                PopSlider(tr("Ton-Versatz"), (if (s.audioDelay > 0) "+" else "") + "${s.audioDelay} ms",
                    { d -> s.changeAudioDelay((s.audioDelay + 10 * d).coerceIn(-2000, 2000)) }, close, Modifier.focusRequester(first))
                PopNote(tr("Plus: Ton kommt später · Minus: Ton kommt früher"))
                PopRow(tr("Zurücksetzen"), { s.changeAudioDelay(0) }, enabled = s.audioDelay != 0, trailingIcon = Icons.Outlined.RestartAlt)
            }
            else -> Unit
        }
    }

    /** Info zu den Decodern: links die Einträge, rechts die Beschreibung (▲▼ wählt, Zurück schließt). */
    @Composable
    private fun DecoderInfo(onClose: () -> Unit) {
        data class E(val key: String, val title: String, val tag: String, val tagKind: Int, val text: List<String>, val facts: List<Pair<String, String>>)
        val ok = 0; val test = 1; val warn = 2
        val items = remember {
            listOf(
                E("warn", tr("Warnung: Software"), tr("Prozessor rechnet"), warn, listOf(
                    tr("Beim Software-Decoder rechnet der Prozessor des Fernsehers jedes Bild selbst. Das kann ihn voll auslasten."),
                    tr("Mögliche Folgen: Ruckeln, Tonaussetzer, träge Bedienung, ein warmes Gerät. 1080p, 4K und HEVC mit 10 Bit schafft er oft nicht. Auf manchen Fernsehern bleibt das Bild schwarz.")),
                    listOf(tr("Nutzen, wenn") to tr("der Chip ein Format nicht abspielen kann"), tr("Sonst") to tr("einen Chip-Decoder wählen"))),
                E("-", "", "", 0, emptyList(), emptyList()),
                E(PlayerSettings.XVID_AUTO, tr("Automatisch"), tr("Grundeinstellung"), ok, listOf(
                    tr("Wählt für jeden Film den Decoder, der auf diesem Gerät am besten läuft – nach den bisherigen Tests:"),
                    tr("Normalerweise „Android-Player + Zeitreparatur“. Hat der Film keine Tonspur, die das Gerät abspielen kann (z. B. nur Dolby TrueHD), nimmt er „Chip mit mpv“. Kann der Chip das Bildformat nicht, nimmt er „Software mit mpv“. Auf Sony-Fernsehern bekommt Xvid/AVI „Software mit mpv“, weil der Chip dort schwarz bleibt."),
                    tr("Wählst du im Player selbst einen Decoder, gilt er – mit „Für diesen Film bzw. diese Serie merken“ – für den ganzen Film bzw. die ganze Serie, sonst nur für diese Wiedergabe.")),
                    listOf(tr("Getestet") to tr("Philips: ja · Mi Box: noch nicht getestet · Sony: noch nicht getestet"))),
                E(PlayerSettings.XVID_MEDIA3, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3), tr("Empfohlen"), ok, listOf(
                    tr("Androids eigener Player mit dem Chip des Fernsehers."),
                    tr("Gibt der Chip Bilder mit doppelter Zeit aus (typisch bei Xvid/AVI), werden die Zeiten repariert. Verzählt sich der Chip nach dem Umschalten, wird das korrigiert. Kann der Chip ein Format nicht, weicht der Player auf Software aus.")),
                    listOf(tr("Start") to tr("schnell"), tr("Last") to tr("gering"), tr("Ton-Sync") to tr("nein"), tr("Bild-Regler") to tr("nein"))),
                E(PlayerSettings.XVID_MEDIA3_CLOCK, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3_CLOCK), tr("Gut für Xvid"), ok, listOf(
                    tr("Wie „Zeitreparatur“, aber jedes Bild kommt strikt im Takt der Datei – bei 25 Bildern pro Sekunde alle 40 ms."),
                    tr("Sehr gleichmäßig bei alten AVI-Dateien. Hat eine Datei Lücken oder eine wechselnde Bildrate, kann das Bild langsam gegenüber dem Ton wandern.")),
                    listOf(tr("Start") to tr("schnell"), tr("Last") to tr("gering"), tr("Bild-Regler") to tr("nein"))),
                E(PlayerSettings.XVID_MEDIA3_MATCH, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3_MATCH), tr("Test"), test, listOf(
                    tr("Jedes Bild vom Chip bekommt seine echte Zeit aus der Datei statt einer weitergezählten."),
                    tr("Soll Tonversatz nach dem Umschalten ganz verhindern. Noch in Erprobung.")),
                    listOf(tr("Start") to tr("schnell"), tr("Last") to tr("gering"))),
                E(PlayerSettings.XVID_MEDIA3_RAW, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3_RAW), tr("Vergleich"), test, listOf(
                    tr("Der Android-Player ganz ohne Korrekturen – nur zum Vergleichen."),
                    tr("Bei Xvid/AVI zeigt der Chip auf manchen Fernsehern nur jedes zweite Bild: Das Bild ruckelt. Andere Formate laufen normal.")),
                    listOf(tr("Last") to tr("gering"))),
                E(PlayerSettings.XVID_CHIP, PlayerSettings.xvidLabel(PlayerSettings.XVID_CHIP), tr("Alle Formate"), ok, listOf(
                    tr("Der Player mpv mit dem Chip des Fernsehers. Spielt fast jedes Format bei sehr gleichmäßiger Bildfolge."),
                    tr("Die Ton-Synchronisation ist einstellbar. Der Start dauert etwas länger.")),
                    listOf(tr("Start") to tr("ca. 1,5 s"), tr("Last") to tr("gering"), tr("Ton-Sync") to tr("ja"), tr("Bild-Regler") to tr("ja, außer bei Xvid"))),
                E(PlayerSettings.XVID_MEDIA3_CHIP, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3_CHIP), tr("Nur Chip"), test, listOf(
                    tr("Wie „Zeitreparatur“, aber ohne Ausweichen auf Software."),
                    tr("Kann der Chip ein Format nicht oder ist er noch belegt, gibt es eine Fehlermeldung. Gut zum Prüfen, ob der Chip ein Format selbst schafft.")),
                    listOf(tr("Start") to tr("schnell"), tr("Last") to tr("gering"))),
                E("-", "", "", 0, emptyList(), emptyList()),
                E(PlayerSettings.XVID_MEDIA3_SOFT, PlayerSettings.xvidLabel(PlayerSettings.XVID_MEDIA3_SOFT), tr("Software"), warn, listOf(
                    tr("Androids eingebauter Software-Decoder."),
                    tr("Kann viele moderne Formate, aber kein Xvid mit B-Bildern und kein 4K-HEVC mit 10 Bit. Hohe Prozessorlast – siehe Warnung.")),
                    listOf(tr("Last") to tr("hoch"), tr("Bild-Regler") to tr("nein"))),
                E(PlayerSettings.XVID_SOFT, PlayerSettings.xvidLabel(PlayerSettings.XVID_SOFT), tr("Software"), warn, listOf(
                    tr("mpv rechnet jedes Bild mit dem Prozessor und kann damit praktisch alles, auch seltene Formate."),
                    tr("Braucht aber den stärksten Prozessor. Auf manchen Fernsehern bleibt das Bild bei Xvid schwarz. Siehe Warnung.")),
                    listOf(tr("Last") to tr("sehr hoch"), tr("Ton-Sync") to tr("ja"), tr("Bild-Regler") to tr("ja"))),
                E("-", "", "", 0, emptyList(), emptyList()),
                E("pic", tr("Bild-Regler"), tr("Nur mpv"), ok, listOf(
                    tr("Unter Decoder → Bild lassen sich Helligkeit, Kontrast, Sättigung und Gamma nachregeln. Die Werte gelten für den Film bzw. die ganze Serie und bleiben gespeichert."),
                    tr("Das kann nur mpv: Er zeichnet das Bild dann über die Grafik des Fernsehers statt direkt aus dem Chip. Das kostet Leistung und kann auf schwachen Geräten ruckeln.")),
                    listOf(PlayerSettings.xvidLabel(PlayerSettings.XVID_SOFT) to tr("ja"), PlayerSettings.xvidLabel(PlayerSettings.XVID_CHIP) to tr("ja, außer bei Xvid"), tr("Android-Player") to tr("nein"))),
            )
        }
        // Für welche Chips gebaut und wo getestet (Stand 12.12.2026) – ehrlich: ungetestet heißt ungetestet
        val chips = remember {
            val philips = tr("Philips (MediaTek MT5895, Android 11)")
            val mibox = tr("Mi Box S (Amlogic, Android 9)")
            val sony = tr("Sony (MediaTek)")
            val open = tr("noch nicht getestet")
            mapOf(
                "warn" to listOf(tr("Betrifft") to tr("alle Geräte – je schwächer der Prozessor, desto eher Probleme")),
                PlayerSettings.XVID_MEDIA3 to listOf(
                    tr("Gebaut für") to tr("Chips, die bei Xvid/AVI doppelte Bildzeiten ausgeben oder sich nach dem Umschalten verzählen (MediaTek). Auf anderen Chips greift die Reparatur einfach nicht ein."),
                    tr("Getestet") to "$philips: " + tr("sehr gut – Xvid, HEVC 4K, Dolby Vision; TrueHD wird automatisch durch Dolby Digital ersetzt") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_MEDIA3_CLOCK to listOf(
                    tr("Gebaut für") to tr("MediaTek-Chips mit Xvid/AVI und fester Bildrate"),
                    tr("Getestet") to "$philips: " + tr("sehr gut bei Xvid") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_MEDIA3_MATCH to listOf(
                    tr("Gebaut für") to tr("MediaTek-Chips, bei denen nach dem Umschalten Tonversatz auftritt"),
                    tr("Getestet") to "$philips: " + tr("gut, noch in Erprobung") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_MEDIA3_RAW to listOf(
                    tr("Gebaut für") to tr("Vergleich – zeigt, wie der Chip ohne Hilfe arbeitet"),
                    tr("Getestet") to "$philips: " + tr("Xvid ruckelt, HEVC gut") + " · $mibox: " + tr("früherer Android-Player lief ohne Ruckeln") + " · $sony: $open"),
                PlayerSettings.XVID_CHIP to listOf(
                    tr("Gebaut für") to tr("alle Chips; mpv bringt eigene Ton-Decoder mit (auch Dolby TrueHD und DTS-HD)"),
                    tr("Getestet") to "$philips: " + tr("sehr gut – Xvid, HEVC 4K HDR, TrueHD") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_MEDIA3_CHIP to listOf(
                    tr("Gebaut für") to tr("Prüfen, ob der Chip ein Format selbst schafft"),
                    tr("Getestet") to "$philips: " + tr("gut (früher teils übersättigt, behoben)") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_MEDIA3_SOFT to listOf(
                    tr("Gebaut für") to tr("Geräte ohne passenden Chip für moderne Formate"),
                    tr("Getestet") to "$philips: " + tr("kein Bild bei Xvid") + " · $mibox: $open · $sony: $open"),
                PlayerSettings.XVID_SOFT to listOf(
                    tr("Gebaut für") to tr("Geräte, deren Chip ein Format nicht kann – z. B. Xvid auf manchen Sony-Fernsehern (Chip zeigt dort schwarz)"),
                    tr("Getestet") to "$sony: " + tr("gut bei Xvid (Version 112)") + " · $philips: " + tr("schwarz bei Xvid, 4K zu schwer") + " · $mibox: $open"),
                "pic" to listOf(tr("Getestet") to "$philips: " + tr("mit mpv") + " · $mibox: $open · $sony: $open"),
            )
        }
        var cur by remember { mutableStateOf("warn") }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .onPreviewKeyEvent { ev -> if (ev.key == Key.Back) { if (ev.type == KeyEventType.KeyUp) onClose(); true } else false },
            contentAlignment = Alignment.Center) {
            Row(Modifier.fillMaxWidth(0.82f).fillMaxHeight(0.82f).background(Pop.Bg, RoundedCornerShape(28.dp)).trapFocus().padding(22.dp)) {
                Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text(tr("Welcher Decoder wofür?"), color = Color.White, fontFamily = Figtree, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp, bottom = 10.dp))
                    items.forEach { e ->
                        if (e.key == "-") PopLine()
                        else PopRow(e.title, { }, if (e.key == "warn") Modifier.focusRequester(first) else Modifier,
                            leading = if (e.tagKind == warn && e.key == "warn") Icons.Outlined.WarningAmber else null,
                            checked = false, onFocus = { cur = e.key })
                    }
                    PopNote(tr("▲▼ wählen · Zurück schließt"))
                }
                Spacer(Modifier.width(20.dp))
                val e = items.first { it.key == cur }
                Column(Modifier.weight(1f).fillMaxHeight().background(Pop.Card, RoundedCornerShape(22.dp)).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(26.dp)) {
                    Text(e.title, color = Color.White, fontFamily = Figtree, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val (tb, tf) = when (e.tagKind) { ok -> Color(0xFF1D3B2A) to Color(0xFF9FE0B4); test -> Color(0xFF2C2A14) to Color(0xFFF2D27A); else -> Color(0xFF3D1A1A) to Color(0xFFF7A8A8) }
                    Text(e.tag, color = tf, fontFamily = Figtree, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(tb, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 3.dp))
                    Spacer(Modifier.height(16.dp))
                    e.text.forEach { t ->
                        Text(t, color = Color(0xFFC3CCD8), fontFamily = Figtree, fontSize = 15.sp, lineHeight = 22.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    (e.facts + (chips[e.key] ?: emptyList())).forEach { (k, v) ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(k, color = Pop.Dim, fontFamily = Figtree, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(150.dp))
                            Text(v, color = Color(0xFFC3CCD8), fontFamily = Figtree, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
    }

    /** Testanzeige: was der Player gerade im Hintergrund tut (Variante, Decoder, Bilder, Zeitabweichung, CPU). */
    @Composable
    private fun TestOverlay(s: PlaybackSession, modifier: Modifier) {
        val ctx = this@PlayerActivity
        var rows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        LaunchedEffect(s) {
            var lastCpu = -1L; var lastAt = 0L
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            while (true) {
                val e = s.engine
                // CPU der App aus /proc/self/stat (utime + stime in Ticks zu 10 ms)
                val cpu = withContext(Dispatchers.IO) { runCatching {
                    val f = java.io.File("/proc/self/stat").readText().substringAfter(") ").split(' ')
                    f[11].toLong() + f[12].toLong()
                }.getOrNull() }
                val now = android.os.SystemClock.elapsedRealtime()
                val cpuText = if (cpu != null && lastCpu >= 0 && now > lastAt) "%d %%".format((cpu - lastCpu) * 10 * 100 / (now - lastAt) / cores) else "-"
                if (cpu != null) { lastCpu = cpu; lastAt = now }
                val variant = PlayerSettings.xvidLabel(PlayerSettings.decoderFor(ctx, s.info)) + " (" + PlayerSettings.decoderSource(ctx, s.info) + ")"
                rows = listOf("Variante" to variant, "Datei" to "${s.info.container ?: "-"} · ${s.info.videoCodec ?: "-"} · ${s.info.audioCodec ?: "-"}") +
                    e.testInfo() + listOf("Position" to "%.1f s".format(java.util.Locale.US, s.position() / 1000.0), "CPU App" to cpuText,
                        "Antwortet" to if (e.responding) "ja" else "nein")
                delay(500)
            }
        }
        Column(modifier.width(420.dp).background(Color(0xE01C1E22), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(tr("Testanzeige"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
            rows.forEach { (k, v) ->
                Row {
                    Text(k, color = Color(0xFF9AA3AD), fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.width(150.dp))
                    Text(v, color = Color(0xFFE6E6E6), fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun NextCard(n: PlexMediaItem, countdown: Int?, modifier: Modifier, focus: FocusRequester, onPlay: () -> Unit, onDismiss: () -> Unit) {
        Column(modifier.width(400.dp).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(18.dp)) {
            Kicker(if (countdown != null) tr("Nächste Folge in %d s").format(countdown) else tr("Nächste Folge"))
            Spacer(Modifier.height(6.dp))
            Text(n.episodeLine ?: n.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(tr("Jetzt abspielen"), onPlay, icon = Icons.Outlined.PlayArrow, modifier = Modifier.focusRequester(focus))
                GlassChip(tr("Abspann ansehen"), onDismiss)
            }
        }
    }

    @Composable
    private fun SuggestCard(kbps: Int, modifier: Modifier, onAccept: () -> Unit, onDecline: () -> Unit) {
        val f = remember { FocusRequester() }
        // Fokus festhalten: schließt sich gerade ein Menü oder geht die Leiste auf, holt sich das Fenster den Fokus zurück
        var hasFocus by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(50); while (true) { if (!hasFocus) runCatching { f.requestFocus() }; delay(300) } }
        Column(modifier.width(560.dp).frosted(RoundedCornerShape(24.dp)).onFocusChanged { hasFocus = it.hasFocus }.trapFocus().padding(20.dp)) {
            Text(tr("Die Wiedergabe stockt."), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(tr("Auf %s umwandeln lassen? Das Bild wird etwas schlechter, läuft aber flüssig.").format(PlayerSettings.qualityName(kbps)),
                color = MediaUi.Soft, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(tr("Umwandeln"), onAccept, icon = Icons.Outlined.HighQuality, modifier = Modifier.focusRequester(f))
                GlassChip(tr("Original behalten"), onDecline)
            }
        }
    }

    @Composable
    private fun ErrorBox(text: String, onClose: () -> Unit) {
        val f = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(50); runCatching { f.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(560.dp).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text, color = Color.White, fontSize = 18.sp)
                Spacer(Modifier.height(20.dp))
                GlassChip(tr("Zurück"), onClose, modifier = Modifier.focusRequester(f))
            }
        }
    }
}

// ================================================================================== Datenfluss (Leiste)

internal fun mbit(bps: Long?): String = when {
    bps == null -> "–"
    bps >= 10_000_000 -> "%d Mbit/s".format(bps / 1_000_000)
    bps >= 1_000_000 -> "%.1f Mbit/s".format(I18n.locale, bps / 1_000_000f)
    else -> "%d kbit/s".format(bps / 1000)
}

@Composable
internal fun Sparkline(values: List<Float>, color: Color, reference: Float?, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 0f).coerceAtLeast(reference ?: 0f).coerceAtLeast(0.5f) * 1.1f
        val dx = size.width / (values.size - 1)
        val path = androidx.compose.ui.graphics.Path()
        values.forEachIndexed { i, v ->
            val x = i * dx; val y = size.height - size.height * (v / max)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
        reference?.let { r ->
            val y = size.height - size.height * (r / max)
            drawLine(Color.White.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        }
    }
}

/** Aufgeklapptes Detail: Verlauf, Film-Bitrate (gestrichelt), Puffer, Verbindung. */
@Composable
internal fun BandwidthPanel(history: List<Float>, now: Long?, stream: Long?, buffer: Float?, local: Boolean, transcoded: Boolean, modifier: Modifier,
                            title: String = tr("Datenfluss vom Server")) {
    // Rauchglas: dunkel und durchscheinend (das Bild bleibt sichtbar), flach – Werte in zwei Spalten
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.width(340.dp).smokyGlass(shape)
        .padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(mbit(now), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Sparkline(history, MediaUi.Orange, stream?.let { it / 1_000_000f }, Modifier.fillMaxWidth().height(28.dp))
        Spacer(Modifier.height(6.dp))
        @Composable fun cell(k: String, v: String, m: Modifier) = Column(m) {
            Text(k, color = MediaUi.Dim, fontSize = 10.sp, maxLines = 1); Text(v, color = Color.White, fontSize = 12.sp, maxLines = 1)
        }
        Row {
            cell(tr("Film-Bitrate (gestrichelt)"), mbit(stream), Modifier.weight(1f))
            cell(tr("Puffer"), buffer?.let { "%d s".format(it.toInt()) } ?: "–", Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        cell(tr("Verbindung"), (if (local) tr("Lokal") else tr("Fernzugriff")) + " · " + (if (transcoded) tr("Transkodiert") else tr("Original")), Modifier)
    }
}

