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
        assertTrue("预算这么小，必然切成多段", chunks.size > 2)
        // 相邻段首尾相接、无重叠、无跳变（0.27.0：中间的长休止被切成若干纯静音段）
        chunks.zipWithNext { a, b -> assertEquals(a.endTick, b.startTick) }
        assertEquals(0, chunks.first().startTick)
        assertEquals(score.endTick, chunks.last().endTick)

        // 休止没有被压缩：第二个音仍然落在 7680，两个音之间仍然是 703 帧
        val firstNoteChunk = chunks.first { it.score.notes.isNotEmpty() }
        val secondNoteChunk = chunks.last { it.score.notes.isNotEmpty() }
        assertEquals(7680, secondNoteChunk.startTick + secondNoteChunk.score.notes.single().position)
        assertEquals(703, score.framesOf(7680 - firstNoteChunk.endTick))
        // 两个音之间的休止原样保留（7200 tick ≈ 703 帧），没有被压掉
        val secondAbs = secondNoteChunk.startTick + secondNoteChunk.score.notes.single().position
        assertEquals(7200, secondAbs - firstNoteChunk.endTick)
        assertEquals(703, score.framesOf(7200))
    }

    @Test
    fun concatenatedChunksCoverWholeTimeline() {
        val score = score(SongNote(0, 480, 60, "ら"), SongNote(3840, 480, 62, "り"))
        val chunks = score.chunks(60)
        // 相邻两段首尾相接、无重叠、无跳变
        chunks.zipWithNext { a, b -> assertEquals(a.endTick, b.startTick) }
        // 最后一段的终点 = 全曲终点，说明时间轴没被压缩
        assertEquals(score.endTick, chunks.last().endTick)
        // 每个音都还在，且位置没被平移错
        val sung = chunks.flatMap { chunk ->
            chunk.score.notes.map { it.position + chunk.startTick }
        }
        assertEquals(listOf(0, 3840), sung.sorted())
    }

    @Test
    fun windowSliceKeepsLeadingSilenceInsideWindow() {
        val score = score(SongNote(960, 480, 60, "ら"))
        val slice = score.windowSlice(0, 1920)
        assertEquals("窗口内的空白要保留成局部位置", 960, slice.notes.single().position)
        assertTrue("窗口首音前的 1 秒（≈94 帧）不能丢", slice.framesOf(960) >= 90)
    }

    @Test
    fun chunksBudgetCountsRestsNotJustNoteLengths() {
        // 回归 0.27.0：预算只看音符时长时，这条「音符很短、间隔很长」的轨会被切成一整段
        // 长达好几分钟的谱面（休止由 toEngineScore 补齐），frameSynthesis 直接 abort。
        val score = score(
            SongNote(0, 240, 60, "ら"),
            SongNote(24000, 240, 62, "り"), // 中间空了 50 拍
            SongNote(48000, 240, 64, "る"),
        )
        val chunks = score.chunks(512)
        chunks.forEach { chunk ->
            val span = score.framesOf(chunk.endTick - chunk.startTick)
            assertTrue("每段跨度必须不超过预算，实际 $span", span <= 512)
            if (chunk.score.notes.isNotEmpty()) {
                assertEquals("有音符的段最多一个音（预算放不下第二个）", 1, chunk.score.notes.size)
            }
        }
        assertEquals("三个音各一段，加上长休止被切成的纯静音段", 3, chunks.count { it.score.notes.isNotEmpty() })
        assertEquals("段落必须首尾相接，不能把时间轴压短", score.endTick, chunks.last().endTick)
        chunks.zipWithNext().forEach { (a, b) ->
            assertEquals("段与段之间不能留缝也不能重叠", a.endTick, b.startTick)
        }
        assertTrue("长休止确实被切成了多段", chunks.count { it.score.notes.isEmpty() } > 1)
    }
}
