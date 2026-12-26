package com.styisme.voicevoxport

/**
 * TTS 输出的裸 PCM / WAV 互转（0.48.0）。
 *
 * 背景：core 0.17.2 的 `streamingSynthesis` 吐的是**裸 PCM**（16 bit、单声道、24 kHz），
 * 而缓存、导出、回退路径都按 WAV（带 44 字节 RIFF 头）存。两边要能自由换，
 * 所以把「补头」和「剥头」抽成这组纯函数，单测直接覆盖，不用起 native。
 */
object TtsPcm {

    /** 合成与推流统一用的采样率（`AudioQuery.outputSamplingRate`）。 */
    const val SAMPLE_RATE = 24000

    /** 单声道 16 bit：一帧 2 字节。 */
    const val FRAME_BYTES = 2

    /** 裸 PCM → 44 字节 RIFF/WAVE（PCM16 单声道）。 */
    fun wrapWav(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val out = ByteArray(44 + pcm.size)
        fun ascii(at: Int, s: String) {
            for (i in s.indices) out[at + i] = s[i].code.toByte()
        }
        fun int(at: Int, v: Int) {
            out[at] = v.toByte()
            out[at + 1] = (v shr 8).toByte()
            out[at + 2] = (v shr 16).toByte()
            out[at + 3] = (v shr 24).toByte()
        }
        fun short(at: Int, v: Int) {
            out[at] = v.toByte()
            out[at + 1] = (v shr 8).toByte()
        }
        ascii(0, "RIFF")
        int(4, 36 + pcm.size)
        ascii(8, "WAVE")
        ascii(12, "fmt ")
        int(16, 16)
        short(20, 1)                       // PCM
        short(22, 1)                       // 单声道
        int(24, sampleRate)
        int(28, sampleRate * FRAME_BYTES)  // byteRate
        short(32, FRAME_BYTES)             // blockAlign
        short(34, 16)                      // bitsPerSample
        ascii(36, "data")
        int(40, pcm.size)
        pcm.copyInto(out, 44)
        return out
    }

    /**
     * WAV → 裸 PCM（只取 `data` 段，忽略 `fmt `/`LIST` 等其它块）。
     * 不是 RIFF/WAVE 或找不到 `data` 时返回 null。
     */
    fun dataOf(wav: ByteArray): ByteArray? {
        if (wav.size < 44) return null
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var offset = 12
        while (offset + 8 <= wav.size) {
            val id = String(wav, offset, 4, Charsets.US_ASCII)
            val size = (wav[offset + 4].toInt() and 0xFF) or
                ((wav[offset + 5].toInt() and 0xFF) shl 8) or
                ((wav[offset + 6].toInt() and 0xFF) shl 16) or
                ((wav[offset + 7].toInt() and 0xFF) shl 24)
            if (id == "data") {
                val body = offset + 8
                val len = if (size <= 0 || body + size > wav.size) wav.size - body else size
                return wav.copyOfRange(body, body + len)
            }
            if (size <= 0) break
            offset += 8 + size + (size and 1) // 块按偶数字节对齐
        }
        return null
    }

    /** 单声道 16 bit 的字节数 → 帧数（`rangeStart` 用的是帧）。 */
    fun framesOf(bytes: Int): Int = bytes / FRAME_BYTES

    /** 毫秒 → 该采样率下的字节数，测试与日志算时长用。 */
    fun bytesOfMillis(millis: Int, sampleRate: Int = SAMPLE_RATE): Int =
        sampleRate * millis / 1000 * FRAME_BYTES
}
