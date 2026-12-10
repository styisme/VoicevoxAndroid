package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.42.0：中文语调的纯逻辑测试。
 *
 * 直接测 [ZhTone.moraPitch]——`AudioQuery` 一构造就会加载 native，JVM 单测里碰不得，
 * 所以把音高计算抽成纯函数，这里锁的是**方向**：T1 高、T2/T3 低起、T4 高起，
 * 多 mora 音节要铺开成一条线，强度 0 原样不动。
 */
class ZhToneTest {

    private val base = 5.6

    private fun semi(pitch: Double) = 12 * Math.log(Math.exp(pitch) / Math.exp(base)) / Math.log(2.0)

    private fun one(tone: Int, index: Int = 0, count: Int = 4, strength: Double = 1.0) =
        semi(ZhTone.moraPitch(tone, 0, 1, base, strength, index, count))

    @Test
    fun `四声的起点方向不能反`() {
        val t1 = one(1, 0)
        val t2 = one(2, 1)
        val t3 = one(3, 2)
        val t4 = one(4, 3)
        assertTrue("T1 应该在 +2 半音以上，实际 $t1", t1 > 2.0)
        assertTrue("T2 应该低于基线，实际 $t2", t2 < 0.0)
        assertTrue("T3 应该比 T2 更低，实际 $t3 vs $t2", t3 < t2)
        // 末音节还要吃语流降阶与句末降调，所以看「相对 T3 抬高」而不是绝对高位
        assertTrue("T4 应该明显高于 T3，实际 $t4 vs $t3", t4 > t3 + 1.5)
    }

    @Test
    fun `多 mora 音节铺开成一条下降线`() {
        val pitches = (0..2).map { semi(ZhTone.moraPitch(4, it, 3, base, 1.0, 0, 2)) }
        assertTrue("第四声三个 mora 要一路往下：$pitches", pitches[0] > pitches[1] && pitches[1] > pitches[2])
    }

    @Test
    fun `强度为零时原样返回`() {
        for (tone in 0..4) {
            assertEquals(base, ZhTone.moraPitch(tone, 0, 1, base, 0.0, 0, 1), 1e-9)
        }
    }

    @Test
    fun `语流降阶一路压低，但有封顶`() {
        val early = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 0, 5))
        val late = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 5, 5))
        assertTrue("第 6 个音节应该比第 1 个低：$early -> $late", late < early)
        val veryLate = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 200, 200))
        assertTrue("降阶必须封顶，不能一路掉下去：$veryLate", veryLate > -6.0)
    }

    @Test
    fun `句末降调与疑问句升调`() {
        val statement = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 0, 1, question = false))
        val question = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 0, 1, question = true))
        assertTrue("疑问句句末应该比陈述句高：$statement vs $question", question > statement + 3.0)
    }

    @Test
    fun `强度 2 的方向与强度 1 一致，只是幅度更大`() {
        val normal = semi(ZhTone.moraPitch(1, 0, 1, base, 1.0, 0, 4))
        val strong = semi(ZhTone.moraPitch(1, 0, 1, base, 2.0, 0, 4))
        assertTrue("强度加倍应当抬高幅度：$normal -> $strong", strong > normal)
        assertTrue("但不能超过一个八度", strong < 12.0)
    }
}
