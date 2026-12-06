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

    /**
     * 真·OpenUtau 工程：snake_case 键名、列表项顶格、音符里还带 `- {index: 0, abbr: mod}` 这种嵌套列表。
     *
     * 0.22.0 在这份文件上直接抛 `no note found in .ustx`（用户投稿视频下的那条评论），
     * 原因是解析器只认 C# 属性名（`voiceParts` / `TrackName`），而 OpenUtau 写盘用的是
     * `voice_parts` / `track_name`，且 part 行顶格会被顶层标量分支吞掉。
     */
    @Test
    fun openUtauDialect() {
        val result = parse("openutau-0.7.ustx")
        assertEquals(164.0, result.project.tempo, 0.001)
        assertEquals(480, result.project.tpq)
        assertEquals(2, result.project.tracks.size)
        assertEquals(listOf("主旋律", "和声"), result.project.tracks.map { it.name })
        assertEquals(listOf(7, 2), result.project.tracks.map { it.score.notes.size })
        // 音符里的 phoneme_expressions 列表项既不是音符也不是声部，不能被算进来
        assertEquals(0, result.skipped)
        assertEquals(-6.0, result.project.tracks[1].gainDb, 0.001)
        assertEquals(-30.0, result.project.tracks[1].pan, 0.001)
        assertTrue("pitch.data 没解析成调音点", result.project.tracks[0].score.pitchEdit.isNotEmpty())
        // 两个 part 都从 0 起，排序后位置序列如下（part 内的 position 是相对值）
        assertEquals(
            listOf(0, 0, 240, 240, 480, 480, 720),
            result.project.tracks[0].score.notes.map { it.position },
        )
    }

    /** 导出必须写 OpenUtau 认得的键名：写 `voiceParts` / `TrackName` 电脑上打开是空工程。 */
    @Test
    fun buildUsesOpenUtauKeys() {
        val text = UstxFile.build(parse("openutau-0.7.ustx").project)
        assertTrue("导出仍是 C# 属性名 voiceParts", text.contains("voice_parts:"))
        assertTrue("缺 track_name", text.contains("track_name:"))
        assertTrue("缺 track_no", text.contains("track_no:"))
        assertTrue("不该再出现 TrackName", !text.contains("TrackName"))
        val again = UstxFile.parse(text).project
        assertEquals(listOf("主旋律", "和声"), again.tracks.map { it.name })
        assertEquals(listOf(7, 2), again.tracks.map { it.score.notes.size })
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
