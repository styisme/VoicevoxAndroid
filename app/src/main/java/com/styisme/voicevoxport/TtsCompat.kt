package com.styisme.voicevoxport

import java.util.Locale

/**
 * 系统朗读（TTS）里那些**纯逻辑**的兼容规则（0.42.1）。
 *
 * 单独抽出来有两个原因：
 * 1. `TextToSpeechService` 是 Android 类，单元测试里造不出来；这里只放不碰 Android 的判定逻辑，
 *    才能在 `testReleaseUnitTest` 里钉住。
 * 2. 0.41.1 与 0.42.1 的两次修复都栽在「系统到底问了什么」上，把规则写在一处、配一组断言，
 *    以后不用再靠回忆。
 *
 * 背景（MIUI / HyperOS 的「文本转语音」页面）：
 * - 页面里「默认语言状态：不支持中文（中国）」与「聆听示例」置灰，等价于
 *   `TextToSpeech.setLanguage(Locale.CHINA)` 返回了 `LANG_NOT_SUPPORTED`。
 * - AOSP 的这条链路是：`isLanguageAvailable` → `getDefaultVoiceNameFor` → **`loadVoice`**
 *   → 再按名字回查 `getVoices()`。只要 `loadVoice` 回 ERROR，就判「不支持」，
 *   跟前两步返回什么无关。
 * - 而 `loadVoice` 之前一旦解析不出 styleId 就会回 ERROR —— 引擎刚绑定、`voiceStyles` 还是空的
 *   那几秒（首次启动要解压一百多兆资产）正好命中这条路，于是页面一打开就是「不支持」。
 *
 * 另外 `getDefaultVoiceNameFor` 传进来的国家码是 **ISO 3166-1 alpha-3**（`zho-CHN`），
 * 不是我们内部用的 `zh-CN`；0.41.1 只认 `CN`，于是「完全匹配」判不出来，退化成了 `LANG_AVAILABLE`。
 */
object TtsCompat {

    /** 与 `TextToSpeech` 的常量同值；这里用普通 Int，免得测试依赖 android.jar 的桩实现。 */
    const val LANG_NOT_SUPPORTED = 0
    const val LANG_AVAILABLE = 1
    const val LANG_COUNTRY_VAR_AVAILABLE = 3

    /**
     * 「占位音色」的 styleId 哨兵：`voiceStyles` 还没就绪时，先让名字合法、能 load，
     * 真正合成时再回落到「设置页选的声库 / 引擎第一个 style」。
     * 用 -1 而不是 null，是因为调用方要区分「名字不认识」与「名字认识但音色还没枚举出来」。
     */
    const val PENDING_STYLE = -1

    /** ISO 3166-1 alpha-3 → alpha-2。系统只对这几天常见值传三字母码。 */
    private val COUNTRY_ALPHA3 = mapOf(
        "CHN" to "CN",
        "JPN" to "JP",
        "USA" to "US",
        "GBR" to "GB",
        "KOR" to "KR",
    )

    /** 占位音色的名字：`voicevox-ja` / `voicevox-ja-zh` / `voicevox-ja-en`。 */
    private val PLACEHOLDER_BODIES = setOf("ja", "ja-zh", "ja-en")

    /**
     * 国家码归一化：`zho-CHN` 里的 `CHN` 要能对上 `zh-CN` 里的 `CN`。
     * 空串保持空串（表示「系统只给了语言」）。
     */
    fun normalizeCountry(code: String?): String {
        val upper = code?.uppercase(Locale.ROOT).orEmpty()
        return COUNTRY_ALPHA3[upper] ?: upper
    }

    /**
     * `onIsLanguageAvailable` 的判定。
     *
     * - 语言不认识 → 0；
     * - 只给语言、或国家不同但语言可用 → 1（**绝不能回 2**，AOSP 的
     *   `getDefaultVoiceNameFor()` 只对 1 / 2 / 3 继续往下走，而 2 会在别处被当成
     *   「国家完全匹配」的旧含义，历史版本因此 `getDefaultVoice()` 为 null）；
     * - 语言 + 国家完全匹配（含三字母国家码） → 3。
     *
     * @param languageMatched 调用方已经确认语言认识时为 true
     */
    fun availability(languageMatched: Boolean, country: String?, expectedCountry: String): Int {
        if (!languageMatched) return LANG_NOT_SUPPORTED
        val c = normalizeCountry(country)
        return when {
            c.isEmpty() -> LANG_AVAILABLE
            c == expectedCountry.uppercase(Locale.ROOT) -> LANG_COUNTRY_VAR_AVAILABLE
            else -> LANG_AVAILABLE
        }
    }

    /** 这个名字是不是「预热未完成时的占位名」。 */
    fun isPlaceholderVoice(voiceName: String?): Boolean {
        val body = voiceName?.removePrefix("voicevox-") ?: return false
        return body in PLACEHOLDER_BODIES
    }

    /** 占位名字的构造：语种后缀与真实音色一致，`ja` 传空串。 */
    fun placeholderVoiceName(suffix: String): String = "voicevox-ja$suffix"

    /**
     * voice 名字 → styleId。
     *
     * - `voicevox-3` / `voicevox-3-zh` / `voicevox-3-en` → 3（老版本存下的旧名字仍有效）；
     * - 占位名 → 已就绪时的第一个 style，**没就绪时给 [PENDING_STYLE]**（不再返回 null，
     *   否则系统 `loadVoice` 直接判失败）；
     * - 其它 → null。
     */
    fun styleIdOf(voiceName: String?, availableStyleIds: List<Int>): Int? {
        if (voiceName == null) return null
        if (isPlaceholderVoice(voiceName)) {
            return availableStyleIds.firstOrNull() ?: PENDING_STYLE
        }
        val body = voiceName.removePrefix("voicevox-")
        val id = body.substringBefore('-').toIntOrNull() ?: return null
        // 0.42.2：只要名字里的 styleId 是数字就放行，不再要求它此刻出现在列表里。
        // 系统会把用户选过的 voice 名字存进 Settings.Secure；那个 .vvm 后来被删掉时，
        // 旧逻辑让 loadVoice 回 ERROR，系统随即把整个引擎判成不可用。
        // 真正不存在的音色在合成阶段自然会回落到「设置页选的声库」，没有必要在这里失败。
        return id.takeIf { it >= 0 }
    }

    /**
     * 系统问「这门语言的默认音色叫什么」时**永远**回答占位名（0.42.2）。
     *
     * 原因：`TextToSpeech` 客户端在绑定引擎时缓存一份 `getVoices()`，之后
     * `getDefaultVoice()` 只在这份缓存里按名字回查。引擎预热完成后，
     * `getDefaultVoiceNameFor()` 若改口报真实音色名（`voicevox-3-zh`），
     * 而缓存里只有预热前那三条占位名，回查就会落空 → `getDefaultVoice()` 为 null
     * → 页面继续显示「不支持中文（中国）」，且不会自愈。
     *
     * 占位名在 `onGetVoices()` 里**始终存在**（预热前后都在），所以它是唯一一个
     * 在任意枚举顺序下都一定能被回查到的名字；它解析成 `PENDING_STYLE`，
     * 合成时再落到「设置页选的声库 → 引擎第一个 style」。
     */
    fun defaultVoiceName(suffix: String): String = placeholderVoiceName(suffix)

    /**
     * 一次枚举里应该给出的全部 voice 名字，顺序：每个语种一条占位名，然后才是真实音色。
     *
     * 抽出来是为了让单测能直接断言「默认名一定在这份名单里」——
     * 预热前（`styleIds` 为空）与预热后都必须成立，这正是 0.42.1 没守住的那条不变量。
     */
    fun voiceNames(styleIds: List<Int>, suffixes: List<String>): List<String> {
        val placeholders = suffixes.map { placeholderVoiceName(it) }
        val real = suffixes.flatMap { suffix -> styleIds.map { "voicevox-$it$suffix" } }
        return placeholders + real
    }
}
