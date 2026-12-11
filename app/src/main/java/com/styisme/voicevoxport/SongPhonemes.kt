package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import jp.hiroshiba.voicevoxcore.FramePhoneme
import kotlin.math.roundToInt

/**
 * 歌唱的逐音素长度（0.45.0）。
 *
 * 官方编辑器把「音素長」做成一排竖向条：每个 phoneme 一段，拖哪段哪段变长。
 * 我们的做法更窄但一样诚实：按**音符**给辅音/元音两个倍率（`SongNote.consonantScale` /
 * `vowelScale`），渲染前把 `FrameAudioQuery.phonemes` 的 `frameLength` 改掉。
 *
 * 关键点：`FrameAudioQuery` 的 `f0` / `volume` 数组是**逐帧**的，长度必须等于所有 phoneme
 * 帧数之和，否则原生侧 `validate()` 直接失败（在 JVM 上表现为 abort）。
 * 所以改长度必须同时重建这两个数组——[resample] 就是在做这件事：旧段 → 新段，最近邻取样。
 *
 * 顺序也很重要：先改长度、再叠加调音曲线。调音是按「帧号 → tick」采样的，长度改完帧号对不上原时间轴；
 * 先调音再把帧搬走，曲线就跟着音一起被搬走，听感才一致。
 */
object SongPhonemes {

    /** 元音音素集合：VOICEVOX 的音素表里就这几个是「响的」，其余（k/s/t/p/ts/ch/...）都按辅音处理。 */
    private val VOWELS = setOf("a", "i", "u", "e", "o", "N")

    fun isVowel(phoneme: String): Boolean = phoneme in VOWELS

    /** 音符 id → (辅音倍率, 元音倍率)。沿用 [SongScore.toEngineScore] 的 `n{下标}` 编号。 */
    fun scales(score: SongScore): Map<String, Pair<Double, Double>> {
        val merged = score.effectiveNotes()
        if (merged.none { it.hasPhonemeScale }) return emptyMap()
        return merged.mapIndexedNotNull { index, note ->
            if (!note.hasPhonemeScale) null
            else "n$index" to (note.consonantScale.coerceIn(0.2, 4.0) to note.vowelScale.coerceIn(0.2, 4.0))
        }.toMap()
    }

    /**
     * 把倍率落到 [query] 上。没有任何改动时**什么都不做**（连数组都不复制）。
     *
     * @return 是否真的改过（调用方可据此决定要不要重算缓存键）
     */
    fun apply(query: FrameAudioQuery, score: SongScore): Boolean {
        val scales = scales(score)
        if (scales.isEmpty()) return false
        val phonemes = query.phonemes ?: return false
        if (phonemes.isEmpty()) return false

        val oldSpans = mutableListOf<Int>()
        val targets = mutableListOf<Int>()
        var changed = false
        val rebuilt = phonemes.map { phoneme ->
            val scale = scales[phoneme.noteId]
            val factor = when {
                scale == null -> 1.0
                isVowel(phoneme.phoneme ?: "") -> scale.second
                else -> scale.first
            }
            val before = phoneme.frameLength.coerceAtLeast(1)
            val after = if (factor == 1.0) before else (before * factor).roundToInt().coerceAtLeast(1).toLong()
            if (after != before) changed = true
            oldSpans.add(before.toInt())
            targets.add(after.toInt())
            FramePhoneme(phoneme.phoneme ?: "", after, phoneme.noteId)
        }
        if (!changed) return false

        val f0 = query.f0 ?: FloatArray(0)
        val volume = query.volume ?: FloatArray(0)
        query.phonemes = rebuilt
        query.f0 = resample(f0, oldSpans, targets, 0f)
        query.volume = resample(volume, oldSpans, targets, 0f)
        return true
    }

    /**
     * 按「旧段长 → 新段长」重采样逐帧数组，结果是所有新段首尾相接的长度。
     *
     * 段内用最近邻：拉长时复制相邻帧，压缩时抽帧。对音高曲线（f0）来说，
     * 复制的帧之间本来就是连续的，听感上是「这一段拖慢」，不会出现锯齿。
     * 超出旧数组的部分补 [fallback]（正常调用里不会发生，防的是旧工程与当前乐谱对不上）。
     */
    fun resample(values: FloatArray, oldSpans: List<Int>, targets: List<Int>, fallback: Float = 0f): FloatArray {
        val outSize = targets.sum()
        val out = FloatArray(outSize) { fallback }
        var oldCursor = 0
        var newCursor = 0
        for (i in targets.indices) {
            val oldLength = oldSpans.getOrElse(i) { 0 }
            val newLength = targets[i]
            if (oldLength <= 0 || newLength <= 0) {
                oldCursor += oldLength.coerceAtLeast(0)
                continue
            }
            for (j in 0 until newLength) {
                val index = oldCursor + (j.toLong() * oldLength / newLength).toInt()
                out[newCursor + j] = if (index in values.indices) values[index] else fallback
            }
            oldCursor += oldLength
            newCursor += newLength
        }
        return out
    }
}
