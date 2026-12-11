package com.styisme.voicevoxport

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MCP 端点的协议层测试（0.44.0）。
 *
 * 不依赖引擎的部分（initialize / tools/list / 未知方法 / 通知）全部钉死；
 * 需要引擎的工具调用只断言「没有引擎时明确报错」，不会静默成功。
 */
class McpTest {

    private fun call(body: String) = Mcp.handle(null, body)

    private fun json(reply: EngineApi.Reply) = JSONObject(reply.bytes.toString(Charsets.UTF_8))

    @Test
    fun initializeAdvertisesToolsCapability() {
        val reply = call("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")
        assertEquals(200, reply.status)
        val result = json(reply).getJSONObject("result")
        assertEquals(Mcp.PROTOCOL_VERSION, result.getString("protocolVersion"))
        assertTrue(result.getJSONObject("capabilities").has("tools"))
        assertEquals("voicevox-mobile", result.getJSONObject("serverInfo").getString("name"))
    }

    @Test
    fun toolsListContainsTheDocumentedTools() {
        val reply = call("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val tools = json(reply).getJSONObject("result").getJSONArray("tools")
        val names = buildList { for (i in 0 until tools.length()) add(tools.getJSONObject(i).getString("name")) }
        assertEquals(
            listOf("list_speakers", "audio_query", "synthesis", "user_dict_list", "user_dict_add"),
            names,
        )
    }

    @Test
    fun everyToolHasAnObjectSchema() {
        val reply = call("""{"jsonrpc":"2.0","id":3,"method":"tools/list"}""")
        val tools = json(reply).getJSONObject("result").getJSONArray("tools")
        for (i in 0 until tools.length()) {
            val schema = tools.getJSONObject(i).getJSONObject("inputSchema")
            assertEquals("object", schema.getString("type"))
        }
    }

    @Test
    fun notificationsGetNoResponse() {
        val reply = call("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, reply.status)
        assertEquals(0, reply.bytes.size)
    }

    @Test
    fun unknownMethodIsAMethodError() {
        val reply = call("""{"jsonrpc":"2.0","id":4,"method":"resources/list"}""")
        val error = json(reply).getJSONObject("error")
        assertEquals(-32601, error.getInt("code"))
        assertTrue(error.getString("message").contains("resources/list"))
    }

    @Test
    fun malformedJsonIsAParseError() {
        val reply = call("{oops")
        assertEquals(-32700, json(reply).getJSONObject("error").getInt("code"))
    }

    @Test
    fun toolCallWithoutEngineReportsToolError() {
        val reply = call(
            """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"synthesis","arguments":{"text":"テスト"}}}""",
        )
        val result = json(reply).getJSONObject("result")
        assertTrue(result.getBoolean("isError"))
        assertTrue(result.getJSONArray("content").getJSONObject(0).getString("text").contains("engine_not_ready"))
    }

    @Test
    fun unknownToolIsInvalidParams() {
        val reply = call("""{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"nope"}}""")
        assertEquals(-32602, json(reply).getJSONObject("error").getInt("code"))
    }
}
