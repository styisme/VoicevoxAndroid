package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 引导气泡的落点与「要不要滚」判定（0.39.1）。
 *
 * 复现的是设置页第 2 步那次卡死：目标在长页面很靠下，洞落在视口外，
 * 旧算法把气泡排到屏幕外，遮罩又吞手势，于是既点不到「下一步」也滑不动。
 */
class TourGeometryTest {

    private val gap = 16f
    private val bubbleH = 200
    private val screen = 2000

    @Test
    fun bubbleSitsBelowWhenThereIsRoom() {
        // 洞在上半屏：气泡放下面
        assertEquals(52f + gap, TourGeometry.bubbleTop(0f, 52f, bubbleH, screen, gap), 0.01f)
    }

    @Test
    fun bubbleFlipsAboveNearTheBottom() {
        // 洞贴底、下方塞不下：翻到上面，别把按钮推出屏幕
        val top = TourGeometry.bubbleTop(1800f, 1960f, bubbleH, screen, gap)
        assertEquals(1800f - gap - bubbleH, top, 0.01f)
        assertTrue(top >= 0f)
    }

    @Test
    fun bubbleIsClampedWhenTheHoleIsFarBelowTheScreen() {
        // 就是这次卡死的现场：目标在 3200 处，整屏只有 2000 高
        val top = TourGeometry.bubbleTop(3200f, 3320f, bubbleH, screen, gap)
        assertEquals((screen - bubbleH).toFloat(), top, 0.01f)
        // 按钮必须还留在屏幕里：气泡底边不超过容器高度
        assertTrue(top + bubbleH <= screen)
    }

    @Test
    fun bubbleIsClampedWhenTheHoleIsAboveTheScreen() {
        // 往上滚过头：气泡不能算出负 top，否则一半在屏幕外
        val top = TourGeometry.bubbleTop(-260f, -140f, bubbleH, screen, gap)
        assertEquals(0f, top, 0.01f)
    }

    @Test
    fun bubbleNeverExceedsTheScreenEvenIfTallerThanIt() {
        // 极端：气泡比容器还高（大字号 + 窄屏），只能贴顶
        val top = TourGeometry.bubbleTop(0f, 10f, 2400, screen, gap)
        assertEquals(0f, top, 0.01f)
    }

    @Test
    fun degenerateContainerDoesNotCrash() {
        // 首帧之前 height 还是 0：返回 0，别除零也别放负数
        assertEquals(0f, TourGeometry.bubbleTop(100f, 200f, bubbleH, 0, gap), 0.01f)
    }

    @Test
    fun scrollIsNeededWhenTheHoleFallsOutsideTheViewport() {
        val margin = 96f
        // 完整在视口内：不用滚
        assertFalse(TourGeometry.needsScroll(200f, 300f, screen, margin))
        // 太靠下
        assertTrue(TourGeometry.needsScroll(1900f, 2000f, screen, margin))
        // 太靠上
        assertTrue(TourGeometry.needsScroll(20f, 120f, screen, margin))
        // 整块在屏幕外
        assertTrue(TourGeometry.needsScroll(3200f, 3300f, screen, margin))
    }

    @Test
    fun unknownHeightAsksNoScroll() {
        // 没量出高度之前不能据此滚页面，否则首帧会乱跳
        assertFalse(TourGeometry.needsScroll(0f, 10f, 0, 96f))
    }
}
