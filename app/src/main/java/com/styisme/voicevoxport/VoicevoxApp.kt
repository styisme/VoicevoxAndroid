package com.styisme.voicevoxport

import android.app.Application

/**
 * 应用入口，只做两件事：装崩溃捕获、记一条运行标记。
 * 闪退（尤其是原生 abort）无法在崩溃后被询问，只能靠「上一次跑到哪一步」的落盘日志。
 */
class VoicevoxApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // ZH→JA 音素器要读偏好与内置词表，先把应用上下文挂上（首句合成在后台线程触发）
        ZhJa.attach(this)
        // 外观（0.38.0）：夜间模式与动态取色都必须在第一个 Activity 建起来之前定好，
        // 晚了就会先闪一帧浅色再变深，或者动态取色只对之后打开的页面生效
        AppearancePrefs.install(this)
        CrashLog.install(this)
        CrashLog.markRun(this)
        LogStore.add("app", "start version=${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()}")
        if (CrashLog.hasCrash(this)) LogStore.add("app", "上次运行以崩溃结束，设置页可导出崩溃日志")
        // 0.47.4：TTS 自检必须在每个入口都跑（用户常是从系统「…的设置」直接进来），
        // 放在 Application 里，导出的诊断报告才带得上 [tts-probe]
        TtsProbe.start(this)
    }
}
