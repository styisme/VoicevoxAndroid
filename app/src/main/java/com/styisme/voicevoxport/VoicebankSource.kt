package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 官方 GitHub 仓库（`VOICEVOX/voicevox_vvm`）的声库清单来源。
 *
 * 为什么还要这一层：`VoiceCatalog` 是**编译期**写死的 0.17.1 目录，一旦官方发新版本、
 * 或在表里没有的包（例如未来新增角色），旧写法就装不上。这里改成**运行时**从官方仓库读：
 *
 * 1. 首选 GitHub REST API（`/releases`、`/releases/tags/<tag>`）——带 size 与 sha256 `digest`；
 * 2. API 被限流（未登录时同一出口 IP 60 次/小时）时退到**不需要鉴权也不限流**的两个页面：
 *    - `releases.atom` 拿 tag 列表；
 *    - `releases/expanded_assets/<tag>` 拿该 tag 的资源行（页面里同样带 sha256（`sha256:` 前缀）与大小）。
 * 3. 两者都失败时用本地缓存（`filesDir/github/` 下各版本的 json），保证离线也能看到上次的清单。
 *
 * 注意：本工程只做 **talk** 合成，歌唱用的 `s0.vvm` 这里不推荐安装（装了也用不上，白占 80MB+）。
 */
object VoicebankSource {

    const val REPO = "VOICEVOX/voicevox_vvm"
    private const val API_BASE = "https://api.github.com/repos/$REPO"
    private const val WEB_BASE = "https://github.com/$REPO"
    private const val UA = "VoicevoxAndroid/0.13.0 (+https://github.com/styisme)"

    private const val TIMEOUT_CONNECT = 15_000
    private const val TIMEOUT_READ = 20_000

    /** 一个可下载的 `.vvm`。 */
    data class Asset(
        val name: String,
        val size: Long,
        val sha256: String?,
        val url: String,
    ) {
        /** 歌唱用声库（`s*.vvm`）不在本移植的合成范围里。 */
        val isSing: Boolean get() = name.startsWith("s")
    }

    /** 一个发布版本。 */
    data class Release(
        val tag: String,
        val publishedAt: String,
    )

    // ------------------------------------------------------------------
    // 版本列表
    // ------------------------------------------------------------------

    /**
     * 取最近若干个发布版本。
     *
     * @param force 忽略缓存直接联网（用户点「刷新」时用）
     */
    fun releases(context: Context, force: Boolean = false): List<Release> {
        val cache = cacheFile(context, "releases.json")
        if (!force) {
            readReleases(cache)?.let { if (it.isNotEmpty()) return it }
        }
        val list = runCatching { fetchReleasesFromApi() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: fetchReleasesFromAtom()
        if (list.isNotEmpty()) writeAtom(cache, list)
        return list.ifEmpty { readReleases(cache).orEmpty() }
    }

    private fun fetchReleasesFromApi(): List<Release> {
        val raw = httpGet("$API_BASE/releases?per_page=20", "application/vnd.github+json")
        val array = JSONArray(raw)
        val result = mutableListOf<Release>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val tag = item.optString("tag_name").trim()
            if (tag.isEmpty()) continue
            result.add(Release(tag, item.optString("published_at", "")))
        }
        return result
    }

    /** `releases.atom`：无鉴权、无限流，只用来拿 tag 与发布时间。 */
    private fun fetchReleasesFromAtom(): List<Release> {
        val xml = httpGet("$WEB_BASE/releases.atom", "application/atom+xml")
        val result = mutableListOf<Release>()
        // <id>tag:github.com,2008:Repository/916991582/0.17.1</id> —— 最后一段就是 tag
        Regex("<id>tag:github\\.com,\\d+:Repository/\\d+/([^<]+)</id>")
            .findAll(xml)
            .forEach { match ->
                val tag = match.groupValues[1].trim()
                if (tag.isNotEmpty() && result.none { it.tag == tag }) {
                    result.add(Release(tag, ""))
                }
            }
        return result
    }

    // ------------------------------------------------------------------
    // 某个版本里的资源
    // ------------------------------------------------------------------

    fun assets(context: Context, tag: String, force: Boolean = false): List<Asset> {
        val cache = cacheFile(context, "assets-$tag.json")
        if (!force) {
            readAssets(cache)?.let { if (it.isNotEmpty()) return it }
        }
        // 已知版本（0.17.1）直接用编译期目录里的文件大小兜底，网络只补 sha 与 url
        val list = runCatching { fetchAssetsFromApi(tag) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: fetchAssetsFromHtml(tag)
        if (list.isNotEmpty()) writeAssets(cache, list)
        return list.ifEmpty { readAssets(cache).orEmpty() }
    }

    private fun fetchAssetsFromApi(tag: String): List<Asset> {
        val raw = httpGet("$API_BASE/releases/tags/$tag", "application/vnd.github+json")
        val obj = JSONObject(raw)
        val assets = obj.optJSONArray("assets") ?: return emptyList()
        val result = mutableListOf<Asset>()
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name")
            if (!name.endsWith(".vvm")) continue
            val digest = item.optString("digest", "")
            result.add(
                Asset(
                    name = name,
                    size = item.optLong("size", 0L),
                    sha256 = digest.removePrefix("sha256:").takeIf { it.length == 64 },
                    url = item.optString(
                        "browser_download_url",
                        "$WEB_BASE/releases/download/$tag/$name",
                    ),
                )
            )
        }
        return result
    }

    /**
     * 从 `releases/expanded_assets/<tag>` 页面解析资源行。
     *
     * 一段行内同时有：`releases/download/<tag>/<file>`、`sha256:<64 hex>`、`<数字> MB|GB`。
     * 页面结构变了会退化成空表，上层再退到缓存，不至于崩。
     */
    private fun fetchAssetsFromHtml(tag: String): List<Asset> {
        val html = httpGet("$WEB_BASE/releases/expanded_assets/$tag", "text/html")
        val result = mutableListOf<Asset>()
        val chunks = Regex("<a href=\"/$REPO/releases/download/[^/]+/([^\"]+)\"").findAll(html)
        chunks.forEach { match ->
            val name = match.groupValues[1]
            if (!name.endsWith(".vvm")) return@forEach
            // 只看这一行到下一个资源链接之间的片段，避免把尺寸读成邻行的
            val tail = html.substring(match.range.last, minOf(html.length, match.range.last + 4000))
            val nextLink = tail.indexOf("<a href=\"/$REPO/releases/download/")
            val slice = if (nextLink > 0) tail.substring(0, nextLink) else tail
            val sha = Regex("sha256:([0-9a-f]{64})").find(slice)?.groupValues?.get(1)
            val size = Regex("([0-9.]+)\\s*(KB|MB|GB)").find(slice)?.let {
                val value = it.groupValues[1].toDoubleOrNull() ?: 0.0
                // 注意：GitHub 页面写的是「MB/GB」但实际按 1024 进制显示（MiB/GiB），
                // 若按 1e6 换算会比真实字节数小 5%，进度条会提前到 100%。
                when (it.groupValues[2]) {
                    "GB" -> (value * 1024 * 1024 * 1024).toLong()
                    "KB" -> (value * 1024).toLong()
                    else -> (value * 1024 * 1024).toLong()
                }
            } ?: 0L
            result.add(
                Asset(
                    name = name,
                    size = size,
                    sha256 = sha,
                    url = "$WEB_BASE/releases/download/$tag/$name",
                )
            )
        }
        return result
    }

    // ------------------------------------------------------------------
    // 缓存
    // ------------------------------------------------------------------

    private fun cacheFile(context: Context, name: String): File =
        File(context.filesDir, "github").apply { mkdirs() }.let { File(it, name) }

    private fun readReleases(file: File): List<Release>? = runCatching {
        val obj = JSONObject(file.readText())
        val array = obj.optJSONArray("releases") ?: return null
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            Release(item.optString("tag"), item.optString("at", ""))
        }
    }.getOrNull()

    private fun writeAtom(file: File, list: List<Release>) {
        runCatching {
            val array = JSONArray()
            list.forEach { array.put(JSONObject().put("tag", it.tag).put("at", it.publishedAt)) }
            file.writeText(JSONObject().put("fetched", System.currentTimeMillis()).put("releases", array).toString())
        }
    }

    private fun readAssets(file: File): List<Asset>? = runCatching {
        val obj = JSONObject(file.readText())
        val array = obj.optJSONArray("assets") ?: return null
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            Asset(
                name = item.optString("name"),
                size = item.optLong("size", 0L),
                sha256 = item.optString("sha256", "").takeIf { it.length == 64 },
                url = item.optString("url"),
            )
        }
    }.getOrNull()

    private fun writeAssets(file: File, list: List<Asset>) {
        runCatching {
            val array = JSONArray()
            list.forEach { array.put(JSONObject().put("name", it.name).put("size", it.size).put("sha256", it.sha256 ?: "").put("url", it.url)) }
            file.writeText(JSONObject().put("fetched", System.currentTimeMillis()).put("assets", array).toString())
        }
    }

    // ------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------

    private fun httpGet(url: String, accept: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_CONNECT
            readTimeout = TIMEOUT_READ
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", UA)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code @ $url")
            return connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }

    /** 给界面用的日期串：atom 来源没有时间，空串就原样空着。 */
    fun prettyDate(value: String): String {
        if (value.isBlank()) return ""
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            parser.parse(value)?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it) }
        }.getOrNull() ?: value.take(10)
    }

    /** 当前时间戳，日志用。 */
    fun now(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
}
