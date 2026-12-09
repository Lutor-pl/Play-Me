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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Forward30
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
        setContent { PlayerScreen(key, start) }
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
    inner class PlaybackSession(val info: PlexPlayback, var engine: VideoEngine, engineName: String, val reason: String) {
        var engineName by mutableStateOf(engineName)
        /** 0 = Original (Direct Play), sonst kbit/s des umgewandelten Streams. */
        var kbps by mutableIntStateOf(if (info.local) 0 else initialQuality())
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
        /** Wann zuletzt geladen/gesprungen wurde – Puffern direkt danach zählt nicht als Stocken. */
        var settleAt = System.currentTimeMillis()

        init {
            val t = PlayerSettings.titleFit(this@PlayerActivity, info.titleKey)
            fit = t.fit; zoom = t.zoom; zoomX = t.zoomX; zoomY = t.zoomY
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
            PlayerSettings.setTitleFit(this@PlayerActivity, info.titleKey, fit, zoom, zoomX, zoomY)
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

    private fun createEngine(name: String, hwVideo: Boolean = true): Pair<VideoEngine, String> {
        if (name == PlayerSettings.ENGINE_MPV && PlayerSettings.mpvSupported) {
            runCatching { return MpvEngine(this, PlayerSettings.passthrough(this), hwVideo) to PlayerSettings.ENGINE_MPV }
        }
        return Media3Engine(this, PlayerSettings.audioOutput(this)) to PlayerSettings.ENGINE_MEDIA3
    }

    // ------------------------------------------------------------------------------------------ Oberfläche

    @Composable
    private fun PlayerScreen(firstKey: String, firstStart: Long) {
        var loadError by remember { mutableStateOf<String?>(null) }
        var s by session
        /** Gerade gespielte Folge bzw. Film und Startposition (wechselt bei „Nächste Folge“). */
        var request by remember { mutableStateOf(firstKey to firstStart) }
        var viewKey by remember { mutableIntStateOf(0) }

        LaunchedEffect(request) {
            val (key, start) = request
            loadError = null
            val url = intent.getStringExtra(EXTRA_URL)
            val info = if (url != null) localPlayback(url, intent.getStringExtra(EXTRA_TITLE) ?: key, key,
                LocalProgress.position(this@PlayerActivity, key), intent.getStringExtra(EXTRA_SUB)) else plex.playback(key)
            if (info == null) { loadError = tr("Der Plex-Server antwortet nicht."); return@LaunchedEffect }
            val choice = EngineChooser.choose(this@PlayerActivity, info)
            val (engine, name) = createEngine(choice.engine, choice.hwVideo)
            val ps = PlaybackSession(info, engine, name, choice.reason)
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
                            val (e, n) = createEngine(name, EngineChooser.videoInHardware(cur.info))
                            cur.engine = e; cur.engineName = n
                            viewKey++
                            cur.startAt(pos)
                        },
                        playNext = { next ->
                            cur.finish(this@PlayerActivity)
                            s = null
                            request = next to 0L
                        },
                        exit = { leave() })
                }
            } else if (loadError == null) {
                MediaSpinner(Modifier.align(Alignment.Center))
            }
            loadError?.let { ErrorBox(it) { leave() } }
        }
    }

    private enum class Menu { None, Audio, Subtitles, Quality, Format, Engine }

    @Composable
    private fun Controls(s: PlaybackSession, switchEngine: (String) -> Unit, playNext: (String) -> Unit, exit: () -> Unit) {
        val ctx = this@PlayerActivity
        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(s.duration()) }
        var playing by remember { mutableStateOf(true) }
        var buffering by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }
        var osd by remember { mutableStateOf(true) }
        var menu by remember { mutableStateOf(Menu.None) }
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
        val chapters = if (localId != null) localChapters else s.info.chapters
        // Bandbreite: was gerade vom Server ankommt (1× pro Sekunde)
        val bwHistory = remember { androidx.compose.runtime.mutableStateListOf<Float>() }
        var bwNow by remember { mutableStateOf<Long?>(null) }
        var bwStream by remember { mutableStateOf<Long?>(null) }
        var bwBuffer by remember { mutableStateOf<Float?>(null) }
        var bwOpen by remember { mutableStateOf(false) }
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
        val inIntro = introMode == "button" && intro != null && position >= intro.startMs && position < intro.endMs - 1500
        val showNext = next != null && !nextDismissed && duration > 0 &&
            (position >= (credits?.startMs ?: Long.MAX_VALUE) || duration - position <= 30_000)

        fun touch() { touched = System.currentTimeMillis() }
        fun seekBy(delta: Long) {
            val base = seekTarget ?: position
            seekTarget = (base + delta).coerceIn(0, (duration - 2000).coerceAtLeast(0))
            seekStamp = System.currentTimeMillis(); osd = true; touch()
        }
        fun togglePlay() {
            if (playing) { s.engine.pause(); playing = false; s.report("paused") } else { s.engine.play(); playing = true; s.report("playing") }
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
            while (true) {
                val e = s.engine
                position = s.position(); duration = s.duration()
                // Wächter: Wiedergabe soll laufen, aber die Zeit steht (meist hängender Ton) → mpv-Ton zurücksetzen
                val shouldRun = playing && seekTarget == null && menu == Menu.None
                if (shouldRun && position == lastPosSeen && System.currentTimeMillis() - s.settleAt > 4000) {
                    if (stuckSince == 0L) stuckSince = System.currentTimeMillis()
                    if (!audioFixed && System.currentTimeMillis() - stuckSince > 6000) {
                        audioFixed = true
                        (e as? MpvEngine)?.audioFallback()
                        s.settleAt = System.currentTimeMillis()
                    }
                } else stuckSince = 0L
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
                            audio.firstOrNull { it.lang == l }?.takeIf { !it.selected }?.let { e.select(TrackKind.Audio, it.id) }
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
                // Android-Player scheitert am Format → mpv übernimmt an derselben Stelle
                if (error != null && s.engineName == PlayerSettings.ENGINE_MEDIA3 && PlayerSettings.mpvSupported && !autoSwitched) {
                    autoSwitched = true; error = null; tracksApplied = false; switchEngine(PlayerSettings.ENGINE_MPV)
                }
                // Vorspann automatisch überspringen (einmal pro Folge; zurückspulen in den Vorspann bleibt möglich)
                if (introMode == "auto" && !introSkipped && intro != null && position >= intro.startMs && position < intro.endMs - 1500) {
                    introSkipped = true; s.seek(intro.endMs)
                }
                // Nächste Folge rechtzeitig nachladen
                if (!nextLoaded && s.info.item.isEpisode && duration > 0 && duration - position < 120_000) {
                    nextLoaded = true
                    next = plex.nextEpisode(s.info)
                }
                if (e.isEnded) {
                    val n = next
                    if (n?.ratingKey != null && !nextDismissed) { playNext(n.ratingKey!!); return@LaunchedEffect }
                    s.finish(ctx); exit(); return@LaunchedEffect
                }
                if (++tick % 40 == 0 && e.isPlaying) s.report("playing") // alle 10 s
                delay(250)
            }
        }
        // Countdown „Nächste Folge“
        LaunchedEffect(showNext) {
            if (!showNext) { countdown = 10; return@LaunchedEffect }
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
                                menu != Menu.None -> menu = Menu.None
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

            // Datenfluss-Fenster: über der Leiste, solange sie sichtbar ist, sonst unten rechts in der Ecke
            if (bwOpen) Box(Modifier.fillMaxSize()) {
                BandwidthPanel(bwHistory, bwNow, bwStream, bwBuffer, bwLocal || s.info.local, s.transcodeSession != null,
                    Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (!osd) 28.dp else if (chaptersOpen) 210.dp else 150.dp),
                    // Play Me spielt eigene Dateien ab, ohne Server
                    title = if (s.info.local) tr("Datenfluss") else tr("Datenfluss vom Server"))
            }
            AnimatedVisibility(osd || seekTarget != null, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    TopBar(s, position, duration, Modifier.align(Alignment.TopCenter))
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 18.dp)
                    ) {
                        // Gleiches Rauchglas wie das Datenfluss-Fenster – der Film scheint durch
                        Column(Modifier.fillMaxWidth().smokyGlass(RoundedCornerShape(24.dp))
                            .focusProperties { canFocus = menu == Menu.None && suggestQuality == null }.focusGroup()
                            .padding(horizontal = 18.dp, vertical = 10.dp)) {
                            ProgressLine(seekTarget ?: position, duration, seekTarget != null, intro, credits, onSeek = { seekBy(it) })
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth().onPreviewKeyEvent { ev ->
                                // ▼ unter den Knöpfen: Kapitel-Kacheln einblenden
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && !chaptersOpen) {
                                    android.util.Log.i("AmoenusPlayer", "Kapitel: ${chapters.size}")
                                    if (chapters.size > 1) { chaptersOpen = true; touch(); true }
                                    else {
                                        // Ohne Kapitel sagen, warum nichts kommt
                                        android.widget.Toast.makeText(this@PlayerActivity, tr("Dieser Titel hat keine Kapitel."), android.widget.Toast.LENGTH_SHORT).show()
                                        touch(); true
                                    }
                                } else false
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GlassChip(tr("Von vorne"), { s.seek(0); touch() }, icon = Icons.Outlined.RestartAlt, height = 30.dp, fontSize = 12f)
                                    GlassChip(tr("Bildformat"), { menu = Menu.Format }, icon = Icons.Outlined.AspectRatio, height = 30.dp, fontSize = 12f)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    GlassChip(null, { seekBy(-10_000) }, icon = Icons.Outlined.Replay10, height = 36.dp)
                                    GlassChip(null, { togglePlay() }, icon = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        height = 46.dp, modifier = Modifier.focusRequester(playFocus))
                                    GlassChip(null, { seekBy(30_000) }, icon = Icons.Outlined.Forward30, height = 36.dp)
                                    if (next != null) GlassChip(null, { next?.ratingKey?.let(playNext) }, icon = Icons.Outlined.SkipNext, height = 36.dp)
                                }
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                    BandwidthChip(bwNow, bwHistory) { bwOpen = !bwOpen; touch() }
                                    GlassChip(null, { menu = Menu.Audio }, icon = Icons.Outlined.Audiotrack, height = 30.dp)
                                    GlassChip(null, { menu = Menu.Subtitles }, icon = Icons.Outlined.ClosedCaption, height = 30.dp)
                                    // Qualität (Umwandeln) gibt es nur beim Plex-Server, nicht bei Dateien
                                    if (!s.info.local) GlassChip(null, { menu = Menu.Quality }, icon = Icons.Outlined.HighQuality, height = 30.dp)
                                    GlassChip(null, { menu = Menu.Engine }, icon = Icons.Outlined.PlayCircle, height = 30.dp)
                                }
                            }
                            if (chaptersOpen && chapters.size > 1) Chapters(chapters, position, if (localId != null) LocalImages else images,
                                onPick = { s.seek(it.startMs); touch() }, onActivity = { touch() },
                                onClose = { chaptersOpen = false; runCatching { playFocus.requestFocus() } })
                        }
                    }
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
                NextCard(n, countdown, Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp),
                    focus = nextFocus, onPlay = { n.ratingKey?.let(playNext) }, onDismiss = { nextDismissed = true })
            }

            // Vorschlag bei Stocken – nie automatisch umschalten
            suggestQuality?.let { q ->
                SuggestCard(q, Modifier.align(Alignment.TopCenter).padding(top = 40.dp),
                    onAccept = { changeQuality(q) }, onDecline = { suggestQuality = null; suggestionDeclined = true })
            }

            error?.let { if (!(s.engineName == PlayerSettings.ENGINE_MEDIA3 && PlayerSettings.mpvSupported)) ErrorBox(tr("Wiedergabe fehlgeschlagen") + " ($it)", exit) }

            AnimatedVisibility(menu != Menu.None, Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
                when (menu) {
                    Menu.Audio, Menu.Subtitles -> {
                        val kind = if (menu == Menu.Audio) TrackKind.Audio else TrackKind.Subtitle
                        val title = if (kind == TrackKind.Audio) tr("Ton") else tr("Untertitel")
                        if (s.kbps == 0) {
                            val tracks = remember(menu) { s.engine.tracks(kind) }
                            val entries = buildList {
                                if (kind == TrackKind.Subtitle) add(Triple<String?, String, Boolean>(null, tr("Aus"), tracks.none { it.selected }))
                                tracks.forEach { add(Triple(it.id, it.label, it.selected)) }
                            }
                            SideMenu(title, entries.map { it.second to it.third }) { i ->
                                s.engine.select(kind, entries[i].first); menu = Menu.None
                            }
                        } else {
                            // Umgewandelter Stream: Spur auf dem Server wählen und neu anfordern
                            val streams = if (kind == TrackKind.Audio) s.info.media.audio else s.info.media.subtitles
                            val entries = buildList {
                                if (kind == TrackKind.Subtitle) add(Triple<Long?, String, Boolean>(null, tr("Aus"), streams.none { it.selected }))
                                streams.forEach { add(Triple(it.id, it.extendedDisplayTitle ?: it.displayTitle ?: it.language ?: "?", it.selected)) }
                            }
                            val scope = rememberCoroutineScope()
                            SideMenu(title, entries.map { it.second to it.third }) { i ->
                                val id = entries[i].first
                                val audioId = if (kind == TrackKind.Audio) id else s.info.media.audio.firstOrNull { it.selected }?.id
                                val subId = if (kind == TrackKind.Subtitle) id else s.info.media.subtitles.firstOrNull { it.selected }?.id
                                menu = Menu.None
                                scope.launch { plex.selectStreams(s.info, audioId, subId); s.startAt(s.position()) }
                            }
                        }
                    }
                    Menu.Quality -> {
                        val orig = s.info.media.bitrate
                        val qs = PlayerSettings.QUALITIES.filter { it == 0 || orig == null || it < orig }
                        SideMenu(tr("Qualität"), qs.map { q ->
                            val label = if (q == 0) PlayerSettings.qualityName(0) + (orig?.let { " · " + PlayerSettings.qualityName(it).substringBefore(" ·") } ?: "")
                                else PlayerSettings.qualityName(q)
                            label to (q == s.kbps)
                        }) { i -> menu = Menu.None; changeQuality(qs[i]) }
                    }
                    Menu.Format -> FormatMenu(s) { menu = Menu.None }
                    Menu.Engine -> {
                        val auto = remember { autoChoice(s.info) }
                        val options = buildList {
                            add(PlayerSettings.ENGINE_AUTO to tr("Automatisch") + " · " + (if (auto == PlayerSettings.ENGINE_MPV) "mpv" else "Android"))
                            if (PlayerSettings.mpvSupported) add(PlayerSettings.ENGINE_MPV to tr("mpv – alle Formate"))
                            add(PlayerSettings.ENGINE_MEDIA3 to tr("Android-Player (Media3)"))
                        }
                        EngineMenu(options, current = s.engineName, stored = PlayerSettings.titleEngine(ctx, s.info.titleKey), remember = rememberEngine, reason = s.reason,
                            onRemember = { on ->
                                rememberEngine = on
                                PlayerSettings.setTitleEngine(ctx, s.info.titleKey, if (on) s.engineName else null)
                            },
                            onPick = { choice ->
                                menu = Menu.None
                                val target = if (choice == PlayerSettings.ENGINE_AUTO) {
                                    PlayerSettings.setTitleEngine(ctx, s.info.titleKey, null); rememberEngine = false
                                    auto
                                } else {
                                    if (rememberEngine) PlayerSettings.setTitleEngine(ctx, s.info.titleKey, choice)
                                    choice
                                }
                                if (target != s.engineName) { tracksApplied = false; switchEngine(target) }
                            })
                    }
                    Menu.None -> Unit
                }
            }
        }
    }

    /** Was „Automatisch“ für diesen Titel wählen würde (ohne gemerkte Wahl und Grundeinstellung). */
    private fun autoChoice(info: PlexPlayback): String {
        val stored = PlayerSettings.titleEngine(this, info.titleKey)
        val base = PlayerSettings.engine(this)
        PlayerSettings.setTitleEngine(this, info.titleKey, PlayerSettings.ENGINE_AUTO)
        val r = EngineChooser.choose(this, info).engine
        PlayerSettings.setTitleEngine(this, info.titleKey, stored)
        return if (base == PlayerSettings.ENGINE_AUTO || base == PlayerSettings.ENGINE_PLEX) r else r
    }

    // ---------------------------------------------------------------- Bausteine

    @Composable
    private fun TopBar(s: PlaybackSession, position: Long, duration: Long, modifier: Modifier) {
        val item = s.info.item
        val now = remember(position / 30_000) { Date() }
        val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT, I18n.locale) }
        Row(
            modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                .padding(start = 56.dp, end = 56.dp, top = 30.dp, bottom = 56.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(item.displayTitle, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.episodeLine?.let { Text(it, color = MediaUi.Soft, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(6.dp))
                Text(techLine(s), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(fmt.format(now), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                if (duration > 0) Text(tr("Endet um %s").format(fmt.format(Date(now.time + (duration - position).coerceAtLeast(0)))),
                    color = MediaUi.Soft.copy(alpha = 0.8f), fontSize = 13.sp)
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
    private fun ProgressLine(position: Long, duration: Long, seeking: Boolean, intro: PlexMarker?, credits: PlexMarker?, onSeek: (Long) -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        Column(
            Modifier.fillMaxWidth().focusable(interactionSource = interaction)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft -> { onSeek(-10_000); true }
                        Key.DirectionRight -> { onSeek(30_000); true }
                        else -> false
                    }
                }
        ) {
            Canvas(Modifier.fillMaxWidth().height(if (focused || seeking) 18.dp else 12.dp)) {
                val h = if (focused || seeking) 6.dp.toPx() else 4.dp.toPx()
                val y = size.height / 2
                drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
                // Vorspann und Abspann dezent markieren
                if (duration > 0) for (mk in listOfNotNull(intro, credits)) {
                    val x0 = size.width * mk.startMs / duration; val x1 = size.width * mk.endMs.coerceAtMost(duration) / duration
                    drawRect(Color.White.copy(alpha = 0.25f), Offset(x0, y - h / 2), Size((x1 - x0).coerceAtLeast(2f), h))
                }
                drawRoundRect(MediaUi.Orange, Offset(0f, y - h / 2), Size(size.width * frac, h), CornerRadius(h / 2))
                if (focused || seeking) drawCircle(Color.White, radius = 8.dp.toPx(), center = Offset(size.width * frac, y))
            }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(time(position), color = Color.White, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text("-" + time((duration - position).coerceAtLeast(0)), color = MediaUi.Soft, fontSize = 13.sp)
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

    @Composable
    private fun MenuPanel(content: @Composable ColumnScope.() -> Unit) {
        // Gleiches Mattglas-Fenster wie in den Einstellungen des Launchers
        Column(
            Modifier.padding(28.dp).fillMaxHeight().width(Glass.PanelWidth + 40.dp)
                .frosted(RoundedCornerShape(24.dp))
                .trapFocus().padding(vertical = 14.dp, horizontal = 12.dp),
            content = content,
        )
    }

    /** Auswahl am rechten Rand im Glas-Stil. */
    @Composable
    private fun SideMenu(title: String, entries: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
        MenuPanel {
            FrostTitle(title)
            if (entries.isEmpty()) Text(tr("Keine Spuren vorhanden"), color = MediaUi.Dim, fontSize = 15.sp, modifier = Modifier.padding(12.dp).focusRequester(first).focusable())
            val start = entries.indexOfFirst { it.second }.coerceAtLeast(0)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
                itemsIndexed(entries) { i, (label, selected) ->
                    MenuRow(label, selected, if (i == start) Modifier.focusRequester(first) else Modifier) { onPick(i) }
                }
            }
        }
    }

    @Composable
    private fun MenuRow(label: String, selected: Boolean, modifier: Modifier = Modifier, trailing: String? = null, onClick: () -> Unit) {
        // Gleiche Zeile wie im Launcher: Auswahlpunkt, Text, rechts der Wert
        GlassRow(label, onClick, modifier, leading = { RadioDot(selected) }, value = trailing)
    }

    /** Bildformat: Original, Füllen, Strecken, Zoom (◀ ▶ stufenlos). Gilt für den ganzen Film bzw. die Serie. */
    @Composable
    private fun FormatMenu(s: PlaybackSession, onClose: () -> Unit) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
        MenuPanel {
            FrostTitle(tr("Bildformat"))
            Text(tr("Gilt für diesen Film bzw. die ganze Serie"), color = Glass.TextDim, fontSize = Glass.RowSub, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            listOf(
                VideoFit.Original to tr("Original – mit Balken"),
                VideoFit.Fill to tr("Füllen – ohne Balken, Rand abgeschnitten"),
                VideoFit.Stretch to tr("Strecken – ganzer Bildschirm, verzerrt"),
            ).forEach { (fit, label) ->
                MenuRow(label, s.fit == fit, if (s.fit == fit) Modifier.focusRequester(first) else Modifier) {
                    s.fit = fit; s.zoom = 1f; s.zoomX = 1f; s.zoomY = 1f; s.applyFit(); onClose()
                }
            }
            // Stufenloser Zoom (beide Achsen, nur Breite, nur Höhe): ◀ ▶ ändert sofort sichtbar, OK schließt
            ZoomRow(s, VideoFit.Zoom, tr("Zoom  ◀ ▶"), first, onClose)
            ZoomRow(s, VideoFit.ZoomH, tr("Zoomen horizontal  ◀ ▶"), first, onClose)
            ZoomRow(s, VideoFit.ZoomV, tr("Zoomen vertikal  ◀ ▶"), first, onClose)
        }
    }

    @Composable
    private fun ZoomRow(s: PlaybackSession, mode: VideoFit, label: String, first: FocusRequester, onClose: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val active = s.fit == mode || (mode == VideoFit.ZoomH && s.fit == VideoFit.ZoomV && s.zoomX > 1.001f) ||
            (mode == VideoFit.ZoomV && s.fit == VideoFit.ZoomH && s.zoomY > 1.001f)
        val zshape = RoundedCornerShape(17.dp)
        Row(
            Modifier.padding(top = 7.dp).fillMaxWidth().glassFocus(focused, zshape)
                .background(if (focused) Color.Transparent else Color.White.copy(alpha = 0.11f), zshape)
                .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.16f), zshape)
                .then(if (active) Modifier.focusRequester(first) else Modifier)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = when (ev.key) { Key.DirectionLeft -> -0.02f; Key.DirectionRight -> 0.02f; else -> return@onPreviewKeyEvent false }
                    // Horizontal und vertikal haben je einen eigenen Wert und bleiben beim Wechsel zwischen beiden erhalten
                    val axes = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
                    when (mode) {
                        VideoFit.ZoomH -> { if (!axes) { s.zoomX = 1f; s.zoomY = 1f }; s.zoomX = (s.zoomX + step).coerceIn(1f, 1.6f) }
                        VideoFit.ZoomV -> { if (!axes) { s.zoomX = 1f; s.zoomY = 1f }; s.zoomY = (s.zoomY + step).coerceIn(1f, 1.6f) }
                        else -> { val base = if (s.fit == mode) s.zoom else 1f; s.zoom = (base + step).coerceIn(1f, 1.6f) }
                    }
                    s.fit = mode; s.applyFit()
                    true
                }
                .clickable(interactionSource = interaction, indication = null) {
                    if (s.fit != mode) {
                        val axes = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
                        val toAxes = mode == VideoFit.ZoomH || mode == VideoFit.ZoomV
                        if (!(axes && toAxes)) { s.zoom = 1f; s.zoomX = 1f; s.zoomY = 1f }
                        s.fit = mode; s.applyFit()
                    }
                    onClose()
                }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides (if (focused) MediaUi.FocusText else Color.White)) {
                Box(Modifier.size(Glass.IconBox), contentAlignment = Alignment.Center) { RadioDot(active) }
            }
            Text(label, color = if (focused) MediaUi.FocusText else Color.White, fontSize = Glass.RowTitle, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 10.dp).weight(1f))
            val axesOn = s.fit == VideoFit.ZoomH || s.fit == VideoFit.ZoomV
            val shown = when (mode) {
                VideoFit.ZoomH -> if (axesOn) s.zoomX else 1f
                VideoFit.ZoomV -> if (axesOn) s.zoomY else 1f
                else -> if (active) s.zoom else 1f
            }
            Text("%d %%".format((shown * 100 + 0.5f).toInt()), color = (if (focused) MediaUi.FocusText else Color.White).copy(alpha = 0.68f), fontSize = Glass.RowValue)
        }
    }

    @Composable
    private fun EngineMenu(options: List<Pair<String, String>>, current: String, stored: String?, remember: Boolean, reason: String,
                           onRemember: (Boolean) -> Unit, onPick: (String) -> Unit) {
        val first = androidx.compose.runtime.remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
        MenuPanel {
            Text(tr("Player"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
            Text(tr("Jetzt: %s").format((if (current == PlayerSettings.ENGINE_MPV) "mpv" else "Android") + " – " + reason),
                color = MediaUi.Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
            val active = stored?.takeIf { it != PlayerSettings.ENGINE_AUTO } ?: PlayerSettings.ENGINE_AUTO
            options.forEach { (key, label) ->
                MenuRow(label, key == active, if (key == active) Modifier.focusRequester(first) else Modifier) { onPick(key) }
            }
            Spacer(Modifier.height(10.dp))
            MenuRow(tr("Für diesen Titel merken"), false, trailing = if (remember) tr("An") else tr("Aus")) { onRemember(!remember) }
        }
    }

    @Composable
    private fun NextCard(n: PlexMediaItem, countdown: Int, modifier: Modifier, focus: FocusRequester, onPlay: () -> Unit, onDismiss: () -> Unit) {
        Column(modifier.width(400.dp).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(18.dp)) {
            Kicker(tr("Nächste Folge in %d s").format(countdown))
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
        LaunchedEffect(Unit) { delay(50); runCatching { f.requestFocus() } }
        Column(modifier.width(560.dp).frosted(RoundedCornerShape(24.dp)).trapFocus().padding(20.dp)) {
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

@Composable
internal fun BandwidthChip(bps: Long?, @Suppress("UNUSED_PARAMETER") history: List<Float>, onClick: () -> Unit) {
    // Starr: feste Breite (springt nicht, wenn die Zahl länger wird), ohne Verlaufskurve
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (focused) MediaUi.FocusText else Color.White
    Row(
        Modifier.height(30.dp).width(116.dp)
            .background(if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.12f), RoundedCornerShape(15.dp))
            .border(1.dp, if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.28f), RoundedCornerShape(15.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Download, null, tint = fg, modifier = Modifier.size(15.dp))
        Text(" " + mbit(bps), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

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

