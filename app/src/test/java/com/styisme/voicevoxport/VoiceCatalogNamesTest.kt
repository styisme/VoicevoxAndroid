package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.41.0：角色名必须三语齐全。
 *
 * 这一轮的诉求是「每个角色名都要有中文译名，优先萌娘百科，没条目就自己译」。
 * 表里漏一条，界面上就会出现一行日文原名夹在中文中间；所以这里把 `packs` 里出现过的
 * 每一个角色名都拉出来，要求 `character(name, "zh")` / `character(name, "en")` 都真的换过名字，
 * 只有「本来就是拉丁字或本来就是汉字」的那几个例外。
 */
class VoiceCatalogNamesTest {

    private val allNames: List<String> =
        VoiceCatalog.packs.flatMap { pack -> pack.characters.map { it.name } }.distinct()

    /** 原名与译名本来就该一样的：拉丁名、已经写成汉字的日文名、以及纯中文的女声/男声。 */
    private val sameOnPurpose = setOf(
        "No.7", "Voidoll", "WhiteCUL",
        "玄野武宏", "白上虎太郎", "雀松朱司", "剣崎雌雄", "満別花丸", "離途", "黒沢冴白", "後鬼",
        "小夜/SAYO", "女声1", "女声2", "女声3", "女声4", "女声5", "女声6",
        "男声1", "男声2", "男声3",
    )

    @Test
    fun everyCharacterHasChineseName() {
        val missing = allNames.filter { sameOnPurpose.contains(it).not() }
            .filter { VoiceCatalog.character(it, "zh") == it }
        assertTrue("这些角色还没有中文名：$missing", missing.isEmpty())
    }

    @Test
    fun everyCharacterHasEnglishName() {
        val missing = allNames.filter { sameOnPurpose.contains(it).not() }
            .filter { VoiceCatalog.character(it, "en") == it }
        assertTrue("这些角色还没有英文名：$missing", missing.isEmpty())
    }

    @Test
    fun noNameIsBlank() {
        allNames.forEach { name ->
            assertTrue(name.isNotBlank())
            assertTrue(VoiceCatalog.character(name, "zh").isNotBlank())
            assertTrue(VoiceCatalog.character(name, "en").isNotBlank())
        }
    }

    @Test
    fun japaneseNamesStayUntouched() {
        allNames.forEach { name ->
            assertEquals(name, VoiceCatalog.character(name, "ja"))
        }
    }

    /** 萌娘百科的条目名，逐条钉住，避免以后被「顺手改得更顺口」改回去。 */
    @Test
    fun moegirlNamesArePinned() {
        val pinned = mapOf(
            "ずんだもん" to "俊达萌",
            "四国めたん" to "四国玫碳",
            "春日部つむぎ" to "春日部䌷",
            "東北ずん子" to "东北俊子",
            "東北きりたん" to "东北切蒲英",
            "東北イタコ" to "东北伊达子",
            "九州そら" to "九州宇宙",
            "中国うさぎ" to "中国兔",
            "もち子さん" to "模型娘饼子",
            "中部つるぎ" to "中部剑",
            "ぞん子" to "Zone子",
            "ユーレイちゃん" to "幽灵酱",
            "冥鳴ひまり" to "冥鸣阳葵",
            "波音リツ" to "波音Ritsu",
            "櫻歌ミコ" to "櫻歌Miko",
            "麒ヶ島宗麟" to "麒ヶ岛宗麟",
            "あんこもん" to "安可萌",
            "栗田まろん" to "栗田栗子",
        )
        pinned.forEach { (ja, zh) ->
            assertEquals(ja, zh, VoiceCatalog.character(ja, "zh"))
            assertNotEquals(ja, VoiceCatalog.character(ja, "en"))
        }
    }

    /** 下拉框里的一行是「角色 / 风格」，风格也必须有中文名，不能留下「ノーマル」。 */
    @Test
    fun everyStyleHasChineseName() {
        val styles = VoiceCatalog.packs.flatMap { pack ->
            pack.characters.flatMap { it.styles.map { s -> s.name } }
        }.distinct()
        val missing = styles.filter { VoiceCatalog.style(it, "zh") == it }
        assertTrue("这些风格还没有中文名：$missing", missing.isEmpty())
    }
}
