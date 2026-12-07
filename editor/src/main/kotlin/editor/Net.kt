// The live link to the co-working room (a Cloudflare Durable Object): who is here and where they look, every edit,
// and Claude's requests (MCP tools) which this editor answers.
package editor

import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentLinkedQueue

/** someone in the room (or Claude) */
class Peer(val id: String) {
    var name = "?"; var role = "user"
    var colour = floatArrayOf(0.3f, 0.6f, 1f)
    val pose = floatArrayOf(Float.NaN, 0f, 0f, 0f, 0f)    // x y z yaw pitch
    var shown = floatArrayOf(Float.NaN, 0f, 0f, 0f, 0f)    // smoothed for drawing
    var selection: String? = null
    var pointing: List<String> = emptyList()
    var lastSeen = System.currentTimeMillis()
    var saying = ""; var sayingUntil = 0L
}

class Net(private val server: String, private val room: String, private val key: String, private val name: String) {
    val inbox = ConcurrentLinkedQueue<JSONObject>()
    @Volatile var status = "connecting"; private set
    @Volatile var myId = ""; private set
    private val client = HttpClient.newHttpClient()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var closed = false
    private var backoff = 1000L

    fun start() { Thread({ loop() }, "room-link").apply { isDaemon = true }.start() }
    fun stop() { closed = true; ws?.sendClose(WebSocket.NORMAL_CLOSURE, "bye") }

    private fun loop() {
        while (!closed) {
            if (ws == null) {
                try {
                    status = "connecting"
                    val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
                    val base = server.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
                    val uri = URI("$base/room/${enc(room)}/ws?key=${enc(key)}&name=${enc(name)}&role=user")
                    ws = client.newWebSocketBuilder().buildAsync(uri, Listener()).get()
                    status = "online"; backoff = 1000L
                } catch (e: Exception) {
                    status = "offline: " + (e.cause?.message ?: e.message ?: "no connection")
                    ws = null
                    Thread.sleep(backoff); backoff = (backoff * 2).coerceAtMost(15000L)
                    continue
                }
            }
            Thread.sleep(200)
        }
    }

    fun send(o: JSONObject) {
        val w = ws ?: return
        try { synchronized(this) { w.sendText(o.toString(), true).get() } } catch (e: Exception) { ws = null; status = "offline: send failed" }
    }

    private inner class Listener : WebSocket.Listener {
        private val buf = StringBuilder()
        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            buf.append(data)
            if (last) {
                try {
                    val o = JSONObject(buf.toString())
                    if (o.optString("t") == "welcome") myId = o.optString("you")
                    inbox.add(o)
                } catch (_: Exception) { }
                buf.setLength(0)
            }
            webSocket.request(1)
            return null
        }
        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            ws = null; status = if (statusCode == 4001) "refused: wrong room key" else "offline (reconnecting)"
            if (statusCode == 4001) closed = true
            return null
        }
        override fun onError(webSocket: WebSocket, error: Throwable) { ws = null; status = "offline: ${error.message}" }
    }
}
