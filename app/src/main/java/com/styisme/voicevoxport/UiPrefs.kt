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
    /**
     * 中文按普通话近似读（ZH→JA 音素器，0.36.0）。
     *
     * 默认开：以前中文是交给日语音库按日语汉字音读的，基本听不懂；
     * 转成片假名后至少能听出是普通话。含假名的文本会自动跳过，不影响日语歌。
     * 具体规则见 [ZhJa]。
     */
    fun zhToJa(context: Context) = prefs(context).getBoolean("zh_to_ja", true)
    fun setZhToJa(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("zh_to_ja", value).apply()
    }

    /**
     * 中文语调（声调驱动韵律，0.42.0）。
     *
     * 默认关：它靠「每个音节单独切短语」来保住四声，节奏会比自动韵律碎一点，
     * 需要用户自己听一遍再决定要不要一直开。开了 [zhToJa] 才有意义。
     */
    fun zhTone(context: Context) = prefs(context).getBoolean("zh_tone", false)
    fun setZhTone(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("zh_tone", value).apply()
    }

    /** 声调强度 0–2，默认 1.0（0 等于不启用，2 是夸张档，用来验证「是不是真的在动」）。 */
    fun zhToneStrength(context: Context): Double =
        prefs(context).getFloat("zh_tone_strength", 1.0f).toDouble().coerceIn(0.0, 2.0)

    fun setZhToneStrength(context: Context, value: Double) {
        prefs(context).edit().putFloat("zh_tone_strength", value.coerceIn(0.0, 2.0).toFloat()).apply()
    }

    // ------------------------------------------------------------------
    // 应用内更新（0.37.0）
    // ------------------------------------------------------------------

    /** 启动时自动检查更新（每天最多一次）。默认开，但可以在设置页关掉。 */
    fun autoUpdateCheck(context: Context) = prefs(context).getBoolean("auto_update_check", true)
    fun setAutoUpdateCheck(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("auto_update_check", value).apply()
    }

    /** 上次检查更新的时刻（毫秒）。成败都会写，用来限制频率。 */
    fun lastUpdateCheck(context: Context) = prefs(context).getLong("last_update_check", 0L)
    fun setLastUpdateCheck(context: Context, value: Long) {
        prefs(context).edit().putLong("last_update_check", value).apply()
    }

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

    /** 唱歌页要不要显示轨道泳道（0.47.0）：默认显示，关掉后卷帘占满。 */
    fun lanesVisible(context: Context) = prefs(context).getBoolean("lanes_visible", true)
    fun setLanesVisible(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("lanes_visible", value).apply()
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

    // ------------------------------------------------------------------
    // 唱歌的默认歌手（0.35.0）
    // ------------------------------------------------------------------

    /**
     * 唱歌页新建音轨时默认挑谁唱。
     *
     * 以前是「列表里第一个不是教师的角色」，这在装了多个声库的设备上等于随机——
     * 初次设置里让用户选一次，之后每条新轨道都从这个开始。-1 表示没选过，走原来的启发式。
     */
    fun singStyleId(context: Context) = prefs(context).getInt("sing_style_id", -1)
    fun setSingStyleId(context: Context, value: Int) {
        prefs(context).edit().putInt("sing_style_id", value).apply()
    }

    // ------------------------------------------------------------------
    // 初次设置（OOBE，0.35.0）
    // ------------------------------------------------------------------

    /**
     * 初次设置是否已经做完。
     *
     * 兼容老用户：0.35.0 之前升级上来的机器里没有 `oobe_done` 这一项，
     * 但多半已经有 `style_id`（对话页选过声库）——有它就说明这人早就在用了，
     * 不能再拿五页欢迎词把人拦在门外。全新安装两项都没有，于是照常走一遍。
     */
    fun oobeDone(context: Context): Boolean {
        val prefs = prefs(context)
        return if (prefs.contains(KEY_OOBE_DONE)) {
            prefs.getBoolean(KEY_OOBE_DONE, false)
        } else {
            prefs.contains("style_id")
        }
    }

    fun setOobeDone(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_OOBE_DONE, value).apply()
    }

    /** 上次停在第几页：走到第 4 页被电话打断/被系统杀掉，回来接着走，不用从欢迎页重来。 */
    fun oobeStep(context: Context) = prefs(context).getInt(KEY_OOBE_STEP, 0)
    fun setOobeStep(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_OOBE_STEP, value).apply()
    }

    /**
     * 设置页的「重新运行初次设置」：把 `oobe_done` 与页码一起回退，下次启动从欢迎页重新走。
     *
     * 0.41.0 起不再清 `guide_asked`：那个「问过一次要不要看指南」的标记已经随旧询问一起删掉了，
     * 指南现在是设置页上的一张固定卡片，任何一次点击都能重看，不需要额外的记忆。
     */
    fun resetOobe(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_OOBE_DONE, false)
            .putInt(KEY_OOBE_STEP, 0)
            .apply()
    }

    /** ずんだもん / ノーマル，0.vvm 里就有，保证首次启动一定有可用声库。 */
    const val DEFAULT_STYLE_ID = 3

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private const val KEY_OOBE_DONE = "oobe_done"
    private const val KEY_OOBE_STEP = "oobe_step"
}