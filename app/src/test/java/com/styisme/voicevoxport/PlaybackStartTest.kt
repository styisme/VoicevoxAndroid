package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「从钢琴帘左侧开始播放」（0.23.1）的两个前提：
 * 起点落在音符中间要退回音头（否则窗口切片会把这个音丢掉），以及窗口切分能从中途开始。
 */
class PlaybackStartTest {

    private fun project(): SongProject {
        val score = SongScore(tempo = 120.0, tpq = 480)
        // 三个音各一拍：0..480 / 480..960 / 960..1440
        listOf(0, 480, 960).forEachIndexed { i, pos ->
            score.notes.add(SongNote(pos, 480, 60 + i, "た"))
        }
        return SongProject.single(score)
    }

    @Test
    fun snapsToNoteStart() {
        val p = project()
        assertEquals(0, p.playbackStartAt(0))
        // 落在第二个音中间 → 退回它开头，不能从 600 起
        assertEquals(480, p.playbackStartAt(600))
        assertEquals(960, p.playbackStartAt(960))
        // 滚过整首 → 当作从头
        assertEquals(0, p.playbackStartAt(50_000))
    }

    @Test
    fun windowsStartFromTick() {
        val p = project()
        val all = p.windows(2048)
        assertEquals(0, all.first().start)
        assertEquals(p.endTick(), all.last().end)

        val fromTick = p.windows(2048, p.playbackStartAt(600))
        assertEquals(480, fromTick.first().start)
        assertEquals(p.endTick(), fromTick.last().end)
        // 窗口首尾相接，中间不留缝
        fromTick.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        assertTrue(fromTick.size <= all.size)
    }

    /** 空工程（或全被滚过）不能返回「有窗口但零长度」的列表去炸渲染器。 */
    @Test
    fun emptyProjectHasNoWindows() {
        val empty = SongProject.single(SongScore(tempo = 120.0, tpq = 480))
        assertTrue(empty.windows(2048).isEmpty())
        assertEquals(0, empty.playbackStartAt(1000))
    }
}
