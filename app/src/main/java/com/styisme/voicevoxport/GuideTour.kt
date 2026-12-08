package com.styisme.voicevoxport

import android.app.Activity
import android.content.Intent
import android.view.ViewGroup
import androidx.annotation.IdRes
import androidx.annotation.StringRes

/**
 * 真实页面上的「对照操作」引导（0.33.x）。
 *
 * 0.34.0 的改动：**所有页面都能被带着走，但入口只有主页那一个**。
 * 所以导览不是每页各挂一个按钮，而是一条串起来的路：
 *
 *   chat → voicebank → song → synth → tts → settings
 *
 * 每段走完，气泡最后一步给出「下一站」，由本文件把用户带到下一个 Activity，
 * 并在那一页的 `onCreate` 末尾重新盖上遮罩。用户全程只按过一次主页按钮。
 *
 * 两种步骤：
 *  - [TourMode.TAP]：必须点到高亮区，事件转发给真实控件（下拉框会展开、按钮会响）；
 *  - [TourMode.SHOW]：这一屏没有可点的目标，只讲解，按气泡上的按钮继续。
 */

enum class TourMode { TAP, SHOW }

data class TourStep(
    @IdRes val targetId: Int,
    val mode: TourMode,
    @StringRes val titleRes: Int,
    @StringRes val bodyRes: Int,
)

/** 一段导览 = 一个页面 + 在这页上的几步。 */
data class TourPage(
    val key: String,
    val activity: Class<*>,
    val steps: List<TourStep>,
)

object GuideTour {

    internal const val EXTRA_SEGMENT = "guide_tour_segment"
    internal const val EXTRA_SINGLE = "guide_tour_single"

    /**
     * 0.35.0：这一次导览是从初次设置的第 4 页点进来的。
     *
     * 差别只在收尾：平时走完一圈回对话页（用户就在那儿继续用）；
     * 初次设置里走完要把人送回第 5 页——他还有一页「欢迎使用」没看完。
     * 跳过也一样，不能把人丢在设置页里。
     */
    internal const val EXTRA_OOBE = "guide_tour_oobe"

    private var oobeMode = false

    private var current: TourOverlayView? = null

    /** 固定路线：从「开口说」一路走到「借给电脑」。 */
    val pages: List<TourPage> = listOf(
        TourPage("chat", ChatActivity::class.java, listOf(
            TourStep(R.id.voiceInput, TourMode.TAP, R.string.tour_chat_1_t, R.string.tour_chat_1_b),
            TourStep(R.id.chatInput, TourMode.TAP, R.string.tour_chat_2_t, R.string.tour_chat_2_b),
            TourStep(R.id.buttonSend, TourMode.TAP, R.string.tour_chat_3_t, R.string.tour_chat_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_chat_4_t, R.string.tour_chat_4_b),
        )),
        TourPage("voicebank", VoicebankActivity::class.java, listOf(
            TourStep(R.id.container, TourMode.TAP, R.string.tour_bank_1_t, R.string.tour_bank_1_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_bank_2_t, R.string.tour_bank_2_b),
        )),
        TourPage("song", SongActivity::class.java, listOf(
            TourStep(R.id.singerInput, TourMode.TAP, R.string.tour_song_1_t, R.string.tour_song_1_b),
            TourStep(R.id.btnAddTrack, TourMode.TAP, R.string.tour_song_2_t, R.string.tour_song_2_b),
            TourStep(R.id.roll, TourMode.TAP, R.string.tour_song_3_t, R.string.tour_song_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_song_4_t, R.string.tour_song_4_b),
        )),
        TourPage("synth", MainActivity::class.java, listOf(
            TourStep(R.id.voiceInput, TourMode.TAP, R.string.tour_synth_1_t, R.string.tour_synth_1_b),
            TourStep(R.id.speed, TourMode.SHOW, R.string.tour_synth_2_t, R.string.tour_synth_2_b),
            TourStep(R.id.text, TourMode.TAP, R.string.tour_synth_3_t, R.string.tour_synth_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_synth_4_t, R.string.tour_synth_4_b),
        )),
        TourPage("tts", TtsSettingsActivity::class.java, listOf(
            TourStep(R.id.ttsBankInput, TourMode.TAP, R.string.tour_tts_1_t, R.string.tour_tts_1_b),
            TourStep(R.id.btnTtsSystem, TourMode.TAP, R.string.tour_tts_2_t, R.string.tour_tts_2_b),
            TourStep(R.id.sliderMora, TourMode.SHOW, R.string.tour_tts_3_t, R.string.tour_tts_3_b),
        )),
        // 设置页只做「指示」：不要求点任何东西，四步全靠气泡上的按钮推进。
        // 原因：这一页的每一行都会把用户带走（进声库、进朗读设置、开服务器），
        // 点一下就把导览剩下的话说不完了。
        TourPage("settings", SettingsActivity::class.java, listOf(
            TourStep(R.id.btnVoicebanks, TourMode.SHOW, R.string.tour_set_1_t, R.string.tour_set_1_b),
            TourStep(R.id.swApi, TourMode.SHOW, R.string.tour_set_2_t, R.string.tour_set_2_b),
            TourStep(R.id.btnTts, TourMode.SHOW, R.string.tour_set_3_t, R.string.tour_set_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_set_4_t, R.string.tour_set_4_b),
        )),
    )

    private fun indexOf(page: String) = pages.indexOfFirst { it.key == page }

    fun stepsFor(page: String): List<TourStep> = pages.getOrNull(indexOf(page))?.steps ?: emptyList()

    fun hasTour(page: String) = indexOf(page) >= 0

    fun pageCount() = pages.size

    fun indexOfPage(page: String) = indexOf(page)

    /** 下一页的标题，给最后一步的按钮用；没下一页就是 null。 */
    fun nextTitleRes(index: Int): Int? = when (pages.getOrNull(index + 1)?.key) {
        "chat" -> R.string.tour_page_chat
        "voicebank" -> R.string.tour_page_voicebank
        "song" -> R.string.tour_page_song
        "synth" -> R.string.tour_page_synth
        "tts" -> R.string.tour_page_tts
        "settings" -> R.string.tour_page_settings
        else -> null
    }

    /** 主页那一个按钮：从头开始，第一段就是对话页。 */
    fun startTour(activity: Activity) {
        oobeMode = false
        startSegment(activity, 0, single = false)
    }

    /** 从文字版指南某章点进来：只跑这一页，不再往下带。 */
    fun startSingle(activity: Activity, page: String) {
        val i = indexOf(page)
        if (i < 0) return
        oobeMode = false
        startSegment(activity, i, single = true)
    }

    fun startSegment(activity: Activity, index: Int, single: Boolean, oobe: Boolean = false) {
        dismiss()
        val page = pages.getOrNull(index) ?: return
        val container = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (page.steps.isEmpty()) return
        oobeMode = oobe
        val overlay = TourOverlayView(activity, container, page.steps, index, single)
        container.addView(
            overlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        current = overlay
        overlay.start()
    }

    /**
     * 目标页面 onCreate 末尾调：带了「继续导览」的意图就自己盖上遮罩。
     *
     * 延时 350 ms：首帧还没落位、列表还没量出高度时盖遮罩，洞会框在 (0,0)。
     */
    fun startIfRequested(activity: Activity) {
        val intent = activity.intent ?: return
        val index = intent.getIntExtra(EXTRA_SEGMENT, -1)
        if (index < 0) return
        val single = intent.getBooleanExtra(EXTRA_SINGLE, false)
        val oobe = intent.getBooleanExtra(EXTRA_OOBE, false)
        intent.removeExtra(EXTRA_SEGMENT)
        intent.removeExtra(EXTRA_SINGLE)
        intent.removeExtra(EXTRA_OOBE)
        activity.window.decorView.postDelayed({
            startSegment(activity, index, single, oobe)
        }, 350)
    }

    /**
     * 这一段走完：还有下一段就带过去。
     *
     * 到最后一段分两种收尾：
     *  - 平时回对话页（CLEAR_TOP 把导览用过的 Activity 一起清掉）；
     *  - 初次设置里回第 5 页，因为用户还有一页没看完。
     */
    internal fun onSegmentFinished(activity: Activity, pageIndex: Int, single: Boolean) {
        current = null
        if (single) return
        val next = pageIndex + 1
        if (next >= pages.size) {
            if (oobeMode) {
                oobeMode = false
                returnToOobe(activity)
                return
            }
            // 走完一圈：回到对话页，把导览用的 Activity 从栈上清掉
            val back = Intent(activity, ChatActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            activity.startActivity(back)
            return
        }
        val target = pages[next]
        activity.startActivity(
            Intent(activity, target.activity)
                .putExtra(EXTRA_SEGMENT, next)
                .putExtra(EXTRA_OOBE, oobeMode)
        )
    }

    /**
     * 中途按「跳过引导」。
     *
     * 平时跳过就留在原地——用户正看着这一页，不想再被带走。
     * 初次设置里不行：跳过之后还剩第 5 页，必须回去把它走完。
     */
    internal fun onSkipped(activity: Activity) {
        if (!oobeMode) return
        oobeMode = false
        returnToOobe(activity)
    }

    /**
     * 回到初次设置第 5 页。
     *
     * 用 CLEAR_TOP 而不是新建一个：OOBE 本来就在栈底（初次设置是它开的头），
     * 这样对话页、声库、唱歌页那些导览途中打开的都一起收掉，返回键不会把用户退回遮罩里。
     */
    private fun returnToOobe(activity: Activity) {
        val intent = Intent(activity, OobeActivity::class.java)
            .putExtra(Oobe.EXTRA_STEP, Oobe.indexOf(Oobe.Step.DONE))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        activity.startActivity(intent)
    }

    fun dismiss() {
        current?.let { (it.parent as? ViewGroup)?.removeView(it) }
        current = null
    }

    internal fun release() {
        current = null
    }
}
