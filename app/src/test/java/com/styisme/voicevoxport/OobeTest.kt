package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 初次设置的九页与门禁是纯数据，能在 JVM 上验：
 * 页序对不对、条款是不是「到底才可同意」、每页主按钮说不说它要做的事。
 *
 * 不测引擎加载、试听与系统朗读状态：那需要真实 Context 与设备。
 */
class OobeTest {

    @Test
    fun nineStepsInFixedOrder() {
        // 顺序是产品决定：先讲清楚是什么，再让人同意，再给一次「从旧机器导入」的机会（0.40.0），
        // 再定语言与外观，再挑声库，再单独一页调朗读的声音（0.39.0），
        // 再一页定加速/中文读音/自动更新（0.40.0），再问指南，最后才进应用
        assertEquals(
            listOf(
                Oobe.Step.WELCOME,
                Oobe.Step.TERMS,
                Oobe.Step.TRANSFER,
                Oobe.Step.APPEARANCE,
                Oobe.Step.BANKS,
                Oobe.Step.TTS,
                Oobe.Step.EXTRAS,
                Oobe.Step.GUIDE,
                Oobe.Step.DONE,
            ),
            Oobe.steps
        )
        assertEquals(9, Oobe.COUNT)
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
        // 导入页、外观页、朗读页、加速页都只是一步过渡，按钮就该写「下一步」
        assertEquals(R.string.oobe_next, Oobe.primaryLabel(Oobe.indexOf(Oobe.Step.TRANSFER), wantGuide = true))
        assertEquals(R.string.oobe_next, Oobe.primaryLabel(3, wantGuide = true))
        assertEquals(R.string.oobe_next, Oobe.primaryLabel(Oobe.indexOf(Oobe.Step.TTS), wantGuide = true))
        assertEquals(R.string.oobe_enter_app, Oobe.primaryLabel(Oobe.indexOf(Oobe.Step.DONE), wantGuide = true))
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
        assertEquals("1 / 9", Oobe.stepLabel(0))
        assertEquals("9 / 9", Oobe.stepLabel(8))
    }

    @Test
    fun readAloudSitsRightAfterVoices() {
        // 朗读页紧跟在声库页后面：声库列表刚在上一步加载完，进来就能选、能试听
        assertEquals(Oobe.indexOf(Oobe.Step.BANKS) + 1, Oobe.indexOf(Oobe.Step.TTS))
        // 指南页的回程目标是最后一页，插页不该把它算错
        assertEquals(Oobe.COUNT - 1, Oobe.indexOf(Oobe.Step.DONE))
    }

    @Test
    fun importSitsOnTheThirdPage() {
        // 用户明确要求：导入导出页是第 3 页，而且在条款之后、所有选项之前——
        // 只有排在这里，「导入完直接跳过后面所有选项」才说得通
        assertEquals(2, Oobe.indexOf(Oobe.Step.TRANSFER))
        assertEquals(Oobe.indexOf(Oobe.Step.TERMS) + 1, Oobe.indexOf(Oobe.Step.TRANSFER))
        assertEquals(Oobe.indexOf(Oobe.Step.TRANSFER) + 1, Oobe.indexOf(Oobe.Step.APPEARANCE))
        // 导入成功就直接落到最后一页，中间每一页都是被跳过的
        assertTrue(Oobe.indexOf(Oobe.Step.DONE) > Oobe.indexOf(Oobe.Step.TRANSFER))
        assertEquals(Oobe.steps.last(), Oobe.Step.DONE)
    }

    @Test
    fun accelerationPageComesAfterReadAloud() {
        // 加速页排在朗读页之后：切加速要重建引擎，放在试听页之前会把刚起来的引擎再拆一次
        assertEquals(Oobe.indexOf(Oobe.Step.TTS) + 1, Oobe.indexOf(Oobe.Step.EXTRAS))
        assertEquals(Oobe.indexOf(Oobe.Step.EXTRAS) + 1, Oobe.indexOf(Oobe.Step.GUIDE))
    }
}
