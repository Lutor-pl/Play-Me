// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * „Mediatheken“: eigene Oberfläche für den Plex-Server im Amoenus-Glasdesign – Startseite mit Reihen,
 * ausklappbares Menü, Seiten je Mediathek (Empfehlungen, Mediathek, Kategorien), Detailseiten und Suche.
 * Erreichbar über die erste Kachel der Favoritenleiste; der Launcher selbst bleibt unverändert.
 */
class MediaActivity : ComponentActivity() {
    companion object {
        /** So lange bleiben die Mediatheken im Hintergrund erhalten (3 Minuten). */
        private const val IDLE_CLOSE_MS = 3 * 60_000L
        private const val EXTRA_DETAIL = "detail_key"
        private const val EXTRA_TYPE = "detail_type"
        private const val EXTRA_EPISODE = "detail_episode"

        /** Mediatheken direkt auf der Detailseite eines Titels öffnen (z. B. nach dem Player). */
        fun openDetail(context: android.content.Context, ratingKey: String, type: String, episodeKey: String?) {
            context.startActivity(Intent(context, MediaActivity::class.java).putExtra(EXTRA_DETAIL, ratingKey).putExtra(EXTRA_TYPE, type)
                .putExtra(EXTRA_EPISODE, episodeKey).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private lateinit var plex: PlexEngine
    private lateinit var library: PlexLibrary
    private lateinit var images: PlexImages
    /** Zählt hoch, wenn man aus dem Player zurückkommt → Fortschritt neu laden. */
    private val refresh = mutableIntStateOf(0)
    /** Startseite der Oberfläche (ändert sich, wenn die Mediatheken mit einer Detailseite neu geöffnet werden). */
    private val route = androidx.compose.runtime.mutableStateOf<MediaRoute>(MediaRoute.Home)
    private val routeNonce = mutableIntStateOf(0)

    private fun routeFrom(i: Intent?): MediaRoute {
        val key = i?.getStringExtra(EXTRA_DETAIL) ?: return MediaRoute.Home
        val type = i.getStringExtra(EXTRA_TYPE) ?: "movie"
        val stub = PlexMediaItem(key = "/library/metadata/$key", ratingKey = key, type = type, title = "", summary = null, year = null,
            contentRating = null, rating = null, genres = emptyList(), duration = null, viewOffset = null, addedAt = null, thumb = null,
            art = null, grandparentTitle = null, grandparentArt = null, grandparentThumb = null, index = null, parentIndex = null,
            slug = null, grandparentSlug = null)
        return MediaRoute.Detail(stub, i.getStringExtra(EXTRA_EPISODE))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_DETAIL)) { route.value = routeFrom(intent); routeNonce.intValue++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MediaProcess.enter()
        Profiles.init(this)
        I18n.init(this)
        plex = PlexEngine(this)
        library = PlexLibrary(plex)
        images = PlexImages(this, library)
        route.value = routeFrom(intent)
        setContent { FigtreeText {
            androidx.compose.runtime.key(routeNonce.intValue) { MediaApp(
                source = library,
                images = images,
                refreshTick = refresh.intValue,
                actions = MediaActions(
                    // Nach dem Abspielen gilt wieder der Stand von Plex (neuer Fortschritt) – Markierungen vergessen
                    play = { key, start -> ProgressBus.marks.clear(); play(key, start) },
                    openInPlex = { item -> openInPlexApp(item) },
                    close = { finish() },
                ),
                startRoute = route.value,
            ) }
        } }
    }

    override fun onRestart() {
        super.onRestart()
        // Aus dem Player zurück: Fortschritt neu laden (das Kennzeichen bleibt für den Launcher stehen)
        if (PlayerSettings.isPlexDirty(this)) refresh.intValue++
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(closeIfIdle)
        MediaProcess.leave()
    }

    // Länger im Hintergrund (z. B. YouTube läuft): Mediatheken schließen, damit der Prozess endet und sein
    // Speicher anderen Apps zur Verfügung steht. Nicht, solange der Player darüber läuft.
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val closeIfIdle = object : Runnable {
        override fun run() {
            if (MediaProcess.players > 0) handler.postDelayed(this, 60_000) else finish()
        }
    }

    override fun onStart() {
        super.onStart()
        I18n.init(this)  // Sprache kann im Launcher umgestellt worden sein
        handler.removeCallbacks(closeIfIdle)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) handler.postDelayed(closeIfIdle, IDLE_CLOSE_MS)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) images.clear()
    }

    /**
     * Abspielen: eingebauter Player – oder die unter „Player-Auswahl“ gewählte App. Die Plex-App bekommt ihren
     * eigenen Link, andere Player (VLC, Kodi …) die Originaldatei vom Server samt Startposition.
     */
    private fun play(ratingKey: String, startMs: Long) {
        val ext = PlayerSettings.externalApp(this)
        if (ext == null) { PlayerActivity.start(this, ratingKey, startMs); return }
        lifecycleScope.launch {
            val ok = runCatching {
                if (ext == PLEX_APP) {
                    val item = library.item(ratingKey) ?: error("kein Titel")
                    val link = plex.deepLink(item) ?: error("kein Link")
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(PLEX_APP))
                } else {
                    val p = plex.playback(ratingKey) ?: error("keine Datei")
                    val pos = if (startMs >= 0) startMs else p.viewOffset
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(plex.directUrl(p)), "video/*").setPackage(ext)
                        .putExtra("title", p.item.displayTitle)
                        .putExtra("position", pos.toInt())          // MX Player, Just Player, VLC
                        .putExtra("from_start", startMs == 0L))
                }
            }.isSuccess
            // App fehlt oder kann es nicht → eingebauter Player
            if (!ok) PlayerActivity.start(this@MediaActivity, ratingKey, startMs)
        }
    }

    private fun openInPlexApp(item: PlexMediaItem) {
        val link = plex.deepLink(item)
        val ok = link != null && runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply { if (link.startsWith("plex://")) setPackage(PLEX_APP) })
        }.isSuccess
        if (!ok) runCatching {
            (packageManager.getLeanbackLaunchIntentForPackage(PLEX_APP) ?: packageManager.getLaunchIntentForPackage(PLEX_APP))
                ?.let { startActivity(it) }
        }
    }
}

private const val PLEX_APP = "com.plexapp.android"

/**
 * Eigener Prozess für Mediatheken und Player: Zählt die offenen Fenster. Ist das letzte zu und sind die
 * letzten Meldungen an Plex (Fortschritt, gesehen) verschickt, beendet sich der Prozess – so gibt er
 * seinen gesamten Speicher zurück, statt ihn im Launcher-Prozess festzuhalten.
 */
object MediaProcess {
    private var open = 0
    /** Läuft gerade der Player? Solange er offen ist, bleiben die Mediatheken darunter bestehen. */
    var players = 0
    private val pending = java.util.Collections.synchronizedList(mutableListOf<kotlinx.coroutines.Job>())
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun enter() { open++ }

    fun leave() {
        open = (open - 1).coerceAtLeast(0)
        if (open == 0) main.postDelayed(::tryExit, 1500)
    }

    /** Netzwerk-Arbeit, die vor dem Beenden noch fertig werden muss. */
    fun track(job: kotlinx.coroutines.Job) {
        pending += job
        job.invokeOnCompletion { pending -= job }
    }

    private fun tryExit(waited: Long = 0) {
        if (open > 0) return
        if (pending.isNotEmpty() && waited < 8000) { main.postDelayed({ tryExit(waited + 500) }, 500); return }
        // Nur im eigenen Prozess beenden – nie den Launcher
        val name = runCatching { java.io.File("/proc/self/cmdline").readText().trim('\u0000', ' ') }.getOrNull()
        if (name?.endsWith(":media") == true) android.os.Process.killProcess(android.os.Process.myPid())
    }
}

/** Was die Oberfläche nach außen auslösen kann. */
class MediaActions(
    val play: (ratingKey: String, startMs: Long) -> Unit,
    val openInPlex: (PlexMediaItem) -> Unit,
    val close: () -> Unit,
    /** Trailer abspielen; ohne Angabe wie ein Titel von vorn. */
    val playTrailer: ((String) -> Unit)? = null,
)
