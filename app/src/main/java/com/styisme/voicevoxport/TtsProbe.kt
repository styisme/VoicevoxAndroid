package com.styisme.voicevoxport

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 引擎自检（0.47.3）：用**客户端那套 API** 把我们自己的引擎问一遍，结果全部落进 LogStore。
 *
 * 为什么要有这个：系统设置页的「默认语言状态」判定发生在 Settings 进程里，我们只能看见
 * 引擎被问到的那几次 `onIsLanguageAvailable`，看不见它后面 `setLanguage → getDefaultVoiceNameFor
 * → loadVoice` 走到哪一步断了。这里在应用进程里建一个 `TextToSpeech` 客户端、绑定自己的引擎，
 * 把设置页会调的每一步原样复现一遍并记录返回值，用户导一份诊断报告就能定位断点。
 */
object TtsProbe {

    private const val ENGINE = "com.styisme.voicevoxport"

    fun start(context: Context) {
        val app = context.applicationContext
        val holder = arrayOfNulls<TextToSpeech>(1)
        val tts = TextToSpeech(app, { status ->
            LogStore.add("tts-probe", "init status=$status")
            val ready = holder[0]
            if (status == TextToSpeech.SUCCESS && ready != null) {
                Thread { run(app, ready) }.start()
            }
        }, ENGINE)
        // 回调可能先于构造返回：两个方向都兜一下
        holder[0] = tts
    }

    @Suppress("DEPRECATION")
    private fun run(context: Context, tts: TextToSpeech) {
        try {
            val zh = Locale.SIMPLIFIED_CHINESE
            val ja = Locale.JAPANESE

            LogStore.add("tts-probe", "isLanguageAvailable(zh-CN)=${tts.isLanguageAvailable(zh)}")
            val defaultLang = tts.defaultLanguage
            LogStore.add("tts-probe", "getDefaultLanguage=${defaultLang} (ISO3=${iso3(defaultLang)})")

            val voices = tts.voices
            LogStore.add("tts-probe", "getVoices size=${voices?.size ?: -1}")
            voices?.take(12)?.forEach { v ->
                LogStore.add("tts-probe", "  voice ${v.name} locale=${v.locale}")
            }

            LogStore.add("tts-probe", "getDefaultVoice=${tts.defaultVoice?.name} / ${tts.defaultVoice?.locale}")
            LogStore.add("tts-probe", "getVoice=${tts.voice?.name}")

            LogStore.add("tts-probe", "setLanguage(zh-CN)=${tts.setLanguage(zh)}")
            LogStore.add("tts-probe", "  -> getVoice=${tts.voice?.name} language=${tts.language}")
            LogStore.add("tts-probe", "setLanguage(ja-JP)=${tts.setLanguage(ja)}")
            LogStore.add("tts-probe", "setLanguage(en-US)=${tts.setLanguage(Locale.US)}")
            LogStore.add("tts-probe", "isLanguageAvailable(zh-CN)=${tts.isLanguageAvailable(zh)}")
        } catch (t: Throwable) {
            LogStore.add("tts-probe", "失败: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            tts.shutdown()
            LogStore.add("tts-probe", "done")
        }
    }

    private fun iso3(locale: Locale?): String {
        if (locale == null) return "-"
        return try {
            locale.getISO3Language() + "-" + locale.getISO3Country()
        } catch (e: Throwable) {
            "MissingResource"
        }
    }
}
