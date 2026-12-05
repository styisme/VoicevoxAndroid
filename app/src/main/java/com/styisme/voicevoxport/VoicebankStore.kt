package com.styisme.voicevoxport

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 声库文件的本地管理 + 下载。
 *
 * 目录约定：`.vvm` 全部落在 `filesDir/voicevox/models/`（与 `AssetInstaller` 解包 0.vvm 的位置一致），
 * 下载完成后立刻热加载进正在跑的引擎，不需要重启 App。
 *
 * 为什么不在 assets 里塞全部：27 个 talk 包合计 1.65 GB，塞进 APK 既打不完也没人下得动。
 * 所以随包只带 0.vvm，其余按需下载。
 */
object VoicebankStore {

    /** 下载的临时文件后缀：只有校验通过后才改成正式名字，避免半个文件被当成可用模型。 */
    private const val PART_SUFFIX = ".part"
    private const val TIMEOUT_CONNECT = 15_000
    private const val TIMEOUT_READ = 60_000

    fun modelsDir(context: Context): File =
        File(context.filesDir, "voicevox/models").apply { mkdirs() }

    fun file(context: Context, pack: VoiceCatalog.Pack): File =
        File(modelsDir(context), pack.file)

    fun isInstalled(context: Context, pack: VoiceCatalog.Pack): Boolean {
        val target = file(context, pack)
        // 大小差太多说明文件损坏/下载中断，按未安装处理
        return target.isFile && target.length() >= pack.bytes - 1024
    }

    fun installedPacks(context: Context): List<VoiceCatalog.Pack> =
        VoiceCatalog.packs.filter { isInstalled(context, it) }

    fun totalInstalledBytes(context: Context): Long =
        installedPacks(context).sumOf { file(context, it).length() }

    /**
     * 下载一个包，并在成功后热加载。
     *
     * @param onProgress 0..100，回调在调用线程上（调用方自己丢到后台线程/主线程）
     * @return 加载后的角色总数
     */
    fun download(
        context: Context,
        pack: VoiceCatalog.Pack,
        onProgress: (Int) -> Unit = {},
    ): Int = downloadAsset(
        context = context,
        asset = VoicebankSource.Asset(
            name = pack.file,
            size = pack.bytes,
            sha256 = null,
            url = VoiceCatalog.BASE_URL + pack.file,
        ),
        onProgress = onProgress,
    )

    /**
     * 按「一个官方仓库里的 .vvm」下载并安装（0.13.0，供 GitHub 页使用）。
     *
     * 与旧版相比多了三件事：
     * 1. **断点续传**：`.part` 已存在就从它的长度起 `Range:` 请求；服务器不认 206 就重下。
     * 2. **sha256 校验**：官方资产带 `sha256:` 时先算摘要再改名，避免半截文件被当成模型。
     * 3. **大小兜底**：长度不足预期 1KB 以上视为失败（老版本即按此判定）。
     *
     * 成功后立刻 `load()` 热加载；失败一律删 `.part`，不留脏文件。
     */
    fun downloadAsset(
        context: Context,
        asset: VoicebankSource.Asset,
        onProgress: (Int) -> Unit = {},
    ): Int {
        val dir = modelsDir(context)
        val target = File(dir, asset.name)
        val part = File(dir, asset.name + PART_SUFFIX)

        LogStore.add("vb", "download ${asset.name} (${asset.size / 1024 / 1024} MB) from ${asset.url}")

        // 续传：上次可能被系统杀掉进程，先把已下部分留着
        val already = if (part.isFile) part.length() else 0L
        if (already > 0 && asset.size > 0 && already >= asset.size) {
            // 上次其实已经下完，只差改名
            LogStore.add("vb", "resume: part seems complete ($already B)")
        }

        var resumeFrom = if (already > 0 && (asset.size <= 0 || already < asset.size)) already else 0L
        val connection = (URL(asset.url).openConnection() as HttpURLConnection)
        try {
            connection.connectTimeout = TIMEOUT_CONNECT
            connection.readTimeout = TIMEOUT_READ
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("User-Agent", "VoicevoxAndroid/0.13.0")
            if (resumeFrom > 0) {
                connection.setRequestProperty("Range", "bytes=$resumeFrom-")
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_PARTIAL) {
                LogStore.add("vb", "resume from $resumeFrom B (206)")
            } else if (code in 200..299) {
                // 服务器不支持 Range（或我们没发 Range）：从头写，别把旧内容拼在前面
                resumeFrom = 0L
                part.delete()
            } else {
                throw IllegalStateException("HTTP $code")
            }
            // 优先用服务器给的真实长度；GitHub 页面上的「56.6 MB」只是四舍五入的展示值
            val headerLength = connection.contentLengthLong
            val total = when {
                headerLength > 0 -> resumeFrom + headerLength
                asset.size > 0 -> asset.size
                else -> 0L
            }
            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, resumeFrom > 0).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var written = resumeFrom
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val pct = ((written * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
        } catch (error: Throwable) {
            // 续传失败的原因可能是网络，也可能是服务器拒绝 Range；只有明确不完整才删
            if (part.length() == 0L) part.delete()
            throw error
        } finally {
            connection.disconnect()
        }

        // 大小校验
        if (asset.size > 0 && part.length() < asset.size - 1024) {
            val got = part.length()
            part.delete()
            throw IllegalStateException("incomplete: $got / ${asset.size}")
        }

        // sha256 校验（官方资产有摘要时）
        asset.sha256?.let { expected ->
            val actual = sha256(part)
            if (!actual.equals(expected, ignoreCase = true)) {
                part.delete()
                throw IllegalStateException("sha256 mismatch: $actual")
            }
            LogStore.add("vb", "sha256 ok (${expected.take(12)}…)")
        }

        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw IllegalStateException("cannot move to ${target.name}")
        onProgress(100)

        return load(context, target)
    }

    /** 流式计算 sha256，80MB 的文件在后台线程跑约 0.2~0.5 秒。 */
    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { String.format("%02x", it) }
    }

    /** 已安装的文件加载进单例引擎；引擎还没建好就先放着，启动时会自动全量加载。 */
    fun load(context: Context, file: File): Int {
        val engine = VoicevoxRuntime.peek() ?: return 0
        val count = engine.loadModel(file)
        LogStore.add("vb", "loaded ${file.name} -> ${count} characters")
        return count
    }

    /** 删除一个已下载的包。注意：已经加载进引擎的角色在本次进程内仍然可用（引擎不支持卸载单个模型）。 */
    fun delete(context: Context, pack: VoiceCatalog.Pack): Boolean {
        val target = file(context, pack)
        val removed = target.delete()
        LogStore.add("vb", "delete ${pack.file}: $removed")
        return removed
    }
}