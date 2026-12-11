package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 0.45.0 韵律结构：切分/合并/声调核/逐音素长度。
 *
 * 这些函数是纯数据变换，测试里不需要引擎——JNI 对象造不出来，能测的正是「结构怎么变」。
 */
class ProsodyTest {

    private fun mora(text: String, vowel: String = "a", vowelLength: Double = 0.08) =
        ProsodyMora(text = text, vowel = vowel, vowelLength = vowelLength, pitch = 5.7)

    /** 「あさひ」+ 一个停顿：常见的三音节一句。 */
    private fun sample(): ProsodyModel = ProsodyModel(
        listOf(
            ProsodyPhrase(
                moras = listOf(mora("あ"), mora("さ"), mora("ひ")),
                accent = 1,
                pause = mora("、", vowel = "", vowelLength = 0.1),
            )
        )
    )

    @Test
    fun splitKeepsEveryMora() {
        val model = sample()
        val split = model.split(0, 1)
        assertEquals(2, split.phrases.size)
        assertEquals(3, split.moraCount)
        assertEquals(listOf("あ"), split.phrases[0].moras.map { it.text })
        assertEquals(listOf("さ", "ひ"), split.phrases[1].moras.map { it.text })
    }

    @Test
    fun splitMovesPauseToTheRightPhrase() {
        val split = sample().split(0, 1)
        assertNull(split.phrases[0].pause)
        assertNotNull(split.phrases[1].pause)
    }

    @Test
    fun splitAccentFollowsTheSideItWasOn() {
        // 核在第 1 个音节：留左句
        val left = sample().split(0, 1)
        assertEquals(1, left.phrases[0].accent)
        assertEquals(1, left.phrases[1].accent)

        // 核在第 3 个音节：切在 1 处，右句里它变成第 2 个
        val model = ProsodyModel(listOf(ProsodyPhrase(listOf(mora("あ"), mora("さ"), mora("ひ")), accent = 3)))
        val split = model.split(0, 1)
        assertEquals(2, split.phrases[1].accent)
    }

    @Test
    fun splitAtZeroOrPastEndIsRejected() {
        val model = sample()
        assertEquals(1, model.split(0, 0).phrases.size)
        assertEquals(1, model.split(0, 3).phrases.size)
        assertEquals(1, model.split(5, 1).phrases.size)
    }

    @Test
    fun mergeAddsAccentPositions() {
        val two = sample().split(0, 1)
        val merged = two.merge(0)
        assertEquals(1, merged.phrases.size)
        // 左句核 1 + 右句核 1 - 1 = 1
        assertEquals(1, merged.phrases[0].accent)
        assertEquals(3, merged.moraCount)
        assertNotNull(merged.phrases[0].pause)
    }

    @Test
    fun mergeClampsAccentToPhraseLength() {
        val two = ProsodyModel(
            listOf(
                ProsodyPhrase(listOf(mora("あ"), mora("さ")), accent = 2),
                ProsodyPhrase(listOf(mora("ひ")), accent = 1),
            )
        ).merge(0)
        assertEquals(2, two.phrases[0].accent)
    }

    @Test
    fun mergeOnLastPhraseIsANoOp() {
        val model = sample()
        assertEquals(1, model.merge(0).phrases.size)
    }

    @Test
    fun accentStaysInsideThePhrase() {
        val model = sample()
        assertEquals(1, model.withAccent(0, 0).phrases[0].accent)
        assertEquals(3, model.withAccent(0, 99).phrases[0].accent)
    }

    @Test
    fun moraLengthsAreClamped() {
        val model = sample().withMoraLengths(0, 1, consonantLength = 9.0, vowelLength = 0.001)
        assertEquals(2.0, model.phrases[0].moras[1].consonantLength!!, 0.0001)
        assertEquals(0.02, model.phrases[0].moras[1].vowelLength, 0.0001)
    }

    @Test
    fun jsonRoundTripKeepsStructure() {
        val model = sample().split(0, 1).withAccent(0, 1)
        val back = ProsodyModel.fromJson(model.toJson())
        assertNotNull(back)
        assertEquals(model.phrases.size, back!!.phrases.size)
        assertEquals(model.moraCount, back.moraCount)
        assertEquals(model.phrases[1].accent, back.phrases[1].accent)
        assertEquals(model.toJson(), back.toJson())
    }

    @Test
    fun brokenJsonIsTreatedAsNoStructure() {
        assertNull(ProsodyModel.fromJson(null))
        assertNull(ProsodyModel.fromJson(""))
        assertNull(ProsodyModel.fromJson("{not json"))
        assertNull(ProsodyModel.fromJson("{\"accentPhrases\":[]}"))
    }

    @Test
    fun vvprojQueryBecomesEditableStructure() {
        // 官方 .vvproj 的 query 形状：camelCase，pauseMora 只在有停顿的句出现
        val raw = """
            {"accentPhrases":[
              {"moras":[{"text":"ア","vowel":"a","vowelLength":0.12,"pitch":5.6},
                        {"text":"サ","consonant":"s","consonantLength":0.07,"vowel":"a","vowelLength":0.09,"pitch":5.7}],
               "accent":1,"isInterrogative":false,"pauseMora":{"text":"、","vowel":"","vowelLength":0.3,"pitch":0.0}}
            ]}
        """.trimIndent()
        val model = ProsodyModel.fromQueryJson(raw)
        assertNotNull(model)
        assertEquals(2, model!!.moraCount)
        assertEquals(1, model.phrases[0].accent)
        assertEquals(0.07, model.phrases[0].moras[1].consonantLength!!, 0.0001)
        assertEquals(0.3, model.phrases[0].pause!!.vowelLength, 0.0001)
        // 转成我们自己的 JSON 后还能再读回来
        assertEquals(model.moraCount, ProsodyModel.fromJson(model.toJson())!!.moraCount)
    }

    @Test
    fun vvprojWithoutQueryIsIgnored() {
        assertNull(ProsodyModel.fromQueryJson(null))
        assertNull(ProsodyModel.fromQueryJson("{}"))
        assertNull(ProsodyModel.fromQueryJson("{\"accentPhrases\":[]}"))
    }
}
