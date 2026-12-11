package com.styisme.voicevoxport

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * アプリ内言語の切り替え。UtauTTS 移植版と同じ実装方針。
 *
 * AppCompat 1.6+ の per-app language API を使う：
 * - API 33 以上では OS の「アプリごとの言語」設定にも反映される
 * - API 33 未満では AppCompat が自前で保存し、Activity を再生成する
 *   （そのために manifest で AppLocalesMetadataHolderService の autoStoreLocales を有効にしてある）
 */
object LocaleUtil {

    const val AUTO = ""
    const val ZH = "zh-CN"
    /** 繁體中文（台灣）。0.45.0 新增：資源在 `values-zh-rTW`。 */
    const val ZH_TW = "zh-TW"
    const val EN = "en"
    const val JA = "ja"
    /** 韓語。0.45.0 新增：資源在 `values-ko`。 */
    const val KO = "ko"

    /**
     * 0.45.1：语言菜单的唯一来源。
     *
     * 0.45.0 把两种新语言分别加在朗读页、引导页、设置页三个地方，结果设置页那份漏了，
     * 用户在设置里只看到四国语言。以后新增语言只改这里，三个入口自动同步。
     * 顺序固定为：系统 → 日本語 → 簡体中文 → 繁體中文 → 한국어 → English。
     */
    val SELECTABLE: List<String> = listOf(AUTO, JA, ZH, ZH_TW, KO, EN)

    /** 语言菜单每项显示用的文案资源，供 [SELECTABLE] 逐项取值。 */
    fun labelRes(tag: String): Int = when (tag) {
        JA -> R.string.lang_ja
        ZH -> R.string.lang_zh
        ZH_TW -> R.string.lang_zh_tw
        KO -> R.string.lang_ko
        EN -> R.string.lang_en
        else -> R.string.lang_system
    }

    /** @param tag "" でシステム追従、それ以外は BCP-47 タグ */
    fun apply(tag: String) {
        if (tag.isEmpty()) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    /**
     * 表示用の言語コード："ja" / "zh" / "en"。
     * システム追従のときは OS の言語から決める（中文 -> "zh"、日本語 -> "ja"、それ以外 "en"）。
     * 声库名字的本地化就按这个值切换。
     */
    fun displayLanguage(): String {
        val tag = current()
        if (tag == ZH) return "zh"
        // 繁體中文与簡体共用一套中文译名，声库目录不另做一份转写
        if (tag == ZH_TW) return "zh"
        if (tag == JA) return "ja"
        // 韓語界面用英文译名：官方没有韩文角色名，英文至少读得懂
        if (tag == KO) return "en"
        if (tag == EN) return "en"
        val system = java.util.Locale.getDefault().language
        return when (system) {
            "zh" -> "zh"
            "ja" -> "ja"
            else -> "en"
        }
    }

    /** 現在アプリが保持している言語タグ。空ならシステム追従。 */
    fun current(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return AUTO
        val tag = locales.toLanguageTags().orEmpty()
        return when {
            // zh-Hant / zh-TW 都按繁體处理；不能先判 `startsWith("zh")` 否则会被吞成簡体
            tag.startsWith("zh-TW") || tag.startsWith("zh-Hant") -> ZH_TW
            tag.startsWith("zh") -> ZH
            tag.startsWith("ja") -> JA
            tag.startsWith("ko") -> KO
            tag.startsWith("en") -> EN
            else -> AUTO
        }
    }
}