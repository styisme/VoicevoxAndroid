package com.styisme.voicevoxport

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

/**
 * 把用户自己带来的 `.vvm` 装进 App（0.31.0）。
 *
 * 之前只有两条装声库的路：随包内置的 `0.vvm`，和从 GitHub 官方仓库下载。
 * 自己训出来的声库（VOICEVOX 编辑器 / 训练工具产出的 `.vvm`）根本进不来——
 * `models` 目录在应用私有区，手机上没有 root 谁也塞不进去。
 *
 * 这里补的是「选文件 → 拷进来 → 立刻能用」这一段，做法与下载链路保持同一套安全边界：
 *
 * 1. **先写 `.part` 再改名**：拷到一半被系统杀掉，也不会留下半个文件被当成声库去加载。
 * 2. **落盘前先用 CORE 解析一次**：`VoiceModelFile` 构造会读文件头、校验格式，
 *    随手选到的 zip / 图片在这里就会失败，不会等到启动时把整张角色表带崩。
 * 3. **按 model id 去重**：同一个声库换个文件名再导一次，`loadVoiceModel` 会因为 id 重复抛
 *    `OnExistingVoiceModelId`；提前用 id 判掉，并在失败时把拷贝出来的文件删干净。
 *
 * 校验放在拷完之后，而不是边拷边判：`.vvm` 是 zip，必须完整才能解析，边拷边判只会误报。
 */
object VoicebankImporter {

    /** 小于这个体积的一定不是声库（最小的 vv-bin 模型也有几 MB），先挡掉省得白拷。 */
    private const val MIN_BYTES = 256L * 1024

    private const val PART_SUFFIX = ".part"

    /** 导入失败，[message] 是可以直接弹给用户看的一句话。 */
    class Failure(message: String) : IOException(message)

    data class Imported(val file: File, val characters: Int)

    /**
     * 从任意 URI（`ACTION_OPEN_DOCUMENT` / 文件管理器 / 第三方 App）导入一个声库。
     *
     * 同步执行，调用方负责丢到后台线程；[onProgress] 回调也在那个线程上。
     */
    fun import(
        context: Context,
        uri: Uri,
        onProgress: (Int) -> Unit = {},
    ): Imported {
        val name = VoicebankNaming.normalize(displayName(context, uri), System.currentTimeMillis())
        val dir = VoicebankStore.modelsDir(context)
        val target = File(dir, name)
        val part = File(dir, name + PART_SUFFIX)

        // 1. 名字检查：内置包与官方目录里的名字一律不许占用
        val reserved = VoiceCatalog.packs.map { it.file }
        if (VoicebankNaming.isReserved(name, reserved)) {
            throw Failure(context.getString(R.string.vb_import_reserved, name))
        }
        if (target.exists()) {
            // 同名但内容可能完全不同。覆盖会让引擎里那份已加载的模型和新文件对不上，
            // 索性拒绝，让用户自己在文件管理器里改个名字。
            throw Failure(context.getString(R.string.vb_import_exists, name))
        }

        LogStore.add("vb", "import $name from $uri")
        part.delete()

        // 2. 拷贝到 .part
        val total = sizeOf(context, uri)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                java.io.FileOutputStream(part).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var written = 0L
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val pct = ((written * 100) / total).toInt().coerceIn(0, 99)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            } ?: throw Failure(context.getString(R.string.vb_import_unreadable))
        } catch (error: Failure) {
            part.delete()
            throw error
        } catch (error: Throwable) {
            part.delete()
            LogStore.error("vb", error)
            throw Failure(
                context.getString(R.string.vb_import_read_failed, error.javaClass.simpleName),
            )
        }

        // 3. 体积与格式校验（CORE 自己解析，不信任扩展名）
        if (part.length() < MIN_BYTES) {
            part.delete()
            throw Failure(context.getString(R.string.vb_import_too_small))
        }

        val characters: Int
        val modelId: java.util.UUID
        try {
            jp.hiroshiba.voicevoxcore.blocking.VoiceModelFile(part.absolutePath).use { model ->
                if (model.metas.isEmpty()) {
                    part.delete()
                    throw Failure(context.getString(R.string.vb_import_empty))
                }
                characters = model.metas.size
                modelId = model.id
            }
        } catch (error: Failure) {
            throw error
        } catch (error: Throwable) {
            part.delete()
            LogStore.error("vb", error)
            throw Failure(context.getString(R.string.vb_import_not_vvm))
        }

        // 4. 已经加载过同一个 id —— 引擎不支持热替换，先删掉刚拷的那份
        val engine = VoicevoxRuntime.peek()
        if (engine != null && engine.isModelLoaded(modelId)) {
            part.delete()
            throw Failure(context.getString(R.string.vb_import_duplicate))
        }

        // 5. 落位 + 热加载
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.delete()
            throw Failure(context.getString(R.string.vb_import_move_failed, name))
        }
        try {
            engine?.loadModel(target)
        } catch (error: Throwable) {
            // 加载失败就把文件撤掉，别留一个下次启动还会炸的东西
            target.delete()
            LogStore.error("vb", error)
            throw Failure(context.getString(R.string.vb_import_load_failed, error.message.orEmpty()))
        }
        onProgress(100)
        LogStore.add("vb", "imported $name ($characters characters)")
        return Imported(target, characters)
    }

    /** `DISPLAY_NAME`，其次 URI 末段；都可能为 null，由调用方兜底命名。 */
    private fun displayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
            ?: uri.lastPathSegment?.substringAfterLast('/')

    /** 进度用：provider 报的体积，拿不到就返回 0（进度条转为不确定态）。 */
    private fun sizeOf(context: Context, uri: Uri): Long =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
        }.getOrNull() ?: 0L
}
