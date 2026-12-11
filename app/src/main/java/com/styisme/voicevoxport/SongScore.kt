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
    /**
     * 辅音时长倍率（0.45.0）。1.0 = 引擎默认；>1 把这个音的辅音拉长，听感更「咬字」。
     *
     * 为什么存在音符上而不是全曲一张表：同一句里「か行」的辅音本来就不该和「た行」一样长，
     * 官方编辑器的音素长编辑器也是按音符改的。
     */
    var consonantScale: Double = 1.0,
    /** 元音时长倍率（0.45.0）。1.0 = 引擎默认；只影响元音，不影响辅音。 */
    var vowelScale: Double = 1.0,
) {
    /** 没有任何音素长度改动时不进渲染链路，省一次逐帧重建。 */
    val hasPhonemeScale: Boolean
        get() = consonantScale != 1.0 || vowelScale != 1.0
}

/** 调音曲线上的一个点：[position] 是绝对 tick，[semitone] 是相对音符音高的偏移（半音）。 */
data class PitchPoint(
    var position: Int,
    var semitone: Double,
)

/**
 * 延音记号（OpenUtau 同款的 `+`）。
 *
 * 歌词写成 `+`（半角或全角 `＋`）的音符**不重新发音**，只把前一个音的时长拉长——UST/USTX 里
 * 一直这么写，OpenUtau 的钢琴帘也是这么显示的。判断放成扩展属性，省得每处都 trim 一遍。
 */
val SongNote.isContinuation: Boolean
    get() {
        val text = lyric.trim()
        return text == "+" || text == "＋"
    }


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
     * 把「+」延音并进前一个音之后的**有效音符**——渲染、切段、导出、切窗口全都该看这份。
     *
     * 规则（对齐 OpenUtau 的 continuation note）：
     * - `+` 自己**不发音**，也不看它自己的音高；只把前一个音的时长拉到它的终点
     *   （用「终点差」而不是「时长相加」，这样 `+` 被拖开一点也不会把前音撑过头）；
     * - 连续写几个 `+` 就依次接到同一个音上，全都并进去；
     * - 第一个音就是 `+`（没有前音可延）时，把它当成「ー」长音处理，不吞掉用户画的音符；
     * - 单个音合并后最长 [MAX_HOLD_SECONDS] 秒：`frameSynthesis` 的注意力是 O(n²)，
     *   一次误操作把音拉到几分钟，原生层会直接 abort（那正是 0.19 时代导出闪退的形态）。
     *
     * 没有 `+` 时直接返回原列表（不复制），调用方在只读路径上用没问题。
     */
    fun effectiveNotes(): List<SongNote> {
        if (notes.none { it.isContinuation }) return notes
        val limit = Math.round(MAX_HOLD_SECONDS / secondsOf(1)).toInt().coerceAtLeast(1)
        val merged = mutableListOf<SongNote>()
        notes.sortedBy { it.position }.forEach { note ->
            if (!note.isContinuation) {
                merged.add(note.copy())
                return@forEach
            }
            val previous = merged.lastOrNull()
            if (previous == null) {
                // 没有前音可延：退化成可唱的长音符号，别把用户画出来的音符悄悄抹掉
                merged.add(note.copy(lyric = "ー"))
                return@forEach
            }
            val end = maxOf(previous.position + previous.duration, note.position + note.duration)
            val cap = maxOf(limit, previous.duration)
            previous.duration = (end - previous.position).coerceAtMost(cap)
        }
        return merged
    }

    /**
     * 就地整理延音音符（编辑操作后用）：`+` 必须贴在前一个音的末尾、音高跟着前一个音走。
     *
     * 和 [effectiveNotes] 的区别是这里会**改数据**——只应该在用户明确操作时调用
     * （「设为延音」按钮、导入、粘贴），不要在拖动过程中偷偷挪位置。
     *
     * @return 处理掉的问题数量（贴合、改音高、退化成「ー」都算一条），用来给状态栏报数。
     */
    fun normalizeContinuations(): Int {
        var fixed = 0
        var previous: SongNote? = null
        var cursorEnd = 0
        notes.sortBy { it.position }
        notes.forEach { note ->
            if (!note.isContinuation) {
                previous = note
                cursorEnd = note.position + note.duration
                return@forEach
            }
            val head = previous
            if (head == null) {
                if (note.lyric != "ー") {
                    note.lyric = "ー"
                    fixed++
                }
                return@forEach
            }
            if (note.position != cursorEnd) {
                note.position = cursorEnd
                fixed++
            }
            if (note.tone != head.tone) {
                note.tone = head.tone
                fixed++
            }
            cursorEnd = note.position + note.duration
        }
        return fixed
    }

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
     * 按帧预算切段。
     *
     * 两条硬约束：
     * 1. **不把一个音节切成两半**——音符之间的切点只落在音符边界上；
     * 2. **每段在时间轴上的跨度不超过 [maxFrames]**——预算按「段的真实长度」算，
     *    而不是把音符时长加起来。
     *
     * 第 2 条是 0.27.0 修的导出闪退根因：旧算法只累加 `note.duration`，音符之间的休止
     * 完全不计数，于是「音符不多、但谱面长达几分钟」的段会被整段丢给
     * `frameSynthesis`——它内部注意力是 O(n²)，原生层申请不到内存直接 abort 整个进程。
     * 现在长休止（不包含任何音符，切在哪儿都不影响发音）会被切成若干**纯休止段**，
     * [SongRenderer.render] 对这类段直接写静音，根本不进引擎。
     *
     * 每段重新以 0 为起点（`toEngineScore()` 会自己补首尾休止），
     * 调音曲线也随段平移，并在段两端各补一个「切点处插值」的点，跨段才不会断音。
     */
    fun chunks(maxFrames: Int, grid: Int = (tpq / 16).coerceAtLeast(1)): List<SongChunk> {
        if (notes.isEmpty()) return emptyList()
        val sorted = effectiveNotes().sortedBy { it.position }
        val budget = maxFrames.coerceAtLeast(1)
        val framesToTicks = SECONDS_PER_FRAME / secondsOf(1)

        val out = mutableListOf<SongChunk>()
        var start = 0
        var current = mutableListOf<SongNote>()
        var lastEnd = 0

        fun flush(end: Int) {
            if (end <= start) return
            val local = current.map { it.copy(position = it.position - start) }
            val chunk = SongScore(
                tempo = tempo,
                tpq = tpq,
                notes = local.toMutableList(),
                title = title,
                leadRest = if (local.isEmpty()) 0.0 else 0.011,
                tailRest = if (local.isEmpty()) 0.0 else 0.011,
            )
            chunk.pitchEdit.addAll(slicePitch(start, end))
            chunk.volumeEdit.addAll(sliceVolume(start, end))
            out.add(SongChunk(chunk, start, end))
            start = end
            current = mutableListOf()
        }

        val step = Math.ceil(budget * framesToTicks).toInt().coerceAtLeast(1)

        sorted.forEach { note ->
            val end = note.position + note.duration
            // 1) 手上这段装不下这个音：先按「上一个音的终点」收掉（绝不切进音符里）
            if (current.isNotEmpty() && framesOf(end - start) > budget) flush(lastEnd)
            // 2) 此时段里没有音符，从段首到本音全是休止：按预算切成纯静音段
            //    （render() 对这些段直接写静音，不进引擎——正是它们以前把原生层撑爆的）
            while (framesOf(note.position - start) > budget) flush(start + step)
            current.add(note)
            lastEnd = maxOf(lastEnd, end)
        }
        if (current.isNotEmpty()) flush(lastEnd)
        return out
    }

    /**
     * 截取 [start, end) 时间窗内的音符（用于「边渲染边播」的分段）。
     * 只保留完整落在窗内的音符——窗口边界由 `SongProject.windows()` 保证落在「全体静默点」上。
     */
    fun windowSlice(start: Int, end: Int): SongScore {
        val local = effectiveNotes()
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
     * 所以这里做三件事：照 [effectiveNotes] 把 `+` 延音并进前一个音（引擎不认识 `+`，
     * 直接丢过去会被当成一个假名去唱）、补齐前后休止、把空隙补成休止。
     */
    fun toEngineScore(): Score {
        val merged = effectiveNotes()

        val engineNotes = mutableListOf<Note>()
        var cursorSec = 0.0
        fun pushRest(seconds: Double) {
            val frames = Math.max(1, Math.round(seconds / SECONDS_PER_FRAME).toInt())
            if (seconds > 0.0) engineNotes.add(Note(null, null, "", frames.toLong()))
        }

        merged.forEachIndexed { index, note ->
            val startSec = secondsOf(note.position)
            val gap = startSec - cursorSec
            // 引擎要求音符之间「首尾相接」，一帧的空隙都不能留；首音前还要有一点静默
            if (engineNotes.isEmpty()) pushRest(Math.max(gap, leadRest))
            else if (gap > 0.0) pushRest(gap)
            val frames = framesOf(note.duration)
            // 歌词里的中文按普通话近似转成片假名；假名歌词原样交给 Kana
            val lyric = Kana.toKana(ZhJa.engine(note.lyric))
            // 0.45.0：给每个发音的音守一个稳定 id，`FrameAudioQuery` 的 phoneme.noteId 会回填它，
            // 逐音素的辅音/元音长度的倍率才能准确落到「这个音」上（而不是按帧号猜）。
            engineNotes.add(Note("n$index", note.tone.toByte(), lyric, frames.toLong()))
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

        /** 一个音（含延音）最长 30 秒：再长注意力 O(n²) 就要把原生层拖垮了。 */
        const val MAX_HOLD_SECONDS = 30.0
    }
}
