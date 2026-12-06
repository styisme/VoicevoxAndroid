package com.styisme.voicevoxport

import android.content.Context

/**
 * 推理加速方式的偏好（0.22.0）。
 *
 * 单独放一个文件的理由与 `TtsPrefs` 相同：这是**引擎级**开关，不是界面状态，
 * 而且它决定 `VoicevoxRuntime` 建引擎时用哪种后端，`UiPrefs` 里塞进来会让职责混淆。
 *
 * 存字符串（`cpu` / `gpu`）而不是枚举序号：以后插入新值也不会让老用户的设置错位。
 * 默认 CPU —— Android 上 GPU 后端多数机型根本不支持，默认成 GPU 只会让首次启动白等一次回退。
 */
object EnginePrefs {

    private const val FILE = "engine_prefs"
    private const val KEY_ACCELERATION = "acceleration"

    fun acceleration(context: Context): Acceleration =
        when (prefs(context).getString(KEY_ACCELERATION, null)) {
            "gpu" -> Acceleration.GPU
            else -> Acceleration.CPU
        }

    fun setAcceleration(context: Context, value: Acceleration) {
        prefs(context).edit()
            .putString(KEY_ACCELERATION, if (value == Acceleration.GPU) "gpu" else "cpu")
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
