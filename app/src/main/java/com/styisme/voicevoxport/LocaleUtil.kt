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
    const val EN = "en"
    const val JA = "ja"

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
        if (tag == JA) return "ja"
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
            tag.startsWith("zh") -> ZH
            tag.startsWith("ja") -> JA
            tag.startsWith("en") -> EN
            else -> AUTO
        }
    }
}