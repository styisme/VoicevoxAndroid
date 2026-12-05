package com.styisme.voicevoxport

import java.io.ByteArrayOutputStream

/**
 * WAV 拼接：自动断句时逐句合成会得到多段 WAV，这里把它们拼成一段。
 *
 * VOICEVOX 每次输出都是 16bit PCM；采样率与声道数从每段自己的 `fmt ` 块读，
 * 不一致就拒绝拼接（而不是静默产出噪声）——目前引擎恒定 24kHz 单声道，
 * 但换音源 / 改 `outputSamplingRate` 之后这条检查能立刻暴露问题。
 */
object WavMux {

    private class Info(val sampleRate: Int, val channels: Int, val dataOffset: Int, val dataSize: Int)

    fun concat(parts: List<ByteArray>): ByteArray {
        require(parts.isNotEmpty()) { "no audio parts" }
        val infos = parts.map { parse(it) ?: error("bad wav part") }
        val rate = infos.first().sampleRate
        val channels = infos.first().channels
        infos.forEachIndexed { index, info ->
            require(info.sampleRate == rate && info.channels == channels) {
                "part $index differs: ${info.sampleRate}Hz/${info.channels}ch vs ${rate}Hz/${channels}ch"
            }
        }
        val total = infos.sumOf { it.dataSize }
        val out = ByteArrayOutputStream(total + 44)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32(total + 36))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(le32(16))
        out.write(le16(1))                       // PCM
        out.write(le16(channels))
        out.write(le32(rate))
        out.write(le32(rate * channels * 2))     // byte rate
        out.write(le16(channels * 2))            // block align
        out.write(le16(16))                      // bits per sample
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(le32(total))
        parts.forEachIndexed { index, part ->
            val info = infos[index]
            out.write(part, info.dataOffset, info.dataSize)
        }
        return out.toByteArray()
    }

    /** 时长（毫秒），按 16bit 采样算。 */
    fun durationMs(wav: ByteArray): Long {
        val info = parse(wav) ?: return 0
        val bytesPerSecond = info.sampleRate.toLong() * info.channels * 2
        if (bytesPerSecond <= 0) return 0
        return info.dataSize * 1000L / bytesPerSecond
    }

    private fun parse(wav: ByteArray): Info? {
        if (wav.size < 44) return null
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var offset = 12
        var sampleRate = 0
        var channels = 0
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
                    return Info(sampleRate, channels.coerceAtLeast(1), body, size2)
                }
            }
            if (size <= 0) break
            offset = body + size + (size and 1)
        }
        return null
    }

    private fun le32(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )

    private fun le16(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
    )

    private fun readInt(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)

    private fun readShort(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
}