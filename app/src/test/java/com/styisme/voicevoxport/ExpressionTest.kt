package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.26.0 的三条表现力链路：
 * 1. 力度曲线插值 / 切片（渲染时逐帧乘到 volume 上）；
 * 2. 颤音（音符内正弦，头段平直、尾部收掉）；
 * 3. 循环区间（窗口只在 [from, until) 内切）。
 */
class ExpressionTest {

    private fun score(): SongScore {
        val score = SongScore(tempo = 120.0, tpq = 480)
        // 0..480 / 480..960，各一拍
        score.notes.add(SongNote(0, 480, 60, "た"))
        score.notes.add(SongNote(480, 480, 62, "た"))
        return score
    }

    @Test
    fun volumeCurveInterpolatesAndDefaultsToOne() {
        val score = score()
        assertEquals(1.0, score.volumeAt(0), 1e-9)
        score.volumeEdit.add(VolumePoint(0, 0.5))
        score.volumeEdit.add(VolumePoint(480, 1.5))
        assertEquals(0.5, score.volumeAt(0), 1e-9)
        assertEquals(1.0, score.volumeAt(240), 1e-9)
        assertEquals(1.5, score.volumeAt(480), 1e-9)
        // 两端保持端点值
        assertEquals(1.5, score.volumeAt(4000), 1e-9)
    }

    @Test
    fun windowSliceCarriesVolumeAndVibrato() {
        val score = score()
        score.volumeEdit.add(VolumePoint(0, 0.6))
        score.volumeEdit.add(VolumePoint(960, 1.4))
        score.notes[0].vibratoDepth = 0.3

        val window = score.windowSlice(0, 960)
        assertEquals(0.6, window.volumeAt(0), 1e-3)
        // 颤音是音符自己的属性，切片必须带过去，否则分段渲染会一段有一颤一段没颤
        assertEquals(0.3, window.notes.first().vibratoDepth, 1e-9)
        assertTrue(window.hasExpression())
    }

    @Test
    fun vibratoIsFlatBeforeDelayAndBounded() {
        val score = score()
        val note = score.notes[1]
        note.vibratoDepth = 0.4
        note.vibratoRate = 5.5
        note.vibratoDelay = 0.2

        // 头 20% 平直：起点处必须为 0
        assertEquals(0.0, score.vibratoOf(note, 480), 1e-9)
        // 深段任意点都不超过设定的深度
        for (tick in 480 until 960 step 7) {
            val value = score.vibratoOf(note, tick)
            assertTrue("vibrato $value out of range", Math.abs(value) <= 0.4 + 1e-9)
        }
        // 尾部 12% 收掉：最后一 tick 必须接近 0
        assertTrue(Math.abs(score.vibratoOf(note, 959)) < 0.05)
        // 不颤的音符恒为 0
        assertEquals(0.0, score.vibratoOf(note, 100), 1e-9)
    }

    @Test
    fun windowsStopAtLoopEnd() {
        val project = SongProject.single(score())
        val windows = project.windows(2048, 480, 720)
        assertTrue(windows.isNotEmpty())
        assertEquals(480, windows.first().start)
        assertEquals(720, windows.last().end)
        // 循环区间不能越过终点
        assertTrue(windows.all { it.end <= 720 })
    }

    @Test
    fun cacheKeyChangesWithExpression() {
        val score = score()
        val base = RenderCache.material(120.0, 480, 1, 6000, score)

        score.volumeEdit.add(VolumePoint(0, 0.7))
        val withVolume = RenderCache.material(120.0, 480, 1, 6000, score)
        assertNotEquals(base, withVolume)

        score.notes[0].vibratoDepth = 0.3
        val withVibrato = RenderCache.material(120.0, 480, 1, 6000, score)
        assertNotEquals(withVolume, withVibrato)
    }
}
