package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TtsCompat` 的回归测试（0.42.1）。
 *
 * 钉的是两次真实故障：
 * 1. **ISO 国家码**：系统传 `zho-CHN`，旧实现只认 `CN`，于是 `LANG_COUNTRY_VAR_AVAILABLE`
 *    永远判不出来；MIUI 的「默认语言状态」因此显示「不支持中文（中国）」。
 * 2. **占位音色可加载**：引擎预热未完成时，`loadVoice` 必须返回成功，
 *    否则 `TextToSpeech.setLanguage()` 直接判不支持，「聆听示例」也会置灰。
 */
class TtsCompatTest {

    @Test
    fun countryAcceptsIso3AndIso2() {
        assertEquals("CN", TtsCompat.normalizeCountry("CHN"))
        assertEquals("CN", TtsCompat.normalizeCountry("cn"))
        assertEquals("JP", TtsCompat.normalizeCountry("JPN"))
        assertEquals("", TtsCompat.normalizeCountry(null))
        assertEquals("", TtsCompat.normalizeCountry(""))
    }

    @Test
    fun exactMatchIsAvailableWithCountryAndVariant() {
        // 系统传 zho-CHN：这是最常见的一条，必须给 3 而不是 1
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "CHN", "CN"))
        // 两字母码同样成立
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "CN", "CN"))
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "JPN", "JP"))
    }

    @Test
    fun languageOnlyOrOtherCountryFallsBack() {
        // 只给语言：1（0.41.1 之后不再出现 2，AOSP 对 2 的处理是历史坑）
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, "", "CN"))
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, null, "CN"))
        // 国家不同但语言可用：仍报 1，让调用方自由回落
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, "JP", "CN"))
    }

    @Test
    fun unknownLanguageIsNotSupported() {
        assertEquals(TtsCompat.LANG_NOT_SUPPORTED, TtsCompat.availability(false, "CN", "CN"))
        assertEquals(TtsCompat.LANG_NOT_SUPPORTED, TtsCompat.availability(false, "", "CN"))
    }

    @Test
    fun placeholderNamesAreRecognised() {
        assertTrue(TtsCompat.isPlaceholderVoice("voicevox-ja"))
        assertTrue(TtsCompat.isPlaceholderVoice("voicevox-ja-zh"))
        assertTrue(TtsCompat.isPlaceholderVoice("voicevox-ja-en"))
        assertFalse(TtsCompat.isPlaceholderVoice("voicevox-3"))
        assertFalse(TtsCompat.isPlaceholderVoice("voicevox-3-zh"))
        assertFalse(TtsCompat.isPlaceholderVoice(null))
        assertEquals("voicevox-ja-zh", TtsCompat.placeholderVoiceName("-zh"))
        assertEquals("voicevox-ja", TtsCompat.placeholderVoiceName(""))
    }

    @Test
    fun placeholderResolvesEvenBeforeWarmUp() {
        // 预热未完成：不再返回 null，而是哨兵 -1，loadVoice 才能通过
        assertEquals(TtsCompat.PENDING_STYLE, TtsCompat.styleIdOf("voicevox-ja-zh", emptyList()))
        // 预热完成后：占位名落到第一个真实 style
        assertEquals(3, TtsCompat.styleIdOf("voicevox-ja-zh", listOf(3, 5)))
    }

    @Test
    fun realNamesStillResolveAndUnknownAreRejected() {
        assertEquals(3, TtsCompat.styleIdOf("voicevox-3", listOf(3)))
        assertEquals(3, TtsCompat.styleIdOf("voicevox-3-zh", listOf(3)))
        assertEquals(3, TtsCompat.styleIdOf("voicevox-3-en", listOf(3)))
        // 0.42.2：数字名即使此刻没枚举到也放行——系统 Settings 里可能存着一个
        // 后来被删掉的 .vvm 的音色名，loadVoice 失败会让整个引擎被判不可用
        assertEquals(9, TtsCompat.styleIdOf("voicevox-9", listOf(3)))
        assertEquals(9, TtsCompat.styleIdOf("voicevox-9-zh", listOf(3)))
        // 真正的「名字不认识」仍然拒绝
        assertNull(TtsCompat.styleIdOf("voicevox-abc", listOf(3)))
        assertNull(TtsCompat.styleIdOf("something-else", listOf(3)))
        assertNull(TtsCompat.styleIdOf(null, listOf(3)))
    }

    /**
     * 0.42.1 的真机上失败不变量：**默认音色的名字必须永远能在同一份 voice 名单里查到**。
     * 预热前后都要成立，否则 `TextToSpeech.getDefaultVoice()` 就是 null，
     * 系统页继续写「不支持中文（中国）」。
     */
    @Test
    fun defaultVoiceNameIsAlwaysInTheVoiceList() {
        val suffixes = listOf("", "-zh", "-en")
        val beforeWarmUp = TtsCompat.voiceNames(emptyList(), suffixes)
        val afterWarmUp = TtsCompat.voiceNames(listOf(2, 3, 5), suffixes)

        suffixes.forEach { suffix ->
            val name = TtsCompat.defaultVoiceName(suffix)
            assertTrue("$name missing before warm-up", beforeWarmUp.contains(name))
            assertTrue("$name missing after warm-up", afterWarmUp.contains(name))
            // 而且这条名字必须能被 loadVoice 接受（预热前后都不为 null）
            assertTrue(TtsCompat.styleIdOf(name, emptyList()) != null)
            assertTrue(TtsCompat.styleIdOf(name, listOf(2, 3, 5)) != null)
        }

        // 预热后真实音色也在名单里，系统里仍能单独挑某个角色
        assertTrue(afterWarmUp.contains("voicevox-3-zh"))
        // 预热前不该凭空出现真实音色名
        assertFalse(beforeWarmUp.contains("voicevox-3-zh"))
    }
}
