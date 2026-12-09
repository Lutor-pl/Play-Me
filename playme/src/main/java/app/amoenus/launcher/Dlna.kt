// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.net.URL

/** Medienserver im Heimnetz (DLNA/UPnP): Name und Adresse des Inhaltsverzeichnisses. */
data class DlnaServer(val name: String, val location: String, val control: String)

/** Ein Eintrag im Inhaltsverzeichnis: Ordner (Container) oder Video mit Abspieladresse. */
data class DlnaItem(val id: String, val title: String, val isContainer: Boolean, val url: String?, val size: Long, val mime: String?)

object Dlna {
    private const val SSDP = "239.255.255.250"

    /** Sucht etwa [ms] Millisekunden nach Medienservern. Blockiert – im Hintergrund aufrufen. */
    fun discover(c: Context, ms: Int = 3000, onFound: (DlnaServer) -> Unit) {
        val wifi = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val lock = runCatching { wifi?.createMulticastLock("playme-dlna")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val seen = HashSet<String>()
        try {
            MulticastSocket(null).use { s ->
                s.reuseAddress = true
                s.bind(java.net.InetSocketAddress(0))
                s.soTimeout = 400
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: $SSDP:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n" +
                    "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n").toByteArray()
                val addr = InetAddress.getByName(SSDP)
                repeat(2) { s.send(DatagramPacket(msg, msg.size, addr, 1900)) }
                val end = System.currentTimeMillis() + ms
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                    val text = String(p.data, 0, p.length, Charsets.ISO_8859_1)
                    val loc = text.lineSequence().firstOrNull { it.startsWith("LOCATION:", true) }?.substringAfter(':')?.trim() ?: continue
                    if (!seen.add(loc)) continue
                    runCatching { describe(loc) }.getOrNull()?.let(onFound)
                }
            }
        } catch (e: Throwable) {
            android.util.Log.w("PlayMeDlna", "discover failed: $e")
        } finally { runCatching { lock?.release() } }
    }

    /** Gerätebeschreibung lesen: Name und Steueradresse des ContentDirectory-Dienstes. */
    fun describe(location: String): DlnaServer? {
        val xml = get(location) ?: return null
        val p = Xml.newPullParser(); p.setInput(xml.reader())
        var name = ""; var base: String? = null; var control: String? = null
        var inService = false; var type = ""; var ctl = ""
        var tag = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> { tag = p.name; if (tag == "service") { inService = true; type = ""; ctl = "" } }
                XmlPullParser.TEXT -> {
                    val t = p.text.trim(); if (t.isEmpty()) continue
                    when {
                        tag == "friendlyName" && name.isEmpty() -> name = t
                        tag == "URLBase" -> base = t
                        inService && tag == "serviceType" -> type = t
                        inService && tag == "controlURL" -> ctl = t
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "service") { if (type.contains("ContentDirectory") && control == null) control = ctl; inService = false }
                    tag = ""
                }
            }
        }
        val c = control ?: return null
        return DlnaServer(name.ifBlank { URL(location).host }, location, URL(URL(base ?: location), c).toString())
    }

    /** Inhalt eines Ordners (Objekt-ID; „0“ ist die Wurzel). */
    fun browse(control: String, objectId: String): List<DlnaItem> {
        val out = ArrayList<DlnaItem>()
        var start = 0
        while (true) {
            val body = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>
<u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><ObjectID>${esc(objectId)}</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
<Filter>*</Filter><StartingIndex>$start</StartingIndex><RequestedCount>200</RequestedCount><SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>"""
            val c = URL(control).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 6000; c.readTimeout = 15000
            c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            c.setRequestProperty("SOAPACTION", "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"")
            c.outputStream.use { it.write(body.toByteArray()) }
            val resp = try { c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() }
            // In der SOAP-Antwort steckt das eigentliche DIDL-Lite als Text in <Result>
            var didl = ""; var returned = 0; var total = 0
            val p = Xml.newPullParser(); p.setInput(resp.reader())
            var tag = ""
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> tag = p.name
                    XmlPullParser.TEXT -> when (tag) { "Result" -> didl += p.text; "NumberReturned" -> returned = p.text.trim().toIntOrNull() ?: 0; "TotalMatches" -> total = p.text.trim().toIntOrNull() ?: 0 }
                    XmlPullParser.END_TAG -> tag = ""
                }
            }
            out += parseDidl(didl)
            start += returned
            if (returned == 0 || start >= total) break
        }
        return out
    }

    private fun parseDidl(didl: String): List<DlnaItem> {
        if (didl.isBlank()) return emptyList()
        val out = ArrayList<DlnaItem>()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(didl.reader())
        var id = ""; var container = false; var title = ""; var url: String? = null; var size = 0L; var mime: String? = null
        var cls = ""; var tag = ""; var resProto = ""; var resSize = 0L
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    tag = p.name
                    when (tag) {
                        "container", "item" -> { container = tag == "container"; id = p.getAttributeValue(null, "id") ?: ""; title = ""; url = null; size = 0; mime = null; cls = "" }
                        "res" -> { resProto = p.getAttributeValue(null, "protocolInfo") ?: ""; resSize = p.getAttributeValue(null, "size")?.toLongOrNull() ?: 0 }
                    }
                }
                XmlPullParser.TEXT -> {
                    val t = p.text
                    when (tag) {
                        "dc:title" -> title += t
                        "upnp:class" -> cls += t.trim()
                        // erste Video-Ressource nehmen (oft gibt es mehrere Fassungen)
                        "res" -> if (url == null && t.isNotBlank()) {
                            val m = resProto.split(':').getOrNull(2)
                            if (m == null || m.startsWith("video/") || m.startsWith("audio/") || cls.contains("video", true) || cls.contains("audio", true) || m == "*") { url = t.trim(); size = resSize; mime = m }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "container" || p.name == "item") {
                        val video = !container && url != null && (cls.contains("videoItem", true) || cls.contains("audioItem", true) ||
                            mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true)
                        if (container || video) out += DlnaItem(id, title.trim().ifBlank { id }, container, url, size, mime)
                    }
                    tag = ""
                }
            }
        }
        return out
    }

    /** Dateiendung zum MIME-Typ (Play Me erkennt Videos an der Endung). */
    fun ext(mime: String?, url: String?): String {
        url?.substringBefore('?')?.substringAfterLast('/', "")?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in VIDEO_EXT || it in AUDIO_EXT }?.let { return it }
        return when (mime) {
            "audio/mpeg", "audio/mp3" -> "mp3"; "audio/flac", "audio/x-flac" -> "flac"; "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/ogg", "audio/vorbis" -> "ogg"; "audio/opus" -> "opus"; "audio/wav", "audio/x-wav", "audio/L16" -> "wav"; "audio/x-ms-wma" -> "wma"
            "video/mp4" -> "mp4"; "video/x-msvideo", "video/avi" -> "avi"; "video/mpeg" -> "mpg"; "video/mp2t", "video/vnd.dlna.mpeg-tts" -> "ts"
            "video/quicktime" -> "mov"; "video/webm" -> "webm"; "video/x-ms-wmv" -> "wmv"; else -> "mkv"
        }
    }

    private fun get(url: String): String? = runCatching {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 5000; readTimeout = 8000
            try { inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { disconnect() }
        }
    }.getOrNull()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
