package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ZH→JA 音素器：音节表、去声调、词组优先、假名判定，以及内置词表是否真的被打进 assets。
 *
 * 不测 [ZhJa.engine]：那条路要 Android Context 与偏好。
 */
class ZhJaTest {

    private val smallChars = mapOf('你' to "ni", '好' to "hao", '世' to "shi", '界' to "jie", '行' to "xing")
    private val smallPhrases = mapOf("银行" to listOf("yin", "hang"))

    @Test
    fun stripsToneMarksDigitsAndUmlaut() {
        // pypinyin 给的是带调拼音，音节表只认去调后的 ASCII
        assertEquals("zhong", ZhJa.stripTones("zhōng"))
        assertEquals("nv", ZhJa.stripTones("nǚ"))
        assertEquals("ni", ZhJa.stripTones("ni3"))
        assertEquals("hang", ZhJa.stripTones("háng"))
    }

    @Test
    fun syllableTableIsThePortedOne() {
        // 抽几个容易读错的：卷舌、撮口、舌面
        assertEquals("ヂョン", ZhJa.pinyinToKana("zhong"))
        assertEquals("シュエ", ZhJa.pinyinToKana("xue"))
        assertEquals("ルェン", ZhJa.pinyinToKana("ren"))
        assertEquals("ツィ", ZhJa.pinyinToKana("ci"))
        assertEquals("ア", ZhJa.pinyinToKana("a"))
    }

    @Test
    fun multiSyllablePinyinIsConcatenated() {
        assertEquals("ヂョングォ", ZhJa.pinyinToKana("zhong guo"))
    }

    @Test
    fun punctuationIsTranslatedAndLatinPassesThrough() {
        val out = ZhJa.convert("你好，世界！abc", smallChars, emptyMap())
        assertEquals("ニハオ、シィヂェ!abc", out)
    }

    @Test
    fun phraseReadingBeatsSingleChar() {
        // 「行」单字默认 xíng，但「银行」必须读 háng
        assertEquals("シン", ZhJa.convert("行", smallChars, smallPhrases))
        assertEquals("インハン", ZhJa.convert("银行", smallChars, smallPhrases))
    }

    @Test
    fun longestPhraseWins() {
        val phrases = mapOf("中国" to listOf("zhong", "guo"), "中国人" to listOf("zhong", "guo", "ren"))
        val chars = mapOf('中' to "zhong", '国' to "guo", '人' to "ren")
        assertEquals("ヂョングォルェン", ZhJa.convert("中国人", chars, phrases))
    }

    @Test
    fun kanaTextIsTreatedAsJapanese() {
        assertTrue(ZhJa.shouldConvert("你好"))
        assertTrue(ZhJa.shouldConvert("你好 hello"))
        assertFalse(ZhJa.shouldConvert("こんにちは"))
        assertFalse(ZhJa.shouldConvert("今日は晴れ"))
        assertFalse(ZhJa.shouldConvert("abc"))
    }

    @Test
    fun hanLyricIsAcceptedForSinging() {
        // 歌词框以前只收假名；现在纯汉字会被转换，所以也算合法
        assertTrue(ZhJa.singablePart("中"))
        assertTrue(ZhJa.singablePart("ド"))
        assertTrue(ZhJa.singablePart("+"))
        assertFalse(ZhJa.singablePart("abc"))
    }

    @Test
    fun bundledDictionaryIsShipped() {
        val chars = asset("chars.tsv")
        val phrases = asset("phrases.tsv")
        assertNotNull("chars.tsv 必须在 app/src/main/assets/zh 下", chars)
        assertNotNull("phrases.tsv 必须在 app/src/main/assets/zh 下", phrases)

        val charLines = chars!!.readLines()
        val phraseLines = phrases!!.readLines()
        assertTrue("单字表应覆盖两万字以上，实际 ${charLines.size}", charLines.size > 20000)
        assertTrue("词组表应保留三千条以上，实际 ${phraseLines.size}", phraseLines.size > 3000)

        val zhong = charLines.firstOrNull { it.startsWith("中\t") }
        // 0.42.0：单字表带声调（`zhong1`），声调是中文语调的全部信息量来源
        assertEquals("中\tzhong1", zhong)
        val banks = charLines.firstOrNull { it.startsWith("行\t") }
        assertTrue("多音字至少要有一个读音带上调号：$banks", banks!!.contains(Regex("[1-4]$")))
        assertTrue(
            "「银行」必须在词组表里读 hang",
            // 0.42.0：词组表也带声调了，「银行」是 yin2 hang2
            phraseLines.any { it == "银行\tyin2 hang2" },
        )
    }

    /** 单测的工作目录可能是模块目录，也可能是仓库根目录，两边都认。 */
    private fun asset(name: String): File? {
        val candidates = listOf(
            File("src/main/assets/zh/$name"),
            File("app/src/main/assets/zh/$name"),
        )
        return candidates.firstOrNull { it.isFile }
    }
}
