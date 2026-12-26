package com.styisme.voicevoxport

import android.content.Context

/**
 * 系统朗读（Android TTS）的合成参数。
 *
 * 直接照 UtauTTS 的 `SynthSettings` 移植：字段、默认值、取值范围、SharedPreferences 键名
 * 都保持一致，这样两边「朗读听起来」的默认状态是同一条基线。
 *
 * 与 UtauTTS 的差别只在**怎么落到引擎上**：UtauTTS 把这些值塞进 Go 引擎的 settings 表，
 * VOICEVOX CORE 没有那张表，所以这里把每一项映射到 `AudioQuery` 的对应字段：
 *
 * | 本设置 | UtauTTS 语义 | VOICEVOX 落点 |
 * | --- | --- | --- |
 * | mora | 单个モーラ（音节）长度 | 按目标时长等比缩放每个 `mora.vowelLength`（`consonantLength` 同比） |
 * | pause | 句间静音 | 每个 `accentPhrase.pauseMora.vowelLength`，末句用 `postPhonemeLength` |
 * | lead | 第一个音节之前的静音 | `prePhonemeLength` |
 * | intonation | F0 起伏倍数（4.0 为中性） | `intonationScale = intonation / 4` |
 * | boundary | 边界声调 | 关闭时清掉 `isInterrogative`，句尾不上扬 |
 * | stretch | 拉伸适配 | 开启时由本层改 mora 时长并让 `speedScale=1`；关闭时交给 `speedScale` |
 * | pauseContext | 停顿上下文 | 开启时按标点/疑问句区分停顿倍数 |
 * | timingWarp | 时域弯曲 | 开启时按原节奏等比缩放；关闭时所有 mora 等长 |
 * | microprosody | 微观韵律 | 按文本哈希给每个 mora 加 ±3% 音高抖动，稳定可复现 |
 */
class TtsPrefs private constructor(private val context: Context) {

    /** 引擎侧要的一组值；不可变，合成线程直接拿去用。 */
    data class Conf(
        val mora: Double,
        val pause: Double,
        val lead: Double,
        val intonation: Double,
        val boundary: Boolean,
        val stretch: Boolean,
        val pauseContext: Boolean,
        val timingWarp: Boolean,
        val microProsody: Boolean,
        /** 0.48.0：流式合成（core `streamingSynthesis`）。关闭后回退「整句算完再播」。 */
        val streaming: Boolean = true,
    )

    /** 系统朗读固定用哪个声库（styleId）；未设置时用对话页最近一次的声库。 */
    fun styleId(): Int = prefs().getInt("tts_style_id", -1)

    fun setStyleId(styleId: Int) {
        prefs().edit().putInt("tts_style_id", styleId).apply()
    }

    fun mora() = prefs().getInt("mora_duration_ms", DEFAULT_MORA)
    fun pause() = prefs().getInt("pause_duration_ms", DEFAULT_PAUSE)
    fun lead() = prefs().getInt("leading_preutterance_ms", DEFAULT_LEAD)
    fun intonation() = prefs().getFloat("intonation_strength", DEFAULT_INTONATION)
    fun boundary() = prefs().getBoolean("boundary_tone", true)
    fun stretch() = prefs().getBoolean("stretch_adapt", true)
    fun pauseContext() = prefs().getBoolean("pause_context", true)
    fun timingWarp() = prefs().getBoolean("timing_warp", true)
    fun microProsody() = prefs().getBoolean("microprosody", true)

    /** 0.48.0：流式朗读。默认开——首句不用等整句推理完。 */
    fun streaming() = prefs().getBoolean("stream_synthesis", true)

    fun save(
        mora: Int,
        pause: Int,
        lead: Int,
        intonation: Float,
        boundary: Boolean,
        stretch: Boolean,
        pauseContext: Boolean,
        timingWarp: Boolean,
        microProsody: Boolean,
        streaming: Boolean = true,
    ) {
        prefs().edit()
            .putInt("mora_duration_ms", mora)
            .putInt("pause_duration_ms", pause)
            .putInt("leading_preutterance_ms", lead)
            .putFloat("intonation_strength", intonation)
            .putBoolean("boundary_tone", boundary)
            .putBoolean("stretch_adapt", stretch)
            .putBoolean("pause_context", pauseContext)
            .putBoolean("timing_warp", timingWarp)
            .putBoolean("microprosody", microProsody)
            .putBoolean("stream_synthesis", streaming)
            .apply()
    }

    fun reset() {
        save(DEFAULT_MORA, DEFAULT_PAUSE, DEFAULT_LEAD, DEFAULT_INTONATION, true, true, true, true, true)
    }

    fun conf(): Conf = Conf(
        mora = mora().toDouble(),
        pause = pause().toDouble(),
        lead = lead().toDouble(),
        intonation = intonation().toDouble(),
        boundary = boundary(),
        stretch = stretch(),
        pauseContext = pauseContext(),
        timingWarp = timingWarp(),
        microProsody = microProsody(),
        streaming = streaming(),
    )

    private fun prefs() = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS = "synth_settings"

        const val DEFAULT_MORA = 120
        const val DEFAULT_PAUSE = 180
        const val DEFAULT_LEAD = 0
        const val DEFAULT_INTONATION = 4.0f

        fun of(context: Context): TtsPrefs = TtsPrefs(context)
    }
}