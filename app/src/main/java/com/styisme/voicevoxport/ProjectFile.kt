package com.styisme.voicevoxport

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * `.vvmproj` —— 本项目自创的**完整工程格式**（VOICEVOX Mobile Project）。
 *
 * 为什么要自创：`.ustx` 与 `.vvproj` 都是别人家的格式，它们**装不下**这个 App 的表现力——
 * USTX 的 vibrato 是 OpenUtau 自己的语义、VVPROJ 根本没有力度曲线，两者都没有「音量逐帧倍率」。
 * 结果就是：调了半天颤音和强弱，一导出就全丢了，只剩一段没有表情的直音。
 *
 * 所以定第三种格式，专存「这个 App 能编出来的全部东西」，同时也是一份能进 git、能手改的 JSON：
 *
 * ```json
 * {
 *   "format": "voicevox-mobile-project",
 *   "version": 1,
 *   "generator": "VOICEVOX Mobile 0.28.0",
 *   "savedAt": "2026-12-06T22:50:00+08:00",
 *   "title": "Song", "tempo": 120.0, "tpq": 480, "activeTrack": 0,
 *   "tracks": [
 *     {
 *       "name": "Track 1", "kind": "sing", "singer": 0,
 *       "mute": false, "solo": false, "gainDb": 0.0, "pan": 0.0,
 *       "notes": [
 *         { "position": 0, "duration": 480, "tone": 60, "lyric": "ら",
 *           "vibrato": { "depth": 0.3, "rate": 5.5, "delay": 0.2 } }
 *       ],
 *       "pitch":  [ { "position": 0, "semitone": 0.0 } ],
 *       "volume": [ { "position": 0, "gain": 1.0 } ]
 *     },
 *     { "name": "Audio", "kind": "audio", "audio": { "file": "voice.wav", "path": "...", "seconds": 12.3, "offset": 960, "trim": 0, "length": 0, "peaks": [..] } }
 *   ],
 *   "links": { "ustx": { "name": "song.ustx", "uri": "content://..." } }
 * }
 * ```
 *
 * 三条设计约束：
 * 1. **未知字段一律忽略、缺失字段一律给默认值**——老版本打开新文件不能崩，新版本打开老文件要能读；
 * 2. **不写 `+` 延音之外的派生数据**：延音音符原样存 `lyric: "+"`，不预先合并（合并是渲染时的事）；
 * 3. **音频轨只存元数据**（文件名、时长、峰值、路径）。音频本体是解码缓存，换台机器本来就不存在，
 *    这里不做 base64 内嵌——那会让一个几百 KB 的工程变成几十 MB，还不能被 git diff。
 *
 * 版本 1 同时兼容 0.26～0.27 的**草稿**格式（`schema` + 紧凑数组），所以升级后旧草稿照常恢复。
 */
object ProjectFile {

    const val FORMAT = "voicevox-mobile-project"
    const val VERSION = 1
    const val EXTENSION = "vvmproj"

    /** 解析结果：工程本体 + 读的时候丢了什么（给界面报数用）。 */
    data class Loaded(
        val project: SongProject,
        /** 音频文件已不存在的音频轨数量（这些轨会被跳过）。 */
        val skippedAudio: Int,
        /** 老草稿的时间戳；新格式用自己的 savedAt。 */
        val savedAt: String,
    ) {
        val notes: Int get() = project.tracks.sumOf { if (it.isAudio) 0 else it.score.notes.size }
        val vibratoNotes: Int
            get() = project.tracks.sumOf { if (it.isAudio) 0 else it.score.notes.count { n -> n.vibratoDepth != 0.0 } }
        val volumePoints: Int get() = project.tracks.sumOf { if (it.isAudio) 0 else it.score.volumeEdit.size }
        val pitchPoints: Int get() = project.tracks.sumOf { if (it.isAudio) 0 else it.score.pitchEdit.size }
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    fun build(project: SongProject, generator: String): String {
        val tracks = JSONArray()
        project.tracks.forEach { track ->
            val json = JSONObject()
                .put("name", track.name)
                .put("kind", if (track.isAudio) "audio" else "sing")
                .put("mute", track.mute)
                .put("solo", track.solo)
                .put("gainDb", round(track.gainDb))
                .put("pan", round(track.pan))
            if (track.isAudio) {
                json.put(
                    "audio",
                    JSONObject()
                        .put("file", track.audioPath?.let { File(it).name } ?: "")
                        .put("path", track.audioPath ?: "")
                        .put("seconds", round(track.audioSeconds))
                        .put("offset", track.audioOffsetTicks)
                        .put("trim", track.audioTrimTicks)
                        .put("length", track.audioLengthTicks)
                        .put("peaks", peaksJson(track.peaks)),
                )
            } else {
                json.put("singer", track.singerStyleId)
                json.put("notes", notesJson(track.score))
                json.put("pitch", pointsJson(track.score.pitchEdit.map { it.position to it.semitone }, "semitone"))
                json.put("volume", pointsJson(track.score.volumeEdit.map { it.position to it.gain }, "gain"))
            }
            tracks.put(json)
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("generator", generator)
            .put("savedAt", now())
            .put("title", project.title)
            .put("tempo", round(project.tempo))
            .put("tpq", project.tpq)
            .put("activeTrack", project.activeIndex)
            .put("links", linksJson(project))
            .put("tracks", tracks)
            .toString(2)
    }

    /**
     * 绑定表：`.vvmproj` ↔ 写出去的 `.ustx` / `.vvproj`。
     * 只存名字与 URI，不存时间——文件改了没有靠 URI 直接写，不需要额外判断新旧。
     */
    private fun linksJson(project: SongProject): JSONObject {
        val json = JSONObject()
        project.links.forEach { (key, link) ->
            if (link.uri.isNotEmpty()) {
                json.put(key, JSONObject().put("name", link.name).put("uri", link.uri))
            }
        }
        return json
    }

    /** 音符：`vibrato` 只在真的颤的时候写，文件里一眼能看出哪些音有表情。 */
    private fun notesJson(score: SongScore): JSONArray {
        val array = JSONArray()
        score.notes.sortedBy { it.position }.forEach { note ->
            val json = JSONObject()
                .put("position", note.position)
                .put("duration", note.duration)
                .put("tone", note.tone)
                .put("lyric", note.lyric)
            if (note.vibratoDepth != 0.0) {
                json.put(
                    "vibrato",
                    JSONObject()
                        .put("depth", round(note.vibratoDepth))
                        .put("rate", round(note.vibratoRate))
                        .put("delay", round(note.vibratoDelay)),
                )
            }
            // 0.45.0：只有真的改过音素长度才写，老版本打开工程也不会被塞一堆 1.0
            if (note.hasPhonemeScale) {
                json.put(
                    "phoneme",
                    JSONObject()
                        .put("consonant", round(note.consonantScale))
                        .put("vowel", round(note.vowelScale)),
                )
            }
            array.put(json)
        }
        return array
    }

    private fun pointsJson(points: List<Pair<Int, Double>>, key: String): JSONArray {
        val array = JSONArray()
        points.sortedBy { it.first }.forEach { (position, value) ->
            array.put(JSONObject().put("position", position).put(key, round(value)))
        }
        return array
    }

    private fun peaksJson(peaks: FloatArray): JSONArray {
        val array = JSONArray()
        peaks.forEach { array.put(round(it.toDouble())) }
        return array
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    fun parse(raw: String): Loaded {
        val root = JSONObject(raw)
        val legacy = root.optString("format", "") != FORMAT
        if (legacy && !root.has("schema")) {
            // 既不是本工程的格式、也不是本 App 的草稿：别装作读懂了
            throw IllegalArgumentException("not a $FORMAT file")
        }
        val title = root.optString("title", "Song")
        val tempo = root.optDouble("tempo", 120.0).takeIf { it.isFinite() }?.coerceIn(20.0, 400.0) ?: 120.0
        val tpq = root.optInt("tpq", 480).takeIf { it > 0 } ?: 480
        val project = SongProject(title = title, tempo = tempo, tpq = tpq)

        var skippedAudio = 0
        val tracks = root.optJSONArray("tracks") ?: JSONArray()
        for (i in 0 until tracks.length()) {
            val json = tracks.optJSONObject(i) ?: continue
            val audio = json.optJSONObject("audio")
            if (audio != null) {
                val path = audio.optString("path", "")
                // 缓存文件可能被系统清掉、也可能来自另一台机器：找不到就跳过这条轨，
                // 而不是让整份工程打不开（歌唱轨还在，别一起陪葬）
                if (path.isEmpty() || !File(path).isFile) {
                    skippedAudio++
                    continue
                }
                val peaks = audio.optJSONArray("peaks")
                project.tracks.add(
                    SongTrack(
                        name = json.optString("name", "Audio"),
                        score = SongScore(tempo = tempo, tpq = tpq),
                        mute = json.optBoolean("mute", false),
                        solo = json.optBoolean("solo", false),
                        gainDb = json.optDouble("gainDb", 0.0).coerceIn(-60.0, 12.0),
                        pan = json.optDouble("pan", 0.0).coerceIn(-100.0, 100.0),
                        audioPath = path,
                        audioSeconds = audio.optDouble("seconds", 0.0),
                        audioOffsetTicks = audio.optInt("offset", 0).coerceAtLeast(0),
                        audioTrimTicks = audio.optInt("trim", 0).coerceAtLeast(0),
                        audioLengthTicks = audio.optInt("length", 0).coerceAtLeast(0),
                        peaks = FloatArray(peaks?.length() ?: 0) { peaks!!.optDouble(it, 0.0).toFloat() },
                    ),
                )
                continue
            }

            val score = SongScore(tempo = tempo, tpq = tpq)
            readNotes(json.optJSONArray("notes"), score)
            readPoints(json.optJSONArray("pitch")) { at, value ->
                score.pitchEdit.add(PitchPoint(at, value))
            }
            readPoints(json.optJSONArray("volume")) { at, value ->
                // 老草稿的力度单位是「倍率」，默认 1.0；缺字段时别把音压成 0
                score.volumeEdit.add(VolumePoint(at, if (value.isFinite()) value.coerceIn(0.0, 4.0) else 1.0))
            }
            project.tracks.add(
                SongTrack(
                    name = json.optString("name", "Track"),
                    score = score,
                    singerStyleId = json.optInt("singer", 0),
                    mute = json.optBoolean("mute", false),
                    solo = json.optBoolean("solo", false),
                    gainDb = json.optDouble("gainDb", 0.0).coerceIn(-60.0, 12.0),
                    pan = json.optDouble("pan", 0.0).coerceIn(-100.0, 100.0),
                ),
            )
        }
        project.activeIndex = root.optInt("activeTrack", root.optInt("active", 0))
            .coerceIn(0, (project.tracks.size - 1).coerceAtLeast(0))
        readLinks(root.optJSONObject("links"), project)
        return Loaded(project, skippedAudio, root.optString("savedAt", "?"))
    }

    /**
     * 音符两种写法都认：
     * - 本格式（对象）：`{position, duration, tone, lyric, vibrato:{depth,rate,delay}}`
     * - 0.26/0.27 草稿（紧凑数组）：`[position, duration, tone, lyric, depth, rate, delay]`
     */
    private fun readNotes(array: JSONArray?, score: SongScore) {
        if (array == null) return
        for (n in 0 until array.length()) {
            val item = array.opt(n)
            val note = when (item) {
                is JSONObject -> SongNote(
                    position = item.optInt("position", 0),
                    duration = item.optInt("duration", 0),
                    tone = item.optInt("tone", 60),
                    lyric = item.optString("lyric", "ら"),
                    vibratoDepth = item.optJSONObject("vibrato")?.let { v -> v.optDouble("depth", 0.0) } ?: 0.0,
                    vibratoRate = item.optJSONObject("vibrato")?.let { v -> v.optDouble("rate", 5.5) } ?: 5.5,
                    vibratoDelay = item.optJSONObject("vibrato")?.let { v -> v.optDouble("delay", 0.2) } ?: 0.2,
                    consonantScale = item.optJSONObject("phoneme")?.let { v -> v.optDouble("consonant", 1.0) } ?: 1.0,
                    vowelScale = item.optJSONObject("phoneme")?.let { v -> v.optDouble("vowel", 1.0) } ?: 1.0,
                )
                is JSONArray -> SongNote(
                    position = item.optInt(0, 0),
                    duration = item.optInt(1, 0),
                    tone = item.optInt(2, 60),
                    lyric = item.optString(3, "ら"),
                    vibratoDepth = item.optDouble(4, 0.0),
                    vibratoRate = item.optDouble(5, 5.5),
                    vibratoDelay = item.optDouble(6, 0.2),
                )
                else -> continue
            }
            // 0 长度音符引擎会拒唱，读进来直接丢掉比让它把整首搞崩强
            if (note.duration > 0) score.notes.add(note)
        }
        score.notes.sortBy { it.position }
    }

    /** 绑定表：只认 `ustx` / `vvproj` 两个键，别的键（未来格式）忽略。 */
    private fun readLinks(array: JSONObject?, project: SongProject) {
        if (array == null) return
        listOf("ustx", "vvproj").forEach { key ->
            val item = array.optJSONObject(key) ?: return@forEach
            val uri = item.optString("uri", "")
            if (uri.isNotEmpty()) {
                project.links[key] = ProjectLink(item.optString("name", key), uri)
            }
        }
    }

    /** 曲线点：本格式 `{position, value}`，草稿 `[position, value]`。 */
    private fun readPoints(array: JSONArray?, add: (Int, Double) -> Unit) {
        if (array == null) return
        for (n in 0 until array.length()) {
            val item = array.opt(n)
            when (item) {
                // 本格式两个曲线的值键不同（semitone / gain），这里按「除 position 外的第一个数」取，
                // 手改文件时就算键写错了也还能读出来
                is JSONObject -> {
                    val value = when {
                        item.has("semitone") -> item.optDouble("semitone", 0.0)
                        item.has("gain") -> item.optDouble("gain", 1.0)
                        else -> item.optDouble("value", 0.0)
                    }
                    add(item.optInt("position", 0), value)
                }
                is JSONArray -> add(item.optInt(0, 0), item.optDouble(1, 0.0))
                else -> continue
            }
        }
    }

    // ------------------------------------------------------------------

    private fun round(value: Double): Double =
        if (!value.isFinite()) 0.0 else Math.round(value * 1000.0) / 1000.0

    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())
}
