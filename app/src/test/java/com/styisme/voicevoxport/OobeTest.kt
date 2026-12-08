package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 初次设置的六页与门禁是纯数据，能在 JVM 上验：
 * 页序对不对、条款是不是「到底才可同意」、第 4 页的按钮说不说它要做的事。
 *
 * 不测引擎加载与系统朗读状态：那需要真实 Context 与设备。
 */
class OobeTest {

    @Test
    fun sixStepsInFixedOrder() {
        // 顺序是产品决定：先讲清楚是什么，再让人同意，再定语言与外观，再挑声库，
        // 再问指南，最后才进应用（语言切早了会让用户刚看到欢迎词就被重建）
        assertEquals(
            listOf(
                Oobe.Step.WELCOME,
                Oobe.Step.TERMS,
                Oobe.Step.APPEARANCE,
                Oobe.Step.BANKS,
                Oobe.Step.GUIDE,
                Oobe.Step.DONE,
            ),
            Oobe.steps
        )
        assertEquals(6, Oobe.COUNT)
        assertEquals(Oobe.steps.size, Oobe.COUNT)
    }

    @Test
    fun everyStepHasATitle() {
        Oobe.steps.forEach { step ->
            assertTrue("${step.name} 没有标题", step.titleRes != 0)
        }
    }

    @Test
    fun agreementIsBlockedUntilTheEnd() {
        // 没滑到底就是不能同意——这是条款页唯一的意义，写成 true 等于这一页白放
        assertFalse(Oobe.termsAgreeEnabled(atBottom = false))
        assertTrue(Oobe.termsAgreeEnabled(atBottom = true))
    }

    @Test
    fun guideStepButtonSaysWhatItDoes() {
        val guide = Oobe.indexOf(Oobe.Step.GUIDE)
        // 选「现在带我看」时按钮必须写「开始指南」，否则和「下一步」没区别
        assertEquals(R.string.oobe_guide_start, Oobe.primaryLabel(guide, wantGuide = true))
        assertEquals(R.string.oobe_next, Oobe.primaryLabel(guide, wantGuide = false))
        // 其余几页不该被 wantGuide 影响
        assertEquals(R.string.oobe_begin, Oobe.primaryLabel(0, wantGuide = true))
        assertEquals(R.string.oobe_agree_continue, Oobe.primaryLabel(1, wantGuide = true))
        // 外观页只是一步过渡，按钮就该写「下一步」
        assertEquals(R.string.oobe_next, Oobe.primaryLabel(2, wantGuide = true))
        assertEquals(R.string.oobe_enter_app, Oobe.primaryLabel(5, wantGuide = true))
    }

    @Test
    fun stepIndexRoundTrips() {
        Oobe.steps.forEachIndexed { index, step ->
            assertEquals(index, Oobe.indexOf(step))
            assertEquals(step, Oobe.at(index))
        }
    }

    @Test
    fun outOfRangeIndexesFallBackInsteadOfCrashing() {
        // 从设置重置和启动拦截进来的 extra 可能被篡改或残留旧值，这里不能崩
        assertEquals(Oobe.Step.WELCOME, Oobe.at(-3))
        assertEquals(Oobe.Step.DONE, Oobe.at(99))
        assertEquals("1 / 6", Oobe.stepLabel(0))
        assertEquals("6 / 6", Oobe.stepLabel(5))
    }
}
