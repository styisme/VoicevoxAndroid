package com.styisme.voicevoxport

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 引擎自检（0.47.4）：用**客户端那套 API** 把我们自己的引擎问一遍，结果全部落进 LogStore。
 *
 * 为什么要有这个：系统设置页的「默认语言状态」判定发生在 Settings 进程里，我们只能看见
 * 引擎被问到的那几次 `onIsLanguageAvailable`，看不见它后面 `getDefaultLanguage →
 * setLanguage → getDefaultVoiceNameFor → loadVoice` 走到哪一步断了。这里在应用进程里建一个
 * `TextToSpeech` 客户端、绑定自己的引擎，把设置页会调的每一步原样复现并记录返回值。
 *
 * 注意必须**在主线程构造** `TextToSpeech`：它的初始化回调走调用线程的 Looper，
 * 0.47.3 在后台线程里 new 出来，回调永远不派发，日志一条都没落地（真机验证过）。
 */
object TtsProbe {

    private const val ENGINE = "com.styisme.voicevoxport"

    fun start(context: Context) {
        val app = context.applicationContext
        val holder = arrayOfNulls<TextToSpeech>(1)
        var fired = false
        val handler = Handler(Looper.getMainLooper())

        fun finish(status: Int) {
            if (fired) return
            fired = true
            LogStore.add("tts-probe", "init status=$status")
            val ready = holder[0]
            if (status == TextToSpeech.SUCCESS && ready != null) {
                Thread { run(app, ready) }.start()
            } else {
                LogStore.add("tts-probe", "bind failed, skip")
            }
        }

        handler.post {
            holder[0] = TextToSpeech(app, { status -> finish(status) }, ENGINE)
            // 20 秒还没回调就记一笔超时，免得报告里一片空白
            handler.postDelayed({
                if (!fired) {
                    fired = true
                    LogStore.add("tts-probe", "init timeout 20s")
                }
            }, 20_000)
        }
    }

    @Suppress("DEPRECATION")
    private fun run(context: Context, tts: TextToSpeech) {
        try {
            val zh = Locale.SIMPLIFIED_CHINESE
            val ja = Locale.JAPANESE

            val defaultLang = tts.defaultLanguage
            LogStore.add("tts-probe", "getDefaultLanguage=$defaultLang (ISO3=${iso3(defaultLang)})")
            LogStore.add("tts-probe", "isLanguageAvailable(zh-CN)=${tts.isLanguageAvailable(zh)}")

            val voices = tts.voices
            LogStore.add("tts-probe", "getVoices size=${voices?.size ?: -1}")
            voices?.take(16)?.forEach { v ->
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

    /** 设置页 `evaluateDefaultLocale()` 拼串用的就是这个形态。 */
    private fun iso3(locale: Locale?): String {
        if (locale == null) return "-"
        return try {
            locale.getISO3Language() + "-" + locale.getISO3Country()
        } catch (e: Throwable) {
            "MissingResource"
        }
    }
}
