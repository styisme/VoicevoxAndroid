package com.styisme.voicevoxport

/**
 * 指南的「一步一步」算法（0.32.0）。
 *
 * 每章的正文不再是几段讲解，而是一串**动作步骤**：一条指令 + 一条「做完会看到什么」。
 * 文案存在 `string-array` 里，一条 item 用 `§` 分隔两部分，所以解析、钳制、进度这些纯逻辑
 * 抽到这里，用普通单测覆盖，不用起 Activity。
 *
 * 为什么用 `§` 而不是两个数组：三语要对齐，两个数组一旦长度不一致就会串行（第 2 步的提示
 * 配到第 3 步的动作上）。一条 item 里放两半，缺哪一半都只影响那一步，不会错位。
 */
object GuideSteps {

    const val SEPARATOR = "§"

    data class Step(val action: String, val hint: String)

    /** 把一条资源 item 拆成动作与提示；没有分隔符或分隔符在末尾时，提示为空。 */
    fun parse(item: String): Step {
        val cut = item.indexOf(SEPARATOR)
        if (cut < 0) return Step(item.trim(), "")
        return Step(
            item.substring(0, cut).trim(),
            item.substring(cut + SEPARATOR.length).trim()
        )
    }

    fun parseAll(items: Array<out String>): List<Step> = items.map { parse(it) }

    /**
     * 步骤下标钳制。`total <= 0` 时返回 0：空章节不该让 Activity 崩，
     * 渲染方会用「没有步骤」的兜底分支。
     */
    fun clamp(step: Int, total: Int): Int =
        if (total <= 0) 0 else step.coerceIn(0, total - 1)

    fun isLast(step: Int, total: Int): Boolean = total <= 0 || clamp(step, total) == total - 1

    /** 最后一步之后返回 -1，调用方据此换成「这一节学完了」。 */
    fun next(step: Int, total: Int): Int =
        if (total <= 0 || clamp(step, total) + 1 >= total) -1 else clamp(step, total) + 1

    /** 顶部进度条的百分比；空章节给 0，避免除零。 */
    fun percent(step: Int, total: Int): Int =
        if (total <= 0) 0 else ((clamp(step, total) + 1) * 100) / total
}
