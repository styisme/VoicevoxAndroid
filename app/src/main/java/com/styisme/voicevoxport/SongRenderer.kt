package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import jp.hiroshiba.voicevoxcore.Score
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 渲染器（0.14.0 起；0.16.0 多轨混音；0.17.0 边渲染边播）。
 *
 * 三种用法：
 * 1. [render]：单条歌唱轨 → 24k 单声道 WAV（按帧预算切段，避免 O(n²) 注意力爆内存）；
 * 2. [renderProject]：整首渲染，多轨按 gain/pan 混成**立体声**（导出用）；
 * 3. [renderSegments]：按「全轨静默点」切时间窗，一窗一窗渲染并回调，播放器第一窗就能开声。
 *
 * 帧预算的依据：`frameSynthesis` 的注意力是 O(n²)，36000 帧时 ORT 要 11 GB 直接失败；
 * 2048 帧（≈21.9s）约 35 MB；4096 帧（≈43.7s）要约 140 MB，低内存机导出多轨时容易失败，所以默认取 2048。
 */
object SongRenderer {

    const val DEFAULT_MAX_FRAMES = 2048

    data class Progress(val done: Int, val total: Int, val frames: Int)

    /** 一窗渲染完成的通知：文件已写好，可以直接拿去播。 */
    data class Segment(
        val index: Int,
        val total: Int,
        val startTick: Int,
        val endTick: Int,
        val file: File,
        val samples: Int,
    )

    // ------------------------------------------------------------------
    // 单轨
    // ------------------------------------------------------------------

    fun render(
        engine: VoicevoxEngine,
        score: SongScore,
        singerStyleId: Int,
        teacherStyleId: Int,
        outFile: File,
        maxFrames: Int = DEFAULT_MAX_FRAMES,
        onProgress: (Progress) -> Unit = {},
        onPitch: ((FrameAudioQuery, SongChunk) -> Unit)? = null,
        cache: RenderCache? = null,
    ): Int {
        val chunks = score.chunks(maxFrames)
        require(chunks.isNotEmpty()) { "no note to sing" }
        outFile.parentFile?.mkdirs()

        var dataBytes = 0
        RandomAccessFile(outFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(header(0, false))
            chunks.forEachIndexed { index, chunk ->
                // 缓存键覆盖这一段的所有输入：改音符、改调音、换歌手都会换成新键
                val key = cache?.key(
                    RenderCache.material(score.tempo, score.tpq, singerStyleId, teacherStyleId, chunk.score),
                )
                val cached = key?.let { cache.get(it) }
                val wav: ByteArray = cached ?: run {
                    try {
                        val engineScore: Score = chunk.score.toEngineScore()
                        val query = engine.createSingFrameQuery(engineScore, teacherStyleId)
                        onPitch?.invoke(query, chunk)
                        val bytes = engine.frameSynthesize(query, singerStyleId)
                        if (key != null) cache.put(key, bytes)
                        bytes
                    } catch (error: Throwable) {
                        // 合成在原生层失败会直接 abort 整个进程（闪退），所以这里把「哪一段、多长、
                        // 多少音符」一起抛出来；能捕获到的异常至少要让用户看到可复制的信息。
                        val notes = chunk.score.notes
                        val frames = notes.sumOf { Math.round(chunk.score.secondsOf(it.duration) / SongScore.SECONDS_PER_FRAME) }
                        throw IllegalStateException(
                            "chunk ${index + 1}/${chunks.size} failed " +
                                "(tick ${chunk.startTick}..${chunk.endTick}, notes=${notes.size}, frames=$frames): " +
                                (error.message ?: error.javaClass.simpleName),
                            error,
                        )
                    }
                }
                val range = dataRange(wav) ?: throw IllegalStateException("no data chunk in wav")
                raf.write(wav, range.first, range.last - range.first + 1)
                dataBytes += range.last - range.first + 1
                onProgress(Progress(index + 1, chunks.size, dataBytes / 2))
            }
            raf.seek(4)
            raf.write(intLe(36 + dataBytes))
            raf.seek(40)
            raf.write(intLe(dataBytes))
        }
        return dataBytes / 2
    }

    // ------------------------------------------------------------------
    // 多轨：整首渲染（导出）
    // ------------------------------------------------------------------

    fun renderProject(
        engine: VoicevoxEngine,
        project: SongProject,
        teacherStyleId: Int,
        outFile: File,
        maxFrames: Int = DEFAULT_MAX_FRAMES,
        onProgress: (Progress) -> Unit = {},
        onPitch: ((FrameAudioQuery, SongChunk) -> Unit)? = null,
        cache: RenderCache? = null,
    ): Int {
        val audible = project.audibleTracks()
        require(audible.isNotEmpty()) { "all tracks are muted" }
        require(audible.any { !it.isAudio }) { "no singing track to sing" }

        val tempDir = File(outFile.parentFile, "tracks").apply { mkdirs() }
        val sources = mutableListOf<Source>()
        audible.forEachIndexed { index, track ->
            val file: File
            val samples: Int
            if (track.isAudio) {
                file = File(track.audioPath!!)
                require(file.isFile) { "audio file missing: ${track.audioPath}" }
                samples = ((file.length() - 44) / 2).toInt().coerceAtLeast(0)
            } else {
                file = File(tempDir, "track-${track.id}.wav")
                val singer = track.singerStyleId.takeIf { it > 0 }
                    ?: audible.firstOrNull { it.singerStyleId > 0 }?.singerStyleId
                    ?: throw IllegalStateException("no singer selected")
                samples = render(
                    engine, track.score, singer, teacherStyleId, file, maxFrames,
                    onPitch = onPitch, cache = cache,
                )
            }
            sources.add(Source(file, 0, samples, track.gainLinear(), track.pan / 100.0))
            onProgress(Progress(index + 1, audible.size + 1, sources.sumOf { it.samples }))
        }

        val length = sources.maxOfOrNull { it.samples } ?: 0
        mix(sources, length, outFile)
        sources.forEach { it.close() }
        onProgress(Progress(audible.size + 1, audible.size + 1, length))
        return length
    }

    // ------------------------------------------------------------------
    // 多轨：按时间窗边渲染边播
    // ------------------------------------------------------------------

    /**
     * 按 [SongProject.windows] 切窗口，一窗一窗渲染 + 混音，每写完一窗就回调 [onSegment]。
     * 回调在工作线程里（Activity 自己 post 到 UI 线程）。
     *
     * @param isCancelled 每窗开始前检查一次，用户点「停止」就中断。
     * @return 总采样数（每声道）
     */
    fun renderSegments(
        engine: VoicevoxEngine,
        project: SongProject,
        teacherStyleId: Int,
        windowFrames: Int,
        outDir: File,
        isCancelled: () -> Boolean = { false },
        onPitch: ((FrameAudioQuery, SongChunk) -> Unit)? = null,
        cache: RenderCache? = null,
        /** 从这一 tick 起渲染（0.23.1 「从钢琴帘左侧开始播放」）；0 = 整首。 */
        startTick: Int = 0,
        /** 渲染到这一 tick 为止（0.26.0 循环区间）；< 0 = 到结尾。 */
        endTick: Int = -1,
        onSegment: (Segment) -> Unit,
    ): Int {
        val audible = project.audibleTracks()
        require(audible.any { !it.isAudio }) { "no singing track to sing" }
        val windows = project.windows(windowFrames, startTick, endTick)
        require(windows.isNotEmpty()) { "empty song" }
        outDir.mkdirs()

        var totalSamples = 0
        windows.forEachIndexed { index, window ->
            if (isCancelled()) return totalSamples
            val sources = mutableListOf<Source>()

            audible.forEach { track ->
                if (track.isAudio) {
                    val file = File(track.audioPath!!)
                    if (!file.isFile) return@forEach
                    val fileSamples = ((file.length() - 44) / 2).toInt().coerceAtLeast(0)
                    val offset = Math.round(secondsOf(window.start, project) * 24000.0).toInt()
                    if (offset >= fileSamples) return@forEach
                    val count = minOf(fileSamples - offset, project.framesBetween(window.start, window.end) * 256)
                    if (count <= 0) return@forEach
                    sources.add(Source(file, offset, count, track.gainLinear(), track.pan / 100.0))
                } else {
                    val slice = track.score.windowSlice(window.start, window.end)
                    if (slice.notes.isEmpty()) return@forEach
                    val singer = track.singerStyleId.takeIf { it > 0 }
                        ?: audible.firstOrNull { it.singerStyleId > 0 }?.singerStyleId
                        ?: return@forEach
                    val file = File(outDir, "seg-${index}-${track.id}.wav")
                    val samples = render(
                        engine, slice, singer, teacherStyleId, file, windowFrames,
                        onPitch = onPitch, cache = cache,
                    )
                    sources.add(Source(file, 0, samples, track.gainLinear(), track.pan / 100.0))
                }
            }

            // 每段长度严格等于这一窗的帧数：多轨对齐靠它，短了会让后面的段整体提前。
            // （整窗无声时也写一个最短文件，避免 MediaPlayer 拿到 0 长度而报错）
            val windowSamples = project.framesBetween(window.start, window.end) * 256
            val length = windowSamples.coerceAtLeast(1)
            val out = File(outDir, "seg-$index.wav")
            mix(sources, length, out)
            sources.forEach { it.close() }
            totalSamples += length
            onSegment(Segment(index, windows.size, window.start, window.end, out, length))
        }
        return totalSamples
    }

    private fun secondsOf(tick: Int, project: SongProject): Double =
        tick * (60.0 / project.tempo / project.tpq)

    // ------------------------------------------------------------------
    // 混音
    // ------------------------------------------------------------------

    private class Source(
        val file: File,
        val offset: Int,
        val samples: Int,
        val gain: Double,
        pan: Double,
    ) {
        val raf = RandomAccessFile(file, "r")
        val leftGain: Double = if (pan <= 0.0) 1.0 else 1.0 - pan
        val rightGain: Double = if (pan >= 0.0) 1.0 else 1.0 + pan

        fun close() = runCatching { raf.close() }
    }

    /** 读每条源（从 [Source.offset] 起），按 gain/pan 叠加成 24k 立体声。 */
    private fun mix(sources: List<Source>, length: Int, outFile: File) {
        outFile.parentFile?.mkdirs()
        val block = 4096
        val left = FloatArray(block)
        val right = FloatArray(block)
        val buffer = ByteArray(block * 2)
        // 一整块先拼好再一次性写出：以前每个采样点调 4 次 RandomAccessFile.write(int)，
        // 3 分钟立体声就是 3000 万次系统调用，导出要等好几分钟，看起来像卡死。
        val packed = ByteArray(block * 4)

        RandomAccessFile(outFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(header(length * 4, true))

            var position = 0
            while (position < length) {
                val count = minOf(block, length - position)
                left.fill(0f, 0, count)
                right.fill(0f, 0, count)
                sources.forEach { source ->
                    if (position >= source.samples) return@forEach
                    val available = minOf(count, source.samples - position)
                    source.raf.seek(44L + (source.offset + position) * 2L)
                    val read = source.raf.read(buffer, 0, available * 2)
                    if (read <= 0) return@forEach
                    var i = 0
                    var sampleIndex = 0
                    while (i + 1 < read && sampleIndex < available) {
                        val value = (((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)) / 32768.0f) * source.gain
                        left[sampleIndex] += (value * source.leftGain).toFloat()
                        right[sampleIndex] += (value * source.rightGain).toFloat()
                        i += 2
                        sampleIndex++
                    }
                }
                var cursor = 0
                for (i in 0 until count) {
                    val l = (left[i].coerceIn(-1f, 1f) * 32767f).toInt()
                    val r = (right[i].coerceIn(-1f, 1f) * 32767f).toInt()
                    packed[cursor] = (l and 0xFF).toByte()
                    packed[cursor + 1] = ((l shr 8) and 0xFF).toByte()
                    packed[cursor + 2] = (r and 0xFF).toByte()
                    packed[cursor + 3] = ((r shr 8) and 0xFF).toByte()
                    cursor += 4
                }
                raf.write(packed, 0, count * 4)
                position += count
            }
            raf.seek(4)
            raf.write(intLe(36 + length * 4))
            raf.seek(40)
            raf.write(intLe(length * 4))
        }
    }

    /**
     * 把调音曲线 + 颤音应用到某一帧：f0 是 Hz，升 n 个半音就乘 `2^(n/12)`。
     *
     * 0.26.0 起曲线**按帧一次采样**（指针推进，O(帧数 + 点数)），不再每帧调一次
     * `semitoneAt()`——那个实现每次都 `sortedBy` 一遍，两万个点的曲线会把播放拖成幻灯片。
     * 颤音也在这里叠加：每个音符只扫自己的帧区间，不额外找音。
     */
    fun applyPitch(query: FrameAudioQuery, engineScore: Score, chunk: SongChunk) {
        val score = chunk.score
        val hasVibrato = score.notes.any { it.vibratoDepth != 0.0 }
        if (score.pitchEdit.isEmpty() && !hasVibrato) return
        val headFrames = engineScore.notes.takeWhile { it.key == null }.sumOf { it.frameLength }.toInt()
        val secondsPerTick = score.secondsOf(1)
        val f0 = query.f0
        val semitones = sampleCurve(
            points = score.pitchEdit.sortedBy { it.position }.map { it.position to it.semitone },
            size = f0.size,
            headFrames = headFrames,
            secondsPerTick = secondsPerTick,
            fallback = 0.0,
        )
        if (hasVibrato) {
            score.notes.forEach { note ->
                if (note.vibratoDepth == 0.0) return@forEach
                val from = headFrames + (score.secondsOf(note.position) / SongScore.SECONDS_PER_FRAME).roundToInt()
                val to = headFrames + (score.secondsOf(note.position + note.duration) / SongScore.SECONDS_PER_FRAME).roundToInt()
                for (i in from.coerceAtLeast(0) until to.coerceAtMost(f0.size)) {
                    val tick = ((i - headFrames) * SongScore.SECONDS_PER_FRAME / secondsPerTick).roundToInt()
                    semitones[i] += score.vibratoOf(note, tick).toFloat()
                }
            }
        }
        for (i in f0.indices) {
            if (f0[i] <= 0f) continue
            val semitone = semitones[i]
            if (semitone == 0f) continue
            f0[i] = (f0[i] * 2.0.pow(semitone / 12.0)).toFloat()
        }
    }

    /**
     * 力度曲线：`FrameAudioQuery.volume` 已经是逐帧的响度，直接按倍率乘上去。
     * 和 f0 不同，静音帧（volume=0）也要乘——不然曲线在气声段会失效。
     */
    fun applyVolume(query: FrameAudioQuery, engineScore: Score, chunk: SongChunk) {
        val score = chunk.score
        if (score.volumeEdit.isEmpty()) return
        val headFrames = engineScore.notes.takeWhile { it.key == null }.sumOf { it.frameLength }.toInt()
        val secondsPerTick = score.secondsOf(1)
        val volume = query.volume
        val gains = sampleCurve(
            points = score.volumeEdit.sortedBy { it.position }.map { it.position to it.gain },
            size = volume.size,
            headFrames = headFrames,
            secondsPerTick = secondsPerTick,
            fallback = 1.0,
        )
        for (i in volume.indices) {
            val gain = gains[i]
            if (gain == 1f) continue
            volume[i] = (volume[i] * gain).toFloat()
        }
    }

    /**
     * 曲线按帧采样：帧号 → tick → 在曲线上线性插值。
     *
     * [points] 必须按 position 升序；一次推进指针，不回头。
     */
    private fun sampleCurve(
        points: List<Pair<Int, Double>>,
        size: Int,
        headFrames: Int,
        secondsPerTick: Double,
        fallback: Double,
    ): FloatArray {
        val out = FloatArray(size) { fallback.toFloat() }
        if (points.isEmpty() || size == 0) return out
        var index = 0
        for (i in 0 until size) {
            val framesAfterHead = i - headFrames
            if (framesAfterHead < 0) continue
            val tick = (framesAfterHead * SongScore.SECONDS_PER_FRAME / secondsPerTick).roundToInt()
            if (tick <= points.first().first) {
                out[i] = points.first().second.toFloat()
                continue
            }
            if (tick >= points.last().first) {
                out[i] = points.last().second.toFloat()
                continue
            }
            while (index + 1 < points.size && points[index + 1].first <= tick) index++
            val a = points[index]
            val b = points.getOrNull(index + 1) ?: a
            val span = (b.first - a.first).coerceAtLeast(1)
            val ratio = (tick - a.first).toDouble() / span
            out[i] = (a.second + (b.second - a.second) * ratio).toFloat()
        }
        return out
    }

    /**
     * 渲染结果的波形峰值（0..1），给卷帘底部画一条「唱到哪儿」的参照。
     *
     * [buckets] 是想要的点数；文件小于 44 字节或不是 16bit PCM 时返回空数组。
     */
    fun peaks(file: File, buckets: Int = 96): FloatArray {
        if (buckets <= 0 || !file.isFile) return FloatArray(0)
        return runCatching {
            val bytes = file.readBytes()
            val range = dataRange(bytes) ?: return FloatArray(0)
            val samples = (range.last - range.first + 1) / 2
            if (samples <= 0) return FloatArray(0)
            val per = (samples / buckets).coerceAtLeast(1)
            FloatArray(buckets) { bucket ->
                var peak = 0
                val start = range.first + bucket * per * 2
                var i = start
                val end = minOf(range.last, start + per * 2 - 1)
                while (i + 1 <= end) {
                    val v = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt()
                    val abs = if (v == Short.MIN_VALUE.toInt()) 32768 else Math.abs(v)
                    if (abs > peak) peak = abs
                    i += 2
                }
                (peak / 32768f).coerceIn(0f, 1f)
            }
        }.getOrDefault(FloatArray(0))
    }

    // ------------------------------------------------------------------
    // WAV 头 / data 段
    // ------------------------------------------------------------------

    private fun dataRange(wav: ByteArray): IntRange? {
        var pos = 12
        while (pos + 8 <= wav.size) {
            val id = String(wav, pos, 4, Charsets.US_ASCII)
            val size = readIntLe(wav, pos + 4)
            if (id == "data") {
                val start = pos + 8
                val end = (start + size).coerceAtMost(wav.size)
                return start until end
            }
            pos += 8 + size + (size and 1)
        }
        return null
    }

    private fun header(dataBytes: Int, stereo: Boolean): ByteArray {
        val channels = if (stereo) 2 else 1
        val out = ByteArray(44)
        putAscii(out, 0, "RIFF"); putInt(out, 4, 36 + dataBytes)
        putAscii(out, 8, "WAVE"); putAscii(out, 12, "fmt "); putInt(out, 16, 16)
        putShort(out, 20, 1); putShort(out, 22, channels)
        putInt(out, 24, 24000); putInt(out, 28, 24000 * 2 * channels)
        putShort(out, 32, 2 * channels); putShort(out, 34, 16)
        putAscii(out, 36, "data"); putInt(out, 40, dataBytes)
        return out
    }

    private fun putAscii(target: ByteArray, offset: Int, text: String) {
        text.toByteArray(Charsets.US_ASCII).copyInto(target, offset)
    }

    private fun putInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun putShort(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun intLe(value: Int): ByteArray = ByteArray(4).also { putInt(it, 0, value) }

    private fun readIntLe(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or
            ((source[offset + 1].toInt() and 0xFF) shl 8) or
            ((source[offset + 2].toInt() and 0xFF) shl 16) or
            ((source[offset + 3].toInt() and 0xFF) shl 24)
}
