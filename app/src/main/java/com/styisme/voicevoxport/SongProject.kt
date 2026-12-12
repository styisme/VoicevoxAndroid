package com.styisme.voicevoxport

import java.util.UUID

/**
 * 一条轨道（0.16.0）。
 *
 * 两种形态：
 * - 歌唱轨：`audioPath == null`，内容在 [score] 里（音符 + 调音曲线），由引擎合成；
 * - 音频轨：`audioPath != null`，指向已经解码成「24kHz 单声道 WAV」的缓存文件，
 *   导入时就算好 [audioSeconds] 与 [peaks]（画波形用），渲染时只是按 [pan]/[gainDb] 混进去。
 *
 * 混音参数对标 OpenUtau：`gainDb` 是 dB（0 = 原样），`pan` 是 -100..100（0 = 居中）。
 */
data class SongTrack(
    var name: String = "Track",
    var score: SongScore = SongScore(),
    var singerStyleId: Int = 0,
    var mute: Boolean = false,
    var solo: Boolean = false,
    var gainDb: Double = 0.0,
    var pan: Double = 0.0,
    var audioPath: String? = null,
    var audioSeconds: Double = 0.0,
    /** 音频轨在时间轴上的起点（tick，0.46.0）。默认 0 = 从开头开始，老工程打开也是 0。 */
    var audioOffsetTicks: Int = 0,
    /** 裁掉音频开头多少 tick（0.47.0，拖波形左缘）。源文件不动，只改读取起点。 */
    var audioTrimTicks: Int = 0,
    /** 波形块时长（tick，0.47.0，拖右缘）；0 = 用「总长 − 裁头」的剩余部分。 */
    var audioLengthTicks: Int = 0,
    var peaks: FloatArray = FloatArray(0),
    val id: String = UUID.randomUUID().toString(),
) {
    val isAudio: Boolean get() = audioPath != null

    /** 这条轨在时间轴上的长度（tick）。音频轨按秒换算。 */
    fun endTick(tempo: Double, tpq: Int): Int {
        if (isAudio) return audioOffsetTicks.coerceAtLeast(0) + audioPlayTicks(tempo, tpq)
        return score.endTick
    }

    fun gainLinear(): Double = Math.pow(10.0, gainDb / 20.0)

    /** 音频文件本身的长度（tick）。 */
    fun audioTotalTicks(tempo: Double, tpq: Int): Int =
        secondsToTicks(audioSeconds, tempo, tpq).coerceAtLeast(0)

    /** 波形块实际占用的长度（tick）：裁头之后的剩余，或显式设的 [audioLengthTicks]。 */
    fun audioPlayTicks(tempo: Double, tpq: Int): Int {
        if (!isAudio) return 0
        val total = audioTotalTicks(tempo, tpq)
        val trim = audioTrimTicks.coerceIn(0, total)
        val remaining = (total - trim).coerceAtLeast(0)
        return if (audioLengthTicks > 0) audioLengthTicks.coerceAtMost(remaining) else remaining
    }

    companion object {
        fun secondsToTicks(seconds: Double, tempo: Double, tpq: Int): Int =
            Math.round(seconds / (60.0 / tempo / tpq)).toInt()

        /** tick → 秒（0.46.0，音频轨按偏移取波形/取 PCM 用）。 */
        fun ticksToSeconds(ticks: Int, tempo: Double, tpq: Int): Double =
            ticks * (60.0 / tempo / tpq)
    }
}

/**
 * 整个工程：多轨 + 统一的速度/分辨率。
 *
 * 每轨的 [SongScore] 里也存着 tempo/tpq（引擎查询要用），所以 [normalize] 负责把它们同步成
 * 工程的这一份，避免改速度后某条轨还用旧值。
 */
/** 时间窗（tick，左闭右开），「边渲染边播」的基本单位。 */
data class TickWindow(val start: Int, val end: Int)

/**
 * 工程与某个外部文件的绑定：记住了名字和 URI，下次导出可以直接写回同一个文件（0.29.0）。
 *
 * 绑定的意义在于「一份工程三种外壳」：`.vvmproj` 是本体（含颤音与力度），`.ustx` / `.vvproj`
 * 是拿去别家编辑器用的外壳。外壳写出去了就记下来，不再每次重新挑路径、也不再出现
 * `song-20261206-2311.ustx`、`song-20261206-2345.ustx` 满地都是的情况。
 */
data class ProjectLink(val name: String, val uri: String)

data class SongProject(
    var title: String = "Song",
    var tempo: Double = 120.0,
    var tpq: Int = 480,
    val tracks: MutableList<SongTrack> = mutableListOf(),
    var activeIndex: Int = 0,
    /** 绑定表：键是格式（`ustx` / `vvproj`），值是写出去的那个文件。只在 `.vvmproj` 里持久化。 */
    val links: MutableMap<String, ProjectLink> = mutableMapOf(),
) {
    val active: SongTrack?
        get() = tracks.getOrNull(activeIndex)

    fun addTrack(track: SongTrack) {
        track.score.tempo = tempo
        track.score.tpq = tpq
        tracks.add(track)
        activeIndex = tracks.size - 1
    }

    fun removeTrack(index: Int) {
        if (tracks.size <= 1) return
        tracks.removeAt(index)
        activeIndex = activeIndex.coerceIn(0, tracks.size - 1)
    }

    /** 只要有轨开了 solo，就只有 solo 轨出声（和 OpenUtau 一致）。 */
    fun audibleTracks(): List<SongTrack> {
        val anySolo = tracks.any { it.solo }
        return tracks.filter { !it.mute && (!anySolo || it.solo) }
    }

    fun endTick(): Int =
        tracks.maxOfOrNull { it.endTick(tempo, tpq) } ?: 0

    /**
     * 把时间轴切成若干窗口，供「边渲染边播」使用：窗口边界只落在**全轨静默点**上，
     * 保证不会有音符被劈成两半（否则同一音节会被唱两遍）。
     *
     * 静默点 = 所有歌唱轨的音符区间取并集之后的空隙端点。每窗按帧预算 [maxFrames] 尽量装长。
     */
    fun windows(maxFrames: Int, from: Int = 0, until: Int = -1): List<TickWindow> {
        val songEnd = endTick()
        if (songEnd <= 0) return emptyList()
        // [until] 用于循环播放：只渲染到区间终点，末窗也截在那儿
        val total = if (until > 0) minOf(until, songEnd) else songEnd
        // [from] 是「从中间某处起播」的起点：窗口从这里开始切，前面的整段不渲染（也就不会白算一遍）
        val origin = from.coerceIn(0, total)

        val intervals = mutableListOf<Pair<Int, Int>>()
        tracks.filter { !it.isAudio }.forEach { track ->
            // 用合并后的音符：一个「+」延音和前一个音是一整段，窗口边界不能切在两者之间
            track.score.effectiveNotes().forEach { note ->
                val start = note.position
                val end = note.position + note.duration
                if (end > start) intervals.add(start to end)
            }
        }
        intervals.sortBy { it.first }
        val merged = mutableListOf<Pair<Int, Int>>()
        intervals.forEach { (start, end) ->
            val last = merged.lastOrNull()
            if (last != null && start <= last.second) {
                merged[merged.size - 1] = last.first to maxOf(last.second, end)
            } else {
                merged.add(start to end)
            }
        }

        // 静默点：开头、每段空隙的两端、结尾
        val safe = sortedSetOf(0, total)
        var cursor = 0
        merged.forEach { (start, end) ->
            if (start > cursor) {
                safe.add(cursor)
                safe.add(start)
            }
            cursor = maxOf(cursor, end)
        }
        if (cursor < total) {
            safe.add(cursor)
            safe.add(total)
        }

        val points = (safe.filter { it in origin..total } + total)
            .distinct()
            .sorted()
            .ifEmpty { listOf(total) }
        val result = mutableListOf<TickWindow>()
        var windowStart = origin
        while (windowStart < total) {
            var best = 0
            for (point in points) {
                if (point <= windowStart) continue
                if (framesBetween(windowStart, point) <= maxFrames) best = point else break
            }
            if (best <= windowStart) {
                // 找不到预算内的静默点（比如整首几乎没有停顿），退化成「下一个静默点」或整首
                best = points.firstOrNull { it > windowStart } ?: total
            }
            result.add(TickWindow(windowStart, best))
            windowStart = best
        }
        return result
    }

    /**
     * 起播点吸附：落在某个音符中间时退回该音符开头。
     *
     * 窗口切片只保留「完整落在窗内」的音符（`windowSlice`），要是从音符中间起播，
     * 这个音就被整段丢掉了——听起来像是第一个字没唱。退回音头就永远不会缺音。
     */
    fun playbackStartAt(tick: Int): Int {
        val total = endTick()
        // 滚过了整首（右侧留白处）就当作「从头播」，否则会渲染出一个 0 长度的空窗口再报错
        if (total <= 0 || tick >= total) return 0
        val clamped = tick.coerceAtLeast(0)
        var start = clamped
        tracks.filter { !it.isAudio }.forEach { track ->
            track.score.effectiveNotes().forEach { note ->
                if (clamped > note.position && clamped < note.position + note.duration) {
                    start = minOf(start, note.position)
                }
            }
        }
        return start
    }

    /** 两个 tick 之间的帧数（按当前速度）。 */
    fun framesBetween(start: Int, end: Int): Int {
        val seconds = (end - start) * (60.0 / tempo / tpq)
        return Math.round(seconds / SongScore.SECONDS_PER_FRAME).toInt()
    }

    fun syncTempo() {
        tracks.forEach {
            it.score.tempo = tempo
            it.score.tpq = tpq
        }
    }

    companion object {
        fun single(score: SongScore): SongProject {
            val project = SongProject(title = score.title, tempo = score.tempo, tpq = score.tpq)
            project.tracks.add(SongTrack(name = "Track 1", score = score))
            project.activeIndex = 0
            return project
        }
    }
}
