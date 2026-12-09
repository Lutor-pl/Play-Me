// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Eine Mediathek (Ordner) auf dem Plex-Server, z. B. „Serien“ oder „Filme UHD“. */
data class PlexSection(val key: String, val title: String, val type: String) {
    val isShows get() = type == "show"
    /** Plex-Typnummer für Abfragen: 1 = Film, 2 = Serie. */
    val itemType get() = if (isShows) 2 else 1
}

/** Eine Reihe auf einer Seite (Weiterschauen, Zuletzt hinzugefügt …). */
data class PlexHub(val id: String, val title: String, val items: List<PlexMediaItem>)

data class PlexGenre(val key: String, val title: String)

/** Eine Ton- oder Untertitelspur laut Plex. */
data class PlexStream(
    val id: Long,
    val type: Int,                // 1 Bild, 2 Ton, 3 Untertitel
    val codec: String?,
    val language: String?,        // Anzeigename („Deutsch“)
    val languageCode: String?,    // „ger“
    val title: String?,
    val channels: Int?,
    val selected: Boolean,
    val default: Boolean,
    val forced: Boolean,
    val external: Boolean,
    val displayTitle: String?,
    val extendedDisplayTitle: String?,
    val bitDepth: Int?,
    val profile: String?,
    val colorTrc: String?,
    val dovi: Boolean,
    val doviProfile: Int?,
    val width: Int?,
    val height: Int?,
    val frameRate: Double?,
)

/** Technik einer Datei: Bild, Ton, Untertitel, Größe. */
data class PlexMediaInfo(
    val container: String?,
    val videoCodec: String?,
    val videoResolution: String?,
    val width: Int?,
    val height: Int?,
    val aspectRatio: Double?,
    val bitrate: Int?,
    val size: Long?,
    val videoStream: PlexStream?,
    val audio: List<PlexStream>,
    val subtitles: List<PlexStream>,
    /** Datei auf dem Server, Anzahl der Teile, Dauer und Mediathek – für „Dateiinfo“. */
    val file: String? = null,
    val parts: Int = 1,
    val durationMs: Long? = null,
    val library: String? = null,
) {
    val hdr: String? get() {
        val v = videoStream ?: return null
        return when {
            v.dovi -> "Dolby Vision"
            v.colorTrc == "smpte2084" -> "HDR10"
            v.colorTrc == "arib-std-b67" -> "HLG"
            else -> null
        }
    }

    /** „4K“, „1080p“, „720p“, „SD“. */
    val resolutionLabel: String? get() {
        val h = height ?: 0; val w = width ?: 0
        return when {
            w >= 3200 || h >= 1800 -> "4K"
            w >= 1800 || h >= 1000 -> "1080p"
            w >= 1200 || h >= 700 -> "720p"
            w > 0 || h > 0 -> "SD"
            else -> videoResolution?.let { r -> when (r.lowercase()) { "4k" -> "4K"; "1080", "720" -> "${r}p"; "sd", "480", "576" -> "SD"; else -> r } }
        }
    }
}

data class PlexMarker(val type: String, val startMs: Long, val endMs: Long)

/** Kapitel eines Films (vom Server, mit Vorschaubild, falls erzeugt). */
data class PlexChapter(val index: Int, val title: String?, val startMs: Long, val endMs: Long, val thumb: String?)

/**
 * Zugriff auf die Mediatheken des Plex-Servers für die Oberfläche „Mediatheken“:
 * Reihen, Gitter, Kategorien, Detailseiten, Suche, gesehen/ungesehen.
 */
/** Datenquelle der Mediatheken-Oberfläche (Plex-Server; in Tests eine Attrappe). */
interface MediaSource {
    /** Schriftzug-Logo vom Plex-Server; null = keins, dann Titeltext. */
    suspend fun logo(item: PlexMediaItem): Bitmap? = null
    fun cachedLogo(item: PlexMediaItem): Bitmap? = null
    /** Alle Titel einer Mediathek mit Genre, Regie, Darstellern und Gesehen-Stand – für „Für dich“. */
    suspend fun allItems(section: PlexSection): List<PlexMediaItem>? = page(section, 0, 5000, "titleSort", false, null)?.first
    /** Trailer (Plex-Extras, mit Plex Pass auch online von Plex) – ratingKey des Trailers oder null. */
    suspend fun trailer(item: PlexMediaItem): String? = null
    suspend fun sections(): List<PlexSection>?
    suspend fun continueWatching(): List<PlexMediaItem>?
    suspend fun recentlyAdded(section: PlexSection, count: Int): List<PlexMediaItem>?
    suspend fun inProgress(section: PlexSection): List<PlexMediaItem>?
    suspend fun recommendation(section: PlexSection): PlexMediaItem?
    suspend fun page(section: PlexSection, start: Int, size: Int, sort: String, unwatched: Boolean, genre: String?): Pair<List<PlexMediaItem>, Int>?
    suspend fun genres(section: PlexSection): List<PlexGenre>?
    /** Anfangsbuchstaben in Titel-Reihenfolge mit der Zahl der Titel je Buchstabe (für die Buchstaben-Leiste). */
    suspend fun firstCharacters(section: PlexSection, unwatched: Boolean, genre: String?): List<Pair<String, Int>>? = null
    suspend fun item(ratingKey: String): PlexMediaItem?
    suspend fun children(ratingKey: String): List<PlexMediaItem>?
    suspend fun onDeck(showKey: String): PlexMediaItem?
    suspend fun similar(ratingKey: String): List<PlexMediaItem>?
    suspend fun search(query: String): List<PlexHub>?
    suspend fun setWatched(ratingKey: String, watched: Boolean): Boolean
    suspend fun mediaInfo(ratingKey: String): PlexMediaInfo?
    /** Watchlist des Plex-Kontos: Titel auf dem eigenen Server und Zahl der Titel, die dort fehlen. */
    suspend fun watchlist(): Pair<List<PlexMediaItem>, Int>?
    suspend fun watchlistGuids(): Set<String>?
    suspend fun setWatchlist(item: PlexMediaItem, on: Boolean): Boolean
    // Konto
    suspend fun account(): PlexUser?
    suspend fun homeUsers(): List<PlexUser>?
    /** null = ok, sonst Fehlertext. */
    suspend fun switchUser(uuid: String, pin: String?): String?
    suspend fun servers(): List<PlexServerInfo>?
    suspend fun chooseServer(id: String?): Boolean
    /** Name des Servers, mit dem gerade gesprochen wird, und ob im Heimnetz. */
    fun serverLabel(): Pair<String?, Boolean>
    /** Zuletzt Geschautes des aktiven Benutzers, neueste zuerst. */
    suspend fun history(count: Int): List<HistoryEntry>? = null
    /** Auslastung des aktiven Servers (nur für den Besitzer), null = nicht verfügbar. */
    suspend fun serverStats(): ServerStats? = null
    /** Laufende Wiedergaben auf dem aktiven Server, null = nicht verfügbar. */
    suspend fun serverSessions(): List<ServerSession>? = null
    /** Geschwindigkeit vom Server zu diesem Gerät messen (Mbit/s), null = nicht möglich. */
    suspend fun measureSpeed(): Float? = null
    /** Letzter Fehler beim Laden der Watchlist (Diagnose), null = keiner bekannt. */
    fun watchlistError(): String? = null
    /** „Internet-Upload-Geschwindigkeit“ aus den Einstellungen des Plex-Servers (Mbit/s), null = nicht gesetzt. */
    suspend fun serverUploadMbit(): Int? = null
}

/** Eintrag im Verlauf: Titel und Zeitpunkt (ms). */
data class HistoryEntry(val item: PlexMediaItem, val viewedAt: Long)

/** Verlauf der Auslastung (älteste zuerst): CPU/RAM in %, Bandbreite in Mbit/s. */
data class ServerStats(
    val cpu: List<Float>, val cpuPlex: List<Float>, val ram: List<Float>, val ramPlex: List<Float>,
    val bwLocal: List<Float>, val bwRemote: List<Float>,
)

/** Eine laufende Wiedergabe auf dem Server. */
data class ServerSession(
    val user: String, val userThumb: String?, val item: PlexMediaItem, val player: String?, val local: Boolean,
    val state: String, val transcoding: Boolean, val tags: List<String>, val kbps: Int?, val viewOffset: Long, val duration: Long,
    val reason: String?,
)

/** Bilder für die Oberfläche. */
interface ImageSource {
    fun cached(path: String?, w: Int, h: Int): Bitmap?
    suspend fun load(path: String?, w: Int, h: Int): Bitmap?
    /** Bilder vorab auf den Speicher des Geräts holen (ohne sie zu entpacken) – für Reihen, die gleich kommen. */
    fun prefetch(paths: List<String>, w: Int, h: Int) {}
}

class PlexLibrary(val engine: PlexEngine) : MediaSource {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun <T> io(block: () -> T): T? = withContext(Dispatchers.IO) {
        runCatching { if (!engine.ensureServer()) null else block() }.getOrNull()
    }

    private fun container(path: String): JSONObject? = engine.get(path).optJSONObject("MediaContainer")

    override suspend fun sections(): List<PlexSection>? = io {
        val dirs = container("/library/sections")?.optJSONArray("Directory") ?: JSONArray()
        (0 until dirs.length()).mapNotNull { dirs.optJSONObject(it) }
            .filter { it.optString("type") == "movie" || it.optString("type") == "show" }
            .map { PlexSection(it.optString("key"), it.optString("title"), it.optString("type")) }
    }

    override suspend fun continueWatching(): List<PlexMediaItem>? = io {
        val hubs = container("/hubs/continueWatching")?.optJSONArray("Hub") ?: JSONArray()
        (0 until hubs.length()).flatMap { engine.metadata(hubs.optJSONObject(it)) }
    }

    /** Zuletzt hinzugefügt: bei Serien die Serien mit neuen Folgen (wie bei Plex), bei Filmen die Filme. */
    override suspend fun recentlyAdded(section: PlexSection, count: Int): List<PlexMediaItem>? = io {
        val items = if (section.isShows) {
            // Neueste Folgen holen und zu ihren Serien zusammenfassen
            val eps = engine.metadata(container("/library/sections/${section.key}/all?type=4&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=${count * 4}"))
            val showKeys = LinkedHashSet<String>()
            eps.forEach { e -> e.grandparentRatingKey?.let { showKeys += it } }
            val keys = showKeys.take(count)
            if (keys.isEmpty()) emptyList() else
                engine.metadata(container("/library/metadata/${keys.joinToString(",")}")).sortedBy { keys.indexOf(it.ratingKey) }
        } else engine.metadata(container("/library/sections/${section.key}/all?type=1&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=$count"))
        items
    }

    /** Angefangene Titel nur dieser Mediathek (Fortsetzen). */
    override suspend fun inProgress(section: PlexSection): List<PlexMediaItem>? = io {
        val hubs = container("/hubs/continueWatching")?.optJSONArray("Hub") ?: JSONArray()
        (0 until hubs.length()).flatMap { engine.metadata(hubs.optJSONObject(it)) }
            .filter { it.librarySectionId == null || it.librarySectionId == section.key }
    }

    /** Eine zufällige ungesehene Empfehlung aus der Mediathek. */
    override suspend fun recommendation(section: PlexSection): PlexMediaItem? = io {
        val base = "/library/sections/${section.key}/all?type=${section.itemType}&X-Plex-Container-Start=0&X-Plex-Container-Size=1"
        val r = runCatching { engine.metadata(container("$base&unwatched=1&sort=random")).firstOrNull() }.getOrNull()
            ?: runCatching { engine.metadata(container("$base&sort=random")).firstOrNull() }.getOrNull()
        r?.let { full(it.ratingKey ?: return@let it) ?: it }
    }

    /** Ein Stück der Mediathek für das Gitter. sort z. B. „titleSort“, „addedAt:desc“, „year:desc“. */
    override suspend fun page(section: PlexSection, start: Int, size: Int, sort: String, unwatched: Boolean, genre: String?): Pair<List<PlexMediaItem>, Int>? = io {
        val q = StringBuilder("/library/sections/${section.key}/all?type=${section.itemType}&sort=${enc(sort)}")
            .append("&X-Plex-Container-Start=$start&X-Plex-Container-Size=$size")
        if (unwatched) q.append("&unwatched=1")
        if (genre != null) q.append("&genre=${enc(genre)}")
        val c = container(q.toString())
        engine.metadata(c) to (c?.optInt("totalSize", -1)?.takeIf { it >= 0 } ?: c?.optInt("size") ?: 0)
    }

    override suspend fun firstCharacters(section: PlexSection, unwatched: Boolean, genre: String?): List<Pair<String, Int>>? = io {
        val q = StringBuilder("/library/sections/${section.key}/firstCharacter?type=${section.itemType}")
        if (unwatched) q.append("&unwatched=1")
        if (genre != null) q.append("&genre=${enc(genre)}")
        val dirs = container(q.toString())?.optJSONArray("Directory") ?: return@io null
        (0 until dirs.length()).mapNotNull { dirs.optJSONObject(it) }
            .map { it.optString("title").ifBlank { it.optString("key") } to it.optInt("size") }
            .filter { it.first.isNotBlank() && it.second > 0 }
    }

    override suspend fun genres(section: PlexSection): List<PlexGenre>? = io {
        val dirs = container("/library/sections/${section.key}/genre?type=${section.itemType}")?.optJSONArray("Directory") ?: JSONArray()
        (0 until dirs.length()).mapNotNull { dirs.optJSONObject(it) }.map { PlexGenre(it.optString("key"), it.optString("title")) }
    }

    /** Vollständige Daten eines Titels. */
    override suspend fun item(ratingKey: String): PlexMediaItem? = io { full(ratingKey) }

    override suspend fun trailer(item: PlexMediaItem): String? = io {
        val rk = (if (item.isEpisode) item.grandparentRatingKey else if (item.isSeason) item.parentRatingKey else item.ratingKey) ?: return@io null
        val list = container("/library/metadata/$rk/extras")?.optJSONArray("Metadata") ?: JSONArray()
        val all = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val t = all.firstOrNull { it.optInt("extraType") == 1 || it.optString("subtype") == "trailer" }
        android.util.Log.i("AmoenusTrailer", "${item.title}: ${all.size} Extras, Trailer: ${t?.optString("title")} (key ${t?.optString("ratingKey")}, " +
            "Datei ${t?.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)?.optString("key")?.take(60)})")
        t?.optString("ratingKey")?.takeIf { it.isNotBlank() }
    }

    private fun full(ratingKey: String): PlexMediaItem? =
        engine.metadata(container("/library/metadata/$ratingKey")).firstOrNull()

    override suspend fun children(ratingKey: String): List<PlexMediaItem>? = io { engine.metadata(container("/library/metadata/$ratingKey/children")) }

    /** Folge, mit der eine Serie weitergeht: angefangen bzw. nächste ungesehene, sonst S1 F1. */
    override suspend fun onDeck(showKey: String): PlexMediaItem? = io {
        val show = container("/library/metadata/$showKey?includeOnDeck=1")?.optJSONArray("Metadata")?.optJSONObject(0)
        show?.optJSONObject("OnDeck")?.let { engine.metadata(it).firstOrNull() }
    }

    override suspend fun similar(ratingKey: String): List<PlexMediaItem>? = io {
        engine.metadata(container("/library/metadata/$ratingKey/similar?X-Plex-Container-Start=0&X-Plex-Container-Size=20"))
    }

    override suspend fun search(query: String): List<PlexHub>? = io {
        val hubs = container("/hubs/search?query=${enc(query)}&limit=20&includeCollections=0")?.optJSONArray("Hub") ?: JSONArray()
        (0 until hubs.length()).mapNotNull { hubs.optJSONObject(it) }.mapNotNull { h ->
            val items = engine.metadata(h).filter { it.isMovie || it.isShow || it.isEpisode }
            if (items.isEmpty()) null else PlexHub(h.optString("type"), when (h.optString("type")) {
                "movie" -> tr("Filme"); "show" -> tr("Serien"); "episode" -> tr("Folgen"); else -> h.optString("title")
            }, items)
        }
    }

    override suspend fun setWatched(ratingKey: String, watched: Boolean): Boolean = io {
        val ok = engine.call("/:/${if (watched) "scrobble" else "unscrobble"}?key=$ratingKey&identifier=com.plexapp.plugins.library", "PUT") in 200..299
        // „Ungesehen“: angefangene Stelle zusätzlich auf den Anfang setzen (sonst bleibt der Titel in „Weiterschauen“)
        if (ok && !watched) engine.call("/:/progress?key=$ratingKey&identifier=com.plexapp.plugins.library&time=0&state=stopped", "PUT")
        ok
    } ?: false

    /** Technik der ersten Datei (Auflösung, HDR, Ton- und Untertitelspuren). */
    override suspend fun mediaInfo(ratingKey: String): PlexMediaInfo? = io {
        val m = container("/library/metadata/$ratingKey")?.optJSONArray("Metadata")?.optJSONObject(0) ?: return@io null
        parseMedia(m)
    }

    override fun watchlistError(): String? = engine.lastDiscoverError

    /**
     * Ganze Watchlist in Seiten zu 50 Einträgen holen – Plex lehnt größere Seiten ab
     * („Invalid value provided for x-plex-container-size“).
     */
    private fun watchlistGuidList(): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < 1000) {
            val c = engine.discover("/library/sections/watchlist/all?X-Plex-Container-Start=$start&X-Plex-Container-Size=50")?.optJSONObject("MediaContainer") ?: break
            val arr = c.optJSONArray("Metadata") ?: JSONArray()
            (0 until arr.length()).mapNotNullTo(out) { arr.optJSONObject(it)?.optString("guid")?.takeIf { g -> g.isNotBlank() } }
            val total = c.optInt("totalSize", -1)
            start += 50
            if (arr.length() < 50 || (total >= 0 && start >= total)) break
        }
        return out
    }

    override suspend fun watchlist(): Pair<List<PlexMediaItem>, Int>? = io {
        val guids = watchlistGuidList()
        val local = guids.mapNotNull { g -> runCatching { engine.metadata(container("/library/all?guid=${enc(g)}")).firstOrNull() }.getOrNull() }
        local to (guids.size - local.size)
    }

    override suspend fun watchlistGuids(): Set<String>? = io { watchlistGuidList().toSet() }

    override suspend fun setWatchlist(item: PlexMediaItem, on: Boolean): Boolean = io {
        // Die Watchlist kennt nur Plex-Kennungen (plex://movie/…). Ältere Zuordnungen (imdb, tmdb …) haben keine.
        val g = item.guid?.takeIf { it.startsWith("plex://") }
            ?: item.ratingKey?.let { rk -> container("/library/metadata/$rk")?.optJSONArray("Metadata")?.optJSONObject(0)?.s("guid") }?.takeIf { it.startsWith("plex://") }
            ?: run { android.util.Log.w("AmoenusPlex", "Watchlist: keine Plex-Kennung für ${item.title} (${item.guid})"); return@io false }
        val id = g.substringAfterLast('/')
        engine.discover("/actions/${if (on) "addToWatchlist" else "removeFromWatchlist"}?ratingKey=$id", "PUT") != null
    } ?: false

    override suspend fun account() = engine.account()
    override suspend fun homeUsers() = engine.homeUsers()
    override suspend fun switchUser(uuid: String, pin: String?) = engine.switchUser(uuid, pin)
    override suspend fun servers() = engine.servers()
    override suspend fun chooseServer(id: String?) = engine.chooseServer(id)
    override fun serverLabel(): Pair<String?, Boolean> = engine.serverName to engine.serverIsLocal
    override suspend fun logo(item: PlexMediaItem) = engine.logo(item)
    override fun cachedLogo(item: PlexMediaItem) = engine.cachedLogo(item)

    override suspend fun history(count: Int): List<HistoryEntry>? = io {
        engine.ensureServer()
        // Konto auf diesem Server finden (Besitzer = 1, Plex-Home-Benutzer eigene Nummer)
        val me = runCatching { engine.accountTitleBlocking() }.getOrNull()
        val accounts = runCatching { container("/accounts")?.optJSONArray("Account") }.getOrNull()
        val id = accounts?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .firstOrNull { me != null && it.optString("name").equals(me, true) }?.optInt("id") }
        val q = (if (id != null) "&accountID=$id" else "") + "&X-Plex-Container-Start=0&X-Plex-Container-Size=$count"
        val md = container("/status/sessions/history/all?sort=viewedAt:desc$q")?.optJSONArray("Metadata") ?: return@io emptyList()
        val raw = (0 until md.length()).mapNotNull { md.optJSONObject(it) }
        // Vollständige Daten (Bilder, Fortschritt) nachladen, soweit die Titel noch existieren
        val keys = raw.mapNotNull { it.s("ratingKey") }.distinct()
        val full = if (keys.isEmpty()) emptyMap() else runCatching {
            keys.chunked(40).flatMap { c -> engine.metadata(container("/library/metadata/${c.joinToString(",")}")) }.associateBy { it.ratingKey }
        }.getOrDefault(emptyMap())
        raw.mapNotNull { o ->
            val item = full[o.s("ratingKey")] ?: runCatching { PlexMediaItem.fromJson(o) }.getOrNull() ?: return@mapNotNull null
            HistoryEntry(item, o.optLong("viewedAt") * 1000)
        }
    }

    override suspend fun serverUploadMbit(): Int? = io {
        engine.ensureServer()
        val arr = container("/:/prefs")?.optJSONArray("Setting") ?: return@io null
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("id") == "WanTotalMaxUploadRate" }
            ?.optString("value")?.toIntOrNull()?.takeIf { it > 0 }?.let { (it + 500) / 1000 }
    }

    override suspend fun measureSpeed(): Float? = io {
        engine.ensureServer()
        // Ein Stück eines Films laden (höchstens ~8 s bzw. 40 MB) und daraus die Rate berechnen
        val sections = container("/library/sections")?.optJSONArray("Directory") ?: return@io null
        var partKey: String? = null
        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            if (sec.optString("type") != "movie") continue
            val md = container("/library/sections/${sec.optString("key")}/all?type=1&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=1")
                ?.optJSONArray("Metadata")?.optJSONObject(0) ?: continue
            partKey = md.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)?.s("key")
            if (partKey != null) break
        }
        val key = partKey ?: return@io null
        val c = URL("${engine.serverUrl}$key?X-Plex-Token=${enc(engine.accessToken)}").openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 8_000
        c.setRequestProperty("Range", "bytes=0-${40L * 1024 * 1024}")
        try {
            val buf = ByteArray(64 * 1024); var total = 0L
            val inp = c.inputStream
            // Anlauf (erste Bytes) nicht mitzählen
            val first = inp.read(buf); if (first <= 0) return@io null
            val t0 = System.nanoTime()
            while (true) {
                val n = inp.read(buf); if (n <= 0) break
                total += n
                if (System.nanoTime() - t0 > 8_000_000_000L) break
            }
            val sec = (System.nanoTime() - t0) / 1e9
            if (sec <= 0.2) null else (total * 8 / sec / 1_000_000).toFloat()
        } finally { c.disconnect() }
    }

    override suspend fun serverStats(): ServerStats? = io {
        val r = container("/statistics/resources?timespan=6")?.optJSONArray("StatisticsResources") ?: return@io null
        val res = (0 until r.length()).mapNotNull { r.optJSONObject(it) }.sortedBy { it.optLong("at") }.takeLast(40)
        fun f(k: String) = res.map { it.optDouble(k, 0.0).toFloat() }
        val bwArr = runCatching { container("/statistics/bandwidth?timespan=6")?.optJSONArray("StatisticsBandwidth") }.getOrNull()
        val bw = bwArr?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val times = bw.map { it.optLong("at") }.distinct().sorted().takeLast(40)
        val step = times.zipWithNext { a, b -> b - a }.filter { it > 0 }.minOrNull() ?: 6L
        fun rate(lan: Boolean) = times.map { t -> bw.filter { it.optLong("at") == t && it.optBoolean("lan") == lan }.sumOf { it.optLong("bytes") } * 8f / step / 1_000_000f }
        ServerStats(f("hostCpuUtilization"), f("processCpuUtilization"), f("hostMemoryUtilization"), f("processMemoryUtilization"), rate(true), rate(false))
    }

    override suspend fun serverSessions(): List<ServerSession>? = io {
        val md = container("/status/sessions")?.optJSONArray("Metadata") ?: return@io emptyList()
        (0 until md.length()).mapNotNull { md.optJSONObject(it) }.map { o ->
            val user = o.optJSONObject("User"); val player = o.optJSONObject("Player"); val sess = o.optJSONObject("Session")
            val tc = o.optJSONObject("TranscodeSession"); val media = o.optJSONArray("Media")?.optJSONObject(0)
            val transcoding = tc != null && (tc.optString("videoDecision") == "transcode" || tc.optString("audioDecision") == "transcode")
            val tags = buildList {
                add(when { transcoding -> tr("Transkodiert"); tc != null -> tr("Direct Stream"); else -> tr("Direct Play") })
                media?.let { m ->
                    val res = m.s("videoResolution")?.let { if (it.equals("4k", true)) "4K" else if (it.all(Char::isDigit)) "${it}p" else it.uppercase() }
                    val vc = m.s("videoCodec")?.uppercase()
                    listOfNotNull(res, vc).joinToString(" ").takeIf { it.isNotBlank() }?.let { src ->
                        val target = tc?.takeIf { transcoding }?.optInt("height")?.takeIf { it > 0 }?.let { "${it}p" }
                        add(if (target != null) "$src → $target" else src)
                    }
                    m.s("audioCodec")?.let { add(listOfNotNull(codecName(it) ?: it.uppercase(), channelsName(m.optInt("audioChannels"))).joinToString(" ")) }
                }
            }
            ServerSession(
                user = user?.s("title") ?: "?", userThumb = user?.s("thumb"), item = PlexMediaItem.fromJson(o),
                player = listOfNotNull(player?.s("title"), player?.s("product")).firstOrNull(),
                local = sess?.optString("location") == "lan" || player?.optBoolean("local") == true,
                state = player?.s("state") ?: "playing", transcoding = transcoding, tags = tags,
                kbps = sess?.optInt("bandwidth")?.takeIf { it > 0 }, viewOffset = o.optLong("viewOffset"), duration = o.optLong("duration"),
                reason = tc?.takeIf { transcoding }?.let { t -> listOfNotNull(tr("Bild wird umgewandelt").takeIf { t.optString("videoDecision") == "transcode" }, tr("Ton wird umgewandelt").takeIf { t.optString("audioDecision") == "transcode" }).joinToString(" · ") },
            )
        }
    }

    fun imageUrl(path: String, w: Int, h: Int) = engine.transcodeUrl(path, w, h)

    companion object {
        private fun JSONObject.s(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
        private fun JSONObject.i(k: String) = if (has(k) && !isNull(k)) optInt(k) else null

        fun parseStreams(part: JSONObject?): List<PlexStream> {
            val arr = part?.optJSONArray("Stream") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { st ->
                PlexStream(
                    id = st.optLong("id"), type = st.optInt("streamType"), codec = st.s("codec"),
                    language = st.s("language"), languageCode = st.s("languageCode"), title = st.s("title"),
                    channels = st.i("channels"), selected = st.optBoolean("selected"), default = st.optBoolean("default"),
                    forced = st.optBoolean("forced"), external = st.has("key"), displayTitle = st.s("displayTitle"),
                    extendedDisplayTitle = st.s("extendedDisplayTitle"), bitDepth = st.i("bitDepth"), profile = st.s("profile"),
                    colorTrc = st.s("colorTrc"), dovi = st.optBoolean("DOVIPresent"), doviProfile = st.i("DOVIProfile"),
                    width = st.i("width"), height = st.i("height"),
                    frameRate = if (st.has("frameRate")) st.optDouble("frameRate").takeIf { !it.isNaN() } else null,
                )
            }
        }

        fun parseMedia(m: JSONObject): PlexMediaInfo? {
            val media = m.optJSONArray("Media")?.optJSONObject(0) ?: return null
            val part = media.optJSONArray("Part")?.optJSONObject(0)
            val streams = parseStreams(part)
            return PlexMediaInfo(
                container = media.s("container"), videoCodec = media.s("videoCodec"), videoResolution = media.s("videoResolution"),
                width = media.i("width"), height = media.i("height"),
                aspectRatio = if (media.has("aspectRatio")) media.optDouble("aspectRatio").takeIf { !it.isNaN() && it > 0 } else null,
                bitrate = media.i("bitrate"), size = part?.optLong("size")?.takeIf { it > 0 },
                videoStream = streams.firstOrNull { it.type == 1 },
                audio = streams.filter { it.type == 2 }, subtitles = streams.filter { it.type == 3 },
                file = part?.s("file"), parts = media.optJSONArray("Part")?.length() ?: 1,
                durationMs = (media.optLong("duration").takeIf { it > 0 } ?: m.optLong("duration")).takeIf { it > 0 },
                library = m.s("librarySectionTitle"),
            )
        }

        fun parseChapters(m: JSONObject): List<PlexChapter> {
            val arr = m.optJSONArray("Chapter") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
                PlexChapter(it.optInt("index"), it.s("tag"), it.optLong("startTimeOffset"), it.optLong("endTimeOffset"), it.s("thumb"))
            }.sortedBy { it.startMs }
        }

        fun parseMarkers(m: JSONObject): List<PlexMarker> {
            val arr = m.optJSONArray("Marker") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
                PlexMarker(it.optString("type"), it.optLong("startTimeOffset"), it.optLong("endTimeOffset"))
            }
        }
    }
}

/**
 * Bilder für die Mediatheken: Arbeitsspeicher (LRU) + Zwischenspeicher auf der Box (wird bei Platzbedarf von
 * Android geleert). Höchstens 4 Downloads gleichzeitig, RGB_565 halbiert den Speicherbedarf.
 */
class PlexImages(context: Context, private val library: PlexLibrary) : ImageSource {
    private val dir = File(context.cacheDir, "media_images").apply { mkdirs() }
    private val gate = Semaphore(4)
    private val memory: LruCache<String, Bitmap>

    init {
        val classMb = (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
        val bytes = (classMb * 1024 * 1024 / 6).coerceIn(8 * 1024 * 1024, 40 * 1024 * 1024)
        memory = object : LruCache<String, Bitmap>(bytes) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
        trimDisk()
    }

    private fun name(path: String, w: Int, h: Int) = "m_${(path + "@" + w + "x" + h).hashCode().toUInt()}.jpg"

    override fun cached(path: String?, w: Int, h: Int): Bitmap? = path?.let { memory.get(name(it, w, h)) }

    override suspend fun load(path: String?, w: Int, h: Int): Bitmap? {
        path ?: return null
        val n = name(path, w, h)
        memory.get(n)?.let { return it }
        return gate.withPermit {
            memory.get(n) ?: withContext(Dispatchers.IO) {
                val f = File(dir, n)
                // Liegt eine kaputte Datei im Zwischenspeicher, wird sie verworfen und neu geholt
                decode(f) ?: run {
                    f.delete()
                    // Android kann den Zwischenspeicher samt Ordner jederzeit leeren – dann neu anlegen
                    if (!dir.exists()) dir.mkdirs()
                    val tmp = File(dir, "$n.part")
                    val code = runCatching { fetch(library.imageUrl(path, w, h), tmp) }
                        .onFailure { android.util.Log.w("AmoenusImg", "Bild fehlgeschlagen: $path – ${it.javaClass.simpleName}: ${it.message}") }
                        .getOrNull()
                    if (code == 200 && tmp.length() > 0) tmp.renameTo(f)
                    else { tmp.delete(); if (code != null) android.util.Log.w("AmoenusImg", "Bild $path: HTTP $code") }
                    decode(f) ?: run { f.delete(); null }
                }
            }?.also { memory.put(n, it) }
        }
    }

    /**
     * Vorladen: nur herunterladen und ablegen, nicht entpacken (kostet kaum Rechenzeit). Höchstens 2 gleichzeitig,
     * niedrige Priorität; pausiert, solange der Player läuft. Doppelte Aufträge werden übersprungen.
     */
    private val pre = java.util.concurrent.ThreadPoolExecutor(2, 2, 30, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) { r ->
        Thread(r, "plex-prefetch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.apply { allowCoreThreadTimeOut(true) }
    private val queued = java.util.Collections.synchronizedSet(HashSet<String>())

    override fun prefetch(paths: List<String>, w: Int, h: Int) {
        for (p in paths) {
            val n = name(p, w, h)
            if (memory.get(n) != null || File(dir, n).exists() || !queued.add(n)) continue
            pre.execute {
                try {
                    while (MediaProcess.players > 0) Thread.sleep(2000)
                    val f = File(dir, n)
                    if (!f.exists()) {
                        if (!dir.exists()) dir.mkdirs()
                        val tmp = File(dir, "$n.pre")
                        val code = runCatching { kotlinx.coroutines.runBlocking { fetch(library.imageUrl(p, w, h), tmp) } }.getOrNull()
                        if (code == 200 && tmp.length() > 0) tmp.renameTo(f) else tmp.delete()
                    }
                } catch (_: Throwable) {} finally { queued.remove(n) }
            }
        }
    }

    private fun decode(f: File): Bitmap? = if (!f.exists() || f.length() == 0L) null
        else runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) }.getOrNull()

    /**
     * Bild herunterladen – mit harter Obergrenze: Nach 20 s oder sobald die Kachel nicht mehr gebraucht wird,
     * wird die Verbindung getrennt. So bleibt kein Ladeplatz dauerhaft belegt.
     */
    private suspend fun fetch(url: String, target: File): Int = kotlinx.coroutines.coroutineScope {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 10_000
        val guard = launch { try { kotlinx.coroutines.delay(20_000) } finally { runCatching { c.disconnect() } } }
        try {
            val code = c.responseCode
            if (code == 200) c.inputStream.use { inp -> target.outputStream().use { inp.copyTo(it) } }
            code
        } finally { guard.cancel(); runCatching { c.disconnect() } }
    }

    fun clear() = memory.evictAll()

    /** Zwischenspeicher auf höchstens 150 MB halten (älteste zuerst löschen). */
    private fun trimDisk() = runCatching {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return@runCatching
        var total = files.sumOf { it.length() }
        for (f in files) { if (total < 150L * 1024 * 1024) break; total -= f.length(); f.delete() }
    }
}
