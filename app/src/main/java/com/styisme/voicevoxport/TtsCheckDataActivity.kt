package com.styisme.voicevoxport

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

/**
 * 应答老式 `CHECK_TTS_DATA` 探测（0.41.1）。
 *
 * 部分 ROM（华为 EMUI / HarmonyOS 的「文字转语音」页最典型）沿用了 Android 1.x～2.x 的协议：
 * 把某个引擎设为首选之前，先发一个 `android.speech.tts.engine.CHECK_TTS_DATA`，
 * 问「你的语音数据装好了没」。没人应答就当「数据不完整」，于是不写 `tts_default_synth`——
 * 用户看到的现象是「选完退出去又变回讯飞」。
 *
 * 本应用的语音数据（模型、词典）全部内置在 APK 里，根本不需要下载，
 * 但协议上必须明确回一句「装好了」，否则等于沉默。
 *
 * 无界面（`Theme.NoDisplay`）：系统只在探测时拉起，回完立刻 finish，用户看不到一闪的白屏。
 * 与 UtauTTS 安卓版 v1.27.1 的 `TtsCheckDataActivity` 同构。
 */
class TtsCheckDataActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = Intent().apply {
            putExtra(
                TextToSpeech.Engine.EXTRA_VOICE_DATA_ROOT_DIRECTORY,
                filesDir.absolutePath,
            )
            // 报给系统的语种与 TtsService.onGetVoices / onGetLanguage 同源，
            // 写死在活动里会和引擎侧漂移：设置页拿 onGetLanguage 的三元组来这里逐条比对，
            // 名单里少一条国家码不一致，就显示「默认语言状态：不支持」。
            // 必须是 ArrayList<String>（putStringArrayListExtra）：系统用
            // getStringArrayListExtra 读，塞数组进去取出来是 null，语种表就丢了
            putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES,
                TtsCompat.availableVoiceList(),
            )
            putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES,
                ArrayList(),
            )
        }
        LogStore.add(
            "tts",
            "CHECK_TTS_DATA answered, available=${TtsCompat.availableVoiceList()}",
        )
        setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, result)
        finish()
    }
}
