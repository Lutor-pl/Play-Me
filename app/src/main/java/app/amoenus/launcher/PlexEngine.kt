// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/**
 * Ein Titel vom Plex-Server. Übertragen aus der Engine des Plex Launchers (dort Dart/Flutter).
 * `raw` wird nicht gehalten; nur die Felder, die Amoenus anzeigt oder zum Öffnen braucht.
 */
data class PlexMediaItem(
    val key: String,
    val ratingKey: String?,
    val type: String?,
    val title: String,
    val summary: String?,
    val year: String?,
    val contentRating: String?,
    val rating: Double?,
    val genres: List<String>,
    val duration: Long?,
    val viewOffset: Long?,
    val addedAt: Long?,
    val thumb: String?,
    val art: String?,
    val grandparentTitle: String?,
    val grandparentArt: String?,
    val grandparentThumb: String?,
    val index: Int?,
    val parentIndex: Int?,
    val slug: String?,
    val grandparentSlug: String?,
    var openEpisodeRatingKey: String? = null,
    // Für die Mediatheken-Oberfläche
    val parentRatingKey: String? = null,
    val grandparentRatingKey: String? = null,
    val parentTitle: String? = null,
    val parentThumb: String? = null,
    val viewCount: Int = 0,
    val leafCount: Int? = null,
    val viewedLeafCount: Int? = null,
    val childCount: Int? = null,
    val videoResolution: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val originallyAvailableAt: String? = null,
    val librarySectionId: String? = null,
    /** Plex-weite Kennung („plex://movie/…“) – für die Watchlist im Plex-Konto. */
    val guid: String? = null,
    /** Für „Für dich“: Regie, Hauptdarsteller (wie sie Plex in der Liste mitliefert) und zuletzt gesehen. */
    val directors: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val lastViewedAt: Long? = null,
) {
    val isSeason get() = type == "season"
    /** Gesehen: Film/Folge mindestens einmal ganz, Serie/Staffel alle Folgen. */
    val watched get() = if (leafCount != null && (isShow || isSeason)) (viewedLeafCount ?: 0) >= leafCount && leafCount > 0 else viewCount > 0
    /** Ungesehene Folgen einer Serie. */
    val unwatchedLeaves get() = leafCount?.let { (it - (viewedLeafCount ?: 0)).coerceAtLeast(0) }

    val isEpisode get() = type == "episode"
    val isShow get() = type == "show"
    val isMovie get() = type == "movie"

    /** Bei Folgen der Serientitel, sonst der Titel. */
    val displayTitle get() = if (isEpisode) grandparentTitle ?: title else title

    /** „S2 · F5 · Titel der Folge“ */
    val episodeLine get() = if (!isEpisode) null else buildString {
        parentIndex?.let { append("S").append(it).append(" · ") }
        index?.let { append("F").append(it).append(" · ") }
        append(title)
    }

    val remainingMinutes: Int? get() {
        val d = duration ?: return null; val o = viewOffset ?: return null
        if (o <= 0) return null
        return ((d - o) / 60000.0).let { kotlin.math.round(it).toInt() }.coerceAtLeast(1)
    }
    val progress: Float? get() {
        val d = duration ?: return null; val o = viewOffset ?: return null
        return if (d > 0 && o > 0) (o.toFloat() / d).coerceIn(0f, 1f) else null
    }
    val durationMinutes: Int? get() = if (duration == null || duration <= 0 || isEpisode) null else (duration / 60000).toInt()

    /** Großes Bild hinter dem Text. */
    val backdropImage get() = if (isEpisode) grandparentArt ?: art ?: thumb else art ?: thumb
    /** Bild für die Kacheln in „Weiterschauen“. */
    val landscapeImage get() = if (isEpisode) thumb ?: grandparentArt ?: art else art ?: thumb

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key); put("ratingKey", ratingKey); put("type", type); put("title", title); put("summary", summary)
        put("year", year); put("contentRating", contentRating); put("rating", rating); put("genres", JSONArray(genres))
        put("duration", duration); put("viewOffset", viewOffset); put("addedAt", addedAt); put("thumb", thumb); put("art", art)
        put("grandparentTitle", grandparentTitle); put("grandparentArt", grandparentArt); put("grandparentThumb", grandparentThumb)
        put("index", index); put("parentIndex", parentIndex); put("slug", slug); put("grandparentSlug", grandparentSlug)
        put("openEpisode", openEpisodeRatingKey)
        put("parentRatingKey", parentRatingKey); put("grandparentRatingKey", grandparentRatingKey); put("parentTitle", parentTitle)
        put("viewCount", viewCount); put("leafCount", leafCount); put("viewedLeafCount", viewedLeafCount)
        put("videoResolution", videoResolution); put("audioCodec", audioCodec); put("audioChannels", audioChannels)
    }

    companion object {
        private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
        private fun JSONObject.lng(k: String) = if (has(k) && !isNull(k)) optLong(k) else null
        private fun JSONObject.int(k: String) = if (has(k) && !isNull(k)) optInt(k) else null

        private fun tags(m: JSONObject, k: String): List<String> = (m.opt(k) as? JSONArray)?.let { a ->
            List(a.length()) { i -> (a.opt(i) as? JSONObject)?.optString("tag").orEmpty() }.filter { it.isNotBlank() }
        } ?: emptyList()

        fun fromJson(m: JSONObject): PlexMediaItem {
            val genres = when (val g = m.opt("Genre") ?: m.opt("genres")) {
                is JSONArray -> List(g.length()) { i -> (g.opt(i) as? JSONObject)?.optString("tag") ?: g.optString(i) }.filter { it.isNotBlank() }
                else -> emptyList()
            }
            val rating = listOf("audienceRating", "rating").firstNotNullOfOrNull { k -> if (m.has(k) && !m.isNull(k)) m.optDouble(k).takeIf { !it.isNaN() && it > 0 } else null }
            return PlexMediaItem(
                key = m.optString("key"), ratingKey = m.str("ratingKey"), type = m.str("type"), title = m.optString("title"),
                summary = m.str("summary"), year = m.str("year"), contentRating = m.str("contentRating"), rating = rating,
                genres = genres, duration = m.lng("duration"), viewOffset = m.lng("viewOffset"), addedAt = m.lng("addedAt"),
                thumb = m.str("thumb"), art = m.str("art"), grandparentTitle = m.str("grandparentTitle"),
                grandparentArt = m.str("grandparentArt"), grandparentThumb = m.str("grandparentThumb"),
                index = m.int("index"), parentIndex = m.int("parentIndex"), slug = m.str("slug"), grandparentSlug = m.str("grandparentSlug"),
                openEpisodeRatingKey = m.str("openEpisode"),
                parentRatingKey = m.str("parentRatingKey"), grandparentRatingKey = m.str("grandparentRatingKey"),
                parentTitle = m.str("parentTitle"), parentThumb = m.str("parentThumb"),
                viewCount = m.optInt("viewCount"), leafCount = m.int("leafCount"), viewedLeafCount = m.int("viewedLeafCount"),
                childCount = m.int("childCount"),
                videoResolution = m.optJSONArray("Media")?.optJSONObject(0)?.str("videoResolution") ?: m.str("videoResolution"),
                audioCodec = m.optJSONArray("Media")?.optJSONObject(0)?.str("audioCodec") ?: m.str("audioCodec"),
                audioChannels = m.optJSONArray("Media")?.optJSONObject(0)?.int("audioChannels") ?: m.int("audioChannels"),
                originallyAvailableAt = m.str("originallyAvailableAt"),
                librarySectionId = m.str("librarySectionID"),
                guid = m.str("guid"),
                directors = tags(m, "Director"), actors = tags(m, "Role").take(5),
                lastViewedAt = m.lng("lastViewedAt"),
            )
        }
    }
}

/** Alles, was der eingebaute Player über einen Film bzw. eine Folge wissen muss. */
data class PlexPlayback(
    val ratingKey: String,
    val item: PlexMediaItem,
    val partKey: String,
    val partId: Long,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val resolution: String?,
    val bitrate: Int?,
    val duration: Long,
    val viewOffset: Long,
    val media: PlexMediaInfo,
    val markers: List<PlexMarker> = emptyList(),
    val chapters: List<PlexChapter> = emptyList(),
    /** Kennung dieser Wiedergabe (X-Plex-Session-Identifier). */
    val session: String = java.util.UUID.randomUUID().toString(),
    /** Datei von USB oder Netzwerkfreigabe (Play Me) – ganz ohne Plex-Server. */
    val local: Boolean = false,
) {
    /** Unter diesem Schlüssel merkt sich der Player Einstellungen für die ganze Serie bzw. den Film. */
    val titleKey get() = item.grandparentRatingKey ?: ratingKey
}

/** Wiedergabe einer Datei (USB oder Netzwerkfreigabe) – Spuren und Kapitel liefert der Player selbst. */
fun localPlayback(url: String, title: String, id: String, resumeMs: Long, subtitle: String? = null) = PlexPlayback(
    ratingKey = "local:$id",
    item = PlexMediaItem(key = url, ratingKey = "local:$id", type = "file", title = title, summary = subtitle, year = null, contentRating = null,
        rating = null, genres = emptyList(), duration = null, viewOffset = resumeMs, addedAt = null, thumb = null, art = null, grandparentTitle = null,
        grandparentArt = null, grandparentThumb = null, index = null, parentIndex = null, slug = null, grandparentSlug = null),
    partKey = url, partId = 0, container = null, videoCodec = null, audioCodec = null, resolution = null, bitrate = null,
    duration = 0, viewOffset = resumeMs,
    media = PlexMediaInfo(container = null, videoCodec = null, videoResolution = null, width = null, height = null, aspectRatio = null,
        bitrate = null, size = null, videoStream = null, audio = emptyList(), subtitles = emptyList()),
    local = true,
)

/** Plex-Konto bzw. Plex-Home-Benutzer. */
data class PlexUser(val uuid: String, val title: String, val thumb: String?, val protected: Boolean, val admin: Boolean, val current: Boolean = false)

/** Ein Plex-Server, den das Konto erreichen kann. */
data class PlexServerInfo(val id: String, val name: String, val owned: Boolean, val hasLocal: Boolean, val active: Boolean)

/** Plex-Anbindung: Token, Server-Suche, Abgleich (automatisch alle 6 h), Bild-Zwischenspeicher. */
class PlexEngine(private val context: Context) {
    // Launcher und Mediatheken (eigener Prozess) teilen sich Anmeldung und Server-Adresse
    @Suppress("DEPRECATION")
    private val sp = context.getSharedPreferences("plex_engine" + Profiles.suffix, Context.MODE_MULTI_PROCESS)
    private val cacheDir = File(context.filesDir, "plex_cache" + Profiles.suffix).apply { mkdirs() }

    private var token: String? = SecureStore.read(sp, "token")
    private var serverToken: String? = SecureStore.read(sp, "server_token")
    internal var serverUrl: String = sp.getString("server_url", "").orEmpty(); private set
    /** Anzeigename des Servers (z. B. „Unraid“). */
    var serverName: String? = sp.getString("server_name", null); private set
    private var machineIdentifier: String? = sp.getString("machine_id", null)

    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var serverUnreachable by mutableStateOf(false); private set
    var lastUpdated by mutableStateOf<Long?>(null); private set
    var continueWatching by mutableStateOf<List<PlexMediaItem>>(emptyList()); private set
    var featured by mutableStateOf<List<PlexMediaItem>>(emptyList()); private set
    var configured by mutableStateOf(!token.isNullOrEmpty()); private set

    internal val accessToken get() = serverToken ?: token.orEmpty()

    init { loadCache(); Thread({ trimLogos() }, "trim-logos").apply { isDaemon = true }.start() }

    // ------------------------------------------------------------------ Einrichtung

    /**
     * „Mit Plex anmelden“: holt bei plex.tv einen 4-stelligen Code (anzeigen; der Benutzer gibt ihn unter
     * plex.tv/link ein). Rückgabe: Pin-ID und Code, oder null bei Fehler.
     */
    suspend fun requestLinkPin(): Pair<Long, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val c = open("https://plex.tv/api/v2/pins?strong=false", null, 10_000).apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(ByteArray(0)) }
            }
            val o = JSONObject(read(c))
            o.getLong("id") to o.getString("code")
        }.getOrNull()
    }

    /** Fragt plex.tv, ob der Code schon eingegeben wurde. Rückgabe: Zugangs-Token oder null (noch nicht). */
    suspend fun checkLinkPin(id: Long): String? = withContext(Dispatchers.IO) {
        runCatching {
            JSONObject(read(open("https://plex.tv/api/v2/pins/$id", null, 10_000)))
                .optString("authToken").takeIf { it.isNotEmpty() && it != "null" }
        }.getOrNull()
    }

    /** Zugangs-Token aus der Anmeldung speichern (verschlüsselt) und sofort abgleichen. Gibt false zurück, wenn kein Server antwortet. */
    suspend fun configure(newToken: String): Boolean {
        token = newToken.trim()
        SecureStore.write(sp, "token", token)
        serverUrl = ""; serverToken = null
        configured = true
        refresh()
        return !serverUnreachable && error == null
    }

    fun disconnect() {
        token = null; serverToken = null; serverUrl = ""; machineIdentifier = null
        SecureStore.write(sp, "token", null); SecureStore.write(sp, "server_token", null)
        sp.edit().clear().apply()
        continueWatching = emptyList(); featured = emptyList(); lastUpdated = null; configured = false
        cacheDir.listFiles()?.forEach { it.delete() }
        memory.evictAll()
    }

    /** Automatischer Abgleich nur, wenn der letzte länger als 6 Stunden her ist. */
    /** Automatischer Abgleich fällig? Zählt auch fehlgeschlagene automatische Versuche – also höchstens alle 6 Stunden. */
    fun isDue(): Boolean {
        if (!configured) return false
        val last = maxOf(lastUpdated ?: 0L, sp.getLong("last_auto_attempt", 0L))
        val now = System.currentTimeMillis()
        return last == 0L || now - last >= AUTO_REFRESH_MS || now < last
    }

    /** Automatischer Abgleich (nur wenn fällig). „Aktualisieren“ ruft dagegen [refresh] direkt auf – jederzeit erlaubt. */
    /** Kachel [key] (Film, Folge, Staffel oder Serie) sofort aus „Weiterschauen“ nehmen – bis zum nächsten Abgleich. */
    fun dropContinue(key: String) {
        continueWatching = continueWatching.filterNot { it.ratingKey == key || it.parentRatingKey == key || it.grandparentRatingKey == key }
    }

    suspend fun autoRefresh() {
        if (!isDue() || loading) return
        sp.edit().putLong("last_auto_attempt", System.currentTimeMillis()).apply()
        refresh()
    }

    // ------------------------------------------------------------------ Abgleich

    suspend fun refresh() {
        if (!configured || loading) return
        loading = true; error = null
        try {
            withContext(Dispatchers.IO) { refreshBlocking() }
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        } finally {
            loading = false
        }
    }

    private fun refreshBlocking() {
        // Heimnetz, Ferienwohnung oder Relay: die Adresse nehmen, die gerade antwortet.
        val found = findServer()
        serverUnreachable = !found
        if (!found) return
        runCatching {
            machineIdentifier = get("/identity").optJSONObject("MediaContainer")?.optString("machineIdentifier")
            sp.edit().putString("machine_id", machineIdentifier).apply()
        }

        val continuing = mutableListOf<PlexMediaItem>()
        get("/hubs/continueWatching").optJSONObject("MediaContainer")?.optJSONArray("Hub")?.let { hubs ->
            for (i in 0 until hubs.length()) {
                val hub = hubs.optJSONObject(i) ?: continue
                continuing += metadata(hub.optJSONObject("Directory") ?: hub)
            }
        }

        val newMovies = mutableListOf<PlexMediaItem>()
        val newShows = mutableListOf<PlexMediaItem>()
        get("/library/sections").optJSONObject("MediaContainer")?.optJSONArray("Directory")?.let { dirs ->
            for (i in 0 until dirs.length()) {
                val section = dirs.optJSONObject(i) ?: continue
                val key = section.optString("key")
                if (key.isBlank()) continue
                runCatching {
                    when (section.optString("type")) {
                        "movie" -> newMovies += metadata(get("/library/sections/$key/all?type=1&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=$FEATURED_COUNT").optJSONObject("MediaContainer"))
                        "show" -> newShows += metadata(get("/library/sections/$key/all?type=2&sort=addedAt:desc&X-Plex-Container-Start=0&X-Plex-Container-Size=$FEATURED_COUNT").optJSONObject("MediaContainer"))
                    }
                }
            }
        }
        newMovies.sortByDescending { it.addedAt ?: 0 }
        newShows.sortByDescending { it.addedAt ?: 0 }
        // Abwechselnd Film und Serie, bis 20 Titel zusammen sind
        val feat = mutableListOf<PlexMediaItem>()
        var i = 0
        while (feat.size < FEATURED_COUNT && (i < newMovies.size || i < newShows.size)) {
            if (i < newMovies.size) feat += newMovies[i]
            if (feat.size < FEATURED_COUNT && i < newShows.size) feat += newShows[i]
            i++
        }
        val featuredList = feat.filter { it.backdropImage != null }
        for (show in featuredList.filter { it.isShow && it.ratingKey != null }) {
            runCatching { show.openEpisodeRatingKey = episodeToOpen(show.ratingKey!!) }
        }

        continueWatching = continuing.take(20)
        featured = featuredList
        lastUpdated = System.currentTimeMillis()
        saveCache()
        cacheImages()
    }

    /** Nächste ungesehene Folge („On Deck“), sonst die erste Folge von Staffel 1. */
    private fun episodeToOpen(showKey: String): String? {
        val show = get("/library/metadata/$showKey?includeOnDeck=1").optJSONObject("MediaContainer")?.optJSONArray("Metadata")?.optJSONObject(0)
        show?.optJSONObject("OnDeck")?.let { metadata(it).firstOrNull()?.ratingKey?.let { k -> return k } }
        val seasons = metadata(get("/library/metadata/$showKey/children").optJSONObject("MediaContainer"))
        val season = seasons.firstOrNull { (it.index ?: 0) >= 1 } ?: seasons.firstOrNull() ?: return null
        return metadata(get("/library/metadata/${season.ratingKey}/children").optJSONObject("MediaContainer")).firstOrNull()?.ratingKey
    }

    // ------------------------------------------------------------------ Server finden

    private fun answers(url: String, tok: String): Boolean = runCatching {
        val c = open("$url/identity", tok, 5_000)
        try { c.responseCode == 200 } finally { c.disconnect() }
    }.getOrDefault(false)

    private fun findServer(): Boolean {
        if (serverUrl.isNotEmpty() && answers(serverUrl, accessToken)) return true
        val candidates = buildList {
            addAll(discoverServerAddresses())
            searchLocalNetwork().forEach { add(it to accessToken) }
            if (serverUrl.isNotEmpty()) add(serverUrl to accessToken)
        }
        val tried = HashSet<String>()
        for ((url, tok) in candidates) {
            if (!tried.add(url)) continue
            if (answers(url, tok)) {
                serverUrl = url
                serverToken = if (tok == token) null else tok
                sp.edit().putString("server_url", url).apply()
                SecureStore.write(sp, "server_token", serverToken)
                runCatching { get("/").optJSONObject("MediaContainer")?.optString("friendlyName")?.takeIf { it.isNotBlank() } }.getOrNull()
                    ?.let { serverName = it; sp.edit().putString("server_name", it).apply() }
                return true
            }
        }
        return false
    }

    /** Adressen aus dem Plex-Konto: eigener Server vor geteiltem, lokal vor Internet vor Relay. */
    private fun discoverServerAddresses(): List<Pair<String, String>> = runCatching {
        val c = open("https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1", token, 10_000)
        val devices = JSONArray(read(c))
        val ranked = mutableListOf<Triple<Int, String, String>>()
        for (d in 0 until devices.length()) {
            val server = devices.optJSONObject(d) ?: continue
            if (!server.optString("provides").contains("server")) continue
            val owned = server.optBoolean("owned")
            val tok = server.optString("accessToken").ifBlank { token.orEmpty() }
            val chosen = sp.getString("server_id", null)
            if (chosen != null && server.optString("clientIdentifier") != chosen) continue
            val conns = server.optJSONArray("connections") ?: continue
            for (j in 0 until conns.length()) {
                val cn = conns.optJSONObject(j) ?: continue
                val uri = cn.optString("uri")
                if (uri.isBlank()) continue
                val local = cn.optBoolean("local")
                val kind = if (local) 0 else if (cn.optBoolean("relay")) 2 else 1
                ranked += Triple((if (owned) 0 else 10) + kind, uri, tok)
                // Lokal zusätzlich die nackte http-Adresse (ohne Zertifikat), falls https im Heimnetz nicht geht
                val address = cn.optString("address")
                if (local && address.isNotBlank()) ranked += Triple((if (owned) 0 else 10) + kind, "http://$address:${cn.optInt("port", 32400)}", tok)
            }
        }
        ranked.sortedBy { it.first }.map { it.second to it.third }
    }.getOrDefault(emptyList())

    /** Plex-Suche im Heimnetz (GDM), funktioniert auch ohne plex.tv. */
    private fun searchLocalNetwork(timeoutMs: Int = 1500): List<String> {
        val found = mutableListOf<String>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val msg = "M-SEARCH * HTTP/1.1\r\n\r\n".toByteArray()
                for (target in listOf("255.255.255.255", "239.0.0.250")) {
                    runCatching { socket.send(DatagramPacket(msg, msg.size, InetAddress.getByName(target), 32414)) }
                }
                val end = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { socket.receive(p) } catch (_: SocketTimeoutException) { continue }
                    val reply = String(p.data, 0, p.length)
                    if (!reply.contains("plex", ignoreCase = true)) continue
                    val port = Regex("^Port:\\s*(\\d+)", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).find(reply)?.groupValues?.get(1) ?: "32400"
                    val url = "http://${p.address.hostAddress}:$port"
                    if (url !in found) found += url
                }
            }
        }
        return found
    }

    // ------------------------------------------------------------------ Öffnen in Plex

    /**
     * Öffnet die Seite des Titels auf dem eigenen Server in der Plex-App; dort drückt man selbst Abspielen.
     * Serien öffnen eine Folge (nächste ungesehene oder S1 F1), bei Weiterschauen genau die angefangene Folge.
     */
    fun deepLink(item: PlexMediaItem): String? {
        val rk = if (item.isShow) item.openEpisodeRatingKey ?: item.ratingKey else item.ratingKey
        val metadataKey = if (!rk.isNullOrEmpty()) "/library/metadata/$rk" else item.key
        machineIdentifier?.takeIf { it.isNotEmpty() }?.let { id ->
            val path = if (item.isMovie) "unmatched" else "unmatched/tv"
            return "plex://libraries/$id/$path/${URLEncoder.encode(metadataKey, "UTF-8")}"
        }
        item.grandparentSlug?.takeIf { item.isEpisode && it.isNotEmpty() }?.let { return "https://watch.plex.tv/show/$it" }
        item.slug?.takeIf { it.isNotEmpty() }?.let { return "https://watch.plex.tv/${if (item.isMovie) "movie" else "show"}/$it" }
        return null
    }

    // ------------------------------------------------------------------ Eingebauter Player

    /** Welche Folge bzw. welcher Film beim Abspielen gemeint ist (Serien: die zu öffnende Folge). */

    /** Ist der Server gerade im Heimnetz erreichbar (private Adresse, auch als …plex.direct)? */
    val serverIsLocal: Boolean get() = runCatching {
        var host = URL(serverUrl).host
        if (host.endsWith(".plex.direct")) host = host.substringBefore('.').replace('-', '.')
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        p.size == 4 && (p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31))
    }.getOrDefault(false)

    /** Daten zum Abspielen: Datei, Codecs, Spuren, Marker, Fortschritt. Sucht den Server, falls nötig. */
    suspend fun playback(ratingKey: String): PlexPlayback? = withContext(Dispatchers.IO) {
        runCatching {
            if (!ensureServer()) return@runCatching null
            val m = get("/library/metadata/$ratingKey?includeMarkers=1&includeChapters=1").optJSONObject("MediaContainer")!!.optJSONArray("Metadata")!!.getJSONObject(0)
            val media = m.optJSONArray("Media")!!.getJSONObject(0)
            val part = media.optJSONArray("Part")!!.getJSONObject(0)
            val info = PlexLibrary.parseMedia(m)!!
            PlexPlayback(
                ratingKey = ratingKey, item = PlexMediaItem.fromJson(m),
                partKey = part.getString("key"), partId = part.optLong("id"),
                container = info.container, videoCodec = info.videoCodec, audioCodec = media.optString("audioCodec").ifBlank { null },
                resolution = info.videoResolution, bitrate = info.bitrate,
                duration = m.optLong("duration").takeIf { it > 0 } ?: media.optLong("duration"),
                viewOffset = m.optLong("viewOffset"),
                media = info, markers = PlexLibrary.parseMarkers(m), chapters = PlexLibrary.parseChapters(m),
            )
        }.getOrNull()
    }

    /** Nächste Folge (auch über das Staffelende hinaus) oder null. */
    suspend fun nextEpisode(p: PlexPlayback): PlexMediaItem? = withContext(Dispatchers.IO) {
        if (p.local) return@withContext null
        runCatching {
            val it = p.item
            if (!it.isEpisode) return@runCatching null
            val season = it.parentRatingKey ?: return@runCatching null
            val eps = metadata(get("/library/metadata/$season/children").optJSONObject("MediaContainer"))
            val i = eps.indexOfFirst { e -> e.ratingKey == p.ratingKey }
            eps.getOrNull(i + 1)?.let { return@runCatching it }
            val show = it.grandparentRatingKey ?: return@runCatching null
            val seasons = metadata(get("/library/metadata/$show/children").optJSONObject("MediaContainer")).filter { s -> (s.index ?: 0) >= 1 }
            val si = seasons.indexOfFirst { s -> s.ratingKey == season }
            val next = seasons.getOrNull(si + 1) ?: return@runCatching null
            metadata(get("/library/metadata/${next.ratingKey}/children").optJSONObject("MediaContainer")).firstOrNull()
        }.getOrNull()
    }

    /** Ton- und Untertitelspur auf dem Server festlegen (für den umgewandelten Stream). */
    suspend fun selectStreams(p: PlexPlayback, audioId: Long?, subtitleId: Long?) = withContext(Dispatchers.IO) {
        runCatching {
            val q = buildList {
                audioId?.let { add("audioStreamID=$it") }
                add("subtitleStreamID=${subtitleId ?: 0}")
            }.joinToString("&")
            call("/library/parts/${p.partId}?$q&allParts=1", "PUT")
        }
    }

    /** Datei direkt vom Server (Direct Play) – keine Umwandlung, volle Qualität. */
    fun directUrl(p: PlexPlayback): String = when {
        p.local -> p.partKey
        // Online-Extras (Trailer mit Plex Pass) liegen bei Plex selbst, nicht auf dem eigenen Server
        p.partKey.startsWith("http") -> p.partKey + if (runCatching { URL(p.partKey).host.endsWith(".plex.tv") }.getOrDefault(false))
            (if ('?' in p.partKey) "&" else "?") + "X-Plex-Token=${enc(accessToken)}" else ""
        else -> "$serverUrl${p.partKey}?X-Plex-Token=${enc(accessToken)}"
    }

    /**
     * Vom Server umgewandelter HLS-Stream für unterwegs: Bild wird nur umgewandelt, wenn es die
     * Bitrate übersteigt (directStream), Ton wird wenn möglich durchgereicht. Beginnt bei [offsetMs].
     */
    fun hlsUrl(p: PlexPlayback, offsetMs: Long, maxKbps: Int, session: String, directStream: Boolean = true): String {
        val res = PlayerSettings.resolutionFor(maxKbps)
        val q = linkedMapOf(
            "hasMDE" to "1", "path" to "/library/metadata/${p.ratingKey}", "mediaIndex" to "0", "partIndex" to "0",
            "protocol" to "hls", "fastSeek" to "1", "directPlay" to "0", "directStream" to if (directStream) "1" else "0", "directStreamAudio" to "1",
            "videoQuality" to "100", "maxVideoBitrate" to maxKbps.toString(), "videoResolution" to res,
            "subtitles" to "auto", "subtitleSize" to "100", "audioBoost" to "100", "location" to "wan",
            "offset" to (offsetMs / 1000).toString(), "session" to session,
            "X-Plex-Session-Identifier" to session, "X-Plex-Client-Identifier" to CLIENT_ID,
            "X-Plex-Product" to PRODUCT, "X-Plex-Platform" to "Android", "X-Plex-Device" to "Android TV",
            "X-Plex-Client-Profile-Name" to "Generic", "X-Plex-Token" to accessToken,
        )
        return "$serverUrl/video/:/transcode/universal/start.m3u8?" + q.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
    }

    /** Fortschritt an Plex melden (für Weiterschauen auf allen Geräten). state: playing, paused oder stopped. */
    suspend fun reportTimeline(p: PlexPlayback, state: String, timeMs: Long) = withContext(Dispatchers.IO) {
        if (p.local) return@withContext Unit
        runCatching {
            val c = open("$serverUrl/:/timeline?ratingKey=${p.ratingKey}&key=${enc("/library/metadata/${p.ratingKey}")}" +
                "&state=$state&time=$timeMs&duration=${p.duration}&identifier=com.plexapp.plugins.library", accessToken, 8_000)
            c.setRequestProperty("X-Plex-Session-Identifier", p.session)
            try { c.responseCode } finally { c.disconnect() }
        }
    }

    /** Als gesehen markieren. */
    suspend fun scrobble(p: PlexPlayback) = withContext(Dispatchers.IO) {
        if (p.local) return@withContext Unit
        runCatching {
            call("/:/scrobble?key=${p.ratingKey}&identifier=com.plexapp.plugins.library", "PUT")
        }
    }

    /** Umwandlung auf dem Server beenden, damit der Unraid-Server nicht weiterrechnet. */
    suspend fun stopTranscode(session: String) = withContext(Dispatchers.IO) {
        runCatching {
            val c = open("$serverUrl/video/:/transcode/universal/stop?session=${enc(session)}", accessToken, 8_000)
            try { c.responseCode } finally { c.disconnect() }
        }
    }

    fun imageUrl(path: String?, w: Int, h: Int) = path?.let { transcodeUrl(it, w, h) }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ------------------------------------------------------------------ Bilder

    private val memory = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun imageName(path: String, w: Int, h: Int) = "img_${(path + w + "x" + h).hashCode().toUInt()}.jpg"

    /** Bilder beim Abgleich vorladen und auf der Box speichern; alte löschen. */
    private fun cacheImages() {
        val wanted = HashMap<String, Triple<String, Int, Int>>()
        featured.forEach { it.backdropImage?.let { p -> wanted[imageName(p, BACKDROP.first, BACKDROP.second)] = Triple(p, BACKDROP.first, BACKDROP.second) } }
        continueWatching.forEach {
            it.backdropImage?.let { p -> wanted[imageName(p, BACKDROP.first, BACKDROP.second)] = Triple(p, BACKDROP.first, BACKDROP.second) }
            it.landscapeImage?.let { p -> wanted[imageName(p, CARD.first, CARD.second)] = Triple(p, CARD.first, CARD.second) }
        }
        for ((name, spec) in wanted) {
            val f = File(cacheDir, name)
            if (f.exists()) continue
            runCatching {
                val c = open(transcodeUrl(spec.first, spec.second, spec.third), null, 15_000)
                try { if (c.responseCode == 200) c.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } } } finally { c.disconnect() }
            }
        }
        cacheDir.listFiles()?.filter { it.name.startsWith("img_") && it.name !in wanted }?.forEach { it.delete() }
        memory.evictAll()
    }

    fun cachedImage(path: String?, backdrop: Boolean): Bitmap? {
        path ?: return null
        val (w, h) = if (backdrop) BACKDROP else CARD
        return memory.get(imageName(path, w, h))
    }

    /** Erst vom Speicher der Box, sonst vom Server; RGB_565 halbiert den Speicherbedarf. */
    suspend fun image(path: String?, backdrop: Boolean): Bitmap? {
        path ?: return null
        val (w, h) = if (backdrop) BACKDROP else CARD
        val name = imageName(path, w, h)
        memory.get(name)?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = File(cacheDir, name)
            if (!f.exists()) runCatching {
                val c = open(transcodeUrl(path, w, h), null, 15_000)
                try { if (c.responseCode == 200) c.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } } } finally { c.disconnect() }
            }
            if (!f.exists()) return@withContext null
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
        }?.also { memory.put(name, it) }
    }

    fun clearMemory() = memory.evictAll()

    // ------------------------------------------------------------------ Schriftzug-Logos (clearLogo)

    /** Logos gelten für den ganzen Film bzw. die ganze Serie (Folgen und Staffeln nutzen das Logo der Serie). */
    private fun logoKey(item: PlexMediaItem): String? = when {
        item.isEpisode -> item.grandparentRatingKey
        item.isSeason -> item.parentRatingKey
        else -> item.ratingKey
    }

    private val logoMemory = object : LruCache<String, Bitmap>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val logoMiss = java.util.Collections.synchronizedSet(HashSet<String>())
    private val logoDir get() = File(cacheDir, "logos").apply { mkdirs() }

    /** Titel-Logos höchstens 20 MB – die am längsten nicht mehr gebrauchten zuerst löschen. */
    fun trimLogos() = runCatching {
        val files = logoDir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return@runCatching
        var total = files.sumOf { it.length() }
        for (f in files) { if (total <= 20L * 1024 * 1024) break; total -= f.length(); f.delete() }
    }

    /** Sofort aus dem Speicher – sonst null (dann zuerst den Titeltext zeigen). */
    fun cachedLogo(item: PlexMediaItem): Bitmap? = logoKey(item)?.let { logoMemory.get(it) }

    /**
     * Schriftzug-Logo eines Titels vom eigenen Plex-Server (dieselben Logos wie in der Plex-App). Einmal geladen,
     * liegt es auf der Box; ohne Logo wird 7 Tage nicht erneut gefragt.
     */
    suspend fun logo(item: PlexMediaItem): Bitmap? {
        val rk = logoKey(item) ?: return null
        logoMemory.get(rk)?.let { return it }
        if (rk in logoMiss || !configured) return null
        return withContext(Dispatchers.IO) {
            val f = File(logoDir, "$rk.png"); val none = File(logoDir, "$rk.none")
            if (!f.exists() && none.exists() && System.currentTimeMillis() - none.lastModified() < 7L * 24 * 3600_000) {
                logoMiss += rk; return@withContext null
            }
            if (!f.exists()) runCatching { fetchLogo(rk, f) }.onFailure { android.util.Log.w("AmoenusLogo", "Logo $rk: ${it.message}") }
            if (!f.exists() || f.length() == 0L) { f.delete(); runCatching { none.writeText("") }; logoMiss += rk; return@withContext null }
            runCatching { none.delete() }
            // Auf höchstens 640 px Breite verkleinert laden (reicht für die Anzeige, spart Speicher)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1; while (bounds.outWidth / (sample * 2) >= 640) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }?.also { logoMemory.put(rk, it) }
    }

    private fun fetchLogo(rk: String, out: File) {
        val md = get("/library/metadata/$rk").optJSONObject("MediaContainer")?.optJSONArray("Metadata")?.optJSONObject(0) ?: return
        val images = md.optJSONArray("Image")
        val plexLogo = (0 until (images?.length() ?: 0)).mapNotNull { images?.optJSONObject(it) }
            .firstOrNull { it.optString("type") == "clearLogo" }?.optString("url")?.takeIf { it.isNotBlank() }
        if (plexLogo != null && download(if (plexLogo.startsWith("http")) plexLogo else "$serverUrl$plexLogo", accessToken, out)) {
            android.util.Log.i("AmoenusLogo", "Logo vom Plex-Server: ${md.optString("title")}"); return
        }
        android.util.Log.i("AmoenusLogo", "Kein Logo auf dem Plex-Server: ${md.optString("title")}")
    }

    private fun download(url: String, tok: String?, out: File): Boolean {
        val c = if (tok != null) open(url, tok, 12_000) else (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 15_000 }
        return try {
            if (c.responseCode != 200) false
            else { val tmp = File(out.path + ".tmp"); c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }; tmp.length() > 0 && tmp.renameTo(out) }
        } finally { c.disconnect() }
    }

    internal fun transcodeUrl(path: String, w: Int, h: Int) =
        "$serverUrl/photo/:/transcode?width=$w&height=$h&minSize=1&upscale=1&url=${URLEncoder.encode(path, "UTF-8")}&X-Plex-Token=${URLEncoder.encode(accessToken, "UTF-8")}"

    // ------------------------------------------------------------------ Zwischenspeicher der Daten

    private fun saveCache() = runCatching {
        File(cacheDir, CACHE_FILE).writeText(JSONObject().apply {
            put("lastUpdated", lastUpdated)
            put("continue", JSONArray(continueWatching.map { it.toJson() }))
            put("featured", JSONArray(featured.map { it.toJson() }))
        }.toString())
    }

    private fun loadCache() = runCatching {
        val f = File(cacheDir, CACHE_FILE)
        if (!f.exists() || !configured) return@runCatching
        val o = JSONObject(f.readText())
        fun list(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { PlexMediaItem.fromJson(a.getJSONObject(it)) } }.orEmpty()
        continueWatching = list("continue"); featured = list("featured")
        lastUpdated = o.optLong("lastUpdated").takeIf { it > 0 }
    }

    // ------------------------------------------------------------------ HTTP

    private fun open(url: String, tok: String?, timeout: Int): HttpURLConnection {
        val withToken = if (tok == null || url.contains("X-Plex-Token=")) url
            else url + (if (url.contains('?')) "&" else "?") + "X-Plex-Token=" + URLEncoder.encode(tok, "UTF-8")
        return (URL(withToken).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout; readTimeout = timeout + 5_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Plex-Product", PRODUCT)
            setRequestProperty("X-Plex-Client-Identifier", CLIENT_ID)
            setRequestProperty("X-Plex-Platform", "Android")
            setRequestProperty("X-Plex-Device-Name", "Amoenus")
            setRequestProperty("X-Plex-Language", I18n.lang)
        }
    }

    private fun read(c: HttpURLConnection): String = try {
        if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
        c.inputStream.bufferedReader().use { it.readText() }
    } finally { c.disconnect() }

    internal fun get(path: String) = JSONObject(read(open("$serverUrl$path", accessToken, 12_000)))

    /** Befehl ohne Antwortinhalt (gesehen/ungesehen, Fortschritt …). */
    internal fun call(path: String, method: String = "GET"): Int {
        val c = open("$serverUrl$path", accessToken, 10_000).apply { requestMethod = method }
        return try { c.responseCode } finally { c.disconnect() }
    }

    // ------------------------------------------------------------------ Konto, Benutzer, Server

    /** Anmeldung neu lesen – die Mediatheken (eigener Prozess) können den Plex-Benutzer oder Server gewechselt haben. */
    fun reloadCredentials() {
        @Suppress("DEPRECATION")
        val fresh = context.getSharedPreferences("plex_engine" + Profiles.suffix, Context.MODE_MULTI_PROCESS)
        token = SecureStore.read(fresh, "token")
        serverToken = SecureStore.read(fresh, "server_token")
        serverUrl = fresh.getString("server_url", "").orEmpty()
    }

    /** Angemeldetes Konto bzw. gerade gewählter Plex-Home-Benutzer. */
    suspend fun account(): PlexUser? = withContext(Dispatchers.IO) {
        runCatching {
            val t = token ?: return@runCatching null
            val o = JSONObject(read(open("https://plex.tv/api/v2/user", t, 10_000)))
            PlexUser(o.optString("uuid"), o.optString("title").ifBlank { o.optString("username") }, o.optString("thumb").ifBlank { null },
                o.optBoolean("protected"), o.optBoolean("homeAdmin", true), current = true)
        }.getOrNull()
    }

    /** Name des angemeldeten Benutzers (blockierend, für Abfragen im Hintergrund). */
    internal fun accountTitleBlocking(): String? = runCatching {
        val t = token ?: return null
        val o = JSONObject(read(open("https://plex.tv/api/v2/user", t, 10_000)))
        o.optString("title").ifBlank { o.optString("username") }.ifBlank { null }
    }.getOrNull()

    /** Benutzer von Plex Home (leer, wenn das Konto kein Plex Home hat). */
    suspend fun homeUsers(): List<PlexUser>? = withContext(Dispatchers.IO) {
        runCatching {
            val t = token ?: return@runCatching null
            val me = runCatching { JSONObject(read(open("https://plex.tv/api/v2/user", t, 10_000))).optString("uuid") }.getOrNull()
            val raw = read(open("https://plex.tv/api/v2/home/users", t, 10_000)).trim()
            val arr = if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("users") ?: JSONArray()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { u ->
                PlexUser(u.optString("uuid"), u.optString("title").ifBlank { u.optString("username") }, u.optString("thumb").ifBlank { null },
                    u.optBoolean("protected"), u.optBoolean("admin"), current = u.optString("uuid") == me)
            }
        }.getOrNull()
    }

    /**
     * Zu einem Plex-Home-Benutzer wechseln (mit PIN, falls er eine hat). Danach gilt dessen Anmeldung für
     * dieses Amoenus-Profil – auch im Launcher. Ergebnis: null = ok, sonst Fehlertext.
     */
    suspend fun switchUser(uuid: String, pin: String?): String? = withContext(Dispatchers.IO) {
        runCatching {
            val t = token ?: return@runCatching tr("Nicht angemeldet.")
            val q = if (pin.isNullOrBlank()) "" else "?pin=" + URLEncoder.encode(pin, "UTF-8")
            val c = open("https://plex.tv/api/v2/home/users/$uuid/switch$q", t, 12_000).apply { requestMethod = "POST" }
            if (c.responseCode == 401 || c.responseCode == 403) { c.disconnect(); return@runCatching tr("Falsche PIN.") }
            val o = JSONObject(read(c))
            val newToken = o.optString("authToken").ifBlank { o.optString("authenticationToken") }
            if (newToken.isBlank()) return@runCatching tr("Plex hat den Wechsel abgelehnt.")
            token = newToken
            SecureStore.write(sp, "token", newToken)
            serverToken = null; SecureStore.write(sp, "server_token", null)
            serverUrl = ""; sp.edit().remove("server_url").apply()
            accountChanged(context)
            if (findServer()) null else tr("Der Plex-Server antwortet nicht.")
        }.getOrElse { tr("Plex ist gerade nicht erreichbar.") }
    }

    /** Server des Kontos (eigene zuerst). */
    suspend fun servers(): List<PlexServerInfo>? = withContext(Dispatchers.IO) {
        runCatching {
            val t = token ?: return@runCatching null
            val devices = JSONArray(read(open("https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1", t, 10_000)))
            val current = runCatching { URL(serverUrl).host }.getOrNull()
            (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }.filter { it.optString("provides").contains("server") }.map { d ->
                val conns = d.optJSONArray("connections") ?: JSONArray()
                val hosts = (0 until conns.length()).mapNotNull { conns.optJSONObject(it) }.flatMap { listOf(runCatching { URL(it.optString("uri")).host }.getOrNull(), it.optString("address")) }
                PlexServerInfo(d.optString("clientIdentifier"), d.optString("name"), d.optBoolean("owned"),
                    (0 until conns.length()).any { conns.optJSONObject(it)?.optBoolean("local") == true },
                    active = current != null && current in hosts)
            }.sortedWith(compareBy({ !it.owned }, { it.name.lowercase() }))
        }.getOrNull()
    }

    /** Server fest wählen (sonst: eigener Server, im Heimnetz zuerst). */
    suspend fun chooseServer(id: String?): Boolean = withContext(Dispatchers.IO) {
        sp.edit().apply { if (id == null) remove("server_id") else putString("server_id", id) }.apply()
        serverUrl = ""; sp.edit().remove("server_url").apply()
        serverToken = null; SecureStore.write(sp, "server_token", null)
        accountChanged(context)
        runCatching { findServer() }.getOrDefault(false)
    }

    /** Kennzeichen für den Launcher-Prozess: Anmeldung/Server neu lesen. */
    private fun accountChanged(c: Context) { runCatching { java.io.File(c.filesDir, "plex_account_changed").writeText("1") } }

    /** Anfrage an Plex Discover (Watchlist im Plex-Konto) mit dem Konto-Token. */
    /** Letzter Fehler beim Plex-Watchlist-Dienst (Diagnose), null = alles gut. */
    @Volatile var lastDiscoverError: String? = null

    internal fun discover(path: String, method: String = "GET"): JSONObject? {
        val t = token ?: return null
        val c = open("https://discover.provider.plex.tv$path", t, 12_000).apply { requestMethod = method }
        if (method == "GET") {
            // Diagnose: Fehlercode und Antwort von Plex festhalten (Protokoll und Meldung in der App)
            val code = runCatching { c.responseCode }.getOrElse { e -> lastDiscoverError = e.javaClass.simpleName; android.util.Log.w("AmoenusPlex", "discover GET $path → ${e.javaClass.simpleName}: ${e.message}"); c.disconnect(); throw e }
            if (code !in 200..299) {
                val body = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty().take(300)
                lastDiscoverError = "HTTP $code"
                android.util.Log.w("AmoenusPlex", "discover GET $path → HTTP $code: $body")
                c.disconnect(); throw java.io.IOException("HTTP $code")
            }
            val text = read(c)
            return runCatching { JSONObject(text) }.getOrElse { e ->
                lastDiscoverError = "Antwort unlesbar"
                android.util.Log.w("AmoenusPlex", "discover GET $path → keine JSON-Antwort: ${text.take(300)}"); throw e
            }.also { lastDiscoverError = null }
        }
        // PUT ohne Inhalt: Länge 0 mitschicken und die Antwort wirklich prüfen (vorher galt jeder Fehler als Erfolg)
        return try {
            c.doOutput = true; c.setFixedLengthStreamingMode(0); c.outputStream.close()
            val code = c.responseCode
            if (code !in 200..299) android.util.Log.w("AmoenusPlex", "discover $method $path → HTTP $code")
            if (code in 200..299) JSONObject() else null
        } finally { c.disconnect() }
    }

    /** Server sicher bereit (nach Neustart der Box ohne Abgleich). */
    internal fun ensureServer(): Boolean = (serverUrl.isNotEmpty() && answers(serverUrl, accessToken)) || findServer()

    internal fun metadata(container: JSONObject?): List<PlexMediaItem> {
        val md = container?.optJSONArray("Metadata") ?: return emptyList()
        return List(md.length()) { md.optJSONObject(it) }.filterNotNull().map(PlexMediaItem::fromJson).filter { it.key.isNotEmpty() }
    }

    companion object {
        const val FEATURED_COUNT = 20
        const val AUTO_REFRESH_MS = 6 * 60 * 60 * 1000L
        val BACKDROP = 1024 to 576
        val CARD = 480 to 270
        private const val CACHE_FILE = "plex_cache.json"
        const val CLIENT_ID = "amoenus-launcher-tv"
        /** Hat die Mediatheken-Oberfläche Benutzer oder Server gewechselt? (einmalig abholen) */
        fun takeAccountChanged(c: Context): Boolean = java.io.File(c.filesDir, "plex_account_changed").let { f -> f.exists().also { if (it) f.delete() } }
        const val PRODUCT = "Amoenus Launcher"
    }
}

/** Token verschlüsselt ablegen (AES-GCM, Schlüssel im Android-Keystore). */
object SecureStore {
    private const val ALIAS = "amoenus_plex_key"

    @androidx.annotation.RequiresApi(23)
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun write(sp: android.content.SharedPreferences, name: String, value: String?) {
        if (value == null) { sp.edit().remove(name).apply(); return }
        if (android.os.Build.VERSION.SDK_INT < 23) { // Keystore-AES erst ab Android 6
            sp.edit().putString(name, "p:" + Base64.encodeToString(value.toByteArray(), Base64.NO_WRAP)).apply(); return
        }
        runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = c.iv + c.doFinal(value.toByteArray())
            sp.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        }
    }

    fun read(sp: android.content.SharedPreferences, name: String): String? = runCatching {
        val stored = sp.getString(name, null) ?: return null
        if (stored.startsWith("p:")) return String(Base64.decode(stored.substring(2), Base64.NO_WRAP))
        if (android.os.Build.VERSION.SDK_INT < 23) return null
        val data = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12)) }
        String(c.doFinal(data, 12, data.size - 12))
    }.getOrNull()
}
