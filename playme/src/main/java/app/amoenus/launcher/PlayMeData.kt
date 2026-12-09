// Play Me – Videos von USB und Netzwerkfreigaben
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import jcifs.smb.SmbRandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/** Eine Quelle: USB-Datenträger (nur solange eingesteckt) oder gespeicherte Netzwerkfreigabe. */
data class PmSource(val id: String, val kind: String, val name: String, val host: String = "", val share: String = "",
                    val user: String = "", val domain: String = "", val root: String = "") {
    val isUsb get() = kind == "usb"
    val isNfs get() = kind == "nfs"
    val isDlna get() = kind == "dlna"
    /** Gemerkte USB-Platte, die gerade nicht steckt (nur noch zum Entfernen im Menü) */
    val isOffline get() = isUsb && root.isEmpty()
    /** Kurzangabe im Menü: \\Server\Freigabe, Server:/Pfad oder „DLNA“. */
    val address get() = when (kind) { "nfs" -> "$host:$share"; "dlna" -> "DLNA · $host"; else -> "\\\\$host\\$share" }
}

/** Ein Eintrag in einem Ordner. path ist relativ zur Quelle, mit „/“ getrennt, ohne führenden Strich. */
data class PmEntry(val name: String, val path: String, val dir: Boolean, val size: Long, val modified: Long) {
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val isVideo get() = !dir && ext in VIDEO_EXT
    val isAudio get() = !dir && ext in AUDIO_EXT
    val isSubtitle get() = !dir && ext in SUB_EXT
    val isImage get() = !dir && ext in setOf("jpg", "jpeg", "png", "webp")
    val base get() = if (dir) name else name.substringBeforeLast('.')
}

val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "avi", "mov", "ts", "m2ts", "mts", "wmv", "webm", "mpg", "mpeg", "vob", "flv", "3gp", "ogv", "divx", "iso")
val SUB_EXT = setOf("srt", "ass", "ssa", "sub", "idx", "vtt", "sup")

/** Gespeicherte Freigaben; Passwörter verschlüsselt (Android-Keystore). */
object PmSources {
    private fun prefs(c: Context) = c.getSharedPreferences("playme_sources", Context.MODE_PRIVATE)

    fun saved(c: Context): List<PmSource> = runCatching {
        val a = JSONArray(prefs(c).getString("list", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let {
            PmSource(it.getString("id"), it.optString("kind", "smb"), it.getString("name"), it.optString("host"), it.optString("share"), it.optString("user"), it.optString("domain"), it.optString("root"))
        } }
    }.getOrDefault(emptyList())

    fun add(c: Context, s: PmSource, password: String?) {
        val list = saved(c).filter { it.id != s.id } + s
        prefs(c).edit().putString("list", JSONArray(list.map {
            JSONObject().put("id", it.id).put("kind", it.kind).put("name", it.name).put("host", it.host).put("share", it.share).put("user", it.user).put("domain", it.domain).put("root", it.root)
        }).toString()).apply()
        SecureStore.write(prefs(c), "pw_${s.id}", password)
    }

    fun remove(c: Context, id: String) {
        val list = saved(c).filter { it.id != id }
        prefs(c).edit().putString("list", JSONArray(list.map {
            JSONObject().put("id", it.id).put("kind", it.kind).put("name", it.name).put("host", it.host).put("share", it.share).put("user", it.user).put("domain", it.domain).put("root", it.root)
        }).toString()).remove("pw_$id").apply()
    }

    fun password(c: Context, id: String): String? = SecureStore.read(prefs(c), "pw_$id")

    /** Zuletzt gefundene USB-Datenträger, damit die Startseite sofort etwas zeigt. */
    @Volatile var usbCache: List<PmSource> = emptyList()

    /**
     * Eingesteckte USB-Datenträger. Nur im Hintergrund aufrufen: Zugriffe auf eine frisch
     * eingesteckte Platte können lange hängen. Bewusst ohne getExternalFilesDirs – das legt
     * Android/data/… auf der Platte an und blieb auf dem Philips mit einer NTFS-Platte stehen.
     */
    fun usb(c: Context): List<PmSource> {
        // Gleich nach dem Einstecken liest Android die Platte für seine Mediendatenbank ein (bei 7000 Dateien über eine Minute).
        // In der Zeit hängt jeder Dateizugriff (canRead, freier Platz …). Darum die Platten nur über den StorageManager
        // erkennen – ohne die Platte anzufassen – und den freien Platz nebenbei nachholen.
        val found = LinkedHashMap<String, Pair<String, File>>()
        if (android.os.Build.VERSION.SDK_INT >= 24) runCatching {
            val sm = c.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
            sm.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.forEach { v ->
                val dir = if (android.os.Build.VERSION.SDK_INT >= 30) v.directory else
                    runCatching { v.javaClass.getMethod("getPathFile").invoke(v) as File }.getOrNull()
                if (dir != null) found[dir.absolutePath] = v.getDescription(c) to dir
            }
        }
        // Nur wenn der StorageManager nichts meldet (alte Geräte): /storage durchsuchen
        if (found.isEmpty()) File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() }
            ?.forEach { found.putIfAbsent(it.absolutePath, it.name to it) }
        val p = prefs(c)
        return found.values.map { (name, dir) ->
            val id = "usb:" + dir.name
            PmSource(id, "usb", name.ifBlank { "USB" }, root = dir.absolutePath, domain = p.getString("usbfree_$id", "") ?: "")
        }.also { list ->
            usbCache = list
            // Namen merken, damit eine abgezogene Platte unter Weiterschauen weiter erkennbar bleibt
            val e = p.edit(); list.forEach { e.putString("usbname_${it.id}", it.name) }; e.apply()
            // Freien Platz im Hintergrund holen (fürs nächste Anzeigen)
            if (list.isNotEmpty()) Thread({
                list.forEach { s -> runCatching { File(s.root).usableSpace }.getOrNull()?.takeIf { it > 0 }
                    ?.let { p.edit().putString("usbfree_${s.id}", formatSize(it)).apply() } }
            }, "usbfree").apply { isDaemon = true }.start()
        }
    }

    fun usbName(c: Context, id: String): String? = prefs(c).getString("usbname_$id", null)

    /** Abgezogene USB-Platten mit angefangenen Filmen – bleiben im Menü, damit man sie samt Weiterschauen entfernen kann. */
    fun offlineUsb(c: Context): List<PmSource> {
        val online = usbCache.map { it.id }.toSet()
        return LocalProgress.continueList(c).map { it.id.substringBefore('|') }.distinct()
            .filter { it.startsWith("usb:") && it !in online }
            .map { PmSource(it, "usb", usbName(c, it) ?: it.removePrefix("usb:")) }
    }

    fun forgetUsb(c: Context, id: String) { prefs(c).edit().remove("usbname_$id").apply() }
}

fun formatSize(b: Long): String = when {
    b >= 1L shl 40 -> "%.1f TB".format(I18n.locale, b / (1L shl 40).toDouble())
    b >= 1L shl 30 -> "%.1f GB".format(I18n.locale, b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(I18n.locale, b / (1L shl 20).toDouble())
    else -> "%.0f KB".format(I18n.locale, b / 1024.0)
}

/** Ordner lesen, Bild laden und Abspiel-Adresse für eine Quelle. */
interface PmBrowser {
    suspend fun list(path: String): List<PmEntry>
    /** Namen der Ordner im Pfad (für die Kopfzeile). */
    fun crumbs(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }
    /** Adresse für den Player. */
    fun url(path: String): String
    suspend fun image(path: String, maxW: Int): Bitmap?
}

class UsbBrowser(private val root: File) : PmBrowser {
    private fun f(path: String) = if (path.isEmpty()) root else File(root, path)
    override suspend fun list(path: String) = withContext(Dispatchers.IO) {
        f(path).listFiles().orEmpty().filter { !it.name.startsWith(".") }.map {
            PmEntry(it.name, if (path.isEmpty()) it.name else "$path/${it.name}", it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified())
        }
    }
    override fun url(path: String): String = f(path).absolutePath
    override suspend fun image(path: String, maxW: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = f(path); if (!file.isFile) return@withContext null
        decodeScaled(maxW) { file.inputStream() }
    }
}

private fun decodeScaled(maxW: Int, open: () -> java.io.InputStream): Bitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, o) }
    var s = 1; while (o.outWidth / (s * 2) >= maxW) s *= 2
    open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
}.getOrNull()

/** Netzwerkfreigabe (SMB 2/3) über jcifs-ng. */
class SmbBrowser(private val source: PmSource, password: String?) : PmBrowser {
    // Erst beim ersten Zugriff anlegen – das passiert im Hintergrund. Beim Anlegen fragt jcifs den eigenen
    // Rechnernamen im Netz ab, und das ist im Hauptthread verboten (NetworkOnMainThreadException).
    val ctx: CIFSContext by lazy { Smb.context(source.user, password, source.domain) }
    override suspend fun list(path: String) = withContext(Dispatchers.IO) {
        val dir = SmbFile("smb://${source.host}/" + (source.share + "/" + path).trim('/') + "/", ctx)
        dir.listFiles().filter { !it.name.startsWith(".") && !it.isHidden }.map {
            val dirFlag = it.isDirectory
            val name = it.name.trimEnd('/')
            PmEntry(name, if (path.isEmpty()) name else "$path/$name", dirFlag, if (dirFlag) 0 else it.length(), it.lastModified())
        }
    }
    override fun url(path: String): String = SmbStream.register(SmbFile("smb://${source.host}/" + (source.share + "/" + path).trim('/'), ctx))
    override suspend fun image(path: String, maxW: Int): Bitmap? = withContext(Dispatchers.IO) {
        val f = SmbFile("smb://${source.host}/" + (source.share + "/" + path).trim('/'), ctx)
        if (!runCatching { f.isFile }.getOrDefault(false)) return@withContext null
        val bytes = runCatching { f.inputStream.use { it.readBytes() } }.getOrNull() ?: return@withContext null
        decodeScaled(maxW) { bytes.inputStream() }
    }
}

object Smb {
    private val base: CIFSContext by lazy {
        BaseContext(PropertyConfiguration(Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB202")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "15000")
            setProperty("jcifs.smb.client.connTimeout", "8000")
            setProperty("jcifs.resolveOrder", "DNS,BCAST")
        }))
    }
    fun context(user: String, password: String?, domain: String): CIFSContext =
        if (user.isBlank()) base.withGuestCrendentials() else base.withCredentials(NtlmPasswordAuthenticator(domain.ifBlank { null }, user, password ?: ""))

    /** Freigaben eines Servers (ohne versteckte wie „IPC$“). */
    suspend fun shares(host: String, user: String, password: String?, domain: String): List<String> = withContext(Dispatchers.IO) {
        SmbFile("smb://$host/", context(user, password, domain)).listFiles().map { it.name.trimEnd('/') }.filter { !it.endsWith("$") }.sortedBy { it.lowercase() }
    }
}

/**
 * Kleiner Datenweg für den Player: liefert eine Datei der Freigabe unter http://127.0.0.1:…/ aus – mit Springen
 * (Range-Anfragen), damit Spulen und Kapitel funktionieren. Nur für diese App erreichbar (Loopback).
 */
object SmbStream {
    private val files = ConcurrentHashMap<String, Source>()
    @Volatile private var port = 0

    @Synchronized private fun ensure() {
        if (port != 0) return
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        port = server.localPort
        Thread({ while (true) { val s = runCatching { server.accept() }.getOrNull() ?: break; Thread({ serve(s) }, "smb-stream").apply { isDaemon = true }.start() } }, "smb-server")
            .apply { isDaemon = true }.start()
    }

    /** Datei, die der kleine Server ausliefern kann (SMB oder NFS). */
    interface Source {
        val name: String
        fun length(): Long
        /** Liest ab [start] fortlaufend in [sink], bis [n] Bytes geschrieben sind oder [sink] false zurückgibt. */
        fun copy(start: Long, n: Long, sink: (ByteArray, Int) -> Unit)
    }

    private class SmbSource(val f: SmbFile) : Source {
        override val name: String get() = f.name
        override fun length() = f.length()
        override fun copy(start: Long, n: Long, sink: (ByteArray, Int) -> Unit) = SmbRandomAccessFile(f, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(512 * 1024); var left = n
            while (left > 0) {
                val r = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r <= 0) break
                sink(buf, r); left -= r
            }
        }
    }

    fun register(f: SmbFile): String = register(SmbSource(f), f.canonicalPath)

    /**
     * USB-Datei über den kleinen Server: Öffnet mpv den Pfad selbst, fragt es den freien Platz des Laufwerks ab
     * (fstatfs) – das dauert bei großen NTFS-Platten auf dem Fernseher rund 14 Sekunden.
     */
    fun register(f: File): String = register(FileSource(f), f.absolutePath)

    private class FileSource(val f: File) : Source {
        override val name: String get() = f.name
        override fun length() = f.length()
        override fun copy(start: Long, n: Long, sink: (ByteArray, Int) -> Unit) = java.io.RandomAccessFile(f, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(512 * 1024); var left = n
            while (left > 0) {
                val r = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r <= 0) break
                sink(buf, r); left -= r
            }
        }
    }

    fun register(src: Source, key: String): String {
        ensure()
        val token = Integer.toHexString(key.hashCode()) + Integer.toHexString(System.identityHashCode(src))
        files[token] = src
        return "http://127.0.0.1:$port/$token/" + java.net.URLEncoder.encode(src.name, "UTF-8").replace("+", "%20")
    }

    private fun serve(s: Socket) = runCatching {
        s.use { sock ->
            sock.soTimeout = 30_000
            val inp = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val req = inp.readLine() ?: return@use
            var range: String? = null
            while (true) { val l = inp.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim() }
            val parts = req.split(' ')
            val token = parts.getOrNull(1)?.trim('/')?.substringBefore('/') ?: ""
            val f = files[token]
            val out = sock.getOutputStream().buffered(256 * 1024)
            if (f == null) { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()); out.flush(); return@use }
            val len = f.length()
            var start = 0L; var end = len - 1
            range?.removePrefix("bytes=")?.split('-')?.let { r ->
                r.getOrNull(0)?.toLongOrNull()?.let { start = it }
                r.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, len - 1) }
            }
            val head = parts.getOrNull(0) == "HEAD"
            val n = (end - start + 1).coerceAtLeast(0)
            val sb = StringBuilder(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            sb.append("Content-Type: ${mime(f.name)}\r\nAccept-Ranges: bytes\r\nContent-Length: $n\r\nConnection: close\r\n")
            if (range != null) sb.append("Content-Range: bytes $start-$end/$len\r\n")
            sb.append("\r\n"); out.write(sb.toString().toByteArray())
            if (!head && n > 0) f.copy(start, n) { b, r -> out.write(b, 0, r) }
            out.flush()
        }
    }

    private fun mime(name: String) = when (name.substringAfterLast('.').lowercase()) {
        "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "avi" -> "video/x-msvideo"
        "ts", "m2ts", "mts" -> "video/mp2t"; "mov" -> "video/quicktime"; else -> "application/octet-stream"
    }
}

/** Server im Heimnetz finden: Samba/Windows-Freigaben, die sich per mDNS melden (Unraid, Mac, NAS). */
class SmbDiscovery(private val c: Context, private val onFound: (name: String, host: String) -> Unit) {
    private val nsd = c.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
    private var lock: android.net.wifi.WifiManager.MulticastLock? = null
    private val listener = object : android.net.nsd.NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(t: String) {}
        override fun onDiscoveryStopped(t: String) {}
        override fun onStartDiscoveryFailed(t: String, e: Int) {}
        override fun onStopDiscoveryFailed(t: String, e: Int) {}
        override fun onServiceLost(s: android.net.nsd.NsdServiceInfo) {}
        @Suppress("DEPRECATION")
        override fun onServiceFound(s: android.net.nsd.NsdServiceInfo) {
            runCatching {
                nsd.resolveService(s, object : android.net.nsd.NsdManager.ResolveListener {
                    override fun onResolveFailed(i: android.net.nsd.NsdServiceInfo, e: Int) { onFound(s.serviceName, s.serviceName + ".local") }
                    override fun onServiceResolved(i: android.net.nsd.NsdServiceInfo) { onFound(i.serviceName, i.host?.hostAddress ?: (i.serviceName + ".local")) }
                })
            }
        }
    }
    fun start() {
        runCatching {
            lock = (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).createMulticastLock("playme").apply { acquire() }
        }
        runCatching { nsd.discoverServices("_smb._tcp.", android.net.nsd.NsdManager.PROTOCOL_DNS_SD, listener) }
    }
    fun stop() { runCatching { nsd.stopServiceDiscovery(listener) }; runCatching { lock?.release() } }
}

/** NFS-Freigabe (z. B. Unraid „/mnt/user/Medien“). host = Server, share = Freigabe-Pfad. */
class NfsBrowser(private val source: PmSource) : PmBrowser {
    private val client by lazy { NfsClient(source.host) }
    private val handles = HashMap<String, ByteArray>()

    @Synchronized private fun fh(path: String): ByteArray {
        handles[path]?.let { return it }
        val h = if (path.isEmpty()) client.mount(source.share)
        else client.lookup(fh(path.substringBeforeLast('/', "")), path.substringAfterLast('/'))
        handles[path] = h
        return h
    }

    override suspend fun list(path: String) = withContext(Dispatchers.IO) {
        val entries = synchronized(this@NfsBrowser) { client.readdir(fh(path)) }
        entries.filter { !it.name.startsWith(".") }.map { e ->
            val p = if (path.isEmpty()) e.name else "$path/${e.name}"
            synchronized(this@NfsBrowser) { handles[p] = e.fh }
            PmEntry(e.name, p, e.attr?.isDir == true, e.attr?.size ?: 0, e.attr?.mtime ?: 0)
        }
    }

    override fun url(path: String): String {
        val h = synchronized(this) { fh(path) }
        val size = synchronized(this) { client.getattr(h).size }
        val name = path.substringAfterLast('/')
        // Eigene Verbindung je Wiedergabe, damit Durchsuchen und Abspielen sich nicht gegenseitig bremsen
        return SmbStream.register(object : SmbStream.Source {
            override val name = name
            override fun length() = size
            override fun copy(start: Long, n: Long, sink: (ByteArray, Int) -> Unit) = NfsClient(source.host).use { c ->
                var pos = start; var left = n
                while (left > 0) {
                    val b = c.read(h, pos, minOf(left, 256L * 1024).toInt()); if (b.isEmpty()) break
                    sink(b, b.size); pos += b.size; left -= b.size
                }
            }
        }, "nfs:${source.host}:${source.share}/$path")
    }

    override suspend fun image(path: String, maxW: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val h = synchronized(this@NfsBrowser) { fh(path) }
            val bytes = synchronized(this@NfsBrowser) {
                val out = java.io.ByteArrayOutputStream(); var pos = 0L
                while (pos < 8L * 1024 * 1024) { val b = client.read(h, pos, 256 * 1024); if (b.isEmpty()) break; out.write(b); pos += b.size }
                out.toByteArray()
            }
            decodeScaled(maxW) { bytes.inputStream() }
        }.getOrNull()
    }
}

/**
 * DLNA-Medienserver. host = Servername, share = Steueradresse (ContentDirectory), root = Beschreibungsadresse.
 * Ordner-Pfade bestehen aus den (kodierten) Objekt-IDs; Dateien heißen „Titel.Endung“, ihre Abspieladresse
 * merkt sich der Browser beim Auflisten (nach einem Neustart wird der Ordner einfach neu gelesen).
 */
class DlnaBrowser(private val source: PmSource) : PmBrowser {
    private val urls = HashMap<String, String>()
    private val titles = HashMap<String, String>()

    private fun enc(id: String) = java.net.URLEncoder.encode(id, "UTF-8")
    private fun dec(seg: String) = java.net.URLDecoder.decode(seg, "UTF-8")

    private fun listBlocking(path: String): List<PmEntry> {
        val id = path.substringAfterLast('/').takeIf { it.isNotEmpty() }?.let(::dec) ?: "0"
        return Dlna.browse(source.share, id).map { it ->
            if (it.isContainer) {
                val p = if (path.isEmpty()) enc(it.id) else "$path/${enc(it.id)}"
                synchronized(this) { titles[p] = it.title }
                PmEntry(it.title, p, true, 0, 0)
            } else {
                // Schrägstriche im Titel würden den Pfad zerlegen
                val name = it.title.replace('/', '∕') + "." + Dlna.ext(it.mime, it.url)
                val p = if (path.isEmpty()) name else "$path/$name"
                synchronized(this) { urls[p] = it.url!! }
                PmEntry(name, p, false, it.size, 0)
            }
        }
    }

    override suspend fun list(path: String) = withContext(Dispatchers.IO) { listBlocking(path) }

    override fun crumbs(path: String): List<String> {
        val segs = path.split('/').filter { it.isNotEmpty() }
        return segs.indices.map { i -> synchronized(this) { titles[segs.take(i + 1).joinToString("/")] } ?: "…" }
    }

    override fun url(path: String): String {
        synchronized(this) { urls[path] }?.let { return it }
        listBlocking(path.substringBeforeLast('/', ""))
        return synchronized(this) { urls[path] } ?: throw java.io.IOException("Titel nicht mehr auf dem Server")
    }

    override suspend fun image(path: String, maxW: Int): Bitmap? = null
}
