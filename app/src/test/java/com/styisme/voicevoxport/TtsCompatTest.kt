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
    fun constantsMatchAospValues() {
        // 0.47.5 的真故障：这五个值曾写成 0 / 1 / 3，系统拿 3 当非法值，
        // getDefaultVoiceNameFor() 直接 return null，setLanguage() 回 -2 → 「不支持中文」
        assertEquals(-2, TtsCompat.LANG_NOT_SUPPORTED)
        assertEquals(-1, TtsCompat.LANG_MISSING_DATA)
        assertEquals(0, TtsCompat.LANG_AVAILABLE)
        assertEquals(1, TtsCompat.LANG_COUNTRY_AVAILABLE)
        assertEquals(2, TtsCompat.LANG_COUNTRY_VAR_AVAILABLE)
    }

    @Test
    fun exactMatchIsAvailableWithCountryAndVariant() {
        // 系统传 zho-CHN：这是最常见的一条，必须给 LANG_COUNTRY_VAR_AVAILABLE(2)
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "CHN", "CN"))
        // 两字母码同样成立
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "CN", "CN"))
        assertEquals(TtsCompat.LANG_COUNTRY_VAR_AVAILABLE, TtsCompat.availability(true, "JPN", "JP"))
    }

    @Test
    fun languageOnlyOrOtherCountryFallsBack() {
        // 只给语言：LANG_AVAILABLE(0)
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, "", "CN"))
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, null, "CN"))
        // 国家不同但语言可用：仍报 0，让调用方自由回落
        assertEquals(TtsCompat.LANG_AVAILABLE, TtsCompat.availability(true, "JP", "CN"))
    }

    @Test
    fun unknownLanguageIsNotSupported() {
        assertEquals(TtsCompat.LANG_NOT_SUPPORTED, TtsCompat.availability(false, "CN", "CN"))
        assertEquals(TtsCompat.LANG_NOT_SUPPORTED, TtsCompat.availability(false, "", "CN"))
    }

    @Test
    fun chooseStylePrefersNamedVoiceThenConfigured() {
        // 系统点名真实音色：用它
        assertEquals(9, TtsCompat.chooseStyleId("voicevox-9", 5, listOf(3, 5, 9)))
        // 占位名 + 设置页选了 5：必须用 5（真机「聆听示例」读错声库就是这里丢的）
        assertEquals(5, TtsCompat.chooseStyleId("voicevox-ja-zh", 5, listOf(3, 5, 9)))
        // 占位名 + 没设置（-1）：回落第一个
        assertEquals(3, TtsCompat.chooseStyleId("voicevox-ja-zh", -1, listOf(3, 5, 9)))
        // 占位名 + 设置的那个 .vvm 已被删：回落第一个
        assertEquals(3, TtsCompat.chooseStyleId("voicevox-ja-zh", 42, listOf(3, 5, 9)))
        // 系统存的名字指向已删除的音色：同样回落
        assertEquals(5, TtsCompat.chooseStyleId("voicevox-42", 5, listOf(3, 5)))
        // 谁都没有
        assertNull(TtsCompat.chooseStyleId("voicevox-ja", -1, emptyList()))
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
        // 0.47.7：占位名不再替成第一个 style，否则设置页选的声库会被跳过
        assertEquals(TtsCompat.PENDING_STYLE, TtsCompat.styleIdOf("voicevox-ja-zh", listOf(3, 5)))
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
     * 2026-12-15 真机复现（HUAWEI SLY-AL00 / Android 16）的失败不变量：
     * `onGetLanguage()` 必须回 **ISO 639-2/T + ISO 3166-1 alpha-3** 三元组，
     * 且这个三元组拼出来的 `jpn-JPN` / `zho-CHN` 必须出现在 `CHECK_TTS_DATA` 的
     * `EXTRA_AVAILABLE_VOICES` 里 —— 系统设置页就是拿这两份字符串逐条比对的，
     * 只回 `jpn`（国家码留空）永远比不中，页面写「默认语言状态：不支持中文（中国）」，
     * 聆听示例一起置灰，哪怕 `onIsLanguageAvailable` 明明回了 3。
     */
    @Test
    fun languageTripleCarriesIso3CountryAndMatchesAvailableVoices() {
        TtsCompat.LANGUAGES.forEach { spec ->
            val triple = TtsCompat.languageTriple(spec)
            assertEquals("language must be ISO 639-2/T", spec.lang3, triple[0])
            assertEquals("country must be ISO 3166-1 alpha-3", spec.country3, triple[1])
            assertEquals("variant 留空", "", triple[2])
            // 系统页比对用的就是 `${language}-${country}`
            assertTrue(
                "${triple[0]}-${triple[1]} 不在 CHECK_TTS_DATA 名单里",
                TtsCompat.availableVoiceList().contains("${triple[0]}-${triple[1]}"),
            )
        }
    }

    @Test
    fun defaultTripleFollowsSystemLanguageAndFallsBackToJapanese() {
        // 中文系统：默认三元组必须是 zho-CHN，不能是 jpn- 或 zho-（空国家码）
        assertEquals("zho", TtsCompat.defaultLanguageTriple("zh")[0])
        assertEquals("CHN", TtsCompat.defaultLanguageTriple("zh")[1])
        assertEquals("zho", TtsCompat.defaultLanguageTriple("cmn")[0])
        // 英文系统
        assertEquals("USA", TtsCompat.defaultLanguageTriple("en")[1])
        // 引擎不认识的系统语言：回落到日语本体，仍然是完整三元组
        assertEquals("jpn", TtsCompat.defaultLanguageTriple("fr")[0])
        assertEquals("JPN", TtsCompat.defaultLanguageTriple("fr")[1])
    }

    @Test
    fun specLookupAcceptsIso2AndIso3() {
        assertEquals("zh", TtsCompat.specOfLanguage("zho")?.lang2)
        assertEquals("zh", TtsCompat.specOfLanguage("zh")?.lang2)
        assertEquals("zh", TtsCompat.specOfLanguage("cmn")?.lang2)
        assertEquals("ja", TtsCompat.specOfLanguage("jpn")?.lang2)
        assertEquals("en", TtsCompat.specOfLanguage("eng")?.lang2)
        assertNull(TtsCompat.specOfLanguage("fra"))
        assertNull(TtsCompat.specOfLanguage(null))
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
