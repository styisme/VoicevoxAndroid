package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.Note
import jp.hiroshiba.voicevoxcore.Score

/**
 * 唱歌用的乐谱数据（与 OpenUtau / VOICEVOX 编辑器同一套语义）。
 *
 * 时间单位是 **tick**（1 拍 = [tpq] tick，violin 里常見 480），音高 [tone] 用 MIDI 音号（60 = C4）。
 * 之所以不直接存秒：USTX 与 `.vvproj` 都用 tick，来回转换会累积误差。
 */
data class SongNote(
    var position: Int,
    var duration: Int,
    var tone: Int,
    var lyric: String,
    /** 颤音深度（半音，0 = 不颤）。0.3 大约是一个自然的日系歌声颤音。 */
    var vibratoDepth: Double = 0.0,
    /** 颤音速率（Hz），一般 5～6。 */
    var vibratoRate: Double = 5.5,
    /** 颤音延迟：音符开唱后多久才起颤，按音符时长的比例（0.2 = 头 20% 平直）。 */
    var vibratoDelay: Double = 0.2,
)

/** 调音曲线上的一个点：[position] 是绝对 tick，[semitone] 是相对音符音高的偏移（半音）。 */
data class PitchPoint(
    var position: Int,
    var semitone: Double,
)

/** 力度曲线上的一个点：[position] 是绝对 tick，[gain] 是相对原音量的倍率（1.0 = 原样）。 */
data class VolumePoint(
    var position: Int,
    var gain: Double,
)

/** 一个合成分段：长歌按帧数预算切开，每段单独查询 + 合成，避免 O(n²) 注意力吃爆内存。 */
data class SongChunk(
    val score: SongScore,
    val startTick: Int,
    val endTick: Int,
)

data class SongScore(
    var tempo: Double = 120.0,
    var tpq: Int = 480,
    val notes: MutableList<SongNote> = mutableListOf(),
    var title: String = "Song",
    /** 调音铅笔画的曲线（相对音符音高的半音偏移）。空 = 不调音。 */
    val pitchEdit: MutableList<PitchPoint> = mutableListOf(),
    /** 力度曲线（0.26.0）：相对原音量的倍率，空 = 全曲 1.0。 */
    val volumeEdit: MutableList<VolumePoint> = mutableListOf(),
    /** 首尾静默。整首合成时留 0.05s；分段时留一帧左右，段间才听不出接缝。 */
    var leadRest: Double = 0.05,
    var tailRest: Double = 0.05,
) {
    /** 曲线斜率查询：点之间线性插值，两端保持端点值，空曲线恒为 0。 */
    fun semitoneAt(tick: Int): Double {
        if (pitchEdit.isEmpty()) return 0.0
        val sorted = pitchEdit.sortedBy { it.position }
        if (tick <= sorted.first().position) return sorted.first().semitone
        if (tick >= sorted.last().position) return sorted.last().semitone
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (tick in a.position..b.position) {
                val span = (b.position - a.position).coerceAtLeast(1)
                val ratio = (tick - a.position).toDouble() / span
                return a.semitone + (b.semitone - a.semitone) * ratio
            }
        }
        return 0.0
    }

    /** 任意 tick 的音符（调音铅笔要知道「相对哪个音」）。 */
    fun noteAt(tick: Int): SongNote? =
        notes.firstOrNull { tick >= it.position && tick < it.position + it.duration }

    /** 力度曲线插值：和 [semitoneAt] 同一套规则，两端保持端点值，空曲线恒为 1.0。 */
    fun volumeAt(tick: Int): Double {
        val points = volumeEdit
        if (points.isEmpty()) return 1.0
        val sorted = points.sortedBy { it.position }
        if (tick <= sorted.first().position) return sorted.first().gain
        if (tick >= sorted.last().position) return sorted.last().gain
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (tick in a.position..b.position) {
                val span = (b.position - a.position).coerceAtLeast(1)
                val ratio = (tick - a.position).toDouble() / span
                return a.gain + (b.gain - a.gain) * ratio
            }
        }
        return 1.0
    }

    /** 有没有任何「非音符本身」的表现力参数（决定渲染时要不要逐帧改 f0/volume）。 */
    fun hasExpression(): Boolean =
        pitchEdit.isNotEmpty() || volumeEdit.isNotEmpty() || notes.any { it.vibratoDepth != 0.0 }

    /**
     * 颤音：在音符内叠加一条逐渐加深的正弦。
     *
     * 真正作用在 f0 上（见 `SongRenderer.applyPitch`），所以不需要给引擎传任何额外参数；
     * 头 [SongNote.vibratoDelay] 段平直、尾部 12% 收掉，避免和下一个音的接缝处突然断颤。
     */
    fun vibratoAt(tick: Int): Double {
        val note = noteAt(tick) ?: return 0.0
        return vibratoOf(note, tick)
    }

    /** 指定音符在 [tick] 处的颤音偏移（渲染器按音符扫帧时直接调这个，免得再找一次音符）。 */
    fun vibratoOf(note: SongNote, tick: Int): Double {
        if (note.vibratoDepth == 0.0 || note.vibratoRate <= 0.0 || note.duration <= 0) return 0.0
        if (tick < note.position || tick >= note.position + note.duration) return 0.0
        val duration = secondsOf(note.duration)
        if (duration <= 0.0) return 0.0
        val t = secondsOf(tick - note.position)
        val delay = note.vibratoDelay.coerceIn(0.0, 0.95) * duration
        val ramp = (duration * 0.08).coerceAtLeast(0.01)
        val attack = when {
            t < delay -> 0.0
            t < delay + ramp -> (t - delay) / ramp
            else -> 1.0
        }
        if (attack <= 0.0) return 0.0
        val tailStart = duration * 0.88
        val release = if (t > tailStart) {
            (1.0 - (t - tailStart) / (duration * 0.12).coerceAtLeast(0.001)).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        return note.vibratoDepth * attack * release * Math.sin(2.0 * Math.PI * note.vibratoRate * t)
    }

    /** 秒 → tick。 */
    fun tickOfSeconds(seconds: Double): Double = seconds / (60.0 / tempo / tpq)

    /**
     * 按帧预算切段。切点只落在音符边界上，所以不会把一个音节切成两半。
     *
     * 每段重新以 0 为起点（`toEngineScore()` 会自己补首尾休止），
     * 调音曲线也随段平移，并在段两端各补一个「切点处插值」的点，跨段才不会断音。
     */
    fun chunks(maxFrames: Int, grid: Int = (tpq / 16).coerceAtLeast(1)): List<SongChunk> {
        if (notes.isEmpty()) return emptyList()
        val sorted = notes.sortedBy { it.position }
        val groups = mutableListOf<MutableList<SongNote>>()
        var current = mutableListOf<SongNote>()
        var frames = 0
        sorted.forEach { note ->
            val cost = framesOf(note.duration)
            if (current.isNotEmpty() && frames + cost > maxFrames) {
                groups.add(current)
                current = mutableListOf()
                frames = 0
            }
            current.add(note)
            frames += cost
        }
        if (current.isNotEmpty()) groups.add(current)

        // 每段的起点不是「第一个音」，而是「上一段的终点」（第一段就是 0）。
        // 这样段首的空白会作为谱面休止被 toEngineScore 补进去（`gap` 那段），
        // render() 把各段首尾相接时空白还在——以前直接从第一个音起算，
        // 前奏空白和段落之间的长空拍都被吃掉了（导出 WAV 听感上就是「一开头就唱」）。
        var previousEnd = 0
        return groups.map { group ->
            val start = previousEnd
            val end = group.maxOf { it.position + it.duration }
            previousEnd = end
            val local = group.map { it.copy(position = it.position - start) }
            val chunk = SongScore(
                tempo = tempo,
                tpq = tpq,
                notes = local.toMutableList(),
                title = title,
                leadRest = 0.011,
                tailRest = 0.011,
            )
            chunk.pitchEdit.addAll(slicePitch(start, end))
            chunk.volumeEdit.addAll(sliceVolume(start, end))
            SongChunk(chunk, start, end)
        }
    }

    /**
     * 截取 [start, end) 时间窗内的音符（用于「边渲染边播」的分段）。
     * 只保留完整落在窗内的音符——窗口边界由 `SongProject.windows()` 保证落在「全体静默点」上。
     */
    fun windowSlice(start: Int, end: Int): SongScore {
        val local = notes
            .filter { it.position >= start && it.position + it.duration <= end }
            .map { it.copy(position = it.position - start) }
        val window = SongScore(
            tempo = tempo,
            tpq = tpq,
            notes = local.toMutableList(),
            title = title,
            leadRest = 0.011,
            tailRest = 0.011,
        )
        window.pitchEdit.addAll(slicePitch(start, end))
        window.volumeEdit.addAll(sliceVolume(start, end))
        return window
    }

    /** 取出 [start, end] 区间的调音曲线并平移到 0 起点，两端补插值点。 */
    private fun slicePitch(start: Int, end: Int): List<PitchPoint> {
        if (pitchEdit.isEmpty()) return emptyList()
        val points = mutableListOf<PitchPoint>()
        points.add(PitchPoint(0, semitoneAt(start)))
        pitchEdit.sortedBy { it.position }
            .filter { it.position > start && it.position < end }
            .forEach { points.add(PitchPoint(it.position - start, it.semitone)) }
        points.add(PitchPoint(end - start, semitoneAt(end)))
        return points
    }

    /** 同 [slicePitch]，用于力度曲线。 */
    private fun sliceVolume(start: Int, end: Int): List<VolumePoint> {
        if (volumeEdit.isEmpty()) return emptyList()
        val points = mutableListOf<VolumePoint>()
        points.add(VolumePoint(0, volumeAt(start)))
        volumeEdit.sortedBy { it.position }
            .filter { it.position > start && it.position < end }
            .forEach { points.add(VolumePoint(it.position - start, it.gain)) }
        points.add(VolumePoint(end - start, volumeAt(end)))
        return points
    }

    /** tick → 秒（只有一个 tempo，够用了；多 tempo 的歌导入时取第一个 tempo）。 */
    fun secondsOf(ticks: Int): Double = ticks * (60.0 / tempo) / tpq

    /** tick → 引擎的「帧」。实测 1 帧 = 256 个采样 @24kHz，即 93.75 帧/秒。 */
    fun framesOf(ticks: Int): Int =
        Math.round(secondsOf(ticks) / SECONDS_PER_FRAME).toInt().coerceAtLeast(1)

    val endTick: Int get() = notes.maxOfOrNull { it.position + it.duration } ?: 0

    /**
     * 转成引擎的 [Score]。
     *
     * 引擎的硬性校验（`Score.validate()`）：**首尾都必须是休止**，且音符按顺序首尾相接。
     * 所以这里做三件事：补齐前后休止、把空隙补成休止、把 `+`（延长记号）并进前一个音符。
     */
    fun toEngineScore(): Score {
        val merged = mutableListOf<SongNote>()
        notes.sortedBy { it.position }.forEach { note ->
            val last = merged.lastOrNull()
            if (note.lyric.trim() == "+" && last != null && last.tone == note.tone) {
                // USTX 里的「+」表示延续上一音，不另起音
                last.duration += note.duration
            } else {
                merged.add(note.copy())
            }
        }

        val engineNotes = mutableListOf<Note>()
        var cursorSec = 0.0
        fun pushRest(seconds: Double) {
            val frames = Math.max(1, Math.round(seconds / SECONDS_PER_FRAME).toInt())
            if (seconds > 0.0) engineNotes.add(Note(null, null, "", frames.toLong()))
        }

        merged.forEach { note ->
            val startSec = secondsOf(note.position)
            val gap = startSec - cursorSec
            // 引擎要求音符之间「首尾相接」，一帧的空隙都不能留；首音前还要有一点静默
            if (engineNotes.isEmpty()) pushRest(Math.max(gap, leadRest))
            else if (gap > 0.0) pushRest(gap)
            val frames = framesOf(note.duration)
            engineNotes.add(Note(null, note.tone.toByte(), Kana.toKana(note.lyric), frames.toLong()))
            cursorSec = startSec + secondsOf(note.duration)
        }
        // 尾部休止：引擎要求最后一个不是音符
        pushRest(tailRest)
        if (engineNotes.isEmpty()) pushRest(0.05)
        return Score(engineNotes)
    }

    companion object {
        /** 1 帧 = 256 采样 / 24000Hz（实测 s0.vvm：4200 帧输出 44.8 秒）。 */
        const val SECONDS_PER_FRAME = 256.0 / 24000.0
        const val FRAMES_PER_SECOND = 24000.0 / 256.0
    }
}
