package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * 导出链路（0.27.0）。
 *
 * 这里只测「纯 Java 的那部分」：WAV 头回填、混音增益/声像、MP3 编码器。
 * 真正的合成要引擎，跑不了 JVM 单测；但让导出闪退的根因（分段帧预算不计休止）
 * 是纯逻辑，见 [ChunkTimelineTest]。
 */
class ExportTest {

    private fun tempWav(samples: ShortArray): File {
        val file = File.createTempFile("mix", ".wav")
        file.deleteOnExit()
        val bytes = ByteArray(44 + samples.size * 2)
        val header = SongRenderer.wavHeader(samples.size * 2, stereo = false)
        header.copyInto(bytes, 0)
        samples.forEachIndexed { index, value ->
            bytes[44 + index * 2] = (value.toInt() and 0xFF).toByte()
            bytes[44 + index * 2 + 1] = ((value.toInt() shr 8) and 0xFF).toByte()
        }
        file.writeBytes(bytes)
        return file
    }

    private fun le16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset + 1].toInt() shl 8) or (bytes[offset].toInt() and 0xFF)).toShort().toInt()

    @Test
    fun wavSinkBackfillsHeader() {
        val file = File.createTempFile("wav", ".wav").also { it.deleteOnExit() }
        val sink = SongExporter.WavSink(file)
        val pcm = ByteArray(4096 * 4) { (it % 7).toByte() }
        sink.write(pcm, 4096)
        sink.close()

        val raw = file.readBytes()
        assertEquals("44 字节头 + 数据", 44 + 4096 * 4, raw.size)
        assertEquals("RIFF 长度 = 36 + data", 36 + 4096 * 4, le32(raw, 4))
        assertEquals("data 长度", 4096 * 4, le32(raw, 40))
        assertEquals("声道数 = 2", 2, le16(raw, 22))
        assertEquals("采样率 = 24000", 24000, le32(raw, 24))
        assertEquals("位深 = 16", 16, le16(raw, 34))
        assertEquals("data 内容原样落盘", pcm[0], raw[44])
    }

    @Test
    fun mp3WriterProducesMpeg2Layer3() {
        val out = ByteArrayOutputStream()
        val writer = Mp3Writer(out)
        val frames = 24000 // 1 秒
        val pcm = ByteArray(frames * 4)
        var phase = 0.0
        for (i in 0 until frames) {
            val value = (sin(phase) * 10000).toInt()
            phase += 2 * PI * 440.0 / 24000.0
            pcm[i * 4] = (value and 0xFF).toByte()
            pcm[i * 4 + 1] = ((value shr 8) and 0xFF).toByte()
            pcm[i * 4 + 2] = (value and 0xFF).toByte()
            pcm[i * 4 + 3] = ((value shr 8) and 0xFF).toByte()
        }
        writer.write(pcm, frames)
        writer.close()

        val data = out.toByteArray()
        assertTrue("应该有数据，实际 ${data.size}", data.size > 8000)
        assertEquals("帧同步字 0xFF", 0xFF, data[0].toInt() and 0xFF)
        // MPEG 版本位 = 10 (MPEG-2)；Layer 位 = 01 (Layer III)
        assertEquals("MPEG-2", 0x02, data[1].toInt() and 0x06)
        assertEquals("Layer III", 1, (data[1].toInt() shr 1) and 0x03)
        // 采样率索引 01 = 24 kHz（MPEG-2 表是 22050 / 24000 / 16000）
        assertEquals("24 kHz", 1, (data[2].toInt() shr 2) and 0x03)
        // MPEG-2 Layer III 码率表索引 12 = 128 kbps
        assertEquals("128 kbps", 12, (data[2].toInt() shr 4) and 0x0F)
        assertEquals("stereo", 0, (data[3].toInt() shr 6) and 0x03)
        // 1 秒 128kbps ≈ 16000 字节，编码器前后各有一点延迟，给 ±35% 的宽容
        assertTrue("体积接近 128kbps：${data.size}", data.size in 10400..21600)
        assertEquals("写入字节数与内部计数一致", data.size.toLong(), writer.bytes)
    }

    @Test
    fun mixAppliesGainAndPan() {
        val leftOnly = tempWav(ShortArray(1000) { 16000 })
        val silent = tempWav(ShortArray(1000) { 0 })
        val sources = listOf(
            SongRenderer.openSource(leftOnly, 0, 1000, 0.0, -1.0), // 全左
            SongRenderer.openSource(silent, 0, 1000, -6.0, 0.0),
        )
        val chunks = mutableListOf<ByteArray>()
        var total = 0
        SongRenderer.mixTo(sources, 1000) { pcm, count ->
            chunks += pcm.copyOf(count * 4)
            total += count
        }
        sources.forEach { it.close() }
        leftOnly.delete()
        silent.delete()

        assertEquals(1000, total)
        val first = chunks.first()
        assertTrue("左声道有信号", le16(first, 0) > 10000)
        assertEquals("全左时右声道为 0", 0, le16(first, 2))
    }

    private fun le32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
}
