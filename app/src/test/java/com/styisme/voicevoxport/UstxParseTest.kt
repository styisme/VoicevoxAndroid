package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 用真实的 .ustx 样本回归导入逻辑（0.17.1 修过「notes 行被当成新 part」的老 bug）。
 * 样本放在会话目录的 ustx/ 下；跑不到就跳过（不让 CI 依赖本地文件）。
 */
class UstxParseTest {

    private val dir = File("/home/user/Doubao/chats/38458592486633730/ustx")

    private fun parse(name: String): UstxFile.Result? {
        val file = File(dir, name)
        if (!file.isFile) return null
        return UstxFile.parse(file.readText())
    }

    @Test
    fun miku() {
        val result = parse("ミク.ustx") ?: return
        assertEquals(164.0, result.project.tempo, 0.001)
        assertEquals(480, result.project.tpq)
        assertEquals(1, result.project.tracks.size)
        val score = result.project.tracks[0].score
        assertEquals(472, score.notes.size)
        assertEquals(3360, score.notes.first().position)
        assertEquals(181289, score.endTick)
        assertTrue(score.notes.all { it.duration > 0 && it.lyric.isNotEmpty() })
        assertTrue(score.notes.zipWithNext().all { (a, b) -> a.position <= b.position })
    }

    @Test
    fun raincoat() {
        val result = parse("雨衣.ustx") ?: return
        assertEquals(359, result.project.tracks[0].score.notes.size)
        assertEquals(181972, result.project.tracks[0].score.endTick)
    }

    @Test
    fun aiFragment() {
        val result = parse("AI.ustx") ?: return
        assertEquals(50, result.project.tracks[0].score.notes.size)
        assertEquals(116645, result.project.tracks[0].score.notes.first().position)
    }

    @Test
    fun merged() {
        val result = parse("三合一.ustx") ?: return
        assertEquals(3, result.project.tracks.size)
        assertEquals(listOf("AI", "ミク", "雨衣"), result.project.tracks.map { it.name })
        assertEquals(881, result.project.tracks.sumOf { it.score.notes.size })
    }

    @Test
    fun roundTrip() {
        val result = parse("ミク.ustx") ?: return
        val text = UstxFile.build(result.project)
        val again = UstxFile.parse(text)
        assertEquals(result.project.tracks.size, again.project.tracks.size)
        assertEquals(result.project.tracks[0].score.notes.size, again.project.tracks[0].score.notes.size)
        assertEquals(result.project.tracks[0].score.notes.first().position, again.project.tracks[0].score.notes.first().position)
    }
}
