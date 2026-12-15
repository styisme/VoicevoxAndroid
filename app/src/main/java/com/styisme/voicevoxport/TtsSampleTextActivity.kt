package com.styisme.voicevoxport

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 应答 `ACTION_GET_SAMPLE_TEXT`（0.47.6）。
 *
 * 系统设置页点「聆听示例」前会先发这个隐式 intent 问引擎要一段示例文本，
 * 拿到后再用 `TextToSpeech.speak()` 念出来。引擎没人应答时
 * `startActivityForResult` 直接抛 `ActivityNotFoundException`，
 * `onSampleTextReceived()` 永远不回调 → `mSampleText` 停在 null →
 * 华为那套页面的「聆听示例」一直是灰的（默认语言状态已经显示「完全支持」也照样灰）。
 *
 * 协议细节（AOSP `TextToSpeechSettings.onSampleTextReceived`）：
 * - 结果码必须等于 `TextToSpeech.LANG_AVAILABLE`(0)，也就是 `RESULT_OK`；
 * - 文本放在 extra `sampleText`（`TextToSpeech.Engine.EXTRA_SAMPLE_TEXT`）里。
 *
 * 无界面：系统只把它当一次「回调取文本」，回完立刻 finish。
 */
class TtsSampleTextActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val language = intent?.getStringExtra("language").orEmpty().lowercase(Locale.ROOT)
        val text = when (language) {
            "zho", "zh", "cmn" -> "你好，我是 VOICEVOX 离线语音引擎，这是中文朗读示例。"
            "eng", "en" -> "Hello, this is the VOICEVOX offline speech engine."
            else -> "こんにちは、VOICEVOX のオフライン読み出しエンジンです。"
        }
        LogStore.add("tts", "GET_SAMPLE_TEXT answered ($language)")
        setResult(
            RESULT_OK,
            Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, text),
        )
        finish()
    }
}
