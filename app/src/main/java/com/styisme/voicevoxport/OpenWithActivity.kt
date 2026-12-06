package com.styisme.voicevoxport

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayOutputStream

/**
 * 系统级「用其他应用打开」的路由页（0.30.0）。
 *
 * 在此之前，`.vvproj` / `.ustx` / `.vvmproj` 只有两条进来的路：App 里的
 * 「打开文件…（自动判别）」选择器，和另一个页面用 `EXTRA_IMPORT_URI` 转交。文件管理器里点文件、
 * 微信里「用其他应用打开」，看不到这个 App —— 系统根本不知道它能开这些文件。
 *
 * 这一页只做三件事，做完立刻 [finish]：**拿 URI → 判类型 → 交给说话页或唱歌页**。
 * 它是透明主题、没有布局、不进最近任务，用户不该感觉到它存在。
 *
 * 为什么还要判内容，而不是照扩展名分派：`.vvproj` 一个扩展名装两种工程（`talk` / `song`），
 * 靠扩展名只能猜「唱歌」，于是打开说话工程的用户会看到一个空钢琴帘。判一次内容多花几十毫秒，
 * 省掉这种必然发生的错。
 *
 * 也不能在这里直接解析工程：说话工程要引擎与声库表就绪才导得对（否则 styleId 落回默认声），
 * 唱歌工程要歌手表就绪才不至于整轨没歌手。所以只判类型，解析仍由目标页在 `warmUp` 之后做——
 * 和 0.29.0 里页面之间转交用的是同一套 `EXTRA_IMPORT_URI`。
 *
 * 权限：系统把 URI 临时授权给我们**这个包**，不是给某个 Activity，所以转交时带上
 * `FLAG_GRANT_READ_URI_PERMISSION` 就够，目标页照旧 `contentResolver.openInputStream()`。
 */
class OpenWithActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = pickUri(intent)
        if (uri == null) {
            LogStore.add("open", "external intent without uri: ${intent?.action}")
            finish()
            return
        }

        val name = displayName(uri)
        val detected = detect(uri, name)
        LogStore.add("open", "external $name -> ${detected.kind} (${detected.detail})")

        val target = when {
            detected.isTalkCapable -> ChatActivity.intentForProject(this, uri)
            detected.isSongCapable -> SongActivity.intentForProject(this, uri)
            else -> null
        }
        if (target == null) {
            Toast.makeText(this, getString(R.string.open_with_unknown, name), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(target)
        finish()
    }

    /** `ACTION_VIEW` 的 data，或 `ACTION_SEND` 的 `EXTRA_STREAM`；两者都没有就放弃。 */
    private fun pickUri(intent: Intent?): Uri? {
        intent ?: return null
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        return intent.data ?: stream
    }

    /**
     * 判类型：先读内容，判不出来再看扩展名。
     *
     * 只读前 [MAX_HEAD] 字节：工程文件通常几十到几百 KB，超过这个量的不是我们的工程
     * （真遇到超大工程，截断后 JSON 解析会失败，正好落到扩展名兜底，路由依然是对的）。
     */
    private fun detect(uri: Uri, name: String): ProjectBinder.Detected {
        val raw = readHead(uri)
        val detected = if (raw == null) {
            ProjectBinder.Detected(ProjectBinder.Kind.UNKNOWN, "unreadable")
        } else {
            ProjectBinder.detect(name, raw)
        }
        if (detected.kind != ProjectBinder.Kind.UNKNOWN) return detected
        return ProjectBinder.Detected(ProjectBinder.guessByName(name), "name")
    }

    private fun readHead(uri: Uri): String? = runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (buffer.size() < MAX_HEAD) {
                val read = input.read(chunk)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    /** 显示名：先问 provider，再退回 URI 末段 —— 两者都可能没有扩展名，那只剩内容可用。 */
    private fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: "project"

    private companion object {
        /** 判类型最多读这么多；工程文件远小于它。 */
        const val MAX_HEAD = 16 * 1024 * 1024
    }
}
