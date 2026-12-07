package com.styisme.voicevoxport

/**
 * 操作指南的目录表（0.32.0）。
 *
 * 为什么单独一个纯 JVM 对象：章节顺序、越界钳制、上一节/下一节的算法是纯逻辑，
 * 放在这里就能用普通单测覆盖，不用起 Activity。文案与跳转目标留在 `GuideActivity`，
 * 因为它们分别要吃 `R` 与 `Intent`，属于 Android 侧的事。
 *
 * 顺序刻意从「一句话就能出声」排到「把声库借给别的软件」：第一次打开应用的人只关心
 * 第 1 节，后面几节是「哪天想用了再回来看」的东西——目录里每一节都能直接点进去，
 * 不必从头听完。
 */
object GuideCatalog {

    const val START_TOC = -1

    /** 章节 key，与 `GuideActivity` 里 `when (key)` 的分支一一对应。 */
    val chapters = listOf(
        "basics",     // 输入一句话，按合成
        "chat",       // 卡片、逐句、自动追踪、导出
        "voicebank",  // 内置 / 下载 / 导入自己的 .vvm
        "synth",      // 单句合成与三个参数
        "song",       // 唱歌页与钢琴帘
        "project",    // .vvproj / 文件管理器直接打开
        "tts",        // 系统朗读
        "api",        // 本地 API / UtauTTS
        "settings",   // 设置、语言、日志、许可
    )

    fun count() = chapters.size

    /** 任何外部传进来的下标都先过这里：负数或过大一律夹到最近的合法章节。 */
    fun clamp(index: Int): Int = index.coerceIn(0, count() - 1)

    fun keyAt(index: Int): String = chapters[clamp(index)]

    fun isLast(index: Int): Boolean = clamp(index) == count() - 1

    /** 没有下一节时返回 -1，调用方据此把按钮换成「完成」。 */
    fun next(index: Int): Int = if (clamp(index) + 1 < count()) clamp(index) + 1 else -1

    fun previous(index: Int): Int = if (clamp(index) > 0) clamp(index) - 1 else -1
}
