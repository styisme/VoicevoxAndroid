package com.styisme.voicevoxport

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置导入导出的纯逻辑：编码 → 解码要能原样回来，坏输入要被挡住。
 *
 * 不测 `capture` / `apply`：它们直接读 SharedPreferences，需要真实 Context，
 * 那部分靠真机构建与手动导入验证。
 */
class SettingsTransferTest {

    private fun sample() = SettingsTransfer.Snapshot(
        language = LocaleUtil.ZH,
        themeMode = AppearancePrefs.MODE_DARK,
        dynamicColor = true,
        speakStyleId = 8,
        singStyleId = 14,
        ttsStyleId = 2,
        mora = 130,
        pause = 200,
        lead = 40,
        intonation = 3.5f,
        boundary = false,
        stretch = true,
        pauseContext = false,
        timingWarp = true,
        microProsody = false,
        acceleration = "gpu",
        zhToJa = false,
        zhTone = true,
        zhToneStrength = 1.5,
        autoUpdate = false,
        apiEnabled = true,
        apiPort = 51000,
    )

    private fun decodeOk(text: String): SettingsTransfer.Snapshot {
        val decoded = SettingsTransfer.decode(text)
        assertTrue("应当能解码：$decoded", decoded is SettingsTransfer.Decoded.Ok)
        return (decoded as SettingsTransfer.Decoded.Ok).snapshot
    }

    @Test
    fun roundTripKeepsEveryField() {
        val original = sample()
        val text = SettingsTransfer.encode(original, "0.40.0")
        assertEquals(original, decodeOk(text))
    }

    @Test
    fun exportedTextCarriesNoToken() {
        // 令牌是敏感值：任何情况下都不该出现在导出文本里
        val text = SettingsTransfer.encode(sample(), "0.40.0")
        assertFalse(text.contains("token"))
        assertEquals("voicevox-port", JSONObject(text).optString("app"))
        assertEquals(SettingsTransfer.SCHEMA, JSONObject(text).optInt("schema"))
        // 给人看/给 diff 用：一定是缩进过的多行文本
        assertTrue(text.contains("\n"))
    }

    @Test
    fun unknownKeysAreIgnored() {
        val text = SettingsTransfer.encode(sample(), "0.40.0")
        val root = JSONObject(text)
        root.getJSONObject("settings").put("future_field", "whatever")
        root.put("some_note", "hello")
        assertEquals(sample(), decodeOk(root.toString(2)))
    }

    @Test
    fun missingFieldsFallBackToDefaults() {
        // 只带最少字段（例如以后精简过的文件）也要能导入，其余按默认值
        val minimal = JSONObject()
            .put("app", "voicevox-port")
            .put("schema", 1)
            .put("settings", JSONObject().put("theme_mode", 1))
            .toString()
        val snapshot = decodeOk(minimal)
        assertEquals(AppearancePrefs.MODE_LIGHT, snapshot.themeMode)
        assertEquals(UiPrefs.DEFAULT_STYLE_ID, snapshot.speakStyleId)
        assertEquals(-1, snapshot.singStyleId)
        assertEquals(TtsPrefs.DEFAULT_MORA, snapshot.mora)
        assertEquals(TtsPrefs.DEFAULT_PAUSE, snapshot.pause)
        assertEquals(TtsPrefs.DEFAULT_LEAD, snapshot.lead)
        assertEquals(TtsPrefs.DEFAULT_INTONATION, snapshot.intonation, 0.0001f)
        assertEquals("cpu", snapshot.acceleration)
        assertTrue(snapshot.zhToJa)
        assertTrue(snapshot.autoUpdate)
        assertEquals(LocalApiServer.DEFAULT_PORT, snapshot.apiPort)
    }

    @Test
    fun outOfRangeValuesAreClampedNotTrusted() {
        val root = JSONObject()
            .put("app", "voicevox-port")
            .put("schema", 1)
            .put(
                "settings",
                JSONObject()
                    .put("theme_mode", 9)
                    .put("mora", 99999)
                    .put("pause", -20)
                    .put("lead", 5000)
                    .put("intonation", 99.0)
                    .put(
                        "tts",
                        JSONObject().put("mora", 99999).put("pause", -20).put("lead", 5000)
                            .put("intonation", 99.0),
                    )
                    .put("local_api", JSONObject().put("port", 80))
                    .put("acceleration", "tpu")
                    .put("language", "fr"),
            )
        val snapshot = decodeOk(root.toString())
        assertEquals(AppearancePrefs.MODE_AUTO, snapshot.themeMode)
        assertEquals(1000, snapshot.mora)
        assertEquals(0, snapshot.pause)
        assertEquals(300, snapshot.lead)
        assertEquals(8f, snapshot.intonation, 0.0001f)
        assertEquals(1024, snapshot.apiPort)
        assertEquals("cpu", snapshot.acceleration)
        assertEquals(LocaleUtil.AUTO, snapshot.language)
    }

    @Test
    fun nanIntonationFallsBackInsteadOfPoisoningTheEngine() {
        // NaN 会让 intonationScale 变 NaN、引擎吐空音频，必须在解码时就挡掉
        val text = SettingsTransfer.encode(sample(), "0.40.0")
        val root = JSONObject(text)
        // org.json 不允许 put 非有限数，这里模拟「文件里写着 NaN」的坏数据
        root.getJSONObject("settings").getJSONObject("tts").put("intonation", "NaN")
        val snapshot = decodeOk(root.toString())
        assertEquals(TtsPrefs.DEFAULT_INTONATION, snapshot.intonation, 0.0001f)
    }

    @Test
    fun foreignOrBrokenInputIsRejected() {
        fun code(text: String): String {
            val decoded = SettingsTransfer.decode(text)
            assertTrue("应当是失败：$decoded", decoded is SettingsTransfer.Decoded.Failed)
            return (decoded as SettingsTransfer.Decoded.Failed).code
        }
        assertEquals(SettingsTransfer.ERR_EMPTY, code("   "))
        assertEquals(SettingsTransfer.ERR_NOT_JSON, code("not json at all"))
        assertEquals(SettingsTransfer.ERR_NOT_JSON, code("[1,2,3]"))
        assertEquals(SettingsTransfer.ERR_NOT_OURS, code("""{"app":"other-app","schema":1,"settings":{}}"""))
        assertEquals(SettingsTransfer.ERR_NOT_OURS, code("""{"app":"voicevox-port","schema":1}"""))
        // 比本机新的文件不猜着读：半套设置生效比不生效更难排查
        assertEquals(
            SettingsTransfer.ERR_TOO_NEW,
            code("""{"app":"voicevox-port","schema":${SettingsTransfer.SCHEMA + 1},"settings":{}}"""),
        )
    }

    @Test
    fun olderSchemaIsAccepted() {
        // 老版本没有 schema 字段的场景：按 0 处理，仍然可读
        val snapshot = decodeOk("""{"app":"voicevox-port","settings":{"theme_mode":2}}""")
        assertEquals(AppearancePrefs.MODE_DARK, snapshot.themeMode)
    }

    @Test
    fun failedCodeMapsToAHumanString() {
        // 两个入口共用同一套文案，映射不能漏
        listOf(
            SettingsTransfer.ERR_EMPTY,
            SettingsTransfer.ERR_NOT_JSON,
            SettingsTransfer.ERR_NOT_OURS,
            SettingsTransfer.ERR_TOO_NEW,
            "unknown_code",
        ).forEach { assertTrue(SettingsTransfer.messageOf(it) != 0) }
    }
}
