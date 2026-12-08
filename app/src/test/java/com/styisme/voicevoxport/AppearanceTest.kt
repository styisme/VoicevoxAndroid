package com.styisme.voicevoxport

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 外观偏好的纯逻辑（0.38.0）：三档夜间模式与 API 门槛。
 *
 * 不测真实界面：「切了深色之后页面是不是真的变深」只能在设备上目视，
 * 这里只保证「偏好值 → AppCompat 常量」这一层没有接错——接错了整页都会选错资源目录。
 */
class AppearanceTest {

    @Test
    fun eachModeMapsToTheRightNightMode() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppearancePrefs.nightModeOf(AppearancePrefs.MODE_AUTO),
        )
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_NO,
            AppearancePrefs.nightModeOf(AppearancePrefs.MODE_LIGHT),
        )
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_YES,
            AppearancePrefs.nightModeOf(AppearancePrefs.MODE_DARK),
        )
    }

    @Test
    fun defaultModeIsAuto() {
        // 默认「跟随系统」：不打招呼就把人切到深色或浅色都不礼貌
        assertEquals(0, AppearancePrefs.MODE_AUTO)
        assertEquals(AppearancePrefs.MODE_AUTO, AppearancePrefs.clamp(-7))
        assertEquals(AppearancePrefs.MODE_AUTO, AppearancePrefs.clamp(99))
    }

    @Test
    fun garbageModeFallsBackToFollowSystem() {
        // 偏好文件可能被旧版本写坏；越界值不能崩，也不能悄悄变成「强制深色」
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppearancePrefs.nightModeOf(42),
        )
    }

    @Test
    fun dynamicColourOnlyOnAndroid12AndUp() {
        // 动态取色是 Material You 的能力，Android 12 之前拿不到系统调色板
        assertFalse(AppearancePrefs.dynamicSupported() && Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
        assertEquals(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            AppearancePrefs.dynamicSupported(),
        )
    }
}
