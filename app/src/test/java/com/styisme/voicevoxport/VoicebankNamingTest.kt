package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导入声库时文件名处理的测试（0.31.0）。
 *
 * 这一层只要错一处，用户看到的就是「导入失败」四个字，而真正的原因藏在文件名里：
 * 名字里带斜杠会跑到别的目录、没有后缀会被当成未知文件、和内置包同名会把官方声库顶掉。
 * 所以每条用例都钉一个真实会遇到的 provider 返回值。
 */
class VoicebankNamingTest {

    @Test
    fun keepsPlainName() {
        assertEquals("mybank.vvm", VoicebankNaming.normalize("mybank.vvm"))
    }

    @Test
    fun normalisesCaseAndUppercaseExtension() {
        assertEquals("MyBank.vvm", VoicebankNaming.normalize("MyBank.VVM"))
    }

    @Test
    fun stripsPathThatProvidersStuffIntoDisplayName() {
        // 下载目录里的文件，某些 provider 给的就是这条带卷标的完整路径
        assertEquals("ずんだ.vvm", VoicebankNaming.normalize("primary:Download/ずんだ.vvm"))
        assertEquals("voice.vvm", VoicebankNaming.normalize("C:\\Users\\x\\voice.vvm"))
    }

    @Test
    fun appendsExtensionWhenProviderGivesNone() {
        // DocumentsProvider 常把 DISPLAY_NAME 报成 "document" 这种没有后缀的名字
        assertEquals("document.vvm", VoicebankNaming.normalize("document"))
    }

    @Test
    fun fallsBackWhenNameIsEmpty() {
        assertEquals("voicebank-1733558400000.vvm", VoicebankNaming.normalize(null, 1733558400000L))
        assertEquals("voicebank-1.vvm", VoicebankNaming.normalize("   ", 1L))
    }

    @Test
    fun replacesIllegalCharactersInsteadOfFailingWrite() {
        assertEquals("a_b_c_.vvm", VoicebankNaming.normalize("a_b_c?.vvm"))
        assertEquals("a_b.vvm", VoicebankNaming.normalize("a\u0001b.vvm"))
    }

    @Test
    fun truncatesLongBaseButAlwaysKeepsExtension() {
        val long = "长".repeat(100) + ".vvm"
        val name = VoicebankNaming.normalize(long)
        assertEquals(64 + ".vvm".length, name.length)
        assertTrue(name.endsWith(".vvm"))
    }

    @Test
    fun reservedIsCaseInsensitive() {
        // 内置 0.vvm 绝不能被子定义包覆盖：引擎把它和 s0.vvm 的 model id 绑在一起
        assertTrue(VoicebankNaming.isReserved("0.VVM", listOf("0.vvm", "1.vvm")))
        assertFalse(VoicebankNaming.isReserved("mine.vvm", listOf("0.vvm", "1.vvm")))
    }
}
