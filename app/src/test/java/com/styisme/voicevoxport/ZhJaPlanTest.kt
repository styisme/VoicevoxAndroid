package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.42.0：朗读计划（带声调）与旧的纯假名转换必须共存。
 */
class ZhJaPlanTest {

    private val chars = mapOf('妈' to "ma1", '麻' to "ma2", '马' to "ma3", '骂' to "ma4", '你' to "ni3", '好' to "hao3")
    private val phrases = mapOf("你好" to listOf("ni3", "hao3"))

    @Test
    fun `四个音节各自带声调，中间插入分隔符`() {
        val plan = ZhJa.planOf("妈麻马骂", chars, phrases)!!
        assertEquals("マ、マ、マ、マ", plan.kana)
        assertEquals(listOf(1, 2, 3, 4), plan.syllables.map { it.tone })
        assertEquals(listOf(true, true, true), plan.synthetic)
    }

    @Test
    fun `词组按音节拆开，标点产生的停顿不算我们插的`() {
        val plan = ZhJa.planOf("你好。", chars, phrases)!!
        assertEquals("ニ、ハオ。", plan.kana)
        assertEquals(listOf(3, 3), plan.syllables.map { it.tone })
        assertEquals(listOf(true, false), plan.synthetic)
    }

    @Test
    fun `转换结果仍然是纯假名，唱歌链路不受影响`() {
        assertEquals("ママママ", ZhJa.convert("妈麻马骂", chars, phrases))
        assertEquals("ニハオ", ZhJa.convert("你好", chars, phrases))
    }

    @Test
    fun `没有汉字时不出计划`() {
        assertNull(ZhJa.planOf("hello", chars, phrases))
        assertTrue(ZhJa.planOf("こんにちは", chars, phrases) == null)
    }
}
