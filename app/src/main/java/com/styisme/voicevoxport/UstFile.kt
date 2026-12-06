package com.styisme.voicevoxport

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.roundToInt

/**
 * UTAU 老工程 `.ust` 的导入（0.23.0）。
 *
 * `.ust` 是 UTAU 的纯文本工程：`[#SETTING]` 放速度，`[#0001]` 起每个块一个音符。
 * 和 `.ustx` 最大的不同是**位置是隐式的**——音符首尾相接，第 n 个音的位置等于前面所有
 * `Length` 之和。所以这里按块顺序累加，而不是去读什么 position 字段。
 *
 * 几条来自 `tools/ust2ustx.py` 的既定口径：
 * - `Lyric=R`（有的工具写 `-`）是休止：不产生音符，但位置照旧推进，导入后自动变成静音；
 * - `を` → `お`、`ゐ` → `い`、`ゑ` → `え`：歌唱时就这么读，VOICEVOX 的乐谱也不收「ヲ」；
 * - `PBS/PBW/PBY` 弯音不转：各家工具的纵轴量纲（半音 / 音分）不统一，宁可留干净音高。
 *
 * 不做的事：`.ust` 只描述一条轨，多声部要用户**多选几个 .ust**，由 Activity 按文件名合成多轨。
 */
object UstFile {

    /** 解析结果。`skipped` 统计被丢掉的休止块，用来在状态栏汇报。 */
    data class Result(
        val tempo: Double,
        val notes: List<SongNote>,
        val endTick: Int,
        val skipped: Int,
    )

    /** 只认 `[#0001]` 这种编号块；`[#SETTING]` / `[#PREV]` / `[#NEXT]` / `[#TRACKEND]` 另有含义。 */
    private val numberedBlock = Regex("""^\[#\d+]$""")

    /**
     * UST 是 1990 年代格式，日文工程大量存成 **Shift-JIS**，也有 UTF-8 和带 BOM 的。
     *
     * 顺序：有 BOM 按 BOM；没 BOM 先严格解 UTF-8（纯 ASCII 和正常 UTF-8 都能过），
     * 抛异常再退 Shift_JIS，最后兜底宽松 UTF-8（宁可个别字变成替换符，也别整个文件读不了）。
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        val strict = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        runCatching { strict.decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()?.let { return it }
        runCatching { String(bytes, Charset.forName("Shift_JIS")) }.getOrNull()?.let { return it }
        return String(bytes, Charsets.UTF_8)
    }

    fun parse(raw: String): Result {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        var tempo = 120.0
        val notes = mutableListOf<SongNote>()
        var position = 0
        var skipped = 0

        /** 吃掉一个完整的块（`[#SETTING]` 或一个音符）。 */
        fun consume(header: String, fields: Map<String, String>) {
            if (header.startsWith("[#SETTING")) {
                fields["Tempo"]?.toDoubleOrNull()?.let { if (it > 0) tempo = it }
                return
            }
            if (!numberedBlock.matches(header)) return
            val length = fields["Length"]?.toDoubleOrNull()?.roundToInt() ?: 0
            if (length <= 0) return
            val tone = (fields["NoteNum"]?.toDoubleOrNull() ?: 60.0).roundToInt().coerceIn(0, 127)
            val lyric = normalizeLyric(fields["Lyric"].orEmpty())
            // 休止：位置照旧推进，但不出音符——导入后空隙自动是静音
            if (lyric.isEmpty() || lyric == "R" || lyric == "-") {
                skipped++
            } else {
                notes.add(SongNote(position, length, tone, lyric))
            }
            position += length
        }

        var header: String? = null
        val fields = LinkedHashMap<String, String>()
        for (line in text.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[#")) {
                header?.let { consume(it, fields) }
                header = trimmed
                fields.clear()
                continue
            }
            if (trimmed.isEmpty() || !trimmed.contains('=')) continue
            fields[trimmed.substringBefore('=').trim()] = trimmed.substringAfter('=').trim()
        }
        header?.let { consume(it, fields) }

        val endTick = maxOf(position, notes.maxOfOrNull { it.position + it.duration } ?: 0)
        return Result(tempo, notes, endTick, skipped)
    }

    /** 唱名归一：UST 里常见的异体假名换成 VOICEVOX 认识的写法。 */
    private fun normalizeLyric(raw: String): String =
        raw.trim().trim('"')
            .replace("を", "お")
            .replace("ゐ", "い")
            .replace("ゑ", "え")
}
