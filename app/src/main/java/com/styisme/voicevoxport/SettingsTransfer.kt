package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONObject

/**
 * 设置的导入与导出（0.40.0）。
 *
 * 目的很实际：换机器、刷机、给同学一台装好的手机，不想再一层层点过去。
 * 导出成一个 JSON 文件或一段文本，另一台机器导入，外观、声库、朗读参数、加速、中文读音、
 * 更新开关就都到位了——初次设置里导入完直接跳到最后一页，不用再逐页选。
 *
 * 三条纪律：
 *  1. **只导出可重建的偏好**，不含任何密钥/令牌（本地 API 的令牌不导出，导入时保留本机原有）。
 *  2. **认版本、认来源**：文件里带 schema 与 app 标签。别人的 JSON、太新的 schema 一律拒绝，
 *     而不是「能读多少读多少」——半套设置生效比不生效更难排查。
 *  3. **逐项校验、越界钳制**：数值型字段都过 `IntRange`，语言只认白名单，
 *     加速只认 cpu/gpu。宁可退回默认值，也不把非法值写进偏好。
 */
object SettingsTransfer {

    /** 结构版本。以后加字段就 +1，旧版本仍能读；比本机新的直接拒绝。 */
    const val SCHEMA = 1

    /** 文件名，导出时默认用它。 */
    const val FILE_NAME = "voicevox-settings.json"

    /** 文件里的 app 标签：防止有人把别的应用的 JSON 拖进来。 */
    private const val APP_TAG = "voicevox-port"

    /** 可导入的全部设置。字段都用原始类型，便于逐项校验后再落盘。 */
    data class Snapshot(
        val language: String,
        val themeMode: Int,
        val dynamicColor: Boolean,
        val speakStyleId: Int,
        val singStyleId: Int,
        val ttsStyleId: Int,
        val mora: Int,
        val pause: Int,
        val lead: Int,
        val intonation: Float,
        val boundary: Boolean,
        val stretch: Boolean,
        val pauseContext: Boolean,
        val timingWarp: Boolean,
        val microProsody: Boolean,
        val acceleration: String,
        val zhToJa: Boolean,
        val zhTone: Boolean,
        val zhToneStrength: Double,
        val autoUpdate: Boolean,
        val apiEnabled: Boolean,
        val apiPort: Int,
    )

    /** 解码结果。失败带机器可读的 code，界面再翻译成文案。 */
    sealed class Decoded {
        data class Ok(val snapshot: Snapshot) : Decoded()
        data class Failed(val code: String) : Decoded()
    }

    const val ERR_NOT_JSON = "not_json"
    const val ERR_NOT_OURS = "not_ours"
    const val ERR_TOO_NEW = "too_new"
    const val ERR_EMPTY = "empty"

    /** 失败 code → 一句人话。两个入口（初次设置、设置页）共用，免得同一种错两处措辞。 */
    @androidx.annotation.StringRes
    fun messageOf(code: String): Int = when (code) {
        ERR_EMPTY -> R.string.transfer_err_empty
        ERR_NOT_JSON -> R.string.transfer_err_not_json
        ERR_TOO_NEW -> R.string.transfer_err_too_new
        else -> R.string.transfer_err_not_ours
    }

    // ------------------------------------------------------------------
    // 采集 / 生成
    // ------------------------------------------------------------------

    fun capture(context: Context): Snapshot {
        val tts = TtsPrefs.of(context)
        val api = ApiPrefs
        return Snapshot(
            language = LocaleUtil.current(),
            themeMode = AppearancePrefs.themeMode(context),
            dynamicColor = AppearancePrefs.dynamicColor(context),
            speakStyleId = UiPrefs.styleId(context),
            singStyleId = UiPrefs.singStyleId(context),
            ttsStyleId = tts.styleId(),
            mora = tts.mora(),
            pause = tts.pause(),
            lead = tts.lead(),
            intonation = tts.intonation(),
            boundary = tts.boundary(),
            stretch = tts.stretch(),
            pauseContext = tts.pauseContext(),
            timingWarp = tts.timingWarp(),
            microProsody = tts.microProsody(),
            acceleration = if (EnginePrefs.acceleration(context) == Acceleration.GPU) "gpu" else "cpu",
            zhToJa = UiPrefs.zhToJa(context),
            zhTone = UiPrefs.zhTone(context),
            zhToneStrength = UiPrefs.zhToneStrength(context),
            autoUpdate = UiPrefs.autoUpdateCheck(context),
            apiEnabled = api.enabled(context),
            apiPort = api.port(context),
        )
    }

    /** 生成便于人眼阅读与 diff 的文本；字段顺序固定，方便两台机器对比。 */
    fun encode(snapshot: Snapshot, appVersion: String): String {
        val settings = JSONObject()
            .put("language", snapshot.language)
            .put("theme_mode", snapshot.themeMode)
            .put("dynamic_color", snapshot.dynamicColor)
            .put("voice_speak", snapshot.speakStyleId)
            .put("voice_sing", snapshot.singStyleId)
            .put("voice_tts", snapshot.ttsStyleId)
            .put(
                "tts",
                JSONObject()
                    .put("mora", snapshot.mora)
                    .put("pause", snapshot.pause)
                    .put("lead", snapshot.lead)
                    .put("intonation", snapshot.intonation.toDouble())
                    .put("boundary", snapshot.boundary)
                    .put("stretch", snapshot.stretch)
                    .put("pause_context", snapshot.pauseContext)
                    .put("timing_warp", snapshot.timingWarp)
                    .put("microprosody", snapshot.microProsody),
            )
            .put("acceleration", snapshot.acceleration)
            .put("zh_to_ja", snapshot.zhToJa)
            .put("zh_tone", snapshot.zhTone)
            .put("zh_tone_strength", snapshot.zhToneStrength)
            .put("auto_update", snapshot.autoUpdate)
            .put(
                "local_api",
                JSONObject()
                    .put("enabled", snapshot.apiEnabled)
                    .put("port", snapshot.apiPort),
            )
        return JSONObject()
            .put("app", APP_TAG)
            .put("schema", SCHEMA)
            .put("app_version", appVersion)
            .put("settings", settings)
            .toString(2)
    }

    // ------------------------------------------------------------------
    // 解码
    // ------------------------------------------------------------------

    fun decode(text: String): Decoded {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Decoded.Failed(ERR_EMPTY)
        val root = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return Decoded.Failed(ERR_NOT_JSON)
        if (root.optString("app") != APP_TAG) return Decoded.Failed(ERR_NOT_OURS)
        if (root.optInt("schema", 0) > SCHEMA) return Decoded.Failed(ERR_TOO_NEW)
        val s = root.optJSONObject("settings") ?: return Decoded.Failed(ERR_NOT_OURS)

        val tts = s.optJSONObject("tts") ?: JSONObject()
        val api = s.optJSONObject("local_api") ?: JSONObject()

        return Decoded.Ok(
            Snapshot(
                language = when (val lang = s.optString("language", "")) {
                    LocaleUtil.AUTO, LocaleUtil.ZH, LocaleUtil.ZH_TW, LocaleUtil.JA, LocaleUtil.KO, LocaleUtil.EN -> lang
                    else -> LocaleUtil.AUTO
                },
                themeMode = AppearancePrefs.clamp(s.optInt("theme_mode", AppearancePrefs.MODE_AUTO)),
                dynamicColor = s.optBoolean("dynamic_color", false),
                speakStyleId = intIn(s, "voice_speak", UiPrefs.DEFAULT_STYLE_ID, -1, Int.MAX_VALUE),
                singStyleId = intIn(s, "voice_sing", -1, -1, Int.MAX_VALUE),
                ttsStyleId = intIn(s, "voice_tts", -1, -1, Int.MAX_VALUE),
                mora = intIn(tts, "mora", TtsPrefs.DEFAULT_MORA, 20, 1000),
                pause = intIn(tts, "pause", TtsPrefs.DEFAULT_PAUSE, 0, 3000),
                lead = intIn(tts, "lead", TtsPrefs.DEFAULT_LEAD, 0, 300),
                intonation = floatIn(tts, "intonation", TtsPrefs.DEFAULT_INTONATION, 0f, 8f),
                boundary = tts.optBoolean("boundary", true),
                stretch = tts.optBoolean("stretch", true),
                pauseContext = tts.optBoolean("pause_context", true),
                timingWarp = tts.optBoolean("timing_warp", true),
                microProsody = tts.optBoolean("microprosody", true),
                acceleration = if (s.optString("acceleration", "cpu") == "gpu") "gpu" else "cpu",
                zhToJa = s.optBoolean("zh_to_ja", true),
                zhTone = s.optBoolean("zh_tone", false),
                zhToneStrength = s.optDouble("zh_tone_strength", 1.0).coerceIn(0.0, 2.0),
                autoUpdate = s.optBoolean("auto_update", true),
                apiEnabled = api.optBoolean("enabled", false),
                apiPort = intIn(api, "port", LocalApiServer.DEFAULT_PORT, 1024, 65535),
            )
        )
    }

    // ------------------------------------------------------------------
    // 落盘
    // ------------------------------------------------------------------

    /**
     * 把导入的设置写进各偏好。
     *
     * 顺序有讲究：**主题与语言先写**，它们会触发界面重建；后面的数值项即使写失败也不影响。
     * 加速方式只写偏好、不在这里切后端——切换要重建引擎（几秒），调用方自己决定要不要切。
     */
    fun apply(context: Context, snapshot: Snapshot) {
        AppearancePrefs.setThemeMode(context, snapshot.themeMode)
        AppearancePrefs.setDynamicColor(context, snapshot.dynamicColor)
        // 语言会触发 Activity 重建，放在主题后面一起交给系统处理
        LocaleUtil.apply(snapshot.language)
        UiPrefs.setStyleId(context, snapshot.speakStyleId)
        UiPrefs.setSingStyleId(context, snapshot.singStyleId)
        UiPrefs.setZhToJa(context, snapshot.zhToJa)
        UiPrefs.setZhTone(context, snapshot.zhTone)
        UiPrefs.setZhToneStrength(context, snapshot.zhToneStrength)
        UiPrefs.setAutoUpdateCheck(context, snapshot.autoUpdate)
        EnginePrefs.setAcceleration(
            context,
            if (snapshot.acceleration == "gpu") Acceleration.GPU else Acceleration.CPU,
        )
        TtsPrefs.of(context).setStyleId(snapshot.ttsStyleId)
        TtsPrefs.of(context).save(
            mora = snapshot.mora,
            pause = snapshot.pause,
            lead = snapshot.lead,
            intonation = snapshot.intonation,
            boundary = snapshot.boundary,
            stretch = snapshot.stretch,
            pauseContext = snapshot.pauseContext,
            timingWarp = snapshot.timingWarp,
            microProsody = snapshot.microProsody,
        )
        // 令牌不导入：每台机器的令牌应当各自一份，导过去等于把密钥抄给别人
        val token = ApiPrefs.token(context)
        ApiPrefs.save(context, snapshot.apiEnabled, snapshot.apiPort, token)
    }

    // ------------------------------------------------------------------
    // 取值助手：宁可退回默认，也不把非法值写进偏好
    // ------------------------------------------------------------------

    private fun intIn(json: JSONObject, key: String, fallback: Int, min: Int, max: Int): Int {
        val value = json.optInt(key, fallback)
        return value.coerceIn(min, max)
    }

    private fun floatIn(json: JSONObject, key: String, fallback: Float, min: Float, max: Float): Float {
        val raw = json.optDouble(key, fallback.toDouble())
        // NaN 传下去会让 intonationScale 变成 NaN，引擎直接吐空音频，所以这里先挡掉
        if (raw.isNaN()) return fallback
        return raw.toFloat().coerceIn(min, max)
    }
}
