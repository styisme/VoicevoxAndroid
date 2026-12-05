package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归 0.18.1 修的「导出时前奏空白消失」：
 *
 * 以前 `chunks()` 用「第一个音的 tick」当每段起点，音符被平移到 0，
 * `render()` 把各段首尾相接写入 → 段首空白、段与段之间的长空拍全被压掉，
 * 导出/试听听感上就是「一开头立刻唱」，而且后面的段落会整体提前。
 *
 * 现在的约定：第 0 段从 tick 0 起，之后每段从**上一段的终点**起，
 * 空白作为谱面休止交给 `toEngineScore()` 补，位置不动。
 */
class ChunkTimelineTest {

    private fun score(vararg notes: SongNote, tempo: Double = 120.0) =
        SongScore(tempo = tempo, tpq = 480, notes = notes.toMutableList())

    @Test
    fun firstChunkKeepsLeadingSilence() {
        // 前奏 4 拍（1920 tick = 2.0 秒 @120bpm）后才开口
        val score = score(SongNote(1920, 480, 60, "ら"))
        val chunk = score.chunks(4096).single()

        assertEquals("第一段必须从 0 起", 0, chunk.startTick)
        assertEquals("音符位置不能被吃掉", 1920, chunk.score.notes.single().position)

        // 前奏时长按帧算 = 2.0 秒 / (256/24000) ≈ 188 帧；这段会由 toEngineScore 补成休止
        assertEquals(188, score.framesOf(1920))
        assertEquals(47, score.framesOf(480))
    }

    @Test
    fun laterChunksStartAtPreviousEnd() {
        // 两个音相隔 15 拍，帧预算只够装一个 → 必须切成两段
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(7680, 480, 62, "り"),
        )
        val chunks = score.chunks(60)
        assertEquals(2, chunks.size)

        val firstEnd = chunks[0].score.notes.maxOf { it.position + it.duration }
        assertEquals("第二段从上一段终点起", firstEnd, chunks[1].startTick)
        assertEquals("段内局部坐标 = 原位置 - 段起点", 7680 - firstEnd, chunks[1].score.notes.single().position)

        // 段间的空拍按帧算下来还是一大段（7200 tick = 7.5 秒 ≈ 703 帧），要被补成休止而不是压掉
        assertEquals(703, score.framesOf(7680 - firstEnd))
    }

    @Test
    fun concatenatedChunksCoverWholeTimeline() {
        val score = score(SongNote(0, 480, 60, "ら"), SongNote(3840, 480, 62, "り"))
        val chunks = score.chunks(60)
        // 相邻两段首尾相接、无重叠、无跳变
        chunks.zipWithNext { a, b ->
            val aEnd = a.score.notes.maxOf { it.position + it.duration }
            assertEquals(aEnd, b.startTick)
        }
        // 最后一段的终点 = 全曲终点，说明时间轴没被压缩
        val last = chunks.last()
        val lastEnd = last.startTick + last.score.notes.maxOf { it.position + it.duration }
        assertEquals(score.endTick, lastEnd)
    }

    @Test
    fun windowSliceKeepsLeadingSilenceInsideWindow() {
        val score = score(SongNote(960, 480, 60, "ら"))
        val slice = score.windowSlice(0, 1920)
        assertEquals("窗口内的空白要保留成局部位置", 960, slice.notes.single().position)
        assertTrue("窗口首音前的 1 秒（≈94 帧）不能丢", slice.framesOf(960) >= 90)
    }
}
