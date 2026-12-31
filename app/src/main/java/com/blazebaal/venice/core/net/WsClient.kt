// A small WebSocket client (RFC 6455) on plain sockets: the app uses no libraries and Android has no WebSocket in its
// public API. Binary messages only (plus the ping / pong / close control frames). One thread reads; send() may be
// called from any thread, also the screen's: Android lets nobody use the network from there, so what is to go waits in line for a thread of its own. (Until 31 Dec 2026
// send() wrote by itself: every key a passenger touched was a message from the screen's thread, the write threw, and the link was cut and made again - "è uscito", "è
// entrato" on everybody's phone.) ws:// and wss:// (TLS from the platform).
package com.blazebaal.venice.core.net

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SSLSocketFactory

class WsClient(private val url: String, private val onMessage: (ByteArray) -> Unit, private val onClose: (String) -> Unit) {
    private var socket: Socket? = null
    private var out: OutputStream? = null
    private val sendLock = Any()
    private val rnd = SecureRandom()
    @Volatile var open = false; private set
    /** when the last frame came in (System.nanoTime): a link that went silent is dead even if the socket says open */
    @Volatile var lastRx = System.nanoTime(); private set

    /** connects (blocking, up to 8 s) and starts the reading thread */
    fun connect() {
        val u = URI(url)
        val tls = u.scheme == "wss" || u.scheme == "https"
        val port = if (u.port > 0) u.port else if (tls) 443 else 80
        val s = if (tls) SSLSocketFactory.getDefault().createSocket() else Socket()
        s.connect(InetSocketAddress(u.host, port), 8000)
        s.tcpNoDelay = true; s.soTimeout = 0
        if (tls) (s as javax.net.ssl.SSLSocket).startHandshake()
        val key = Base64.getEncoder().encodeToString(ByteArray(16).also { rnd.nextBytes(it) })
        val path = (if (u.rawPath.isNullOrEmpty()) "/" else u.rawPath) + (if (u.rawQuery != null) "?" + u.rawQuery else "")
        val o = s.getOutputStream()
        o.write(("GET $path HTTP/1.1\r\nHost: ${u.host}${if (u.port > 0) ":" + u.port else ""}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nUser-Agent: GTACTV\r\n\r\n").toByteArray())
        o.flush()
        val inp = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 15))
        // the response head, line by line
        val status = readLine(inp)
        if (!status.contains(" 101")) { s.close(); throw IOException("server said: $status") }
        var accept = ""
        while (true) { val l = readLine(inp); if (l.isEmpty()) break; if (l.lowercase().startsWith("sec-websocket-accept:")) accept = l.substring(21).trim() }
        val want = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        if (accept != want) { s.close(); throw IOException("bad handshake") }
        socket = s; out = o; open = true; lastRx = System.nanoTime()
        Thread({ readLoop(inp) }, "ws-read").apply { isDaemon = true; start() }; Thread({ writeLoop() }, "ws-write").apply { isDaemon = true; start() }
    }

    private fun readLine(i: DataInputStream): String {
        val sb = StringBuilder()
        while (true) {
            val c = i.read(); if (c < 0) throw IOException("closed")
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
            if (sb.length > 4096) throw IOException("header too long")
        }
        return sb.toString()
    }

    private fun readLoop(i: DataInputStream) {
        var reason = "closed"
        val msg = java.io.ByteArrayOutputStream()
        try {
            while (open) {
                val b0 = i.readUnsignedByte(); val b1 = i.readUnsignedByte()
                lastRx = System.nanoTime()
                val fin = b0 and 0x80 != 0; val op = b0 and 0x0f
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = i.readUnsignedShort().toLong() else if (len == 127L) len = i.readLong()
                if (len > (4 shl 20)) throw IOException("frame too big")
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also { i.readFully(it) } else null
                val data = ByteArray(len.toInt()); i.readFully(data)
                if (mask != null) for (k in data.indices) data[k] = (data[k].toInt() xor mask[k and 3].toInt()).toByte()
                when (op) {
                    0x0, 0x1, 0x2 -> { msg.write(data); if (fin) { val m = msg.toByteArray(); msg.reset(); onMessage(m) } }
                    0x8 -> { reason = if (data.size >= 2) "server closed (${((data[0].toInt() and 0xff) shl 8) or (data[1].toInt() and 0xff)})" else "server closed"; frame(0x8, ByteArray(0)); break }
                    0x9 -> frame(0xA, data)
                    0xA -> {}
                }
            }
        } catch (e: Exception) { reason = e.message ?: e.javaClass.simpleName }
        close(); onClose(reason)
    }

    private val line = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
    /** in line, in the order it was asked for; false: there is no link any more */
    fun send(data: ByteArray): Boolean { if (!open) return false; if (line.size > MOST) { shut(); return false }; line.add(data); return true }
    private fun writeLoop() { try { while (open) { val d = line.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue; frame(0x2, d) } } catch (e: Exception) { shut() } }
    /** the socket shut, from any thread: the reader wakes up and says why */
    private fun shut() { open = false; Thread({ try { socket?.close() } catch (_: Exception) { } }, "ws-shut").apply { isDaemon = true; start() } }
    private companion object { /** so many messages in line and nothing goes: the network has gone away */ const val MOST = 1500 }

    /** one masked frame (clients must mask) */
    private fun frame(op: Int, data: ByteArray) {
        val o = out ?: throw IOException("not open")
        val head = java.io.ByteArrayOutputStream(14)
        head.write(0x80 or op)
        val n = data.size
        when {
            n < 126 -> head.write(0x80 or n)
            n < 65536 -> { head.write(0x80 or 126); head.write(n ushr 8); head.write(n and 0xff) }
            else -> { head.write(0x80 or 127); for (k in 7 downTo 0) head.write(((n.toLong() ushr (k * 8)) and 0xff).toInt()) }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        head.write(mask)
        val body = ByteArray(n) { (data[it].toInt() xor mask[it and 3].toInt()).toByte() }
        synchronized(sendLock) { o.write(head.toByteArray()); o.write(body); o.flush() }
    }

    fun close() {
        if (!open) return
        open = false
        try { synchronized(sendLock) { out?.let { it.write(byteArrayOf(0x88.toByte(), 0x80.toByte(), 0, 0, 0, 0)); it.flush() } } } catch (_: Exception) { }
        try { socket?.close() } catch (_: Exception) { }
    }
}
