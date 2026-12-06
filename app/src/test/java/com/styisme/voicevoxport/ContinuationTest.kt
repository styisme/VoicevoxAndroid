package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「+」延音（OpenUtau 同款）。
 *
 * 延音音符不重新发音，只把前一个音拉长。这条约定必须同时满足三件事，不然后面会各处踩坑：
 * 1. 引擎乐谱里**不能出现 `+` 这个"假名"**（引擎不认识它）；
 * 2. 切段/切窗口不能把「前音 + 它的延音」劈成两半（劈开会重新起音）；
 * 3. 合并后的长度不能失控（`frameSynthesis` 是 O(n²)，单音拉到几分钟会 abort）。
 */
class ContinuationTest {

    private fun score(vararg notes: SongNote, tempo: Double = 120.0) =
        SongScore(tempo = tempo, tpq = 480, notes = notes.toMutableList())

    @Test
    fun plusExtendsPreviousNoteInPlace() {
        // 前音 1 拍，+ 再 1 拍 → 合成一个 2 拍的音
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(480, 480, 60, "+"),
        )
        val merged = score.effectiveNotes()
        assertEquals(1, merged.size)
        assertEquals(0, merged[0].position)
        assertEquals(960, merged[0].duration)
        assertEquals("ら", merged[0].lyric)
        assertEquals(2, score.notes.size) // 原数据不动，钢琴帘还要显示那个 +
    }

    @Test
    fun continuationIgnoresItsOwnPitch() {
        // 用户把 + 拖到别的音高：延音不该因此变调（它不参与合成，用前音的音高）
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(480, 480, 67, "+"),
        )
        val merged = score.effectiveNotes().single()
        assertEquals(60, merged.tone)
        assertEquals(960, merged.duration)
    }

    @Test
    fun severalContinuationsChainOntoOneNote() {
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(480, 480, 60, "+"),
            SongNote(960, 480, 60, "＋"),
        )
        val merged = score.effectiveNotes()
        assertEquals(1, merged.size)
        assertEquals(1440, merged.single().duration)
    }

    @Test
    fun continuationWithoutPredecessorBecomesLongVowel() {
        // 第一个音就是 + ：没有前音可延，退化成可唱的「ー」，而不是变成一个静音黑洞
        val score = score(
            SongNote(0, 480, 60, "+"),
            SongNote(480, 480, 60, "ら"),
        )
        val merged = score.effectiveNotes()
        assertEquals(2, merged.size)
        assertEquals("ー", merged[0].lyric)
        assertFalse(merged[0].isContinuation)
    }

    @Test
    fun mergedHoldIsCappedAtThirtySeconds() {
        // 误操作把 + 拉到几分钟：合并后必须夹到 30 秒（93.75 帧/秒 → 2812 帧左右），
        // 否则引擎的注意力 O(n²) 会把原生层拖垮
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(480, 480 * 600, 60, "+"), // 600 拍 = 300 秒
        )
        val merged = score.effectiveNotes().single()
        val capTicks = Math.round(SongScore.MAX_HOLD_SECONDS / score.secondsOf(1)).toInt()
        assertEquals(capTicks, merged.duration)
    }

    @Test
    fun mergedNotesAreAllSingable() {
        // 送引擎的就是 effectiveNotes()：里面一个「+」都不能剩下，否则引擎会把它当假名唱
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(480, 480, 60, "+"),
            SongNote(960, 480, 62, "り"),
        )
        val merged = score.effectiveNotes()
        assertTrue("合并后不该再有延音音符", merged.none { it.isContinuation })
        assertTrue("每个音都要能转成假名", merged.all { Kana.toKana(it.lyric).isNotEmpty() && Kana.toKana(it.lyric) != "+" })
        // 合并后的音长 = 2 拍 @120bpm = 1.0 秒 = 94 帧（1.0 / (256/24000)）
        assertEquals(2, merged.size)
        assertEquals(960, merged[0].duration)
        assertEquals(94, score.framesOf(merged[0].duration))
    }

    @Test
    fun chunksNeverSplitAHold() {
        // 前音 4 拍 + 延音 4 拍，帧预算只够 2 拍左右 —— 绝不能切在两者之间
        val score = score(
            SongNote(0, 1920, 60, "ら"),
            SongNote(1920, 1920, 60, "+"),
        )
        val chunks = score.chunks(60)
        val withNotes = chunks.filter { it.score.notes.isNotEmpty() }
        assertEquals("合并后就是一个音，只能出现在一段里", 1, withNotes.size)
        val note = withNotes.single().score.notes.single()
        assertEquals(3840, note.duration)
        // 段之间依然首尾相接
        chunks.zipWithNext { a, b -> assertEquals(a.endTick, b.startTick) }
    }

    @Test
    fun normalizeSticksHoldToPreviousEndAndPitch() {
        val score = score(
            SongNote(0, 480, 60, "ら"),
            SongNote(2000, 480, 72, "+"), // 位置、音高都不对
        )
        val fixed = score.normalizeContinuations()
        assertTrue(fixed >= 2)
        val hold = score.notes.last()
        assertEquals("延音必须贴在前一个音末尾", 480, hold.position)
        assertEquals("音高跟随前一个音", 60, hold.tone)
    }

    @Test
    fun windowsDoNotCutInsideHold() {
        val project = SongProject.single(
            score(
                SongNote(0, 1920, 60, "ら"),
                SongNote(1920, 1920, 60, "+"),
            ),
        )
        // 预算小到只有 ~1 拍一窗，但合并后的音本身超预算：窗口只能把它整段包住
        val windows = project.windows(90)
        val inner = windows.map { it.end }.filter { it in 1 until 3840 }
        assertTrue("窗口边界不能落在延音内部: $inner", inner.isEmpty())
        assertEquals(0, windows.first().start)
        assertEquals(3840, windows.last().end)
    }
}
