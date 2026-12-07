package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 指南的目录算法（0.32.0）。
 *
 * 这些用例守的是三类真实会出的错：
 * 1. 首页/设置把 `START_TOC = -1` 当成章节传进来，被夹成第 1 章而不是「目录」——
 *    所以钳制只在章节语境里用，目录判定由调用方先做；
 * 2. 「下一节」在最后一章应该返回 -1，否则按钮会跳到第 1 章重开一遍；
 * 3. 章节数量、顺序一变，目录里的序号与跳转就对不上，文案里写死的「九节」也会错。
 */
class GuideCatalogTest {

    @Test
    fun chaptersAreNineAndUnique() {
        assertEquals(9, GuideCatalog.count())
        assertEquals(GuideCatalog.chapters.size, GuideCatalog.chapters.toSet().size)
    }

    @Test
    fun firstChapterIsTheBasicsOne() {
        assertEquals("basics", GuideCatalog.keyAt(0))
        assertEquals("settings", GuideCatalog.keyAt(8))
    }

    @Test
    fun clampKeepsValidIndex() {
        assertEquals(3, GuideCatalog.clamp(3))
    }

    @Test
    fun clampPullsOutOfRangeBackInside() {
        assertEquals(0, GuideCatalog.clamp(-5))
        assertEquals(8, GuideCatalog.clamp(99))
    }

    @Test
    fun nextWalksForward() {
        assertEquals(4, GuideCatalog.next(3))
    }

    @Test
    fun nextAtLastReturnsMinusOne() {
        assertEquals(-1, GuideCatalog.next(8))
        assertTrue(GuideCatalog.isLast(8))
        assertFalse(GuideCatalog.isLast(7))
    }

    @Test
    fun previousAtFirstReturnsMinusOne() {
        assertEquals(-1, GuideCatalog.previous(0))
        assertEquals(0, GuideCatalog.previous(1))
    }

    @Test
    fun nextHandlesOutOfRangeInputWithoutEscaping() {
        // Activity 里旧 Bundle 可能带回过期下标，先钳制再算邻居
        assertEquals(-1, GuideCatalog.next(99))
        assertEquals(7, GuideCatalog.previous(99))
    }
}
