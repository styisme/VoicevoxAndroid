package com.styisme.voicevoxport

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * 把 APK 内 assets 里的「Open JTalk 词典」与「.vvm 音声模型」铺到应用私有目录。
 *
 * 为什么要铺：voicevox_core 的 OpenJtalk 构造器与 VoiceModelFile 都只接受**文件系统真实路径**，
 * 而 assets 在 APK 里是压缩包条目，没有真实路径，必须先落盘。
 */
object AssetInstaller {

    private const val ASSET_DICT = "dict"
    private const val ASSET_MODELS = "models"
    // 资源或版本变动时改这个数字，会触发重新拷贝
    // 0.17.1-2（0.14.0）：新增唱歌模型 s0.vvm，老用户也要重新解包才能拿到
    private const val BUNDLE_VERSION = "0.17.1-2"

    data class Paths(val dictDir: File, val modelDir: File)

    fun ensureInstalled(context: Context, onProgress: (String, Int) -> Unit): Paths {
        val root = File(context.filesDir, "voicevox")
        val dictDir = File(root, "open_jtalk_dic")
        val modelDir = File(root, "models")
        val marker = File(root, "bundle.txt")

        if (marker.isFile && marker.readText().trim() == BUNDLE_VERSION &&
            dictDir.isDirectory && modelDir.isDirectory
        ) {
            onProgress("assets already unpacked", 100)
            return Paths(dictDir, modelDir)
        }

        root.mkdirs()
        onProgress("extracting open_jtalk dictionary", 0)
        copyAssetDir(context, ASSET_DICT, dictDir) { name, done, total ->
            // 词典占进度条前 45%
            onProgress("extracting: $name", (done * 45) / total.coerceAtLeast(1))
        }

        onProgress("extracting voice models", 45)
        val models = context.assets.list(ASSET_MODELS).orEmpty().filter { it.endsWith(".vvm") }
        models.forEachIndexed { index, name ->
            val dest = File(modelDir, name)
            val assetPath = "$ASSET_MODELS/$name"
            // .vvm 是 noCompress 存的，能拿到真实长度；长度一致说明上次已经解开，跳过
            // （s0.vvm 有 124MB，重复拷贝在真机上要十几秒）
            if (!(dest.isFile && dest.length() == storedLength(context, assetPath))) {
                copyAssetFile(context, assetPath, dest)
            }
            onProgress("extracting model: $name", 45 + (index + 1) * 55 / models.size)
        }

        marker.writeText(BUNDLE_VERSION)
        onProgress("assets unpacked", 100)
        return Paths(dictDir, modelDir)
    }

    private fun copyAssetDir(
        context: Context,
        assetDir: String,
        destDir: File,
        onFile: (String, Int, Int) -> Unit,
    ) {
        val names = context.assets.list(assetDir).orEmpty().sorted()
        destDir.mkdirs()
        names.forEachIndexed { index, name ->
            val childAsset = "$assetDir/$name"
            val childDest = File(destDir, name)
            val grandChildren = context.assets.list(childAsset).orEmpty()
            if (grandChildren.isNotEmpty()) {
                copyAssetDir(context, childAsset, childDest, onFile)
            } else {
                copyAssetFile(context, childAsset, childDest)
            }
            onFile(name, index + 1, names.size)
        }
    }

    /** 未压缩 asset 的原始长度；取不到（被压缩或不存在）返回 -1。 */
    private fun storedLength(context: Context, assetPath: String): Long = runCatching {
        context.assets.openFd(assetPath).use { it.length }
    }.getOrDefault(-1L)

    private fun copyAssetFile(context: Context, assetPath: String, dest: File) {
        dest.parentFile?.mkdirs()
        // 1MB 缓冲：词典里有几十 MB 的 matrix.bin，用小缓冲会明显拖慢首启
        context.assets.open(assetPath).use { input ->
            FileOutputStream(dest).use { output ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }
}