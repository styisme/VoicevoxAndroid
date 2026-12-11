package com.styisme.voicevoxport

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Base64

/**
 * MCP 端点（0.44.0）：把引擎能力按 Model Context Protocol 暴露在本机 127.0.0.1 上。
 *
 * 为什么不是 stdio：Android 应用没有给外部程序用的标准输入输出，官方那种
 * 「命令行 MCP 服务器」在这套容器里无从启动。这里走 MCP 的 HTTP 传输
 * （JSON-RPC 2.0 POST，一次请求一次响应），客户端把 `http://127.0.0.1:<端口>/mcp`
 * 当服务器地址即可。
 *
 * 实现范围：只做 `initialize` / `tools/list` / `tools/call` 三个必需方法，
 * 工具调用直接转给已有的 [EngineApi]，所以行为与 HTTP API 完全一致，
 * 不需要在这里再写一套参数校验。
 *
 * 不声称支持的：resources、prompts、sampling、SSE 流式进度。客户端问起来会明确返回
 * 「未实现」的方法错误，而不是装作空列表。
 */
object Mcp {

    const val PATH = "/mcp"
    const val PROTOCOL_VERSION = "2025-06-18"

    private val TOOL_NAMES = setOf(
        "list_speakers", "audio_query", "synthesis", "user_dict_list", "user_dict_add",
    )

    private val TOOLS: JSONArray by lazy {
        JSONArray()
            .put(
                JSONObject()
                    .put("name", "list_speakers")
                    .put("description", "列出引擎里可用的角色与风格（style id 用于其它工具）")
                    .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject())),
            )
            .put(
                JSONObject()
                    .put("name", "audio_query")
                    .put("description", "把文本解析成 AudioQuery（含逐音节音高与时长），可先改参数再合成")
                    .put(
                        "inputSchema",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", JSONObject()
                                .put("text", JSONObject().put("type", "string").put("description", "要朗读的文本"))
                                .put("speaker", JSONObject().put("type", "integer").put("description", "style id，缺省 0")))
                            .put("required", JSONArray().put("text")),
                    ),
            )
            .put(
                JSONObject()
                    .put("name", "synthesis")
                    .put("description", "文本 → WAV（base64）。返回 {wav_base64, bytes, sample_rate=24000}")
                    .put(
                        "inputSchema",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", JSONObject()
                                .put("text", JSONObject().put("type", "string"))
                                .put("speaker", JSONObject().put("type", "integer"))
                                .put("speedScale", JSONObject().put("type", "number"))
                                .put("pitchScale", JSONObject().put("type", "number"))
                                .put("intonationScale", JSONObject().put("type", "number")))
                            .put("required", JSONArray().put("text")),
                    ),
            )
            .put(
                JSONObject()
                    .put("name", "user_dict_list")
                    .put("description", "列出用户词典里的词条")
                    .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject())),
            )
            .put(
                JSONObject()
                    .put("name", "user_dict_add")
                    .put("description", "登记一条「写法 → 片假名读音」")
                    .put(
                        "inputSchema",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", JSONObject()
                                .put("word", JSONObject().put("type", "string"))
                                .put("pronunciation", JSONObject().put("type", "string").put("description", "片假名"))
                                .put("priority", JSONObject().put("type", "integer")))
                            .put("required", JSONArray().put("word").put("pronunciation")),
                    ),
            )
    }

    /** 收到一条 JSON-RPC 请求，返回 HTTP 层要写回去的状态与字节。 */
    fun handle(engine: VoicevoxEngine?, body: String): EngineApi.Reply {
        val root = runCatching { JSONObject(body) }.getOrElse {
            return errorReply(null, -32700, "parse error")
        }
        // 通知（没有 id）按 MCP 规定不回内容，HTTP 层给 202
        val id = root.opt("id").takeIf { it != null && it != JSONObject.NULL }
        val method = root.optString("method")
        if (method.isEmpty()) return errorReply(id, -32600, "invalid request: missing method")

        if (id == null) return EngineApi.Reply(202, "application/json", ByteArray(0))

        return when (method) {
            "initialize" -> resultReply(id, initializeResult())
            "ping" -> resultReply(id, JSONObject())
            "tools/list" -> resultReply(id, JSONObject().put("tools", TOOLS))
            "tools/call" -> toolsCall(engine, id, root.optJSONObject("params"))
            else -> errorReply(id, -32601, "method not found: $method")
        }
    }

    private fun initializeResult(): JSONObject = JSONObject()
        .put("protocolVersion", PROTOCOL_VERSION)
        .put(
            "capabilities",
            JSONObject().put("tools", JSONObject().put("listChanged", false)),
        )
        .put(
            "serverInfo",
            JSONObject()
                .put("name", "voicevox-mobile")
                .put("version", EngineApi.ENGINE_VERSION),
        )

    private fun toolsCall(engine: VoicevoxEngine?, id: Any?, params: JSONObject?): EngineApi.Reply {
        val name = params?.optString("name").orEmpty()
        val args = params?.optJSONObject("arguments") ?: JSONObject()
        if (name.isEmpty()) return errorReply(id, -32602, "invalid params: missing tool name")
        // 先判工具名再判引擎：不存在的工具和「引擎没加载」是两种错，不能混成同一个回答
        if (name !in TOOL_NAMES) return errorReply(id, -32602, "unknown tool: $name")
        if (engine == null) return toolError(id, "engine_not_ready", "no .vvm loaded")

        return when (name) {
            "list_speakers" -> passthrough(id, engine, "GET", "/speakers", emptyMap(), "")
            "audio_query" -> {
                val text = args.optString("text").trim()
                if (text.isEmpty()) return toolError(id, "text_required", "text is required")
                passthrough(
                    id, engine, "POST", "/audio_query",
                    mapOf("text" to text, "speaker" to args.optInt("speaker", 0).toString()), "",
                )
            }
            "synthesis" -> {
                val text = args.optString("text").trim()
                if (text.isEmpty()) return toolError(id, "text_required", "text is required")
                val speaker = args.optInt("speaker", 0)
                val queryReply = EngineApi.handle(
                    engine, "POST", "/audio_query",
                    mapOf("text" to text, "speaker" to speaker.toString()), "",
                )
                val queryJson = JSONObject(queryReply.bytes.toString(Charsets.UTF_8))
                queryJson.put("speedScale", args.optDouble("speedScale", 1.0))
                queryJson.put("pitchScale", args.optDouble("pitchScale", 0.0))
                queryJson.put("intonationScale", args.optDouble("intonationScale", 1.0))
                val wav = EngineApi.handle(
                    engine, "POST", "/synthesis",
                    mapOf("speaker" to speaker.toString()), queryJson.toString(),
                )
                if (wav.status != 200) {
                    return toolError(id, "synthesis_failed", wav.bytes.toString(Charsets.UTF_8))
                }
                val payload = JSONObject()
                    .put("wav_base64", Base64.getEncoder().encodeToString(wav.bytes))
                    .put("bytes", wav.bytes.size)
                    .put("sample_rate", 24000)
                toolText(id, payload.toString())
            }
            "user_dict_list" -> {
                val reply = EngineApi.handle(engine, "GET", "/user_dict", emptyMap(), "")
                toolText(id, reply.bytes.toString(Charsets.UTF_8))
            }
            "user_dict_add" -> {
                val word = args.optString("word").trim()
                val pronunciation = args.optString("pronunciation").trim()
                if (word.isEmpty() || pronunciation.isEmpty()) {
                    return toolError(id, "invalid_params", "word and pronunciation are required")
                }
                val reply = EngineApi.handle(
                    engine, "POST", "/user_dict",
                    mapOf(
                        "word" to word,
                        "pronunciation" to pronunciation,
                        "priority" to args.optInt("priority", UserDict.PRIORITY_DEFAULT).toString(),
                    ),
                    "",
                )
                if (reply.status != 200) return toolError(id, "user_dict_failed", reply.bytes.toString(Charsets.UTF_8))
                val uuid = runCatching { JSONTokener(reply.bytes.toString(Charsets.UTF_8)).nextValue().toString() }
                    .getOrElse { reply.bytes.toString(Charsets.UTF_8) }
                toolText(id, JSONObject().put("uuid", uuid).toString())
            }
            else -> errorReply(id, -32602, "unknown tool: $name")
        }
    }

    /** 把工具调用原样转给 [EngineApi]，再把结果包成 MCP 的 content 结构。 */
    private fun passthrough(
        id: Any?,
        engine: VoicevoxEngine,
        method: String,
        path: String,
        query: Map<String, String>,
        body: String,
    ): EngineApi.Reply {
        val reply = EngineApi.handle(engine, method, path, query, body)
        if (reply.status != 200) {
            return toolError(id, "engine_error_${reply.status}", reply.bytes.toString(Charsets.UTF_8))
        }
        return toolText(id, reply.bytes.toString(Charsets.UTF_8))
    }

    private fun toolText(id: Any?, text: String): EngineApi.Reply = resultReply(
        id,
        JSONObject()
            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("isError", false),
    )

    private fun toolError(id: Any?, errorName: String, detail: String): EngineApi.Reply = resultReply(
        id,
        JSONObject()
            .put(
                "content",
                JSONArray().put(JSONObject().put("type", "text").put("text", "$errorName: $detail")),
            )
            .put("isError", true),
    )

    private fun resultReply(id: Any?, result: JSONObject): EngineApi.Reply = EngineApi.Reply(
        200, "application/json",
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
            .toString().toByteArray(Charsets.UTF_8),
    )

    private fun errorReply(id: Any?, code: Int, message: String): EngineApi.Reply = EngineApi.Reply(
        200, "application/json",
        JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString().toByteArray(Charsets.UTF_8),
    )
}
