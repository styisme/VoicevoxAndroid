package com.styisme.voicevoxport

import android.content.Context
import java.io.File

/**
 * 工程草稿（自动保存）。
 *
 * 为什么需要：唱歌页的工程**只存在内存里**。进程一被杀（低内存回收、MuMu 之类模拟器切后台、
 * 原生层 abort），辛苦编的几百个音符全没了；SAF 保存对话框弹出时 Activity 也可能被重建，
 * 回来一看工程被重置成示例旋律——表现就是“保存到一半软件自己重启了”。
 *
 * 这里每 1.5 秒（失焦/退到后台时立刻）把工程落到 `filesDir/drafts/song.json`，
 * 下次进唱歌页直接恢复。**不能**复用 `.vvproj` 序列化：`VvProjSong.buildSongSection`
 * 按 VVPROJ 规范只写歌唱轨，音频轨会被丢掉，而草稿必须原样恢复音频轨。
 * 序列化本身交给 [ProjectFile]（`.vvmproj` 同一个实现）：草稿和工程文件必须是同一种数据，
 * 否则「草稿能恢复、导出却丢表情」这类问题迟早再来一次。
 *
 * 写入用 tmp + rename：写到一半被杀不会留下半截 JSON。
 */
object SongDraft {

    private const val DIR = "drafts"
    private const val FILE = "song.json"
    private const val SCHEMA = 1

    data class Loaded(val project: SongProject, val savedAt: String, val skippedAudio: Int)

    /** 保存失败不抛给界面：草稿是兜底手段，失败只记日志。 */
    fun save(context: Context, project: SongProject): Boolean = runCatching {
        val dir = dir(context)
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(build(project, context))
        val target = File(dir, FILE)
        if (target.exists() && !target.delete()) throw IllegalStateException("cannot replace ${target.name}")
        if (!tmp.renameTo(target)) throw IllegalStateException("cannot rename ${tmp.name}")
        true
    }.getOrElse { error ->
        LogStore.error("draft", error)
        false
    }

    fun load(context: Context): Loaded? = runCatching {
        val file = File(dir(context), FILE)
        if (!file.isFile) return null
        parse(file.readText())
    }.getOrElse { error ->
        LogStore.error("draft", error)
        null
    }

    fun exists(context: Context): Boolean = File(dir(context), FILE).isFile

    fun clear(context: Context) {
        runCatching { File(dir(context), FILE).delete() }
    }

    // ------------------------------------------------------------------

    /**
     * 草稿就是「本 App 的工程格式」+ 一个固定落点：序列化统一交给 [ProjectFile]，
     * 别再维护第二份 JSON 逻辑（0.26 就吃过一次亏：草稿存了颤音、导出格式没存，两边字段慢慢对不上）。
     */
    private fun build(project: SongProject, context: Context): String =
        ProjectFile.build(project, "VOICEVOX Mobile ${versionName(context)}")

    private fun parse(raw: String): Loaded {
        val loaded = ProjectFile.parse(raw)
        return Loaded(loaded.project, loaded.savedAt, loaded.skippedAudio)
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")
}
