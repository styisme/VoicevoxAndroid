package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「一步一步」的解析与步进（0.32.0）。
 *
 * 真正的风险在文案侧：三语各一套 `string-array`，一条 item 用 `§` 分两半。
 * 这几条用例守住的是：提示缺失时不会把整条当成动作、多出的分隔符不会吃掉后面的文字、
 * 最后一步的「下一步」不会回绕到第 1 步。
 */
class GuideStepsTest {

    @Test
    fun parseSplitsActionAndHint() {
        val step = GuideSteps.parse("点右上角菜单§会看到「管理声库」")
        assertEquals("点右上角菜单", step.action)
        assertEquals("会看到「管理声库」", step.hint)
    }

    @Test
    fun parseWithoutSeparatorKeepsWholeLineAsAction() {
        val step = GuideSteps.parse("  双击钢琴帘空白处  ")
        assertEquals("双击钢琴帘空白处", step.action)
        assertEquals("", step.hint)
    }

    @Test
    fun parseWithTrailingSeparatorHasEmptyHint() {
        val step = GuideSteps.parse("做一件事§")
        assertEquals("做一件事", step.action)
        assertEquals("", step.hint)
    }

    @Test
    fun parseCutsOnlyAtTheFirstSeparator() {
        // 提示里可能再出现 §（文案手滑），不能让它把提示再切一半
        val step = GuideSteps.parse("点它§会看到 a§b")
        assertEquals("点它", step.action)
        assertEquals("会看到 a§b", step.hint)
    }

    @Test
    fun parseAllKeepsOrderAndCount() {
        val steps = GuideSteps.parseAll(arrayOf("一§x", "二§y", "三§z"))
        assertEquals(3, steps.size)
        assertEquals("二", steps[1].action)
        assertEquals("z", steps[2].hint)
    }

    @Test
    fun clampKeepsStepInsideChapter() {
        assertEquals(0, GuideSteps.clamp(-3, 5))
        assertEquals(4, GuideSteps.clamp(9, 5))
        assertEquals(2, GuideSteps.clamp(2, 5))
    }

    @Test
    fun emptyChapterIsNotCrashing() {
        assertEquals(0, GuideSteps.clamp(3, 0))
        assertTrue(GuideSteps.isLast(0, 0))
        assertEquals(-1, GuideSteps.next(0, 0))
        assertEquals(0, GuideSteps.percent(0, 0))
    }

    @Test
    fun nextAtLastStepReturnsMinusOne() {
        assertEquals(-1, GuideSteps.next(4, 5))
        assertTrue(GuideSteps.isLast(4, 5))
        assertFalse(GuideSteps.isLast(3, 5))
        assertEquals(2, GuideSteps.next(1, 5))
    }

    @Test
    fun percentWalksFromFirstStepToFull() {
        assertEquals(20, GuideSteps.percent(0, 5))
        assertEquals(100, GuideSteps.percent(4, 5))
        assertEquals(100, GuideSteps.percent(99, 5))
    }
}
