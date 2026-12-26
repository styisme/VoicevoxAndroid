package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.48.0 流式朗读的格式层：core 吐裸 PCM，缓存/导出吃 WAV，两个方向都不能错位。
 * 这些都是纯字节运算，不需要 native，直接单测钉住。
 */
class TtsPcmTest {

    private fun intLE(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)

    private fun shortLE(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

    @Test
    fun `wrapWav 写出标准 PCM16 单声道头`() {
        val pcm = ByteArray(480) { (it % 256).toByte() }
        val wav = TtsPcm.wrapWav(pcm)

        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        assertEquals(44 + pcm.size - 8, intLE(wav, 4)) // RIFF 块长度
        assertEquals(16, intLE(wav, 16))               // fmt 块长度
        assertEquals(1, shortLE(wav, 20))              // PCM
        assertEquals(1, shortLE(wav, 22))              // 单声道
        assertEquals(24000, intLE(wav, 24))            // 采样率
        assertEquals(48000, intLE(wav, 28))            // byteRate = 采样率 × 2
        assertEquals(2, shortLE(wav, 32))              // blockAlign
        assertEquals(16, shortLE(wav, 34))             // bits
        assertEquals(pcm.size, intLE(wav, 40))         // data 长度
    }

    @Test
    fun `wrapWav 与 dataOf 往返不丢字节`() {
        val pcm = ByteArray(1001 * 2) { (it * 7 % 251).toByte() }
        val back = TtsPcm.dataOf(TtsPcm.wrapWav(pcm))
        assertTrue(pcm.contentEquals(back!!))
    }

    @Test
    fun `dataOf 能跳过 LIST 块并对齐奇数字节`() {
        // RIFF/WAVE + fmt + 奇数长度的 LIST（要补 1 字节对齐）+ data
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6)
        val list = byteArrayOf(9, 9, 9) // 奇数长度 3
        val out = java.io.ByteArrayOutputStream()
        fun ascii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun i32(v: Int) = out.write(
            byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()),
        )
        fun i16(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))

        ascii("RIFF"); i32(0); ascii("WAVE")
        ascii("fmt "); i32(16); i16(1); i16(1); i32(24000); i32(48000); i16(2); i16(16)
        ascii("LIST"); i32(list.size); out.write(list); out.write(0) // 补齐
        ascii("data"); i32(pcm.size); out.write(pcm)

        assertTrue(pcm.contentEquals(TtsPcm.dataOf(out.toByteArray())!!))
    }

    @Test
    fun `dataOf 对非 RIFF 与过短输入返回 null`() {
        assertNull(TtsPcm.dataOf(ByteArray(10)))
        assertNull(TtsPcm.dataOf(ByteArray(64)))          // 全 0，不是 RIFF
        val fake = ByteArray(64).also { it[0] = 'R'.code.toByte() } // 头不对
        assertNull(TtsPcm.dataOf(fake))
    }

    @Test
    fun `帧数与毫秒换算按单声道 16bit`() {
        assertEquals(240, TtsPcm.framesOf(480))
        // 1 秒 = 24000 帧 = 48000 字节
        assertEquals(48000, TtsPcm.bytesOfMillis(1000))
        assertEquals(4800, TtsPcm.bytesOfMillis(100))
        assertEquals(0, TtsPcm.bytesOfMillis(0))
    }
}
