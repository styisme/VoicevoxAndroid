package com.styisme.voicevoxport

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions

/**
 * 外观偏好（0.38.0）：深浅色 + 动态取色。
 *
 * 为什么单独一个文件：这两项**在视图建起来之前**就要生效——
 * 夜间模式由 AppCompat 在 Activity 挂载时决定，动态取色由 Material 在 `onActivityPreCreated`
 * 里套一层主题覆盖。它们比「断句开关」这类运行中随手改的偏好早一步，混进 [UiPrefs] 容易漏接线。
 *
 * 默认值按用户要求：深浅色**跟随系统**，动态取色**关**。
 * 动态取色关着是有原因的：它会把整页配色换成壁纸取出来的那套，和随包绿色基线差别不小，
 * 想要的人自己开，不想要的人不该被动改掉。
 */
object AppearancePrefs {

    private const val FILE = "appearance_prefs"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_DYNAMIC = "dynamic_color"

    const val MODE_AUTO = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2

    /** 三选一：跟随系统 / 浅色 / 深色。越界值退回「跟随系统」，旧偏好被改坏也不会崩。 */
    fun themeMode(context: Context): Int = clamp(prefs(context).getInt(KEY_THEME, MODE_AUTO))

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_THEME, clamp(mode)).apply()
    }

    fun dynamicColor(context: Context): Boolean {
        // 老设备上存成 true 也没用，读出来就当 false，免得开关显示开着、界面却不变
        return dynamicSupported() && prefs(context).getBoolean(KEY_DYNAMIC, false)
    }

    fun setDynamicColor(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DYNAMIC, value && dynamicSupported()).apply()
    }

    fun clamp(mode: Int): Int = if (mode in MODE_AUTO..MODE_DARK) mode else MODE_AUTO

    /** 偏好值 → AppCompat 的夜间模式常量。纯映射，单测可以直接断言。 */
    fun nightModeOf(mode: Int): Int = when (clamp(mode)) {
        MODE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        MODE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    /**
     * 动态取色（Material You）只有 Android 12 起才有。
     * 低版本把开关置灰并说明原因，而不是给一个点了没反应的开关。
     */
    fun dynamicSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * 进程启动时装好两件事，`VoicevoxApp.onCreate` 调用。
     *
     * - 夜间模式：交给 AppCompat，之后任何 Activity 都按这个值取资源目录（values / values-night）
     * - 动态取色：注册一次**带前置条件**的回调，条件在每次 Activity 创建时重新读偏好。
     *   这样「改开关 → recreate」就能立刻看到效果，不必重启进程；关着的时候等于没装。
     */
    fun install(app: Application) {
        AppCompatDelegate.setDefaultNightMode(nightModeOf(themeMode(app)))
        runCatching {
            DynamicColors.applyToActivitiesIfAvailable(
                app,
                DynamicColorsOptions.Builder()
                    .setPrecondition { _, _ -> dynamicColor(app) }
                    .build(),
            )
        }.onFailure { LogStore.error("ui", it) }
    }

    /**
     * 立刻套用当前的夜间模式。
     *
     * 不需要自己 recreate：AppCompat 会重建所有正在显示的 Activity。
     * 只改偏好不套用的话，用户要等下一次冷启动才看到变化，那不像个正常的开关。
     */
    fun applyTheme(context: Context) {
        AppCompatDelegate.setDefaultNightMode(nightModeOf(themeMode(context)))
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
