package com.styisme.voicevoxport

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper

/**
 * 极简 WAV(RIFF/PCM) 播放器。
 * VOICEVOX 输出固定是 16bit PCM，但采样率可能是 24k/44.1k…，所以从 fmt 块里读，不写死。
 */
object WavPlayer {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var current: AudioTrack? = null

    fun play(wav: ByteArray) {
        val info = parse(wav) ?: error("WAV ヘッダを解析できません")
        stop()

        val channelMask =
            if (info.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(info.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        require(minBuf > 0) { "AudioTrack が初期化できません (sr=${info.sampleRate})" }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(info.sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, info.dataSize.coerceAtMost(minBuf * 8)))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(wav, info.dataOffset, info.dataSize)
        track.play()
        current = track

        val durationMs = 1000L * info.dataSize /
            (info.sampleRate.toLong() * info.channels * 2).coerceAtLeast(1)
        main.postDelayed({
            if (current === track) {
                runCatching { track.stop() }
                runCatching { track.release() }
                current = null
            }
        }, durationMs + 150)
    }

    fun stop() {
        current?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        current = null
    }

    private data class WavInfo(
        val sampleRate: Int,
        val channels: Int,
        val dataOffset: Int,
        val dataSize: Int,
    )

    private fun parse(wav: ByteArray): WavInfo? {
        if (wav.size < 44) return null
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null

        var offset = 12
        var sampleRate = 24000
        var channels = 1
        while (offset + 8 <= wav.size) {
            val id = String(wav, offset, 4, Charsets.US_ASCII)
            val size = readInt(wav, offset + 4)
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    channels = readShort(wav, body + 2)
                    sampleRate = readInt(wav, body + 4)
                }
                "data" -> {
                    val size2 = if (size <= 0 || body + size > wav.size) wav.size - body else size
                    return WavInfo(sampleRate, channels, body, size2)
                }
            }
            if (size <= 0) break
            offset = body + size + (size and 1)
        }
        return null
    }

    private fun readInt(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)

    private fun readShort(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
}