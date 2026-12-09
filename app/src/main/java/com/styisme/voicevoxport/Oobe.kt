package com.styisme.voicevoxport

import androidx.annotation.StringRes

/**
 * 初次设置（OOBE，0.35.0）的页面表与判定。
 *
 * 七页的顺序是定的，而且**只在第一次打开时出现一次**：
 *
 *   1. 欢迎 —— 说清这是什么东西，别让人一进来面对一个空输入框
 *   2. 条款 —— 必须滑到底，「同意并继续」才亮；不同意就退出
 *   3. 语言与外观 —— 界面语言、深浅色、动态取色（0.38.0）
 *   4. 默认声库 —— 说话与唱歌各选一个
 *   5. 安卓朗读 —— 朗读声库、音节时长、句间停顿、语调强度，能当场试听（0.39.0）
 *   6. 指南 —— 问一句「要跟着点一遍吗」，要走现在就走进真实页面
 *   7. 完成 —— 说清三件事，按「进入应用」才真正落到主页
 *
 * 第 3 页放在这里是有意的：切语言会让整个 Activity 重建，
 * 早于条款页会给「刚看到欢迎词就被重建」的突兀感；而且这一页不承载任何输入，重建不丢东西。
 *
 * 第 6 页的指南是**跨页面**的：走完最后一段（设置页）会回到这里的第 7 页，
 * 而不是直接把人丢在设置里——所以 [GUIDE] 与 [DONE] 之间要留一条回程路，
 * 具体在 `GuideTour.kt` 的 `oobeMode` 里实现。
 *
 * 本文件只放纯逻辑（顺序、按钮文案、条款门禁），好让单测不用 Android 运行环境也能跑；
 * 真正摆视图、读偏好都在 `OobeActivity` 与 `UiPrefs`。
 */
object Oobe {

    enum class Step(@StringRes val titleRes: Int) {
        WELCOME(R.string.oobe_step_welcome),
        TERMS(R.string.oobe_step_terms),
        APPEARANCE(R.string.oobe_step_appearance),
        BANKS(R.string.oobe_step_banks),
        TTS(R.string.oobe_step_tts),
        GUIDE(R.string.oobe_step_guide),
        DONE(R.string.oobe_step_done),
    }

    val steps: List<Step> = listOf(
        Step.WELCOME, Step.TERMS, Step.APPEARANCE, Step.BANKS, Step.TTS, Step.GUIDE, Step.DONE,
    )

    const val COUNT = 7

    /** 从别处（设置重置、启动拦截）跳到某一页时带的 extra。 */
    const val EXTRA_STEP = "oobe_step_index"

    fun at(index: Int): Step = steps.getOrElse(index.coerceIn(0, steps.size - 1)) { Step.WELCOME }

    fun indexOf(step: Step): Int = steps.indexOf(step)

    /**
     * 条款页的门禁：**滑到底**才能同意。
     *
     * 只认「到底」这一个条件，不认「滑了多少像素」——条款长短随字号变，
     * 按比例判断会在小屏上提前放行。条款短到不用滚时布局本身就在底部，
     * `canScrollVertically(1) == false` 成立，直接可点，这也是对的行为。
     */
    fun termsAgreeEnabled(atBottom: Boolean): Boolean = atBottom

    /**
     * 主按钮的文案。第 6 页（指南）要看用户选了什么：
     * 选「现在带我看」就写「开始指南」，否则写「下一步」——按钮说什么就该做什么。
     */
    @StringRes
    fun primaryLabel(index: Int, wantGuide: Boolean = false): Int = when (at(index)) {
        Step.WELCOME -> R.string.oobe_begin
        Step.TERMS -> R.string.oobe_agree_continue
        Step.APPEARANCE -> R.string.oobe_next
        Step.BANKS -> R.string.oobe_next
        Step.TTS -> R.string.oobe_next
        Step.GUIDE -> if (wantGuide) R.string.oobe_guide_start else R.string.oobe_next
        Step.DONE -> R.string.oobe_enter_app
    }

    /** 第几页 / 共几页，给顶部的小标签用。 */
    fun stepLabel(index: Int): String = "${index + 1} / $COUNT"
}
