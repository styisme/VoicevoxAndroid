package com.styisme.voicevoxport

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * 音频导入（0.16.0）：把任意音频文件解码成「24kHz / 单声道 / 16bit」的 WAV 缓存。
 *
 * 为什么统一成 24k 单声道：引擎输出就是这个格式，混音时所有轨必须同采样率，
 * 统一在导入阶段转换，混音循环里就只剩加减乘。
 *
 * 解码走系统 `MediaExtractor` + `MediaCodec`（AAC/MP3/FLAC/OGG/WAV 都能吃），
 * 重采样是**流式线性插值**，O(1) 内存——不然 10 分钟的立体声要一百多 MB 的 float 数组。
 */
object AudioImporter {

    private const val TARGET_RATE = 24000
    private const val PEAK_BUCKETS = 512

    data class Result(val seconds: Double, val peaks: FloatArray, val samples: Int)

    fun decode(context: Context, uri: Uri, outFile: File): Result {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        try {
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(i)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = candidate
                    break
                }
            }
            requireNotNull(format) { "no audio track in this file" }
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            outFile.parentFile?.mkdirs()
            val writer = WavMonoWriter(outFile)
            val resampler = LinearResampler(sampleRate.toDouble() / TARGET_RATE, writer)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var channelCursor = 0
            var mix = 0f

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val buffer = codec.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIndex >= 0 -> {
                            val buffer = codec.getOutputBuffer(outIndex)
                            if (buffer != null) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                val shorts = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                while (shorts.hasRemaining()) {
                                    // 编码器的输出都是 16bit PCM，按帧把多声道平均成单声道
                                    mix += shorts.get() / 32768.0f
                                    channelCursor++
                                    if (channelCursor >= channels) {
                                        resampler.feed(mix / channels)
                                        mix = 0f
                                        channelCursor = 0
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            val samples = writer.finish()
            val peaks = peaksOf(outFile, samples)
            return Result(samples / TARGET_RATE.toDouble(), peaks, samples)
        } finally {
            extractor.release()
        }
    }

    /** 512 个桶的峰值（取绝对值最大值），只给卷帘画波形用，不用精确。 */
    private fun peaksOf(file: File, samples: Int): FloatArray {
        if (samples <= 0) return FloatArray(0)
        val peaks = FloatArray(PEAK_BUCKETS)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(44)
            val buffer = ByteArray(8192)
            var index = 0
            while (index < samples) {
                val read = raf.read(buffer)
                if (read <= 0) break
                var i = 0
                while (i + 1 < read && index < samples) {
                    val value = (((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)) / 32768.0f)
                    val bucket = ((index.toLong() * PEAK_BUCKETS) / samples).toInt().coerceIn(0, PEAK_BUCKETS - 1)
                    peaks[bucket] = max(peaks[bucket], abs(value))
                    index++
                    i += 2
                }
            }
        }
        return peaks
    }

    /** 流式线性插值：每来一个输入样本，可能吐出 0~N 个输出样本。 */
    private class LinearResampler(private val ratio: Double, private val writer: WavMonoWriter) {
        private var index = 0L
        private var previous = 0f
        private var nextOutput = 0.0

        fun feed(sample: Float) {
            if (index > 0) {
                while (nextOutput <= index.toDouble()) {
                    val fraction = (nextOutput - (index - 1).toDouble()).toFloat()
                    writer.write(previous + (sample - previous) * fraction)
                    nextOutput += ratio
                }
            }
            previous = sample
            index++
        }
    }

    /** 先写 44 字节头占位，结束时回填长度（和 SongRenderer 里同一套写法）。 */
    private class WavMonoWriter(private val file: File) {
        private val raf = RandomAccessFile(file, "rw")
        private var samples = 0

        init {
            raf.setLength(0)
            raf.write(ByteArray(44))
        }

        fun write(sample: Float) {
            val value = (sample.coerceIn(-1f, 1f) * 32767f).toInt()
            raf.write(value and 0xFF)
            raf.write((value shr 8) and 0xFF)
            samples++
        }

        fun finish(): Int {
            raf.seek(4); raf.write(intLe(36 + samples * 2))
            raf.seek(40); raf.write(intLe(samples * 2))
            // 头部其余字段固定
            raf.seek(0)
            val header = headerBytes(samples * 2)
            raf.write(header)
            raf.close()
            return samples
        }
    }

    private fun headerBytes(dataBytes: Int): ByteArray {
        val out = ByteArray(44)
        putAscii(out, 0, "RIFF"); putInt(out, 4, 36 + dataBytes)
        putAscii(out, 8, "WAVE"); putAscii(out, 12, "fmt "); putInt(out, 16, 16)
        putShort(out, 20, 1); putShort(out, 22, 1)
        putInt(out, 24, TARGET_RATE); putInt(out, 28, TARGET_RATE * 2)
        putShort(out, 32, 2); putShort(out, 34, 16)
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
}
