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

    /**
     * 与 `TextToSpeech` 的常量**逐值对齐**；这里用普通 Int，免得测试依赖 android.jar 的桩实现。
     *
     * 0.47.5 之前这里是错的一套（0 / 1 / 3），把「不可用」写成了 0、把「完全匹配」写成了 3。
     * 后果：`zho-CHN` 回 3，而 `TextToSpeechService.getDefaultVoiceNameFor()` 只认
     * 0 / 1 / 2，于是它拿到一个不认识的 3 直接 return null → 客户端
     * `setLanguage()` 回 `LANG_NOT_SUPPORTED(-2)` → 设置页判「不支持」。
     * 日语回 1（恰好等于 `LANG_COUNTRY_AVAILABLE`）所以一直是好的，把问题掩盖了很久。
     * 真机自检数据：`setLanguage(ja)=1` 成功、`setLanguage(zh)=-2`、`getDefaultVoice=null`。
     */
    const val LANG_NOT_SUPPORTED = -2
    const val LANG_MISSING_DATA = -1
    const val LANG_AVAILABLE = 0
    const val LANG_COUNTRY_AVAILABLE = 1
    const val LANG_COUNTRY_VAR_AVAILABLE = 2

    /**
     * 「占位音色」的 styleId 哨兵：`voiceStyles` 还没就绪时，先让名字合法、能 load，
     * 真正合成时再回落到「设置页选的声库 / 引擎第一个 style」。
     * 用 -1 而不是 null，是因为调用方要区分「名字不认识」与「名字认识但音色还没枚举出来」。
     */
    const val PENDING_STYLE = -1

    /**
     * 一条「引擎能报的语种」：两字母码（内部用）、三字母码（系统协议用）、对应 Locale、voice 名字后缀。
     *
     * 三字母码不是装饰：`TextToSpeechService.onGetLanguage()` 按协议要回
     * **ISO 639-2/T + ISO 3166-1 alpha-3**，而系统设置页拿它拼成 `jpn-JPN` / `zho-CHN`，
     * 去和 `CHECK_TTS_DATA` 报上来的 `EXTRA_AVAILABLE_VOICES` 逐条比对；
     * 只回 `jpn`（没有国家码）永远比不中，页面就写「默认语言状态：不支持」。
     */
    data class LanguageSpec(
        val lang2: String,
        val country2: String,
        val lang3: String,
        val country3: String,
        val locale: Locale,
        val suffix: String,
    ) {
        fun matches(other: String) = other == lang2 || other.startsWith(lang2)

        /** `jpn-JPN` 这种形态，与 `CHECK_TTS_DATA` 的 `EXTRA_AVAILABLE_VOICES` 保持一致。 */
        val voiceString: String get() = "$lang3-$country3"
    }

    /** 上报给系统的三个语种。日语是引擎本体，中文/英文按同一条日语规则读。 */
    val LANGUAGES = listOf(
        LanguageSpec("ja", "JP", "jpn", "JPN", Locale.JAPANESE, ""),
        LanguageSpec("zh", "CN", "zho", "CHN", Locale.SIMPLIFIED_CHINESE, "-zh"),
        LanguageSpec("en", "US", "eng", "USA", Locale.US, "-en"),
    )

    /**
     * `CHECK_TTS_DATA` 要回的 `EXTRA_AVAILABLE_VOICES`：与 [LANGUAGES] 同源，不许另写一份。
     *
     * 返回 `ArrayList<String>` 而不是 `String[]`：系统设置页是用
     * `Intent.getStringArrayListExtra(EXTRA_AVAILABLE_VOICES)` 取的，
     * 塞 `String[]` 进去取出来是 null —— 拿不到语种表，页面就认为「引擎没有任何语种」，
     * 语言选项不显示、默认语言状态写「不支持」、聆听示例置灰（2026-12-15 真机复现）。
     */
    fun availableVoiceList(): ArrayList<String> = ArrayList(LANGUAGES.map { it.voiceString })

    /** 系统传进来的语言码（2 或 3 字母）→ 对应语种；不认识的返回 null。 */
    fun specOfLanguage(lang: String?): LanguageSpec? = when (lang?.lowercase(Locale.ROOT).orEmpty()) {
        "jpn", "ja" -> LANGUAGES[0]
        "zho", "zh", "cmn" -> LANGUAGES[1]
        "eng", "en" -> LANGUAGES[2]
        else -> null
    }

    /**
     * `onGetLanguage()` 的返回值：`[语言 ISO 639-2/T, 国家 ISO 3166-1 alpha-3, variant]`。
     *
     * AOSP `TextToSpeechSettings.evaluateDefaultLocale()` 会把这个三元组拼成字符串，
     * 与 `mAvailableStrLocals`（来自 `CHECK_TTS_DATA`）逐条 `equalsIgnoreCase`；
     * 拼不中就直接判「不支持」，连 `setLanguage()` 的结果都不看。华为/荣耀那套
     * 「默认语言状态」的判定同源，所以**国家码不能留空**。
     */
    fun languageTriple(spec: LanguageSpec): Array<String> = arrayOf(spec.lang3, spec.country3, "")

    /** 引擎还没被任何请求指定语种时，按系统语言给默认三元组；系统语言不认识就回日语。 */
    fun defaultLanguageTriple(systemLanguage: String): Array<String> =
        languageTriple(specOfLanguage(systemLanguage) ?: LANGUAGES[0])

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
     * - 语言不认识 → `LANG_NOT_SUPPORTED(-2)`；
     * - 只给语言、或国家不同但语言可用 → `LANG_AVAILABLE(0)`；
     * - 语言 + 国家完全匹配（含三字母国家码） → `LANG_COUNTRY_VAR_AVAILABLE(2)`。
     *
     * 只能是 0 / 1 / 2 这三个正数：`TextToSpeechService.getDefaultVoiceNameFor()` 拿这三个值
     * 才继续问 `onGetDefaultVoiceNameFor()`，其它值一律当不可用（0.47.5 的真故障）。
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
     * - 占位名 → [PENDING_STYLE]（-1，非 null，系统 `loadVoice` 不会因此判失败，
     *   合成阶段再回落到设置页选的声库）；
     * - 其它 → null。
     */
    fun styleIdOf(voiceName: String?, availableStyleIds: List<Int>): Int? {
        if (voiceName == null) return null
        // 0.47.7：占位名一律回 PENDING_STYLE(-1)，**不再**替成「第一个 style」。
        // 替成第一个 style 会让合成阶段以为「系统点名要了这个音色」，
        // 于是设置页选的声库被跳过 —— 真机上表现为「聆听示例读的不是我选的声库」。
        // loadVoice 只要求非 null，-1 同样能通过。
        if (isPlaceholderVoice(voiceName)) return PENDING_STYLE
        val body = voiceName.removePrefix("voicevox-")
        val id = body.substringBefore('-').toIntOrNull() ?: return null
        // 0.42.2：只要名字里的 styleId 是数字就放行，不再要求它此刻出现在列表里。
        // 系统会把用户选过的 voice 名字存进 Settings.Secure；那个 .vvm 后来被删掉时，
        // 旧逻辑让 loadVoice 回 ERROR，系统随即把整个引擎判成不可用。
        // 真正不存在的音色在合成阶段自然会回落到「设置页选的声库」，没有必要在这里失败。
        return id.takeIf { it >= 0 }
    }

    /**
     * 合成阶段到底用哪个 styleId（0.47.7）。
     *
     * 优先级：系统点名的真实音色 > 设置页选的声库 > 引擎第一个 style。
     * 占位名（[PENDING_STYLE]）与「名字里有 styleId 但那个 .vvm 已经被删」都不算点名，
     * 必须继续往回落，否则设置页选的声库永远不生效。
     */
    fun chooseStyleId(voiceName: String?, configured: Int, availableIds: List<Int>): Int? {
        val loaded = styleIdOf(voiceName, availableIds)
        if (loaded != null && loaded >= 0 && loaded in availableIds) return loaded
        if (configured >= 0 && configured in availableIds) return configured
        return availableIds.firstOrNull()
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
