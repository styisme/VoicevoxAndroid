package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 自动拆音：一个音符写多个音节 → 拆成多个音符（空格分隔 / 假名按拍两种写法）。 */
class LyricSplitTest {

    @Test
    fun splitsBySpaces() {
        assertEquals(listOf("か", "え", "る"), LyricSplit.tokens("か え る"))
        // 全角空格、连续空格、首尾空格都得认（手机输入法常给全角）
        assertEquals(listOf("か", "え", "る"), LyricSplit.tokens("  か　 え 　る "))
    }

    @Test
    fun splitsKanaRunIntoMorae() {
        assertEquals(listOf("か", "え", "る"), LyricSplit.tokens("かえる"))
        // 拗音、促音、长音都粘在前一个音节上，不能切半截
        assertEquals(listOf("きょ", "う"), LyricSplit.tokens("きょう"))
        assertEquals(listOf("がっ", "こ", "う"), LyricSplit.tokens("がっこう"))
        assertEquals(listOf("ラー", "メ", "ン"), LyricSplit.tokens("ラーメン"))
    }

    @Test
    fun singleSyllableUntouched() {
        val note = SongNote(0, 480, 60, "ら")
        assertSame(note, LyricSplit.explode(note).single())
        assertEquals(emptyList<String>(), LyricSplit.tokens("  "))
    }

    /** 拆完总时长必须和原来一模一样，余量给最后一个音。 */
    @Test
    fun keepsTotalDuration() {
        val note = SongNote(120, 1000, 64, "か え る")
        val parts = LyricSplit.explode(note)
        assertEquals(3, parts.size)
        assertEquals(listOf(333, 333, 334), parts.map { it.duration })
        assertEquals(120, parts.first().position)
        assertEquals(note.position + note.duration, parts.last().position + parts.last().duration)
        parts.zipWithNext().forEach { (a, b) -> assertEquals(a.position + a.duration, b.position) }
        assertEquals(listOf("か", "え", "る"), parts.map { it.lyric })
        assertEquals(listOf(64, 64, 64), parts.map { it.tone })
    }

    /** 音符比音节数还短时不动：拆出 0 长度音符引擎会拒唱。 */
    @Test
    fun tooShortDoesNotSplit() {
        val note = SongNote(0, 2, 60, "か え る")
        assertSame(note, LyricSplit.explode(note).single())
    }
}
