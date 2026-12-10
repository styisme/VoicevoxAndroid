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
        // 还没枚举到这个 style：返回 null（这才是真正的「名字不认识」）
        assertNull(TtsCompat.styleIdOf("voicevox-9", listOf(3)))
        assertNull(TtsCompat.styleIdOf("voicevox-abc", listOf(3)))
        assertNull(TtsCompat.styleIdOf(null, listOf(3)))
    }
}
