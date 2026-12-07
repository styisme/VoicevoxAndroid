package com.styisme.voicevoxport

import android.app.Activity
import android.view.ViewGroup
import androidx.annotation.IdRes
import androidx.annotation.StringRes

/**
 * 真实页面上的「对照操作」引导（0.33.0）。
 *
 * 和 0.32.x 的 GuideActivity 不是一回事：那边是分步卡片，看完要自己去找按钮；
 * 这里像手机第一次开机的手势导航试用——**遮罩盖在真实界面上**，只把目标控件留出来，
 * 用户真的点那一下才算完成，点完才推进下一步。
 *
 * 两种步骤：
 *  - [TourMode.TAP]：必须点到高亮区，事件会被转发给真实控件（下拉框会展开、按钮会响应）；
 *  - [TourMode.SHOW]：这一屏没有可点的目标，只讲解，按气泡上的按钮继续。
 *
 * 步骤只引用 R.id，不持有 View：Activity 重建时重新 attach 即可，不会拎着旧窗口。
 */

enum class TourMode { TAP, SHOW }

data class TourStep(
    @IdRes val targetId: Int,
    val mode: TourMode,
    @StringRes val titleRes: Int,
    @StringRes val bodyRes: Int,
)

object GuideTour {

    /** 当前正在跑的一次引导，只为「跳过」和 Activity 重建后收尾用，不做持久化。 */
    private var current: TourOverlayView? = null

    fun stepsFor(page: String): List<TourStep> = when (page) {
        "chat" -> listOf(
            TourStep(R.id.voiceInput, TourMode.TAP, R.string.tour_chat_1_t, R.string.tour_chat_1_b),
            TourStep(R.id.chatInput, TourMode.TAP, R.string.tour_chat_2_t, R.string.tour_chat_2_b),
            TourStep(R.id.buttonSend, TourMode.TAP, R.string.tour_chat_3_t, R.string.tour_chat_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_chat_4_t, R.string.tour_chat_4_b),
        )
        "song" -> listOf(
            TourStep(R.id.singerInput, TourMode.TAP, R.string.tour_song_1_t, R.string.tour_song_1_b),
            TourStep(R.id.btnAddTrack, TourMode.TAP, R.string.tour_song_2_t, R.string.tour_song_2_b),
            TourStep(R.id.roll, TourMode.TAP, R.string.tour_song_3_t, R.string.tour_song_3_b),
            TourStep(R.id.toolbar, TourMode.SHOW, R.string.tour_song_4_t, R.string.tour_song_4_b),
        )
        else -> emptyList()
    }

    fun hasTour(page: String) = stepsFor(page).isNotEmpty()

    /** 从别的页面带过来「进来就开引导」的意思：Activity 在 onCreate 末尾调一次 [startIfRequested]。 */
    const val EXTRA_PAGE = "guide_tour_page"

    fun startIfRequested(activity: Activity, page: String) {
        if (activity.intent?.getStringExtra(EXTRA_PAGE) != page) return
        activity.intent.removeExtra(EXTRA_PAGE)
        // 等这一页首帧落位、控件量出尺寸再盖遮罩，否则洞会框在 (0,0)
        activity.window.decorView.postDelayed({ start(activity, page) }, 350)
    }

    /**
     * 在这一页上开始引导。页面没有 tour 的，退回文字指南，别把用户丢在原地什么都不发生。
     */
    fun start(activity: Activity, page: String) {
        val steps = stepsFor(page)
        if (steps.isEmpty()) {
            activity.startActivity(GuideActivity.intent(activity, 0))
            return
        }
        dismiss()
        val container = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val overlay = TourOverlayView(activity, container, steps)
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

    fun dismiss() {
        current?.let { (it.parent as? ViewGroup)?.removeView(it) }
        current = null
    }

    /** 引导自己走完了，或者被用户跳过：让静态引用松手，避免攥着一个已死的窗口。 */
    internal fun release() {
        current = null
    }
}
