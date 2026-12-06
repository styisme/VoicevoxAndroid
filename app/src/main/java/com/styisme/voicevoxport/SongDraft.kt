package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    private fun build(project: SongProject, context: Context): String {
        val tracks = JSONArray()
        project.tracks.forEach { track ->
            val notes = JSONArray()
            track.score.notes.sortedBy { it.position }.forEach { note ->
                notes.put(
                    JSONArray()
                        .put(note.position)
                        .put(note.duration)
                        .put(note.tone)
                        .put(note.lyric)
                        // 0.26.0：颤音跟着音符一起存，否则重启草稿会「白调」
                        .put(round(note.vibratoDepth))
                        .put(round(note.vibratoRate))
                        .put(round(note.vibratoDelay))
                )
            }
            val pitch = JSONArray()
            track.score.pitchEdit.sortedBy { it.position }.forEach { point ->
                pitch.put(JSONArray().put(point.position).put(round(point.semitone)))
            }
            val volume = JSONArray()
            track.score.volumeEdit.sortedBy { it.position }.forEach { point ->
                volume.put(JSONArray().put(point.position).put(round(point.gain)))
            }
            val json = JSONObject()
                .put("name", track.name)
                .put("singer", track.singerStyleId)
                .put("mute", track.mute)
                .put("solo", track.solo)
                .put("gain", round(track.gainDb))
                .put("pan", round(track.pan))
                .put("notes", notes)
                .put("pitch", pitch)
                .put("volume", volume)
            if (track.isAudio) {
                val peaks = JSONArray()
                track.peaks.forEach { peaks.put(round(it.toDouble())) }
                json.put(
                    "audio",
                    JSONObject()
                        .put("path", track.audioPath)
                        .put("seconds", round(track.audioSeconds))
                        .put("peaks", peaks),
                )
            }
            tracks.put(json)
        }
        return JSONObject()
            .put("schema", SCHEMA)
            .put("savedAt", now())
            .put("version", versionName(context))
            .put("title", project.title)
            .put("tempo", round(project.tempo))
            .put("tpq", project.tpq)
            .put("active", project.activeIndex)
            .put("tracks", tracks)
            .toString()
    }

    private fun parse(raw: String): Loaded {
        val root = JSONObject(raw)
        val savedAt = root.optString("savedAt", "?")
        val project = SongProject(
            title = root.optString("title", "Song"),
            tempo = root.optDouble("tempo", 120.0).coerceIn(20.0, 400.0),
            tpq = root.optInt("tpq", 480).takeIf { it > 0 } ?: 480,
        )
        var skipped = 0
        val tracks = root.optJSONArray("tracks") ?: JSONArray()
        for (i in 0 until tracks.length()) {
            val json = tracks.optJSONObject(i) ?: continue
            val score = SongScore(tempo = project.tempo, tpq = project.tpq)
            json.optJSONArray("notes")?.let { array ->
                for (n in 0 until array.length()) {
                    val note = array.optJSONArray(n) ?: continue
                    score.notes.add(
                        SongNote(
                            position = note.optInt(0, 0),
                            duration = note.optInt(1, 0),
                            tone = note.optInt(2, 60),
                            lyric = note.optString(3, "ら"),
                            // 老草稿没有这三项：默认 0 = 不颤
                            vibratoDepth = note.optDouble(4, 0.0),
                            vibratoRate = note.optDouble(5, 5.5),
                            vibratoDelay = note.optDouble(6, 0.2),
                        )
                    )
                }
            }
            json.optJSONArray("pitch")?.let { array ->
                for (n in 0 until array.length()) {
                    val point = array.optJSONArray(n) ?: continue
                    score.pitchEdit.add(PitchPoint(point.optInt(0, 0), point.optDouble(1, 0.0)))
                }
            }
            json.optJSONArray("volume")?.let { array ->
                for (n in 0 until array.length()) {
                    val point = array.optJSONArray(n) ?: continue
                    score.volumeEdit.add(VolumePoint(point.optInt(0, 0), point.optDouble(1, 1.0)))
                }
            }
            val audio = json.optJSONObject("audio")
            var audioPath: String? = null
            var audioSeconds = 0.0
            var peaks = FloatArray(0)
            if (audio != null) {
                val path = audio.optString("path", "")
                // 缓存文件可能被系统清掉：找不到就跳过这条轨，而不是让整份草稿不可用
                if (path.isNotEmpty() && File(path).isFile) {
                    audioPath = path
                    audioSeconds = audio.optDouble("seconds", 0.0)
                    val array = audio.optJSONArray("peaks")
                    peaks = FloatArray(array?.length() ?: 0) { array!!.optDouble(it, 0.0).toFloat() }
                } else {
                    skipped++
                }
            }
            project.tracks.add(
                SongTrack(
                    name = json.optString("name", "Track"),
                    score = score,
                    singerStyleId = json.optInt("singer", 0),
                    mute = json.optBoolean("mute", false),
                    solo = json.optBoolean("solo", false),
                    gainDb = json.optDouble("gain", 0.0).coerceIn(-60.0, 12.0),
                    pan = json.optDouble("pan", 0.0).coerceIn(-100.0, 100.0),
                    audioPath = audioPath,
                    audioSeconds = audioSeconds,
                    peaks = peaks,
                )
            )
        }
        project.activeIndex = root.optInt("active", 0).coerceIn(0, (project.tracks.size - 1).coerceAtLeast(0))
        return Loaded(project, savedAt, skipped)
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun round(value: Double) = Math.round(value * 1000.0) / 1000.0

    private fun now() = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")
}
