package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.45.0 歌唱逐音素长度：只测纯计算（帧重采样与「哪些音素算元音」）。 */
class SongPhonemesTest {

    @Test
    fun vowelsAreRecognised() {
        listOf("a", "i", "u", "e", "o", "N").forEach { assertTrue(it, SongPhonemes.isVowel(it)) }
        listOf("k", "s", "t", "pau", "cl", "ts").forEach { assertFalse(it, SongPhonemes.isVowel(it)) }
    }

    @Test
    fun resampleKeepsSameLengthWhenTargetsMatch() {
        val values = floatArrayOf(1f, 2f, 3f, 4f)
        val out = SongPhonemes.resample(values, listOf(2, 2), listOf(2, 2))
        assertEquals(values.toList(), out.toList())
    }

    @Test
    fun resampleStretchesOneSegment() {
        // 第一段 2 帧拉成 4 帧：最近邻重复，第二段不受影响
        val values = floatArrayOf(1f, 2f, 3f, 4f)
        val out = SongPhonemes.resample(values, listOf(2, 2), listOf(4, 2))
        assertEquals(6, out.size)
        assertEquals(listOf(1f, 1f, 2f, 2f, 3f, 4f), out.toList())
    }

    @Test
    fun resampleCompressesOneSegment() {
        val values = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f)
        val out = SongPhonemes.resample(values, listOf(4, 2), listOf(2, 2))
        assertEquals(4, out.size)
        assertEquals(listOf(1f, 3f, 5f, 6f), out.toList())
    }

    @Test
    fun resampleFillsMissingFramesWithFallback() {
        // 工程文件指向的旧乐谱比当前长：多出来的目标帧只能补默认值，不能越界读
        val out = SongPhonemes.resample(floatArrayOf(1f, 2f), listOf(2, 2), listOf(2, 3), fallback = 9f)
        assertEquals(5, out.size)
        assertEquals(listOf(1f, 2f, 9f, 9f, 9f), out.toList())
    }

    @Test
    fun resampleHandlesEmptyInput() {
        assertEquals(0, SongPhonemes.resample(FloatArray(0), emptyList(), emptyList()).size)
    }

    @Test
    fun onlyNotesWithScalesEnterTheMap() {
        val score = SongScore(
            notes = mutableListOf(
                SongNote(position = 0, duration = 480, tone = 60, lyric = "ら"),
                SongNote(position = 480, duration = 480, tone = 62, lyric = "り", vowelScale = 1.5),
            ),
        )
        val scales = SongPhonemes.scales(score)
        assertEquals(1, scales.size)
        // 编号沿用 toEngineScore 的 n{下标}，第二个音才是 n1
        assertEquals(1.5, scales["n1"]!!.second, 0.0001)
        assertEquals(1.0, scales["n1"]!!.first, 0.0001)
    }

    @Test
    fun noScaleMeansNoWork() {
        val score = SongScore(notes = mutableListOf(SongNote(0, 480, 60, "ら")))
        assertTrue(SongPhonemes.scales(score).isEmpty())
    }
}
