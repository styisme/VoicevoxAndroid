package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语言菜单的契约测试（0.45.1）。
 *
 * 背景：0.45.0 把繁體中文/한국어分别加进朗读页、引导页、设置页三个手写列表，
 * 设置页那份漏掉了，用户更新后在设置里只看到四国语言。现在三个入口都读
 * [LocaleUtil.SELECTABLE]，这份测试就守着「五种语言一个都不能少」这条线。
 */
class LocaleMenuTest {

    @Test
    fun selectable_containsAllFiveLanguages() {
        val langs = listOf(
            LocaleUtil.JA, LocaleUtil.ZH, LocaleUtil.ZH_TW, LocaleUtil.KO, LocaleUtil.EN,
        )
        langs.forEach { tag ->
            assertTrue("缺少语言 $tag", LocaleUtil.SELECTABLE.contains(tag))
        }
        // 系统追随即 AUTO，放在第一项
        assertEquals(LocaleUtil.AUTO, LocaleUtil.SELECTABLE.first())
        assertEquals(6, LocaleUtil.SELECTABLE.size)
    }

    @Test
    fun selectable_hasNoDuplicates() {
        assertEquals(LocaleUtil.SELECTABLE.size, LocaleUtil.SELECTABLE.toSet().size)
    }

    @Test
    fun labelRes_coversEverySelectableTag() {
        // 每一项都得有对应文案，否则菜单里会出现空行或串行
        LocaleUtil.SELECTABLE.forEach { tag ->
            assertTrue("语言 $tag 没有文案资源", LocaleUtil.labelRes(tag) != 0)
        }
    }

    @Test
    fun labelRes_isDistinctPerLanguage() {
        val ids = LocaleUtil.SELECTABLE.map { LocaleUtil.labelRes(it) }
        assertEquals(ids.size, ids.toSet().size)
    }
}
