package com.styisme.voicevoxport

import android.content.Context

/**
 * 界面自己的小偏好：断句开关、对话页选中的角色。
 *
 * 为什么单独放一个文件：`ApiPrefs` 管本地 API，`LocaleUtil` 管语言，
 * 这些都是「应用级设置」；把 UI 状态混进去会让之后加设置项时到处改。
 */
object UiPrefs {

    private const val FILE = "ui_prefs"

    fun autoSplit(context: Context) = prefs(context).getBoolean("auto_split", true)
    fun setAutoSplit(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("auto_split", value).apply()
    }

    /**
     * 上次选中的声库，按 **styleId** 存，不按列表下标存。
     *
     * 原因：声库是可以随时下载的（见声库页），列表长度会变，存下标会让选中项在重启后指向别人。
     * styleId 在整个 VOICEVOX 目录里唯一且固定。
     */
    /**
     * 朗读时自动追踪（移植自 UtauTTS 的 `auto_follow`）：
     * 读到哪张卡就把它滚进视野、把正在读的那句加底色；用户自己滑动后 2.5 秒内不抢滚动。
     */
    fun autoFollow(context: Context) = prefs(context).getBoolean("auto_follow", true)
    fun setAutoFollow(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("auto_follow", value).apply()
    }

    /**
     * 钢琴帘播放跟进（0.23.0）：唱到哪滚到哪。和朗读页的 auto_follow 同一个思路，
     * 但记忆是分开的——听歌时想跟着看谱、朗读时想自己翻，互不影响。
     */
    fun rollFollow(context: Context) = prefs(context).getBoolean("roll_follow", true)
    fun setRollFollow(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("roll_follow", value).apply()
    }

    /** 钢琴帘的吸附网格（0.26.0）：8 = 八分音符，0 = 关。 */
    fun rollSnap(context: Context) = prefs(context).getInt("roll_snap", 8)
    fun setRollSnap(context: Context, value: Int) {
        prefs(context).edit().putInt("roll_snap", value).apply()
    }

    fun styleId(context: Context) = prefs(context).getInt("style_id", DEFAULT_STYLE_ID)
    fun setStyleId(context: Context, value: Int) {
        prefs(context).edit().putInt("style_id", value).apply()
    }

    /** ずんだもん / ノーマル，0.vvm 里就有，保证首次启动一定有可用声库。 */
    const val DEFAULT_STYLE_ID = 3

    /**
     * 操作指南是否已经问过（0.32.0）。
     *
     * 只记「问过一次」而不记「看完了」：跳过的人下次不该再被弹窗打扰，
     * 但引导页本身永远能从菜单再打开——两件事分开，才不会出现「跳过之后再也找不到指南」。
     */
    fun guideAsked(context: Context) = prefs(context).getBoolean("guide_asked", false)
    fun setGuideAsked(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("guide_asked", value).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}