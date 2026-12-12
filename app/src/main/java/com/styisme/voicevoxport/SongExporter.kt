package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * 唱歌导出（0.27.0 完全重写）。
 *
 * ## 为什么重写
 *
 * 旧实现是「先把每条轨整轨渲染成一个临时 WAV，再回头读这些文件混成一首立体声」。
 * 它在真机上导出到一半会闪退，而且**必然**会闪退，跟机型关系不大：
 *
 * `SongScore.chunks()` 切段时只把音符时长相加来算帧预算，完全不计音符之间的休止。
 * 一首正常的歌（有前奏、有间奏、句子之间有空拍）到某个位置就会切出一个
 * 「音符不算多、谱面却长达几分钟」的段；`toEngineScore()` 把空拍补成休止，
 * 这个段的帧数轻松上万，而 `frameSynthesis` 的注意力是 O(n²)——
 * 原生层申请不到内存就直接 abort 整个进程。Java 层抓不到，用户只看到「导出到一半闪退」。
 * 播放不闪退，是因为播放走的是 `SongProject.windows()`：那个按**真实时间**切窗，窗口绝不会超标。
 *
 * ## 现在的做法
 *
 * 1. 用播放那条已经验证过的 `windows()` 切窗口（默认 512 帧 ≈ 5.5 秒），
 *    单次原生分配只有几 MB，注意力也不会爆；
 * 2. 每个窗口「渲染 → 混音 → 直接喂给编码器」，不再产生整轨临时文件，
 *    峰值内存是一块 4096 采样，磁盘只多一份最终产物；
 * 3. 某一窗合成失败只丢那一窗（留静音）并记进 [Result.failed]，不会让整次导出作废；
 * 4. 每个窗口都写一行**落盘**日志（`diag/export.log`）。真要是原生 abort，
 *    下一次启动还能看到「死在第几窗、多少帧、多少音符」——这正是旧实现最缺的东西。
 */
object SongExporter {

    /** 导出的窗口大小。512 帧 = 131072 采样 ≈ 5.46 秒。 */
    const val WINDOW_FRAMES = 512

    const val SAMPLE_RATE = 24000

    /** 每帧的采样数（引擎固定 256 @24kHz）。 */
    private const val SAMPLES_PER_FRAME = 256

    enum class Format(val extension: String, val mime: String) {
        WAV("wav", "audio/wav"),
        MP3("mp3", "audio/mpeg"),
    }

    data class Result(
        val format: Format,
        /** 实际写出的窗口数。 */
        val windows: Int,
        /** 合成失败、用静音顶上的窗口数。 */
        val failedWindows: Int,
        /** 每声道采样数。 */
        val samples: Int,
        /** 产物字节数。 */
        val bytes: Long,
        val millis: Long,
    ) {
        val seconds: Double get() = samples.toDouble() / SAMPLE_RATE
    }

    /** 用户点「取消导出」时抛出，调用方据此删掉半成品并给一句「已取消」。 */
    class CancelledException : Exception("export cancelled")

    fun export(
        engine: VoicevoxEngine,
        project: SongProject,
        teacherStyleId: Int,
        target: File,
        format: Format,
        workDir: File,
        windowFrames: Int = WINDOW_FRAMES,
        cache: RenderCache? = null,
        onPitch: ((FrameAudioQuery, SongChunk) -> Unit)? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        trace: (String) -> Unit = {},
    ): Result {
        val audible = project.audibleTracks()
        require(audible.isNotEmpty()) { "all tracks are muted" }
        require(audible.any { !it.isAudio }) { "no singing track to sing" }

        val windows = project.windows(windowFrames)
        require(windows.isNotEmpty()) { "empty song" }

        target.parentFile?.mkdirs()
        workDir.mkdirs()
        val started = System.currentTimeMillis()
        var failed = 0
        var samples = 0

        trace(
            "export ${format.name} start windows=${windows.size} windowFrames=$windowFrames " +
                "tracks=${audible.size} notes=${audible.sumOf { if (it.isAudio) 0 else it.score.notes.size }} " +
                "heap=${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576}MB",
        )

        val sink: PcmSink = when (format) {
            Format.WAV -> WavSink(target)
            Format.MP3 -> Mp3Sink(target)
        }

        try {
            windows.forEachIndexed { index, window ->
                if (isCancelled()) throw CancelledException()
                val length = project.framesBetween(window.start, window.end) * SAMPLES_PER_FRAME
                if (length <= 0) return@forEachIndexed

                val windowStarted = System.currentTimeMillis()
                val sources = ArrayList<SongRenderer.Source>()
                var notes = 0
                try {
                    audible.forEach { track ->
                        if (track.isAudio) {
                            val file = track.audioPath?.let(::File) ?: return@forEach
                            if (!file.isFile) return@forEach
                            val total = SongRenderer.samplesOf(file)
                            // 0.46.0/0.47.0：起点偏移 + 裁头 + 块时长都参与，超出块尾就截断
                            val clipStart = SongTrack.ticksToSeconds(track.audioOffsetTicks, project.tempo, project.tpq)
                            val trim = SongTrack.ticksToSeconds(track.audioTrimTicks, project.tempo, project.tpq)
                            val playTicks = track.audioPlayTicks(project.tempo, project.tpq)
                            if (playTicks <= 0) return@forEach
                            val delta = window.start * (60.0 / project.tempo / project.tpq) - clipStart
                            val delay = if (delta < 0) Math.round(-delta * SAMPLE_RATE).toInt() else 0
                            val consumed = if (delta > 0) Math.round(delta * SAMPLE_RATE).toInt() else 0
                            val playSamples = Math.round(
                                SongTrack.ticksToSeconds(playTicks, project.tempo, project.tpq) * SAMPLE_RATE,
                            ).toInt()
                            if (consumed >= playSamples) return@forEach
                            val offset = Math.round(trim * SAMPLE_RATE).toInt() + consumed
                            if (delay >= length || offset >= total) return@forEach
                            val count = minOf(total - offset, length - delay, playSamples - consumed)
                            if (count <= 0) return@forEach
                            sources += SongRenderer.openSource(
                                file, offset, count, track.gainDb, track.pan / 100.0, delay,
                            )
                        } else {
                            val slice = track.score.windowSlice(window.start, window.end)
                            if (slice.notes.isEmpty()) return@forEach
                            notes += slice.notes.size
                            val singer = track.singerStyleId.takeIf { it > 0 }
                                ?: audible.firstOrNull { it.singerStyleId > 0 }?.singerStyleId
                                ?: return@forEach
                            val file = File(workDir, "w$index-${track.id}.wav")
                            val rendered = runCatching {
                                SongRenderer.render(
                                    engine = engine,
                                    score = slice,
                                    singerStyleId = singer,
                                    teacherStyleId = teacherStyleId,
                                    outFile = file,
                                    maxFrames = windowFrames,
                                    onPitch = onPitch,
                                    cache = cache,
                                )
                            }
                            rendered.onFailure { error ->
                                failed++
                                LogStore.error("export", error)
                                trace("window $index/${windows.size} track='${track.name}' FAILED: ${error.message}")
                                file.delete()
                            }
                            if (rendered.isSuccess) {
                                val count = rendered.getOrDefault(0)
                                if (count > 0) {
                                    sources += SongRenderer.openSource(file, 0, count, track.gainDb, track.pan / 100.0)
                                }
                            }
                        }
                    }

                    // 这一窗谁都合成失败时，也要吐出等长的静音，否则后面的窗口整体提前。
                    SongRenderer.mixTo(sources, length) { pcm, count -> sink.write(pcm, count) }
                    samples += length
                } finally {
                    sources.forEach { it.close() }
                    // 本窗临时文件用完就删：全程磁盘上只有最终产物在长。
                    workDir.listFiles { file -> file.name.startsWith("w$index-") }?.forEach { it.delete() }
                }

                onProgress(index + 1, windows.size)
                trace(
                    "window $index/${windows.size} ticks=${window.start}..${window.end} " +
                        "frames=${length / SAMPLES_PER_FRAME} notes=$notes sources=${sources.size} " +
                        "${System.currentTimeMillis() - windowStarted}ms " +
                        "heap=${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576}MB",
                )
            }
        } catch (error: Throwable) {
            runCatching { sink.close() }
            if (error !is CancelledException) trace("export FAILED: ${error.javaClass.simpleName} ${error.message}")
            throw error
        }

        sink.close()
        val millis = System.currentTimeMillis() - started
        trace(
            "export ${format.name} done windows=${windows.size} failed=$failed " +
                "samples=$samples bytes=${sink.bytes} ${millis}ms",
        )
        return Result(format, windows.size, failed, samples, sink.bytes, millis)
    }

    // ------------------------------------------------------------------
    // 输出
    // ------------------------------------------------------------------

    /** 收 PCM 的地方：WAV 直接落盘并回填头，MP3 走 LAME。 */
    internal interface PcmSink : Closeable {
        val bytes: Long

        /** [pcm] 是交织 16bit LE 立体声；[samples] 是每声道采样数。 */
        fun write(pcm: ByteArray, samples: Int)

        override fun close()
    }

    internal class WavSink(file: File) : PcmSink {
        private val raf = RandomAccessFile(file, "rw").apply {
            setLength(0)
            write(SongRenderer.wavHeader(0))
        }
        private var dataBytes = 0L

        override val bytes: Long get() = dataBytes

        override fun write(pcm: ByteArray, samples: Int) {
            val size = samples * 4
            raf.write(pcm, 0, size)
            dataBytes += size
            check(dataBytes <= Int.MAX_VALUE - 36L) { "WAV 超过 2 GB" }
        }

        override fun close() {
            runCatching {
                raf.seek(4)
                raf.write(SongRenderer.intLeBytes((36 + dataBytes).toInt()))
                raf.seek(40)
                raf.write(SongRenderer.intLeBytes(dataBytes.toInt()))
            }
            runCatching { raf.close() }
        }
    }

    internal class Mp3Sink(file: File) : PcmSink {
        private val stream = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
        private val encoder = Mp3Writer(stream, SAMPLE_RATE, 128)

        override val bytes: Long get() = encoder.bytes

        override fun write(pcm: ByteArray, samples: Int) = encoder.write(pcm, samples)

        override fun close() = encoder.close()
    }
}
