package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 引导步骤表是纯数据，能在 JVM 上验：页面对不对、步骤数对不对、目标 ID 有没有指到真控件、
 * 有没有把「必须点」写成「只是讲」导致用户卡在一个点不动的洞上。
 *
 * 不测遮罩绘制与点击转发：那需要真实的窗口与测量，属于仪器测试的范畴。
 */
class GuideTourTest {

    @Test
    fun chatAndSongHaveTours() {
        assertTrue(GuideTour.hasTour("chat"))
        assertTrue(GuideTour.hasTour("song"))
    }

    @Test
    fun unknownPageHasNoTour() {
        assertTrue(!GuideTour.hasTour("settings"))
        assertTrue(!GuideTour.hasTour(""))
    }

    @Test
    fun everyStepPointsAtARealId() {
        listOf("chat", "song").forEach { page ->
            GuideTour.stepsFor(page).forEach { step ->
                assertTrue("$page 有步骤没指到控件", step.targetId != 0)
            }
        }
    }

    @Test
    fun chatStepsAreTheFourFirstMoves() {
        val steps = GuideTour.stepsFor("chat")
        assertEquals(4, steps.size)
        // 顺序就是用户第一次要做的事：选声库 → 写一句 → 合成 → 找菜单
        assertEquals(R.id.voiceInput, steps[0].targetId)
        assertEquals(R.id.chatInput, steps[1].targetId)
        assertEquals(R.id.buttonSend, steps[2].targetId)
        assertEquals(R.id.toolbar, steps[3].targetId)
    }

    @Test
    fun everyTourEndsOnAShowStep() {
        // 最后一步不该要求点击：工具栏那一下是只讲解的，硬要用户点会打开菜单把遮罩顶掉
        listOf("chat", "song").forEach { page ->
            val last = GuideTour.stepsFor(page).last()
            assertEquals("$page 的收尾步骤应为只讲解", TourMode.SHOW, last.mode)
        }
    }

    @Test
    fun tapStepsHaveCopy() {
        listOf("chat", "song").forEach { page ->
            GuideTour.stepsFor(page).forEach { step ->
                assertNotNull(step.titleRes)
                assertNotNull(step.bodyRes)
            }
        }
    }
}
