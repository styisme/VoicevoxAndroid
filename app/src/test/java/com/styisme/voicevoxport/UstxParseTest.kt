package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `.ustx` 解析回归。
 *
 * 样本在 `samples/ustx/`，由 `tools/make-test-fixtures.py` 生成——**都是程序写出来的音阶/和弦**，
 * 不含任何第三方作品的旋律或歌词，所以仓库可以公开。
 * 早期用的是真实歌曲转换的工程，那时测试在 CI 上只能静默跳过（找不到文件就 return），
 * 等于没测；现在文件随仓库走，缺失直接失败。
 */
class UstxParseTest {

    /** 单测的工作目录是模块目录 `app/`，所以两个位置都试。 */
    private val dir: File = listOf(File("samples/ustx"), File("../samples/ustx"))
        .firstOrNull { it.isDirectory } ?: File("samples/ustx")

    private fun parse(name: String): UstxFile.Result {
        val file = File(dir, name)
        assertTrue("sample missing: ${file.absolutePath}（跑 tools/make-test-fixtures.py 生成）", file.isFile)
        return UstxFile.parse(file.readText())
    }

    @Test
    fun scale() {
        val result = parse("scale.ustx")
        assertEquals(120.0, result.project.tempo, 0.001)
        assertEquals(480, result.project.tpq)
        assertEquals(1, result.project.tracks.size)
        val score = result.project.tracks[0].score
        assertEquals(8, score.notes.size)
        assertEquals(480, score.notes.first().position)
        assertEquals(2400, score.endTick)
        assertTrue(score.notes.all { it.duration > 0 && it.lyric.isNotEmpty() })
        assertTrue(score.notes.zipWithNext().all { (a, b) -> a.position <= b.position })
    }

    /** 同一轨两个 part：老 bug 会把第二个 part 的 notes 当成新 part，导致音符丢失。 */
    @Test
    fun twoParts() {
        val result = parse("two-parts.ustx")
        assertEquals(1, result.project.tracks.size)
        val score = result.project.tracks[0].score
        assertEquals(5, score.notes.size)
        assertEquals(1920, score.notes[3].position)
        assertEquals(2400, score.endTick)
    }

    @Test
    fun multiTrack() {
        val result = parse("multi-track.ustx")
        assertEquals(3, result.project.tracks.size)
        assertEquals(listOf("Lead", "Harmony", "Bass"), result.project.tracks.map { it.name })
        assertEquals(listOf(6, 4, 3), result.project.tracks.map { it.score.notes.size })
        assertEquals(13, result.project.tracks.sumOf { it.score.notes.size })
        // 混音字段也要跟着轨走，否则导出时会全变成 0 dB 居中
        assertTrue(result.project.tracks[2].mute)
        assertEquals(-6.0, result.project.tracks[1].gainDb, 0.001)
        assertEquals(-30.0, result.project.tracks[1].pan, 0.001)
    }

    @Test
    fun pitchEdit() {
        val result = parse("pitch-edit.ustx")
        val score = result.project.tracks[0].score
        assertEquals(3, score.notes.size)
        assertTrue("pitch.data 没被解析成调音点", score.pitchEdit.isNotEmpty())
        assertEquals(1440, score.endTick)
    }

    @Test
    fun roundTrip() {
        val first = parse("multi-track.ustx").project
        val again = UstxFile.parse(UstxFile.build(first)).project
        assertEquals(first.tracks.size, again.tracks.size)
        assertEquals(
            first.tracks.map { it.score.notes.size },
            again.tracks.map { it.score.notes.size },
        )
        assertEquals(
            first.tracks[0].score.notes.first().position,
            again.tracks[0].score.notes.first().position,
        )
    }
}
