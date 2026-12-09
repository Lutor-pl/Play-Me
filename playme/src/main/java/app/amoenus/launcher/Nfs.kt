// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

/**
 * Schlanker NFSv3-Zugang (nur lesen) über ONC-RPC/TCP – ohne fremde Bibliothek.
 * Nutzt Portmapper (111), Mount-Dienst (Freigaben auflisten, Wurzel holen) und NFS (2049): LOOKUP, READDIRPLUS, READ.
 * Android-Apps dürfen keine Ports unter 1024 belegen – der Server muss die Freigabe darum mit „insecure“ anbieten
 * (bei Unraid ist das Standard).
 */
class NfsClient(private val host: String) : AutoCloseable {
    private var nfs: Rpc? = null
    private fun nfs(): Rpc = nfs ?: Rpc(host, nfsPort(host)).also { nfs = it }

    /** Datei- oder Ordnereintrag. */
    data class Attr(val type: Int, val size: Long, val mtime: Long) { val isDir get() = type == 2 }
    data class Entry(val name: String, val fh: ByteArray, val attr: Attr?)

    /** Wurzel einer Freigabe (z. B. „/mnt/user/Medien“). */
    fun mount(export: String): ByteArray {
        val port = Rpc.getPort(host, PROG_MOUNT, 3)
        Rpc(host, port).use { r ->
            val x = r.call(PROG_MOUNT, 3, 1) { str(export) }
            val st = x.u32(); if (st != 0) throw IOException("NFS-Freigabe „$export“ verweigert (Fehler $st)")
            return x.opaque()
        }
    }

    fun lookup(dir: ByteArray, name: String): ByteArray {
        val x = nfs().call(PROG_NFS, 3, 3) { opaque(dir); str(name) }
        val st = x.u32(); if (st != 0) throw IOException("„$name“ nicht gefunden (NFS $st)")
        return x.opaque()
    }

    fun getattr(fh: ByteArray): Attr {
        val x = nfs().call(PROG_NFS, 3, 1) { opaque(fh) }
        val st = x.u32(); if (st != 0) throw IOException("NFS-Fehler $st")
        return x.fattr()
    }

    fun readdir(dir: ByteArray): List<Entry> {
        val out = ArrayList<Entry>()
        var cookie = 0L
        var verf = ByteArray(8)
        while (true) {
            val x = nfs().call(PROG_NFS, 3, 17) { opaque(dir); u64(cookie); raw(verf); u32(64 * 1024); u32(256 * 1024) }
            val st = x.u32(); if (st != 0) throw IOException("Ordner lässt sich nicht lesen (NFS $st)")
            x.postOpAttr()
            verf = x.raw(8)
            while (x.bool()) {
                x.u64() // fileid
                val name = x.str()
                cookie = x.u64()
                val attr = x.postOpAttr()
                val fh = if (x.bool()) x.opaque() else null
                if (name != "." && name != ".." && fh != null) out += Entry(name, fh, attr)
            }
            if (x.bool()) break // eof
        }
        return out
    }

    /** Liest bis zu [count] Bytes ab [offset]; leer = Dateiende. */
    fun read(fh: ByteArray, offset: Long, count: Int): ByteArray {
        val x = nfs().call(PROG_NFS, 3, 6) { opaque(fh); u64(offset); u32(count) }
        val st = x.u32(); if (st != 0) throw IOException("Lesefehler (NFS $st)")
        x.postOpAttr(); x.u32(); x.bool()
        return x.opaque()
    }

    override fun close() { runCatching { nfs?.close() }; nfs = null }

    companion object {
        const val PROG_PORTMAP = 100000; const val PROG_MOUNT = 100005; const val PROG_NFS = 100003

        private fun nfsPort(host: String) = runCatching { Rpc.getPort(host, PROG_NFS, 3) }.getOrNull()?.takeIf { it > 0 } ?: 2049

        /** Freigaben, die der Server per NFS anbietet. */
        fun exports(host: String): List<String> {
            val port = Rpc.getPort(host, PROG_MOUNT, 3)
            Rpc(host, port).use { r ->
                val x = r.call(PROG_MOUNT, 3, 5) {}
                val list = ArrayList<String>()
                while (x.bool()) {
                    list += x.str()
                    while (x.bool()) x.str() // Gruppen
                }
                return list
            }
        }
    }
}

/** Eine RPC-Verbindung (TCP, Satzmarken). Nicht gleichzeitig nutzen – Aufrufe sind synchronisiert. */
private class Rpc(host: String, port: Int) : AutoCloseable {
    private val sock = Socket().apply { connect(InetSocketAddress(host, port), 6000); soTimeout = 20_000; tcpNoDelay = true }
    private val inp = DataInputStream(sock.getInputStream().buffered(256 * 1024))
    private val out = sock.getOutputStream()
    private var xid = (System.nanoTime() and 0x7fffffff).toInt()

    @Synchronized
    fun call(prog: Int, vers: Int, proc: Int, args: Xdr.() -> Unit): XdrIn {
        val x = Xdr()
        val id = ++xid
        x.u32(id); x.u32(0); x.u32(2); x.u32(prog); x.u32(vers); x.u32(proc)
        // AUTH_SYS: Benutzer 99/Gruppe 100 („nobody/users“ wie bei Unraid)
        val cred = Xdr().apply { u32((System.currentTimeMillis() / 1000).toInt()); str("playme"); u32(99); u32(100); u32(0) }.bytes()
        x.u32(1); x.opaque(cred)
        x.u32(0); x.u32(0)
        x.args()
        val body = x.bytes()
        out.write(ByteBuffer.allocate(4).putInt(0x80000000.toInt() or body.size).array()); out.write(body); out.flush()
        // Antwort (evtl. in mehreren Fragmenten)
        val buf = ByteArrayOutputStream()
        while (true) {
            val h = inp.readInt(); val len = h and 0x7fffffff
            val b = ByteArray(len); inp.readFully(b); buf.write(b)
            if (h and 0x80000000.toInt() != 0) break
        }
        val r = XdrIn(buf.toByteArray())
        if (r.u32() != id) throw IOException("RPC: falsche Antwort")
        if (r.u32() != 1) throw IOException("RPC: keine Antwort")
        if (r.u32() != 0) throw IOException("RPC abgelehnt (Zugriff verweigert – Freigabe mit „insecure“ anbieten?)")
        r.u32(); r.opaque() // Verifier
        val acc = r.u32(); if (acc != 0) throw IOException("RPC-Fehler $acc")
        return r
    }

    override fun close() { runCatching { sock.close() } }

    companion object {
        fun getPort(host: String, prog: Int, vers: Int): Int = Rpc(host, 111).use { r ->
            val x = r.call(NfsClient.PROG_PORTMAP, 2, 3) { u32(prog); u32(vers); u32(6); u32(0) }
            x.u32().also { if (it == 0) throw IOException("Dienst $prog auf $host nicht verfügbar – NFS eingeschaltet?") }
        }
    }
}

private class Xdr {
    private val b = ByteArrayOutputStream()
    fun u32(v: Int) { b.write(v ushr 24); b.write(v ushr 16); b.write(v ushr 8); b.write(v) }
    fun u64(v: Long) { u32((v ushr 32).toInt()); u32(v.toInt()) }
    fun raw(a: ByteArray) { b.write(a) }
    fun opaque(a: ByteArray) { u32(a.size); b.write(a); repeat((4 - a.size % 4) % 4) { b.write(0) } }
    fun str(s: String) = opaque(s.toByteArray(Charsets.UTF_8))
    fun bytes(): ByteArray = b.toByteArray()
}

private class XdrIn(private val a: ByteArray) {
    private var p = 0
    fun u32(): Int { val v = ((a[p].toInt() and 0xff) shl 24) or ((a[p + 1].toInt() and 0xff) shl 16) or ((a[p + 2].toInt() and 0xff) shl 8) or (a[p + 3].toInt() and 0xff); p += 4; return v }
    fun u64(): Long = (u32().toLong() shl 32) or (u32().toLong() and 0xffffffffL)
    fun bool() = u32() != 0
    fun raw(n: Int): ByteArray = a.copyOfRange(p, p + n).also { p += n }
    fun opaque(): ByteArray { val n = u32(); val r = a.copyOfRange(p, p + n); p += n + (4 - n % 4) % 4; return r }
    fun str() = String(opaque(), Charsets.UTF_8)
    fun fattr(): NfsClient.Attr {
        val type = u32(); u32(); u32(); u32(); u32()
        val size = u64(); u64(); u32(); u32(); u64(); u64()
        u32(); u32()                       // atime
        val ms = u32().toLong() * 1000; u32() // mtime
        u32(); u32()                       // ctime
        return NfsClient.Attr(type, size, ms)
    }
    fun postOpAttr(): NfsClient.Attr? = if (bool()) fattr() else null
}
