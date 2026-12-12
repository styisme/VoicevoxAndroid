package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 音频轨单独泳道（0.46.0）。
 *
 * 三件事必须有数可查：
 * 1. 音频块有起点偏移后，轨道长度 = 偏移 + 音频时长（播放/导出窗口据此算到末尾）；
 * 2. `.vvmproj` 往返不丢 offset，老工程缺字段按 0；
 * 3. 混音时窗口跨过音频起点，前面要补静音（`delay`），不能把音频整体提前。
 */
class AudioLaneTest {

    private fun tempWav(samples: ShortArray): File {
        val file = File.createTempFile("lane", ".wav")
        file.deleteOnExit()
        val bytes = ByteArray(44 + samples.size * 2)
        SongRenderer.wavHeader(samples.size * 2, stereo = false).copyInto(bytes, 0)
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
    fun `endTick includes audio offset`() {
        val track = SongTrack(audioPath = "/tmp/a.wav", audioSeconds = 1.0)
        // 120 BPM / 480 tpq：1 秒 = 960 tick
        assertEquals(960, track.endTick(120.0, 480))
        track.audioOffsetTicks = 480
        assertEquals("偏移 + 长度", 1440, track.endTick(120.0, 480))
    }

    @Test
    fun `play ticks honour trim and length`() {
        val track = SongTrack(audioPath = "/tmp/a.wav", audioSeconds = 1.0)
        assertEquals(960, track.audioPlayTicks(120.0, 480))
        track.audioTrimTicks = 240
        assertEquals("裁头后只剩 720", 720, track.audioPlayTicks(120.0, 480))
        track.audioLengthTicks = 480
        assertEquals("显式时长优先", 480, track.audioPlayTicks(120.0, 480))
        track.audioLengthTicks = 5000
        assertEquals("时长不超过剩余部分", 720, track.audioPlayTicks(120.0, 480))
        track.audioOffsetTicks = 480
        assertEquals("起点 480 + 成片 720", 1200, track.endTick(120.0, 480))
    }

    @Test
    fun `trim beyond total clamps to empty`() {
        val track = SongTrack(audioPath = "/tmp/a.wav", audioSeconds = 1.0)
        track.audioTrimTicks = 2000
        assertEquals(0, track.audioPlayTicks(120.0, 480))
    }

    @Test
    fun `ticks and seconds round trip`() {
        assertEquals(960, SongTrack.secondsToTicks(1.0, 120.0, 480))
        assertEquals(1.0, SongTrack.ticksToSeconds(960, 120.0, 480), 1e-9)
        assertEquals(0.5, SongTrack.ticksToSeconds(480, 120.0, 480), 1e-9)
    }

    @Test
    fun `project file keeps audio offset`() {
        val wav = tempWav(ShortArray(100) { 1000 })
        val project = SongProject(title = "S", tempo = 120.0, tpq = 480)
        project.addTrack(SongTrack(name = "sing", score = SongScore(tempo = 120.0, tpq = 480)))
        project.addTrack(
            SongTrack(
                name = "voice",
                audioPath = wav.absolutePath,
                audioSeconds = 2.0,
                audioOffsetTicks = 720,
                audioTrimTicks = 120,
                audioLengthTicks = 600,
                peaks = floatArrayOf(0.1f, 0.6f, 0.2f),
            ),
        )
        val raw = ProjectFile.build(project, "test")
        val loaded = ProjectFile.parse(raw)
        assertEquals(0, loaded.skippedAudio)
        val audio = loaded.project.tracks.first { it.isAudio }
        assertEquals(720, audio.audioOffsetTicks)
        assertEquals(120, audio.audioTrimTicks)
        assertEquals(600, audio.audioLengthTicks)
        assertEquals(2.0, audio.audioSeconds, 1e-6)
        assertEquals(3, audio.peaks.size)
    }

    @Test
    fun `old project without offset opens at zero`() {
        val raw = """
            {"format":"voicevox-mobile-project","version":2,"title":"S","tempo":120,"tpq":480,
             "tracks":[{"name":"sing","notes":[]}],
             "active":0}
        """.trimIndent()
        val loaded = ProjectFile.parse(raw)
        assertEquals(1, loaded.project.tracks.size)
        assertEquals(0, loaded.project.tracks[0].audioOffsetTicks)
    }

    @Test
    fun `mix delays audio that starts mid window`() {
        val tone = tempWav(ShortArray(800) { 12000 })
        val source = SongRenderer.openSource(tone, 0, 800, 0.0, 0.0, delay = 200)
        val chunks = mutableListOf<ByteArray>()
        SongRenderer.mixTo(listOf(source), 1000) { pcm, count -> chunks += pcm.copyOf(count * 4) }
        source.close()
        tone.delete()

        val first = chunks.first()
        // 前 200 采样仍是静音，之后才有信号；总长仍是 1000，不被缩短
        assertEquals("窗口首采样静音", 0, le16(first, 0))
        assertTrue("延迟后有信号", le16(first, 200 * 4) > 8000)
        assertTrue("末尾仍完整（不被截短）", le16(first, 900 * 4) > 8000)
    }
}
