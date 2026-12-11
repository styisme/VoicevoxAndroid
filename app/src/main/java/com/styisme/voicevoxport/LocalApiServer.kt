package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.Semaphore

/**
 * 本地 HTTP API：把本 App 的合成能力**暴露**出去，让 UtauTTS 安卓版把它登记成「外部声库引擎」。
 *
 * 这是与 0.4.0 相反的方向 —— 那次是本 App 去调 UtauTTS；这次是 UtauTTS 来调本 App。
 * 协议按 UtauTTS 的 `ExternalEngineClient` / `ExternalEngines.toLocalBank()` 反推，
 * 它只需要三个端点：
 *
 * - `GET  /v1/health`      → 设置页「添加引擎」时的探测
 * - `GET  /v1/voicebanks`  → 声库清单（id / name / language / phonemizers / icon_url…）
 * - `POST /v1/synthesize`  → 返回 WAV 字节（也支持 base64 JSON，这里只走前者）
 *
 * 另外保留 `GET /` 给浏览器直接看接口说明，`GET /v1/info` 与 UtauTTS 自带服务端同形便于排查。
 *
 * 只监听 127.0.0.1，不对外网开放；令牌为空时不校验（与 UtauTTS 的行为一致）。
 */
object LocalApiServer {

    const val PREFIX = "/v1"
    const val DEFAULT_PORT = 8765
    private const val MAX_HEAD = 16 * 1024
    private const val MAX_BODY = 8 * 1024 * 1024
    private const val MAX_CONNECTIONS = 4

    /** VOICEVOX 的「1.0 倍速」对应的每音节时长，用于把 UtauTTS 的 mora 时长换算回 speedScale。 */
    private const val REFERENCE_MORA_MS = 150.0

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    private val slots = Semaphore(MAX_CONNECTIONS)

    @Volatile var running = false
        private set
    @Volatile var boundPort = 0
        private set
    @Volatile var lastError = ""
        private set
    @Volatile var requestCount = 0L
        private set
    /** 建立过的 TCP 连接数（含被拒/解析失败）。用来区分「对端根本没连」和「连了但请求有问题」。 */
    @Volatile var connectionCount = 0L
        private set

    @Synchronized
    fun start(context: Context, port: Int, token: String) {
        if (running) return
        val app = context.applicationContext
        val server = ServerSocket()
        try {
            // 绑定回环即可：UtauTTS 与我们在同一台设备上
            server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 8)
        } catch (e: IOException) {
            // 端口被别的程序占了之类，必须把原因留给界面，否则用户只看到「开关自动弹回去」
            lastError = e.message ?: e.javaClass.simpleName
            runCatching { server.close() }
            throw e
        }
        socket = server
        boundPort = server.localPort
        running = true
        lastError = ""
        acceptThread = Thread({ acceptLoop(app, server, token) }, "voicevox-api").apply {
            isDaemon = true
            start()
        }
        LogStore.add("api", "listening on 127.0.0.1:$boundPort token=${if (token.isEmpty()) "none" else "set"}")
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
        acceptThread = null
        LogStore.add("api", "stopped")
    }

    private fun acceptLoop(app: Context, server: ServerSocket, token: String) {
        while (running) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                if (running) lastError = e.message ?: "accept failed"
                continue
            }
            connectionCount++
            LogStore.add("api", "conn #$connectionCount from ${client.inetAddress?.hostAddress}")
            slots.acquire()
            Thread({
                try {
                    serve(app, client, token)
                } finally {
                    slots.release()
                }
            }, "voicevox-api-conn").apply { isDaemon = true }.start()
        }
    }

    // ------------------------------------------------------------------
    // 请求解析 / 响应
    // ------------------------------------------------------------------

    private fun serve(app: Context, client: Socket, token: String) {
        try {
            client.soTimeout = 60_000
            val input = client.inputStream
            val output = client.outputStream
            val headers = HashMap<String, String>()
            val requestLine = readHead(input, headers) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                reply(output, 400, "application/json", jsonError("bad_request", "malformed request line"))
                return
            }
            val method = parts[0].uppercase(Locale.ROOT)
            val target = parts[1]
            val declared = headers["content-length"]?.toLongOrNull() ?: 0L
            if (declared > MAX_BODY) {
                reply(output, 413, "application/json", jsonError("body_too_large", "body exceeds $MAX_BODY bytes"))
                return
            }
            val body = readBody(input, headers, declared)

            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            // 官方 VOICEVOX ENGINE API 不设鉴权：按官方协议写的客户端（编辑器、插件）
            // 根本不知道我们的 X-UtauTTS-Token，凭 token 拦它只会让所有人 401。
            // 服务只监听 127.0.0.1，外部进程进不来，本地信任是合理的。
            if (!EngineApi.handles(path) && path != Mcp.PATH && !authorized(headers, query, token)) {
                reply(
                    output, 401, "application/json",
                    jsonError("unauthorized", "send X-UtauTTS-Token or Authorization: Bearer <token>"),
                )
                return
            }
            requestCount++
            dispatch(app, method, path, query, body) { code, ctype, bytes, extra ->
                // 每个请求都落一行日志：UtauTTS 那边显示「0 个声库」时，
                // 只要看这里就能分清是没请求过来、还是请求过来了但结果是空的。
                LogStore.add("api", "$method $path -> $code ${bytes.size}B")
                reply(output, code, ctype, bytes, extra)
            }
        } catch (t: Throwable) {
            lastError = t.message.orEmpty()
            LogStore.error("api", t)
        } finally {
            runCatching { client.close() }
        }
    }

    private fun dispatch(
        app: Context,
        method: String,
        rawPath: String,
        query: String,
        body: String,
        send: (Int, String, ByteArray, Map<String, String>) -> Unit,
    ) {
        val path = rawPath.trimEnd('/').ifEmpty { "/" }

        // 官方 VOICEVOX ENGINE API（根路径，如 /audio_query、/synthesis）先截走；
        // 下面那套 /v1/* 是 UtauTTS 的外部声库协议，两者互不影响。
        if (EngineApi.handles(path)) {
            val reply = EngineApi.handle(readyEngine(app), method, path, EngineApi.parseQuery(query), body)
            send(reply.status, reply.contentType, reply.bytes, emptyMap())
            return
        }

        // MCP（0.44.0）：同一个端口，POST JSON-RPC。客户端只需要一个服务器地址。
        if (path == Mcp.PATH) {
            if (method != "POST") {
                send(405, "application/json", jsonError("method_not_allowed", "use POST"), emptyMap())
                return
            }
            val reply = Mcp.handle(readyEngine(app), body)
            send(reply.status, reply.contentType, reply.bytes, emptyMap())
            return
        }

        try {
            when {
                path == "/" -> send(200, "text/plain; charset=utf-8", indexText().toByteArray(), emptyMap())
                path == "$PREFIX/health" -> {
                    requireMethod(method, "GET")
                    send(200, "application/json", healthJson(app).toByteArray(), emptyMap())
                }
                path == "$PREFIX/info" -> {
                    requireMethod(method, "GET")
                    send(200, "application/json", infoJson(app).toByteArray(), emptyMap())
                }
                path == "$PREFIX/voicebanks" -> {
                    requireMethod(method, "GET")
                    send(200, "application/json", voicebanksJson(app).toByteArray(), emptyMap())
                }
                path == "$PREFIX/synthesize" -> {
                    requireMethod(method, "POST")
                    val (wav, head) = synthesize(app, body)
                    send(200, "audio/wav", wav, head)
                }
                else -> send(404, "application/json", jsonError("not_found", "unknown path $path"), emptyMap())
            }
        } catch (e: ApiFailure) {
            send(e.status, "application/json", jsonError(e.code, e.message.orEmpty()), emptyMap())
        } catch (t: Throwable) {
            LogStore.error("api", t)
            send(500, "application/json", jsonError("internal_error", t.message.orEmpty()), emptyMap())
        }
    }

    private class ApiFailure(val status: Int, val code: String, message: String) : RuntimeException(message)

    private fun requireMethod(actual: String, expected: String) {
        if (actual != expected) throw ApiFailure(405, "method_not_allowed", "use $expected")
    }

    /**
     * 取引擎；没加载就**当场加载**，不要把空结果返回给对端。
     *
     * 之前的写法只在 `VoicevoxRuntime.peek()` 非空时列声库，而 peek 只是读单例：
     * 服务被系统重建、或 160MB 模型还在落盘的那十几秒里 peek 一定是 null，
     * 于是 `/v1/voicebanks` 老老实实返回 `voicebanks: []`，
     * UtauTTS 那边就显示「已登记 1 个引擎，共 0 个声库」——现象就是截图里这样。
     *
     * `VoicevoxRuntime.get()` 本身带锁：若预热线程正在加载，这里会等它加载完再拿到同一个实例，
     * 不会重复加载模型。HTTP 线程等一会儿远好过给对端一个空列表。
     */
    private fun readyEngine(app: Context): VoicevoxEngine? {
        VoicevoxRuntime.peek()?.let { return it }
        LogStore.add("api", "engine not loaded yet, loading on demand")
        return runCatching { VoicevoxRuntime.get(app) }
            .onFailure { LogStore.error("api", it) }
            .getOrNull()
    }

    // ------------------------------------------------------------------
    // 三个端点的内容
    // ------------------------------------------------------------------

    private fun healthJson(app: Context): String {
        val result = JSONObject()
            .put("status", "ok")
            .put("app_version", appVersion(app))
            .put("port", boundPort)
            .put("engine", "VOICEVOX")
            .put("running", running)
            .put("requests", requestCount)
        return JSONObject().put("ok", true).put("result", result).toString()
    }

    private fun infoJson(app: Context): String {
        val engine = readyEngine(app)
        val result = JSONObject()
            .put("name", "VOICEVOX")
            .put("api_version", "v1")
            .put("app_version", appVersion(app))
            .put("base_url", "http://127.0.0.1:$boundPort$PREFIX")
            .put("sample_rate", 24000)
            .put("audio_format", "audio/wav")
            .put(
                "defaults",
                JSONObject()
                    .put("voicebank_id", engine?.styles?.firstOrNull()?.styleId?.toString() ?: "")
                    .put("language", "ja")
                    .put("phonemizer", "ja-kana"),
            )
            .put("engine_ready", engine != null)
        return JSONObject().put("ok", true).put("result", result).toString()
    }

    /**
     * 声库清单。VOICEVOX 的「角色 / 风格」正好对应 UtauTTS 的声库条目：
     * 每个 style 一条，`id` 用 styleId 的十进制字符串（UtauTTS 只当代号用，不解析）。
     */
    private fun voicebanksJson(app: Context): String {
        val engine = readyEngine(app)
        val banks = JSONArray()
        val schema = engine?.styles ?: emptyList()
        for (style in schema) {
            val phonemizers = JSONArray().put("ja-kana")
            banks.put(
                JSONObject()
                    .put("id", style.styleId.toString())
                    .put("name", style.label)
                    .put("language", "ja")
                    .put("phonemizers", phonemizers)
                    .put("phonemizer", "ja-kana")
                    .put("sample_rate", 24000)
                    .put("description", "VOICEVOX（オフライン）· style_id=${style.styleId}"),
            )
        }
        val result = JSONObject().put("voicebanks", banks).put("count", banks.length())
        return JSONObject().put("ok", true).put("result", result).toString()
    }

    /**
     * 合成。UtauTTS 发来的字段（见其 `ExternalEngineClient.synthesizeExternal`）：
     * `text` / `reading` / `voicebank_id` / `language` / `phonemizer` / `settings` /
     * `mora_durations_ms` / `pitch_offset_cent` / `api_version` / `client`。
     *
     * 这里只用得上 text、voicebank_id 和 settings 里的两个参数：
     * `mora_duration_ms` → speedScale，`intonation_strength` → intonationScale。
     * `mora_durations_ms`（逐音节时长）和 `manual_pitch` 是给自有音节引擎的，
     * VOICEVOX 的 Open JTalk 前端不接受外部音节时序，所以如实忽略（日志里记一笔）。
     */
    private fun synthesize(app: Context, body: String): Pair<ByteArray, Map<String, String>> {
        val request = try {
            JSONObject(body.ifBlank { "{}" })
        } catch (e: Exception) {
            throw ApiFailure(400, "bad_json", "request body is not valid JSON")
        }
        val text = request.optString("text").trim()
        if (text.isEmpty()) throw ApiFailure(400, "text_required", "field \"text\" is required")

        val engine = readyEngine(app)
            ?: throw ApiFailure(503, "engine_not_ready", "VOICEVOX engine failed to load; check the log")

        val styleId = request.optString("voicebank_id").toIntOrNull()
            ?: engine.styles.firstOrNull()?.styleId
            ?: throw ApiFailure(503, "no_voice", "no .vvm loaded")
        if (engine.styles.none { it.styleId == styleId }) {
            throw ApiFailure(400, "unknown_voicebank", "no such voicebank_id: $styleId")
        }

        val settings = request.optJSONObject("settings") ?: JSONObject()
        val moraMs = settings.optInt("mora_duration_ms", 0)
        val speed = if (moraMs > 0) {
            (REFERENCE_MORA_MS / moraMs).coerceIn(0.3, 2.0)
        } else {
            1.0
        }
        val intonation = settings.optDouble("intonation_strength", 1.0).coerceIn(0.0, 2.0)

        if (request.has("mora_durations_ms") || request.has("manual_pitch")) {
            LogStore.add("api", "ignored mora_durations_ms/manual_pitch (Open JTalk front-end owns timing)")
        }

        val started = System.currentTimeMillis()
        val wav = engine.synthesizeWav(
            text = text,
            styleId = styleId,
            speed = speed,
            pitch = 1.0,
            intonation = intonation,
        )
        val elapsed = System.currentTimeMillis() - started
        val durationMs = ((wav.size - 44).coerceAtLeast(0) / 2L) * 1000L / 24000L
        LogStore.add(
            "api",
            "synth ${wav.size}B ${durationMs}ms style=$styleId speed=%.2f intonation=%.2f in ${elapsed}ms"
                .format(speed, intonation),
        )

        val headers = mapOf(
            "X-UtauTTS-Duration-Ms" to durationMs.toString(),
            "X-UtauTTS-Elapsed-Ms" to elapsed.toString(),
            "X-UtauTTS-Sample-Rate" to "24000",
            "X-UtauTTS-Units" to text.length.toString(),
            "X-UtauTTS-Reading" to "VOICEVOX:${engine.styles.firstOrNull { it.styleId == styleId }?.label.orEmpty()}",
        )
        return wav to headers
    }

    private fun appVersion(app: Context): String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    private fun indexText() = buildString {
        appendLine("VOICEVOX Android — local API (external voicebank provider)")
        appendLine("base: http://127.0.0.1:$boundPort$PREFIX")
        appendLine()
        appendLine("GET  $PREFIX/health")
        appendLine("GET  $PREFIX/info")
        appendLine("GET  $PREFIX/voicebanks")
        appendLine("POST $PREFIX/synthesize")
        appendLine()
        appendLine("官方 VOICEVOX ENGINE API（同一端口，根路径）：")
        appendLine("GET  /version  /speakers  /speaker_info  /engine_manifest  /supported_devices")
        appendLine("POST /audio_query?text=&speaker=   POST /accent_phrases?text=&speaker=")
        appendLine("POST /synthesis?speaker=          POST /multi_synthesis?speaker=")
        appendLine("POST /sing_frame_audio_query?speaker=   POST /frame_synthesis?speaker=")
        appendLine()
        appendLine("在 UtauTTS 的「设置 → 外部声库引擎」里填 127.0.0.1:$boundPort 即可登记本引擎。")
    }

    // ------------------------------------------------------------------
    // 原始读写
    // ------------------------------------------------------------------

    private fun readHead(input: InputStream, headers: MutableMap<String, String>): String? {
        val buffer = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            buffer.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A || last4 == 0x0A0A) break
            if (buffer.size() > MAX_HEAD) throw IOException("header too large")
        }
        val lines = buffer.toString(StandardCharsets.ISO_8859_1.name()).split("\r\n", "\n")
        val requestLine = lines.firstOrNull()?.trim().orEmpty()
        for (index in 1 until lines.size) {
            val line = lines[index]
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] =
                line.substring(colon + 1).trim()
        }
        return requestLine.ifEmpty { null }
    }

    private fun readBody(input: InputStream, headers: Map<String, String>, declared: Long): String {
        val chunked = headers["transfer-encoding"]?.contains("chunked", true) == true
        val out = ByteArrayOutputStream()
        if (chunked) {
            while (true) {
                val sizeLine = readLine(input) ?: break
                val size = sizeLine.trim().substringBefore(';').toIntOrNull(16) ?: break
                if (size == 0) {
                    readLine(input)
                    break
                }
                val chunk = ByteArray(size)
                var read = 0
                while (read < size) {
                    val n = input.read(chunk, read, size - read)
                    if (n < 0) break
                    read += n
                }
                out.write(chunk, 0, read)
                readLine(input)
                if (out.size() > MAX_BODY) throw IOException("body too large")
            }
        } else if (declared > 0) {
            val buf = ByteArray(8 * 1024)
            var remaining = declared
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return null
            if (b == '\n'.code) break
            buffer.write(b)
        }
        return buffer.toString(StandardCharsets.ISO_8859_1.name()).trimEnd('\r')
    }

    private fun reply(
        output: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        extra: Map<String, String> = emptyMap(),
    ) {
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(status).append(' ').append(statusText(status)).append("\r\n")
        head.append("Content-Type: ").append(contentType).append("\r\n")
        head.append("Content-Length: ").append(body.size).append("\r\n")
        // 与 UtauTTS 的服务端保持同一套 CORS，浏览器里也能直接试
        head.append("Access-Control-Allow-Origin: *\r\n")
        head.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
        head.append("Access-Control-Allow-Headers: Content-Type, X-UtauTTS-Token, Authorization\r\n")
        head.append("Cache-Control: no-store\r\n")
        for ((key, value) in extra) head.append(key).append(": ").append(value).append("\r\n")
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(StandardCharsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun statusText(status: Int) = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        503 -> "Service Unavailable"
        else -> "Internal Server Error"
    }

    private fun authorized(headers: Map<String, String>, query: String, token: String): Boolean {
        if (token.isEmpty()) return true
        val fromHeader = headers["x-utautts-token"]
            ?: headers["authorization"]?.takeIf { it.regionMatches(0, "Bearer ", 0, 7, true) }?.substring(7)?.trim()
        if (fromHeader != null) return token == fromHeader
        for (pair in query.split("&")) {
            if (pair.startsWith("token=")) return token == pair.removePrefix("token=")
        }
        return false
    }

    private fun jsonError(code: String, message: String): ByteArray =
        JSONObject()
            .put("ok", false)
            .put(
                "error",
                JSONObject().put("code", code).put("message", message),
            )
            .toString()
            .toByteArray(StandardCharsets.UTF_8)
}

/** 端口 / 令牌 / 开关，都跟着应用存。 */
object ApiPrefs {

    private const val FILE = "local_api"

    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    fun port(context: Context) = prefs(context).getInt("port", LocalApiServer.DEFAULT_PORT)
    fun token(context: Context) = prefs(context).getString("token", "").orEmpty()

    fun save(context: Context, enabled: Boolean, port: Int, token: String) {
        prefs(context).edit()
            .putBoolean("enabled", enabled)
            .putInt("port", port)
            .putString("token", token.trim())
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}