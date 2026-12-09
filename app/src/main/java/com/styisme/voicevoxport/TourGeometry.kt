package com.styisme.voicevoxport

import kotlin.math.max

/**
 * 引导气泡的落点计算（0.39.1）。
 *
 * 抽成纯函数的原因：0.39.0 之前这里直接取「洞下方 / 洞上方」，没有夹回容器内。
 * 设置页第 2 步的目标（`swApi`）在长页面里离视口很远，算出来的 top 是个大负数或大正数，
 * 气泡整个被排到屏幕外，而遮罩又会吞掉所有手势——用户既看不到气泡上的「下一步」，
 * 也没法自己往下滑，于是「卡死」。
 *
 * 现在两条都兜住：目标先替用户滚进视口（`needsScroll` 决定要不要滚），
 * 气泡落点无论洞在哪都夹在容器内（`bubbleTop`）。
 */
object TourGeometry {

    /**
     * 气泡该放在哪个 y。
     *
     * 顺序：洞下方有地方就放下方；否则放上方；上下都塞不下就贴底。
     * 最后一定夹回 `0..containerHeight - bubbleHeight`，宁可压住洞也不排到屏幕外。
     */
    fun bubbleTop(
        holeTop: Float,
        holeBottom: Float,
        bubbleHeight: Int,
        containerHeight: Int,
        gap: Float,
    ): Float {
        if (containerHeight <= 0) return 0f
        val h = bubbleHeight.toFloat()
        val below = holeBottom + gap
        val above = holeTop - gap - h
        val top = when {
            below + h <= containerHeight -> below
            above >= 0f -> above
            else -> containerHeight - h
        }
        return top.coerceIn(0f, max(0f, containerHeight - h))
    }

    /**
     * 洞是否完整落在视口里（留 [margin] 余量）。
     *
     * 不完整就得先替用户滚一下——遮罩吞手势，用户自己滑不动。
     */
    fun needsScroll(
        holeTop: Float,
        holeBottom: Float,
        containerHeight: Int,
        margin: Float,
    ): Boolean = containerHeight > 0 &&
        (holeTop < margin || holeBottom > containerHeight - margin)
}
