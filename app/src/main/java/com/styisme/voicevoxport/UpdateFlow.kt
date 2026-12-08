package com.styisme.voicevoxport

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 更新的界面流程：检查 → 选下载源 → 下载 → 交给系统安装器。
 *
 * 下载源刻意让用户点两次：GitHub 是发布源，HiWear 只是国内快但服务器资源有限。
 * 所以 GitHub 做主按钮并标注「推荐」，HiWear 退到次按钮；只有一个可用时就只剩那一个。
 */
object UpdateFlow {

    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    /** 同一次进程里只允许一个自动检查在跑，避免冷启动 + 返回时连开两个请求。 */
    @Volatile private var autoChecking = false

    // ------------------------------------------------------------------
    // 自动检查（启动时，每天一次）
    // ------------------------------------------------------------------

    fun autoCheck(activity: Activity) {
        if (!UiPrefs.autoUpdateCheck(activity)) return
        val now = System.currentTimeMillis()
        if (now - UiPrefs.lastUpdateCheck(activity) < CHECK_INTERVAL_MS) return
        if (autoChecking) return
        autoChecking = true
        Thread {
            val release = runCatching { UpdateService.check() }.getOrNull()
            // 成败都记时间：失败就立刻重试只会让被墙/限流的接口更糟
            UiPrefs.setLastUpdateCheck(activity, System.currentTimeMillis())
            autoChecking = false
            if (release != null &&
                UpdateService.isNewer(release.version, UpdateService.currentVersion(activity))
            ) {
                activity.runOnUiThread { prompt(activity, release) }
            }
        }.apply { name = "update-check" }.start()
    }

    // ------------------------------------------------------------------
    // 设置页手动检查
    // ------------------------------------------------------------------

    /**
     * 手动检查。`onStatus` 在主线程回调一行状态（检查中/已是最新/失败），
     * `onDone` 用来把按钮恢复可点。
     */
    fun checkManually(activity: Activity, onStatus: (String) -> Unit, onDone: () -> Unit) {
        onStatus(activity.getString(R.string.update_checking))
        Thread {
            val release = runCatching { UpdateService.check() }.getOrNull()
            UiPrefs.setLastUpdateCheck(activity, System.currentTimeMillis())
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val current = UpdateService.currentVersion(activity)
                when {
                    release == null -> onStatus(activity.getString(R.string.update_failed))
                    UpdateService.isNewer(release.version, current) -> {
                        onStatus("")
                        prompt(activity, release)
                    }
                    else -> onStatus(activity.getString(R.string.update_latest, current))
                }
                onDone()
            }
        }.apply { name = "update-check-manual" }.start()
    }

    // ------------------------------------------------------------------
    // 选择下载源
    // ------------------------------------------------------------------

    fun prompt(activity: Activity, release: UpdateService.Release) {
        if (activity.isFinishing || activity.isDestroyed) return
        val abi = UpdateService.deviceAbi()
        val githubUrl = release.githubApkUrl(abi)
        val hiwearUrl = release.hiwearApkUrl()
        if (githubUrl == null && hiwearUrl == null) {
            toast(activity, activity.getString(R.string.update_no_source))
            return
        }
        val message = buildString {
            if (release.notes.isNotBlank()) append(release.notes).append("\n\n")
            append(activity.getString(R.string.update_recommend))
        }
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_title, release.version))
            .setMessage(message)
            .setNegativeButton(R.string.update_later, null)

        when {
            // GitHub 有包：主按钮 GitHub（推荐），HiWear 退到次按钮
            githubUrl != null -> {
                builder.setPositiveButton(R.string.update_from_github) { _, _ ->
                    download(activity, githubUrl, release.version)
                }
                if (hiwearUrl != null) {
                    builder.setNeutralButton(R.string.update_from_hiwear) { _, _ ->
                        download(activity, hiwearUrl, release.version)
                    }
                }
            }
            // 只剩 HiWear，就它一个按钮
            else -> builder.setPositiveButton(R.string.update_from_hiwear) { _, _ ->
                download(activity, hiwearUrl!!, release.version)
            }
        }
        builder.show()
    }

    // ------------------------------------------------------------------
    // 下载
    // ------------------------------------------------------------------

    private fun download(activity: Activity, url: String, version: String) {
        val cancelled = AtomicBoolean(false)
        var dialog: androidx.appcompat.app.AlertDialog? = null

        val progress = LinearProgressIndicator(activity).apply {
            isIndeterminate = false
            max = 100
            progress = 0
        }
        val label = TextView(activity).apply {
            text = activity.getString(R.string.update_downloading, 0)
            setPadding(0, dp(activity, 4), 0, 0)
        }
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), 0)
            addView(
                progress,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            addView(
                label,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_title, version))
            .setView(container)
            .setNegativeButton(R.string.update_later) { _, _ -> cancelled.set(true) }
            .setCancelable(false)
            .show()

        Thread {
            var failure: String? = null
            try {
                val file = UpdateService.download(
                    context = activity,
                    url = url,
                    onProgress = { percent ->
                        activity.runOnUiThread {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                progress.progress = percent
                                label.text = activity.getString(R.string.update_downloading, percent)
                            }
                        }
                    },
                    cancelled = { cancelled.get() },
                )
                activity.runOnUiThread {
                    dialog?.dismiss()
                    if (!activity.isFinishing && !activity.isDestroyed) install(activity, file)
                }
                return@Thread
            } catch (error: Throwable) {
                failure = if (cancelled.get()) {
                    activity.getString(R.string.update_cancelled)
                } else {
                    activity.getString(R.string.update_download_failed, error.message ?: "?")
                }
            }
            activity.runOnUiThread {
                dialog?.dismiss()
                if (!activity.isFinishing && !activity.isDestroyed) toast(activity, failure.orEmpty())
            }
        }.apply { name = "update-download" }.start()
    }

    // ------------------------------------------------------------------
    // 安装
    // ------------------------------------------------------------------

    private fun install(activity: Activity, file: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            toast(activity, activity.getString(R.string.update_install_permission))
            runCatching {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}"),
                    ),
                )
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        } catch (error: Throwable) {
            toast(activity, activity.getString(R.string.update_install_failed, error.message ?: "?"))
        }
    }

    private fun toast(activity: Activity, text: String) {
        if (text.isEmpty()) return
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
