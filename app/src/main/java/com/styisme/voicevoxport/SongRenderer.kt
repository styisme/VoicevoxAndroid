package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import jp.hiroshiba.voicevoxcore.Score
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 渲染器（0.14.0 起；0.16.0 多轨混音；0.17.0 边渲染边播；0.27.0 导出改流式）。
 *
 * 四种用法：
 * 1. [render]：单条歌唱轨 → 24k 单声道 WAV（按帧预算切段，避免 O(n²) 注意力爆内存）；
 * 2. [renderSegments]：按「全轨静默点」切时间窗，一窗一窗渲染并回调，播放器第一窗就能开声；
 * 3. [mixTo]：把若干 [Source] 混成 24k 立体声 PCM，一块一块交给调用方（导出喂编码器用）；
 * 4. [applyPitch] / [applyVolume]：把调音、颤音、力度作用到引擎的逐帧查询上。
 *
 * 帧预算的依据：`frameSynthesis` 的注意力是 O(n²)，36000 帧时 ORT 要 11 GB 直接失败；
 * 2048 帧（≈21.9s）约 35 MB；4096 帧（≈43.7s）要约 140 MB，低内存机导出多轨时容易失败，所以默认取 2048。
 * 导出走 [SongExporter]，窗口更小（512 帧 ≈ 5.5s），单次原生分配只有几 MB。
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
                // 纯休止段（长间奏被 chunks() 按预算切开的那部分）：没有音符，不进引擎，
                // 直接写等长 16bit 静音。让引擎去「唱一段很长很长的休止」正是旧实现闪退的原因。
                if (chunk.score.notes.isEmpty()) {
                    // 长度按「绝对时间」算，再减掉已经写出去的帧数：逐段 round 会让每段都丢半帧，
                    // 十几段下来整首会短几十毫秒。这样每个「写完的位置」都对齐到时间轴。
                    val absoluteFrames = Math.round(
                        chunk.endTick * score.secondsOf(1) / SongScore.SECONDS_PER_FRAME,
                    ).toInt()
                    val frames = (absoluteFrames - dataBytes / 512).coerceAtLeast(0)
                    val silent = frames * 256 * 2
                    writeZeros(raf, silent)
                    dataBytes += silent
                    onProgress(Progress(index + 1, chunks.size, dataBytes / 2))
                    return@forEachIndexed
                }
                // 缓存键覆盖这一段的所有输入：改音符、改调音、换歌手都会换成新键
                val key = cache?.key(
                    RenderCache.material(score.tempo, score.tpq, singerStyleId, teacherStyleId, chunk.score),
                )
                val cached = key?.let { cache.get(it) }
                val wav: ByteArray = cached ?: run {
                    try {
                        val engineScore: Score = chunk.score.toEngineScore()
                        val query = engine.createSingFrameQuery(engineScore, teacherStyleId)
                        // 0.45.0：先把逐音素的辅音/元音长度改掉（会重建 f0/volume 数组），
                        // 再叠加调音曲线——顺序反了的话曲线会留在旧帧号上，拉长的音会跑调。
                        SongPhonemes.apply(query, chunk.score)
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
                    // 0.46.0/0.47.0：音频块有起点、裁头与时长；窗口可能落在它前面（跳过）、
                    // 跨过起点（补静音），或超出它的尾巴（截到块尾）。
                    val clipStart = SongTrack.ticksToSeconds(track.audioOffsetTicks, project.tempo, project.tpq)
                    val trim = SongTrack.ticksToSeconds(track.audioTrimTicks, project.tempo, project.tpq)
                    val playTicks = track.audioPlayTicks(project.tempo, project.tpq)
                    if (playTicks <= 0) return@forEach
                    val delta = secondsOf(window.start, project) - clipStart
                    val delay = if (delta < 0) Math.round(-delta * 24000.0).toInt() else 0
                    val consumed = if (delta > 0) Math.round(delta * 24000.0).toInt() else 0
                    val playSamples = Math.round(SongTrack.ticksToSeconds(playTicks, project.tempo, project.tpq) * 24000.0).toInt()
                    if (consumed >= playSamples) return@forEach
                    val offset = Math.round(trim * 24000.0).toInt() + consumed
                    if (offset >= fileSamples) return@forEach
                    val length = project.framesBetween(window.start, window.end) * 256
                    if (delay >= length) return@forEach
                    val count = minOf(fileSamples - offset, length - delay, playSamples - consumed)
                    if (count <= 0) return@forEach
                    sources.add(Source(file, offset, count, track.gainLinear(), track.pan / 100.0, delay))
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

    /** 写 [bytes] 个 0（16bit 静音），分块写避免一次开大数组。 */
    private fun writeZeros(raf: RandomAccessFile, bytes: Int) {
        val block = ByteArray(64 * 1024)
        var left = bytes
        while (left > 0) {
            val count = minOf(left, block.size)
            raf.write(block, 0, count)
            left -= count
        }
    }

    private fun secondsOf(tick: Int, project: SongProject): Double =
        tick * (60.0 / project.tempo / project.tpq)

    // ------------------------------------------------------------------
    // 混音
    // ------------------------------------------------------------------

    /**
     * 一条混音输入：一个 24k 单声道 WAV + 起点偏移 + 可用采样数 + gain/pan。
     *
     * 导出（0.27.0）也用它，所以从 private 放出来；[close] 必须显式调，别靠 GC。
     */
    class Source internal constructor(
        val file: File,
        val offset: Int,
        val samples: Int,
        val gain: Double,
        pan: Double,
        /** 在本窗里延后多少采样再开始出声（0.46.0，音频块起点不在窗首时用）。 */
        val delay: Int = 0,
    ) {
        val raf = RandomAccessFile(file, "r")
        val leftGain: Double = if (pan <= 0.0) 1.0 else 1.0 - pan
        val rightGain: Double = if (pan >= 0.0) 1.0 else 1.0 + pan

        fun close() = runCatching { raf.close() }
    }

    /** 打开一条 24k 单声道 WAV 作为混音输入（[offset]/[samples] 是采样数，不是字节）。 */
    fun openSource(
        file: File,
        offset: Int,
        samples: Int,
        gainDb: Double,
        pan: Double,
        delay: Int = 0,
    ): Source =
        Source(file, offset, samples, Math.pow(10.0, gainDb / 20.0), pan.coerceIn(-1.0, 1.0), delay)

    /** 一个 24k 单声道 WAV 里的采样数；文件不存在或不足一个头时返回 0。 */
    fun samplesOf(file: File): Int =
        if (!file.isFile) 0 else ((file.length() - 44) / 2).toInt().coerceAtLeast(0)



    /** 读每条源（从 [Source.offset] 起），按 gain/pan 叠加成 24k 立体声。 */
    private fun mix(sources: List<Source>, length: Int, outFile: File) {
        outFile.parentFile?.mkdirs()
        RandomAccessFile(outFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(header(length * 4, true))
            mixTo(sources, length) { pcm, count -> raf.write(pcm, 0, count * 4) }
            raf.seek(4)
            raf.write(intLe(36 + length * 4))
            raf.seek(40)
            raf.write(intLe(length * 4))
        }
    }

    /**
     * 逐块混音，交织成 16bit LE 立体声 PCM 后交给 [consume]（`count` = 每声道采样数）。
     *
     * 导出（0.27.0）直接用它把音频喂给 WAV/MP3 编码器：不再先落一个整轨临时文件、
     * 再回头读一遍，峰值内存只有一块 4096 采样。
     */
    fun mixTo(sources: List<Source>, length: Int, consume: (ByteArray, Int) -> Unit) {
        val block = 4096
        val left = FloatArray(block)
        val right = FloatArray(block)
        val buffer = ByteArray(block * 2)
        // 一整块先拼好再一次性吐出：以前每个采样点调 4 次 RandomAccessFile.write(int)，
        // 3 分钟立体声就是 3000 万次系统调用，导出要等好几分钟，看起来像卡死。
        val packed = ByteArray(block * 4)
        var position = 0
        while (position < length) {
            val count = minOf(block, length - position)
            left.fill(0f, 0, count)
            right.fill(0f, 0, count)
            sources.forEach { source ->
                // 0.46.0：delay 表示这块里前多少个采样还是静音，源要从第 0 采样开始读
                val startIndex = (source.delay - position).coerceAtLeast(0)
                val local = (position - source.delay).coerceAtLeast(0)
                if (local >= source.samples || startIndex >= count) return@forEach
                val available = minOf(count - startIndex, source.samples - local)
                if (available <= 0) return@forEach
                source.raf.seek(44L + (source.offset + local) * 2L)
                val read = source.raf.read(buffer, 0, available * 2)
                if (read <= 0) return@forEach
                var i = 0
                var sampleIndex = startIndex
                val endIndex = startIndex + available
                while (i + 1 < read && sampleIndex < endIndex) {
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
            consume(packed, count)
            position += count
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
            // 夹一次再交给原生：曲线里出现 NaN/Inf（旧草稿、手工改坏的 JSON）或离谱倍率时，
            // 解码器会直接 abort 整个进程（闪退），而这里本来只是一次「调音」。
            val hz = f0[i] * 2.0.pow(semitone.coerceIn(-24f, 24f) / 12.0)
            f0[i] = if (hz.isFinite() && hz in 40.0..2000.0) hz.toFloat() else 0f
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
            // 同上：NaN/负数/几十倍的增益会让原生侧拿到非法查询，夹到 0..4 倍。
            val scaled = if (gain.isFinite()) volume[i] * gain.coerceIn(0f, 4f) else volume[i]
            volume[i] = scaled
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

    /**
     * 44 字节 RIFF 头（24 kHz / 16bit）。导出时先写一份 [dataBytes] = 0 的占位头，
     * 声音全写完再回填长度——不这么做就得先把整首歌攒在内存里。
     */
    fun wavHeader(dataBytes: Int, stereo: Boolean = true): ByteArray = header(dataBytes, stereo)

    /** 小端 4 字节，回填 RIFF/data 长度用。 */
    fun intLeBytes(value: Int): ByteArray = intLe(value)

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
