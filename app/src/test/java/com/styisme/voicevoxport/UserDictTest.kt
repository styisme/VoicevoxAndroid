package com.styisme.voicevoxport

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 用户词典（0.43.0）的纯逻辑测试。
 *
 * 替换规则是这一版唯一会影响「读出来是什么」的地方，所以边界都钉在这里：
 * 最长匹配、同长度看优先级、不递归改写、导入是否覆盖、片假名校验。
 */
class UserDictTest {

    private fun dict(): UserDict =
        UserDict(File.createTempFile("dict", ".json").also { it.delete() }).also { it.reload() }

    @Test
    fun longestMatchWins() {
        val d = dict()
        d.add("東京都", "トウキョウト", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        d.add("東京", "トウキョウ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        assertEquals("トウキョウトに住む", d.apply("東京都に住む"))
    }

    @Test
    fun sameSurfaceUsesHigherPriority() {
        val d = dict()
        d.add("VOICEVOX", "ボイスボックス", 0, UserDict.WORD_TYPE_DEFAULT, 3)
        d.add("VOICEVOX", "ボイボ", 0, UserDict.WORD_TYPE_DEFAULT, 9)
        assertEquals("ボイボの声", d.apply("VOICEVOXの声"))
    }

    @Test
    fun replacementIsNotRecursive() {
        val d = dict()
        d.add("あ", "イ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        d.add("イ", "ウ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        // 替换出来的「イ」不能再命中「イ→ウ」，否则一句里会连锁改写
        assertEquals("イ", d.apply("あ"))
    }

    @Test
    fun untouchedTextStaysIntact() {
        val d = dict()
        assertEquals("ぜんぜん関係ない", d.apply("ぜんぜん関係ない"))
        d.add("関係", "カンケイ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        assertEquals("ぜんぜんカンケイない", d.apply("ぜんぜん関係ない"))
    }

    @Test
    fun emptyEntriesDoNotExplode() {
        val d = dict()
        d.add("", "カラ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        d.add("ある", "", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        assertEquals("ある", d.apply("ある"))
    }

    @Test
    fun exportImportRoundTripKeepsFields() {
        val source = dict()
        val id = source.add("ずんだもん", "ズンダモン", 2, "PROPER_NOUN", 8).id
        val exported = source.export()

        val target = dict()
        val count = target.importFrom(exported, override = false)
        assertEquals(1, count)
        val entry = target.find(id)
        assertEquals("ズンダモン", entry?.pronunciation)
        assertEquals(2, entry?.accentType)
        assertEquals("PROPER_NOUN", entry?.wordType)
        assertEquals(8, entry?.priority)
    }

    @Test
    fun importRespectsOverride() {
        val d = dict()
        d.add("テスト", "テスト", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        val incoming = JSONObject().put(
            "uuid-1",
            JSONObject().put("word", "テスト").put("pronunciation", "テスツ").put("priority", 9),
        )
        assertEquals(0, d.importFrom(incoming, override = false))
        assertEquals("テスト", d.apply("テスト"))
        assertEquals(1, d.importFrom(incoming, override = true))
        assertEquals("テスツ", d.apply("テスト"))
    }

    @Test
    fun updateAndRemoveByIdentity() {
        val d = dict()
        val id = d.add("ぴえん", "ピエン", 0, UserDict.WORD_TYPE_DEFAULT, 5).id
        assertTrue(d.update(id, null, "ピエーン", null, null, 7))
        assertEquals("ピエーン", d.find(id)?.pronunciation)
        assertEquals(7, d.find(id)?.priority)
        assertTrue(d.remove(id))
        assertEquals(0, d.size)
        assertFalse(d.remove(id))
    }

    @Test
    fun katakanaValidation() {
        assertTrue(UserDict.isKatakana("ボイボ"))
        assertTrue(UserDict.isKatakana("ヴー"))
        assertFalse(UserDict.isKatakana("ぼいぼ"))
        assertFalse(UserDict.isKatakana("ボイボ1"))
        assertFalse(UserDict.isKatakana(""))
    }

    @Test
    fun persistedFileSurvivesReopen() {
        val file = File.createTempFile("dict", ".json").also { it.delete() }
        val first = UserDict(file)
        first.add("ほげ", "ホゲ", 0, UserDict.WORD_TYPE_DEFAULT, 5)
        val second = UserDict(file)
        second.reload()
        assertEquals(1, second.size)
        assertEquals("ホゲ", second.apply("ほげ"))
        file.delete()
    }
}
