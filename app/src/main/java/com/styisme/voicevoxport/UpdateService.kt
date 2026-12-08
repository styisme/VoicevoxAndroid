package com.styisme.voicevoxport

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用内更新检查：GitHub Releases 与 HiWear 资源站两条来源。
 *
 * 为什么两条都查：GitHub 是发布源（有完整更新说明、两个 ABI 的包名稳定），
 * HiWear 在国内更快但服务器资源有限，只作为备选下载点。
 * 两边版本号可能不同步，所以合并时取版本更高的那个，并且只挂同版本的下载地址。
 *
 * GitHub 走 `releases.atom` 而不是 REST API：REST 对未授权请求按 IP 限流（每小时 60 次），
 * 共享出口很容易被用光；atom 没有这个限制，内容里也有更新说明。
 */
object UpdateService {

    const val GITHUB_REPO = "styisme/VoicevoxAndroid"
    const val HIWEAR_RESOURCE_ID = "3506"

    private const val ATOM_URL = "https://github.com/$GITHUB_REPO/releases.atom"
    private const val HIWEAR_ENDPOINT = "https://bbs.hiwear.net/forumcopilot.php"
    private const val USER_AGENT = "VoicevoxAndroid-Android"

    /** 一条可下载的更新。两个下载地址都可能为空，界面按实际有的按钮显示。 */
    data class Release(
        val version: String,
        val notes: String,
        val githubTag: String?,
        val hiwearVersionId: String?,
    ) {
        /** GitHub 的包名是固定的 `VoicevoxAndroid-<版本>-<abi>-release.apk`。 */
        fun githubApkUrl(abi: String): String? = githubTag?.let { tag ->
            "https://github.com/$GITHUB_REPO/releases/download/$tag/" +
                "VoicevoxAndroid-$version-$abi-release.apk"
        }

        fun hiwearApkUrl(): String? = hiwearVersionId?.let { id ->
            "https://bbs.hiwear.net/resources/$HIWEAR_RESOURCE_ID/version/$id/download"
        }
    }

    // ------------------------------------------------------------------
    // 版本号
    // ------------------------------------------------------------------

    /** 0.36.0 > 0.35.9；`v0.36.0` 与前缀无关；缺的段按 0 处理。 */
    fun compareVersions(left: String, right: String): Int {
        val a = versionParts(left)
        val b = versionParts(right)
        val size = maxOf(a.size, b.size)
        for (index in 0 until size) {
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    fun isNewer(remote: String, current: String): Boolean = compareVersions(remote, current) > 0

    private fun versionParts(raw: String): List<Int> =
        raw.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '_', '+')
            .mapNotNull { part -> part.takeWhile { it.isDigit() }.toIntOrNull() }

    fun currentVersion(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()

    /** 当前设备该下哪个包。GitHub Release 里只有 arm64-v8a 与 x86_64 两种。 */
    fun deviceAbi(): String {
        val abis = Build.SUPPORTED_ABIS.orEmpty()
        return when {
            abis.any { it == "arm64-v8a" } -> "arm64-v8a"
            abis.any { it == "x86_64" } -> "x86_64"
            else -> "arm64-v8a"
        }
    }

    // ------------------------------------------------------------------
    // 检查
    // ------------------------------------------------------------------

    /**
     * 同时查两边，取更高版本。网络错误各自吞掉：GitHub 被墙、HiWear 抽风都不该让整个检查失败。
     * 必须在后台线程调用。
     */
    fun check(): Release? {
        val github = runCatching { fetchGitHub() }.getOrNull()
        val hiwear = runCatching { fetchHiWear() }.getOrNull()
        val versions = listOfNotNull(github?.version, hiwear?.version)
        if (versions.isEmpty()) return null
        val latest = versions.reduce { best, candidate ->
            if (compareVersions(candidate, best) > 0) candidate else best
        }
        val fromGithub = github?.takeIf { compareVersions(it.version, latest) == 0 }
        val fromHiwear = hiwear?.takeIf { compareVersions(it.version, latest) == 0 }
        return Release(
            version = latest,
            notes = fromGithub?.notes?.takeIf { it.isNotBlank() }
                ?: fromHiwear?.notes.orEmpty(),
            githubTag = fromGithub?.githubTag,
            hiwearVersionId = fromHiwear?.hiwearVersionId,
        )
    }

    private fun fetchGitHub(): Release? {
        val xml = httpGet(ATOM_URL, 15000)
        return parseAtom(xml)
    }

    private fun fetchHiWear(): Release? {
        val body = httpPostJson(
            HIWEAR_ENDPOINT,
            """{"method":"getResourceDetail","params":{"resourceId":$HIWEAR_RESOURCE_ID}}""",
            15000,
        )
        return parseHiWear(body)
    }

    // ------------------------------------------------------------------
    // 解析（纯函数，单测覆盖）
    // ------------------------------------------------------------------

    /** 取 atom 的第一条 entry：GitHub 的 releases feed 按时间倒序。 */
    fun parseAtom(xml: String): Release? {
        val entry = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: return null
        val tag = Regex("/releases/tag/([^\"<]+)").find(entry)?.groupValues?.get(1)
            ?: return null
        val version = tag.removePrefix("v").removePrefix("V")
        if (versionParts(version).isEmpty()) return null
        val rawNotes = Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
            .find(entry)?.groupValues?.get(1).orEmpty()
        return Release(
            version = version,
            notes = trimNotes(plainText(rawNotes)),
            githubTag = tag,
            hiwearVersionId = null,
        )
    }

    /** HiWear 的 `getResourceDetail`：当前版本在 resource 对象上。 */
    fun parseHiWear(body: String): Release? = runCatching {
        val root = JSONObject(body)
        if (!root.optBoolean("result")) return null
        val resource = root.getJSONObject("resource")
        val version = resource.optString("versionString").trim()
        val versionId = resource.opt("versionId")?.toString().orEmpty()
        if (version.isEmpty() || versionId.isEmpty()) return null
        Release(version = version, notes = "", githubTag = null, hiwearVersionId = versionId)
    }.getOrNull()

    /** atom 里的说明是 HTML：先还原实体，再把标签拆成可读的纯文本。 */
    fun plainText(html: String): String {
        val decoded = html
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
        val bullets = decoded.replace(Regex("<li[^>]*>"), "• ")
        val lines = bullets
            .replace(Regex("<br\\s*/?>"), "\n")
            .replace(Regex("</p\\s*>"), "\n")
            .replace(Regex("</li\\s*>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        return lines
            .replace(Regex("[\\t ]+"), " ")
            .replace(Regex("\n\\s*\n+"), "\n")
            .trim()
    }

    /** 弹窗放不下整篇 changelog，截到一段可读的长度。 */
    private fun trimNotes(text: String, limit: Int = 700): String =
        if (text.length <= limit) text else text.take(limit).trimEnd() + "…"

    // ------------------------------------------------------------------
    // 网络（两个请求都很小，不需要流式）
    // ------------------------------------------------------------------

    private fun httpGet(url: String, timeoutMs: Int): String {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/atom+xml, application/xml")
            }
            val code = connection.responseCode
            if (code !in 200..299) throw IOExceptionWithCode(code)
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }

    private fun httpPostJson(url: String, json: String, timeoutMs: Int): String {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) throw IOExceptionWithCode(code)
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }

    private class IOExceptionWithCode(val code: Int) : IOException("HTTP $code")

    // ------------------------------------------------------------------
    // 下载
    // ------------------------------------------------------------------

    /**
     * 下载 APK 到应用自己的外部目录（`Android/data/<包名>/files/updates`），
     * 不走系统 DownloadManager：要显示进度、要能取消、还要用 FileProvider 交给安装器。
     *
     * 回调都在调用线程（后台线程）里，界面自己 post 回主线程。
     */
    fun download(
        context: Context,
        url: String,
        onProgress: (Int) -> Unit,
        cancelled: () -> Boolean,
    ): java.io.File {
        val dir = context.getExternalFilesDir("updates") ?: java.io.File(context.filesDir, "updates")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("cannot create ${dir.absolutePath}")
        // 同一个目录里只留最新的包，避免 226 MB 的旧包越攒越多
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        val name = "update-${System.currentTimeMillis()}.apk"
        val target = java.io.File(dir, name)
        val partial = java.io.File(dir, "$name.part")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.android.package-archive, */*")
            }
            val code = connection.responseCode
            if (code !in 200..299) throw IOExceptionWithCode(code)
            val total = connection.contentLengthLong
            partial.outputStream().use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    var lastPercent = -1
                    while (true) {
                        if (cancelled()) throw IOException("cancelled")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val percent = (written * 100 / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.flush()
                    if (total > 0 && written != total) throw IOException("short read $written/$total")
                }
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            return target
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

}
