package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导览路线是纯数据，能在 JVM 上验：
 * 覆盖到哪些功能页、顺序对不对、每一步有没有指到真控件、每一段有没有「下一站」的收尾。
 *
 * 不测遮罩绘制与点击转发：那需要真实窗口与测量，属于仪器测试。
 */
class GuideTourTest {

    @Test
    fun routeCoversEveryFeatureScreen() {
        // 入口只有一个按钮，那一条路必须把六块功能都走到，缺一段就是「有的地方没有指南」
        assertEquals(
            listOf("chat", "voicebank", "song", "synth", "tts", "settings"),
            GuideTour.pages.map { it.key }
        )
    }

    @Test
    fun everyPageHasStepsAndAnActivity() {
        GuideTour.pages.forEach { page ->
            assertTrue("${page.key} 没有步骤", page.steps.isNotEmpty())
            assertNotNull("${page.key} 没有目标页面", page.activity)
        }
    }

    @Test
    fun everyStepPointsAtARealId() {
        GuideTour.pages.forEach { page ->
            page.steps.forEach { step ->
                assertTrue("${page.key} 有步骤没指到控件", step.targetId != 0)
                assertTrue(step.titleRes != 0)
                assertTrue(step.bodyRes != 0)
            }
        }
    }

    @Test
    fun eachChapterEndsOnAShowStep() {
        // 每段最后一步只讲解：点了就自动去下一页，不能让用户卡在一个会跳页的洞上
        GuideTour.pages.forEach { page ->
            assertEquals("${page.key} 的收尾步骤应为只讲解", TourMode.SHOW, page.steps.last().mode)
        }
    }

    @Test
    fun chatStepsAreTheFourFirstMoves() {
        val steps = GuideTour.stepsFor("chat")
        assertEquals(4, steps.size)
        assertEquals(R.id.voiceInput, steps[0].targetId)
        assertEquals(R.id.chatInput, steps[1].targetId)
        assertEquals(R.id.buttonSend, steps[2].targetId)
        assertEquals(R.id.toolbar, steps[3].targetId)
    }

    @Test
    fun nextStationTitlesExistForAllButTheLast() {
        GuideTour.pages.indices.forEach { i ->
            val hasNext = i + 1 < GuideTour.pageCount()
            val title = GuideTour.nextTitleRes(i)
            if (hasNext) assertNotNull("第 $i 段缺下一站标题", title)
            else assertEquals("最后一段不该有下一站", 0, title ?: 0)
        }
    }

    @Test
    fun settingsSegmentNeverAsksForATap() {
        // 设置页每一行点下去都会跳走（进声库、进朗读设置、开服务器），
        // 所以这一页只做指示，一个 TAP 都不能有，否则用户点完就听不到后半句了
        GuideTour.stepsFor("settings").forEach { step ->
            assertEquals(TourMode.SHOW, step.mode)
        }
    }

    @Test
    fun unknownPageHasNoTour() {
        assertTrue(!GuideTour.hasTour(""))
        assertTrue(!GuideTour.hasTour("nope"))
        assertEquals(-1, GuideTour.indexOfPage("nope"))
    }
}
