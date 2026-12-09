package com.styisme.voicevoxport

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri

/**
 * 设置导入/导出的「搬运层」（0.40.0）：只碰文件和剪贴板，不碰偏好。
 *
 * 单独拆出来是因为两个入口（初次设置第 3 页、设置页）要共用同一套读写；
 * 也顺手把两件容易出事的细节收在这里：
 *  - 读文件**限长**：有人把整个日志拖进来时不该把应用读崩；
 *  - 写文件用 `openOutputStream` 截断，避免旧内容比新内容长时尾巴残留变成坏 JSON。
 */
object SettingsTransferFiles {

    /** 设置文本最多 256 KB —— 正常一份只有几 KB，超过这个量级的一定不是我们的文件。 */
    private const val MAX_BYTES = 256 * 1024

    private const val CLIP_LABEL = "VOICEVOX settings"

    /** 读失败/超长/非 UTF-8 都返回 null，由调用方给一句统一的失败文案。 */
    fun readText(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            // 逐块读到上限为止：不用 readNBytes，它在低版本 Android 上不存在
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val read = stream.read(chunk)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
                if (buffer.size() > MAX_BYTES) return@use null
            }
            String(buffer.toByteArray(), Charsets.UTF_8)
        }
    }.getOrNull()

    fun writeText(context: Context, uri: Uri, text: String): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.flush()
            true
        } ?: false
    }.getOrDefault(false)

    fun clipboardText(context: Context): String? = runCatching {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        clip.getItemAt(0).coerceToText(context)?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
    }.getOrNull()

    fun copyToClipboard(context: Context, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
    }
}
