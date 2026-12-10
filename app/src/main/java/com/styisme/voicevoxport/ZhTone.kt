package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.AudioQuery

/**
 * 中文声调 → 音高目标（0.42.0）。
 *
 * 背景：ZH→JA 只把字读成假名，声调在转换时就丢了，日语音库于是按自己的习惯把整句
 * 抬成一条上扬曲线——实测「妈麻马骂」的自动韵律是 0 / +4.1 / +5.5 / +5.3 半音，
 * 四个音节听起来几乎一样。这里把普通话四声写成 mora 的音高目标，再交给引擎插值。
 *
 * 两个从实测里得到的硬约束（2026-12-10，Linux 桌面探针 + 0.vvm style 0）：
 * 1. 同一个 accent phrase 内的音高会被插值抹平，声调必须先把音节切成独立短语
 *    （[ZhJa.SpeechPlan] 里那个 `、` 就是干这个的）；
 * 2. `mora.pitch` 是 **ln(Hz)**（`VoicevoxEngine.analyzeMoras` 就是按 `exp(pitch)` 报 Hz 的），
 *    所以半音要除以 `ln2/12 ≈ 0.05776` 才是 pitch 增量，不是除以 12。
 */
object ZhTone {

    /** 1 半音的 pitch 增量（pitch = ln Hz）。 */
    private const val PER_SEMITONE = 0.0577623 // ln(2) / 12

    /** 每个声调的起点→终点（半音，相对音节基线）。T1 高平、T2 升、T3 低降回升、T4 全降、轻声低短。 */
    private val CONTOURS = mapOf(
        1 to (2.5 to 2.5),
        2 to (-1.6 to 2.0),
        3 to (-2.6 to 0.6),
        4 to (2.6 to -2.2),
        0 to (-1.2 to -1.2),
    )

    /** 句末额外降调：让陈述句收得住，跟日语「文末下げ」同一个方向。 */
    private const val FINAL_FALL = -1.4

    /** 疑问句句末升调（文本以 ? 结尾时用）。 */
    private const val FINAL_RISE = 3.4

    /** 语流降阶：每个音节整体压低一点，长句不至于越念越高。 */
    private const val DECLINATION = -0.35

    /** 降阶封顶，免得长段落整体低到听不清。 */
    private const val DECLINATION_LIMIT = -3.0

    /** 强度 0–2 之外的值一律夹回来，防止设置里手输或导入坏数据把音高甩飞。 */
    private fun safeStrength(strength: Double): Double =
        if (strength.isNaN()) 1.0 else strength.coerceIn(0.0, 2.0)

    /**
     * 把声调目标写进 [query] 的 mora 音高。
     *
     * 音节与短语按位置一一对应：plan 里每个音节都被 `、` 隔成一条短语，
     * 所以第 i 条短语就是第 i 个音节。数量对不上（引擎把某个假名切得不同、
     * 或者标点产生了空短语）就跳过那条，宁可少改也不要把声调错位到别的字上。
     */
    fun apply(query: AudioQuery, plan: ZhJa.SpeechPlan, strength: Double = 1.0) {
        val phrases = query.accentPhrases
        if (phrases.isEmpty()) return
        val scale = safeStrength(strength)
        if (scale == 0.0) return

        val base = phrases.firstOrNull()?.moras?.firstOrNull()?.pitch ?: 5.6
        val question = plan.kana.trimEnd().endsWith("?")

        phrases.forEachIndexed { phraseIndex, phrase ->
            val syllable = plan.syllables.getOrNull(phraseIndex) ?: return@forEachIndexed
            val moras = phrase.moras
            if (moras.isEmpty()) return@forEachIndexed
            val contour = CONTOURS[syllable.tone] ?: CONTOURS.getValue(0)
            val declination = (phraseIndex * DECLINATION).coerceAtLeast(DECLINATION_LIMIT)
            val special = when {
                phraseIndex != phrases.size - 1 -> 0.0
                question -> FINAL_RISE
                else -> FINAL_FALL
            }
            moras.forEachIndexed { moraIndex, mora ->
                mora.pitch = moraPitch(
                    tone = syllable.tone,
                    moraIndex = moraIndex,
                    moraCount = moras.size,
                    base = base,
                    strength = strength,
                    phraseIndex = phraseIndex,
                    phraseCount = phrases.size,
                    question = question,
                )
            }
            // accent 拉到句尾，避免引擎在音节内部再插一次降调把声调曲线打断
            phrase.accent = moras.size.coerceAtLeast(1)
        }
    }

    /**
     * 单个 mora 的目标音高（ln Hz）。抽成纯函数是为了能单测——`AudioQuery` 一碰就加载 native，
     * JVM 单测里构造不出来（[ZhToneTest] 只测这一层）。
     *
     * 单 mora 音节取**起点**：T4 高、T2/T3 低，落差靠下一个音节的起点来接；
     * 取中点会把 T2/T4 压成同一个值，四声就分不开了（桌面实测踩过）。
     */
    fun moraPitch(
        tone: Int,
        moraIndex: Int,
        moraCount: Int,
        base: Double,
        strength: Double,
        phraseIndex: Int,
        phraseCount: Int,
        question: Boolean = false,
    ): Double {
        val scale = safeStrength(strength)
        if (scale == 0.0) return base
        val contour = CONTOURS[tone] ?: CONTOURS.getValue(0)
        val t = if (moraCount <= 1) 0.0 else moraIndex.toDouble() / (moraCount - 1)
        val declination = (phraseIndex * DECLINATION).coerceAtLeast(DECLINATION_LIMIT)
        val special = when {
            phraseIndex != phraseCount - 1 -> 0.0
            question -> FINAL_RISE
            else -> FINAL_FALL
        }
        val semitone = (contour.first + (contour.second - contour.first) * t + declination + special) * scale
        // base ± 1 个八度：正常声调够用，异常数据也不会产生怪物音高
        return (base + semitone * PER_SEMITONE).coerceIn(base - 0.69, base + 0.55)
    }

    /** 缓存键要带上的东西：开关与强度变了必须重新合成。 */
    fun material(strength: Double): String = "zh-tone|" + fmt(safeStrength(strength))

    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.3f", value)
}
