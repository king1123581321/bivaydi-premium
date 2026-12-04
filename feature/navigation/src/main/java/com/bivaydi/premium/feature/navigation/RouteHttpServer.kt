package com.bivaydi.premium.feature.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread

/** Rota istekleri için uygulama geneli gelen kutusu (deep link + HTTP). */
object RouteInbox {
    private val _pending = MutableStateFlow<RouteRequest?>(null)
    val pending: StateFlow<RouteRequest?> = _pending.asStateFlow()
    fun submit(r: RouteRequest) { _pending.value = r }
    fun consume(): RouteRequest? = _pending.value.also { _pending.value = null }
}

/**
 * Aynı Wi-Fi/hotspot'taki telefondan rota almak için minimal HTTP sunucusu (varsayılan 8765).
 *   GET  /                      → telefon tarayıcısı için basit form
 *   GET  /route?lat=..&lon=..&name=..
 *   POST /route   {"lat":..,"lon":..,"name":".."}  veya form
 * Yalnızca hedef koordinatı alır; araçla ilgili hiçbir şeyi kontrol etmez.
 */
class RouteHttpServer(
    val port: Int = 8765,
    private val onRoute: (RouteRequest) -> Unit,
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    @Volatile private var server: ServerSocket? = null

    fun start() {
        if (server != null) return
        thread(name = "route-http", isDaemon = true) {
            val s = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
            } catch (e: IOException) {
                _running.value = false
                return@thread
            }
            server = s
            _running.value = true
            while (!s.isClosed) {
                val client = try { s.accept() } catch (e: SocketException) { break } catch (e: IOException) { continue }
                thread(name = "route-http-client", isDaemon = true) { handle(client) }
            }
            _running.value = false
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        _running.value = false
    }

    private fun handle(socket: Socket) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = 5_000
                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readLine(input) ?: return
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0).orEmpty()
                val target = parts.getOrNull(1).orEmpty()
                val path = target.substringBefore('?')
                val query = target.substringAfter('?', "")
                val length = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 8_192) ?: 0
                val body = if (method == "POST" && length > 0) readBytes(input, length).toString(Charsets.UTF_8) else null

                val (status, contentType, payload) = when {
                    method == "GET" && (path == "/" || path == "/index.html") -> Triple(200, "text/html; charset=utf-8", FORM_HTML)
                    path == "/route" && (method == "GET" || method == "POST") -> {
                        val req = if (method == "POST") RouteParser.parseBody(body) else RouteParser.parseQuery(query)
                        if (req != null) {
                            onRoute(req)
                            Triple(200, "application/json", """{"ok":true,"lat":${req.latitude},"lon":${req.longitude}}""")
                        } else Triple(400, "application/json", """{"ok":false,"error":"lat/lon gecersiz"}""")
                    }
                    method == "OPTIONS" -> Triple(204, "text/plain", "")
                    else -> Triple(404, "application/json", """{"ok":false,"error":"bulunamadi"}""")
                }
                val bytes = payload.toByteArray(Charsets.UTF_8)
                val head = "HTTP/1.1 $status ${reason(status)}\r\n" +
                    "Content-Type: $contentType\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
                    "Access-Control-Allow-Headers: Content-Type\r\n" +
                    "Connection: close\r\n\r\n"
                sock.getOutputStream().apply {
                    write(head.toByteArray(Charsets.US_ASCII))
                    write(bytes)
                    flush()
                }
            }
        }
    }

    private fun reason(code: Int) = when (code) {
        200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; else -> "Not Found"
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 8_192) return null
        }
        return buf.toString("UTF-8")
    }

    private fun readBytes(input: InputStream, n: Int): ByteArray {
        val out = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(out, read, n - read)
            if (r < 0) break
            read += r
        }
        return out.copyOf(read)
    }

    companion object {
        private val FORM_HTML = """
            <!doctype html><html lang="tr"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>bivaydi · Rota gönder</title>
            <style>
              body{background:#05070B;color:#F5F7FA;font-family:-apple-system,system-ui,sans-serif;padding:20px}
              .c{background:#111722;border:1px solid #2a3140;border-radius:24px;padding:20px;max-width:460px;margin:auto}
              input,button{width:100%;box-sizing:border-box;padding:14px;margin:6px 0;border-radius:14px;border:1px solid #2a3140;background:#0b0f16;color:#fff;font-size:16px}
              button{background:#0A84FF;border:0;font-weight:600}
              #s{color:#30D158;min-height:1.2em}
            </style></head><body><div class="c">
            <h2>Araca rota gönder</h2>
            <p>Google Haritalar'dan kopyaladığın "41.0428, 29.0083" biçimindeki koordinatı yapıştır ya da konumunu kullan.</p>
            <input id="c" placeholder="enlem, boylam">
            <input id="n" placeholder="Ad (isteğe bağlı)">
            <button onclick="send()">Gönder</button>
            <button onclick="me()" style="background:#1C2433">Telefonumun konumu</button>
            <p id="s"></p></div>
            <script>
            function post(lat,lon){fetch('/route',{method:'POST',headers:{'Content-Type':'application/json'},
              body:JSON.stringify({lat:lat,lon:lon,name:document.getElementById('n').value})})
              .then(r=>r.json()).then(j=>{document.getElementById('s').textContent=j.ok?'Gönderildi ✓':'Hata: '+j.error})
              .catch(e=>{document.getElementById('s').textContent='Hata: '+e})}
            function send(){var p=document.getElementById('c').value.split(',');post(parseFloat(p[0]),parseFloat(p[1]))}
            function me(){navigator.geolocation.getCurrentPosition(function(p){post(p.coords.latitude,p.coords.longitude)},
              function(e){document.getElementById('s').textContent='Konum alınamadı: '+e.message})}
            </script></body></html>
        """.trimIndent()
    }
}
