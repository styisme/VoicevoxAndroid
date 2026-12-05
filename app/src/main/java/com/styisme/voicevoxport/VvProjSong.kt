package com.styisme.voicevoxport

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * `.vvproj`（VOICEVOX 编辑器工程）里的 **song** 段读写（0.16.0 支持多轨）。
 *
 * 与官方 schema 对齐（`src/infrastructures/projectFile/schema.ts` + `src/domain/project/schema.ts`）：
 * ```
 * song: { tpqn, tempos[{position,bpm}], timeSignatures[{measureNumber,beats,beatType}],
 *         tracks{ id: { name, singer{engineId,styleId}, singingTeacher{styleId},
 *                       keyRangeAdjustment, volumeRangeAdjustment,
 *                       notes[{ id, position, duration, noteNumber, lyric }],
 *                       pitchEditData[], volumeEditData[], phonemeTimingEditData{},
 *                       solo, mute, gain, pan } },
 *         trackOrder[ id ] }
 * ```
 * 音符字段是 `noteNumber`（不是 `tone`），歌词可为 null。
 * `pitchEditData` 是**逐帧绝对 Hz**，无数据填负数哨兵（这里用 -1）。
 *
 * VOICEVOX 编辑器没有音频轨，所以音频轨不写进 vvproj。
 */
object VvProjSong {

    data class Result(val project: SongProject, val skipped: Int)

    @Throws(Exception::class)
    fun parse(raw: String): Result {
        val root = JSONObject(raw)
        val song = root.optJSONObject("song") ?: throw IllegalArgumentException("song section is missing")

        val tpq = song.optInt("tpqn", 480).takeIf { it > 0 } ?: 480
        val tempos = song.optJSONArray("tempos")
        val tempo = if (tempos != null && tempos.length() > 0) {
            tempos.optJSONObject(0)?.optDouble("bpm", 120.0) ?: 120.0
        } else 120.0

        val tracksJson = song.optJSONObject("tracks")
        val order = song.optJSONArray("trackOrder")
        val trackIds = mutableListOf<String>()
        order?.let {
            for (i in 0 until it.length()) it.optString(i).takeIf { id -> id.isNotEmpty() }?.let(trackIds::add)
        }
        if (trackIds.isEmpty() && tracksJson != null) {
            val iterator = tracksJson.keys()
            while (iterator.hasNext()) trackIds.add(iterator.next())
        }

        val project = SongProject(tempo = tempo, tpq = tpq)
        var skipped = 0
        for (id in trackIds) {
            val trackJson = tracksJson?.optJSONObject(id) ?: continue
            val notes = mutableListOf<SongNote>()
            val array = trackJson.optJSONArray("notes") ?: continue
            for (i in 0 until array.length()) {
                val note = array.optJSONObject(i) ?: continue
                val position = note.optInt("position", -1)
                val duration = note.optInt("duration", 0)
                if (position < 0 || duration <= 0) {
                    skipped++
                    continue
                }
                val tone = note.optInt("noteNumber", note.optInt("tone", 60))
                val lyric = if (note.isNull("lyric")) "" else note.optString("lyric", "")
                notes.add(SongNote(position, duration, tone, lyric))
            }
            if (notes.isEmpty()) continue
            notes.sortBy { it.position }

            val styleId = trackJson.optJSONObject("singer")?.optInt("styleId", -1) ?: -1
            val score = SongScore(tempo = tempo, tpq = tpq, notes = notes)
            importPitch(score, trackJson.optJSONArray("pitchEditData"))
            project.tracks.add(
                SongTrack(
                    name = trackJson.optString("name", "Track ${project.tracks.size + 1}"),
                    score = score,
                    singerStyleId = styleId.takeIf { it >= 0 } ?: 0,
                    mute = trackJson.optBoolean("mute", false),
                    solo = trackJson.optBoolean("solo", false),
                    gainDb = trackJson.optDouble("gain", 0.0),
                    pan = trackJson.optDouble("pan", 0.0).coerceIn(-100.0, 100.0),
                )
            )
        }
        if (project.tracks.isEmpty()) throw IllegalArgumentException("no note found in .vvproj song")
        project.activeIndex = 0
        return Result(project, skipped)
    }

    /**
     * 官方 schema 的 `pitchEditData` 是**逐帧的绝对 Hz**，无数据处填哨兵。
     * 我们从「相对音符的半音偏移」换算：`440 * 2^((n-69)/12) * 2^(off/12)`。
     */
    private fun exportPitch(score: SongScore): JSONArray {
        val array = JSONArray()
        if (score.pitchEdit.isEmpty()) return array
        val frames = score.framesOf(score.endTick)
        val sorted = score.notes.sortedBy { it.position }
        var cursor = 0
        for (frame in 0 until frames) {
            val tick = score.tickOfSeconds(frame * SongScore.SECONDS_PER_FRAME).toInt()
            while (cursor < sorted.size - 1 && tick >= sorted[cursor].position + sorted[cursor].duration) cursor++
            val note = sorted.getOrNull(cursor)
            if (note == null || tick < note.position || tick >= note.position + note.duration) {
                array.put(-1.0)
            } else {
                val hz = midiFreq(note.tone) * Math.pow(2.0, score.semitoneAt(tick) / 12.0)
                array.put(hz)
            }
        }
        return array
    }

    /** 把逐帧 Hz 反算回「相对音符的半音偏移」，按 1/16 拍合并，避免几十万个点。 */
    private fun importPitch(score: SongScore, array: JSONArray?) {
        if (array == null || array.length() == 0) return
        val step = (score.tpq / 16).coerceAtLeast(1)
        val buckets = LinkedHashMap<Int, Double>()
        val frames = minOf(array.length(), score.framesOf(score.endTick))
        val sorted = score.notes.sortedBy { it.position }
        var cursor = 0
        for (frame in 0 until frames) {
            val hz = array.optDouble(frame, -1.0)
            if (hz <= 0.0) continue
            val tick = score.tickOfSeconds(frame * SongScore.SECONDS_PER_FRAME).toInt()
            while (cursor < sorted.size - 1 && tick >= sorted[cursor].position + sorted[cursor].duration) cursor++
            val note = sorted.getOrNull(cursor) ?: continue
            if (tick < note.position || tick >= note.position + note.duration) continue
            val semitone = 12.0 * Math.log(hz / midiFreq(note.tone)) / Math.log(2.0)
            if (semitone < -12.0 || semitone > 12.0) continue
            buckets[(tick / step) * step] = semitone
        }
        score.pitchEdit.clear()
        buckets.forEach { (position, semitone) -> score.pitchEdit.add(PitchPoint(position, semitone)) }
        score.pitchEdit.sortBy { it.position }
    }

    private fun midiFreq(tone: Int): Double = 440.0 * Math.pow(2.0, (tone - 69) / 12.0)

    /** 导出 song 段：每条歌唱轨一个 track 对象，混音参数按 schema 的 gain / pan / mute / solo 写。 */
    fun buildSongSection(project: SongProject): JSONObject {
        val tracksJson = JSONObject()
        val order = JSONArray()
        project.tracks.forEach { track ->
            if (track.isAudio) return@forEach
            val trackId = UUID.randomUUID().toString()
            val notes = JSONArray()
            track.score.notes.sortedBy { it.position }.forEach { note ->
                notes.put(
                    JSONObject()
                        .put("id", UUID.randomUUID().toString())
                        .put("position", note.position)
                        .put("duration", note.duration)
                        .put("noteNumber", note.tone)
                        .put("lyric", if (note.lyric.isEmpty()) JSONObject.NULL else Kana.toKana(note.lyric))
                )
            }
            val styleId = track.singerStyleId.takeIf { it > 0 } ?: 6000
            val json = JSONObject()
                .put("name", track.name)
                .put("singer", JSONObject().put("engineId", "").put("styleId", styleId))
                .put("singingTeacher", JSONObject().put("styleId", 6000))
                .put("keyRangeAdjustment", 0)
                .put("volumeRangeAdjustment", 0)
                .put("notes", notes)
                .put("pitchEditData", exportPitch(track.score))
                .put("volumeEditData", JSONArray())
                .put("phonemeTimingEditData", JSONObject())
                .put("solo", track.solo)
                .put("mute", track.mute)
                .put("gain", track.gainDb)
                .put("pan", track.pan)
            tracksJson.put(trackId, json)
            order.put(trackId)
        }
        return JSONObject()
            .put("tpqn", project.tpq)
            .put("tempos", JSONArray().put(JSONObject().put("position", 0).put("bpm", project.tempo)))
            .put(
                "timeSignatures",
                JSONArray().put(JSONObject().put("measureNumber", 1).put("beats", 4).put("beatType", 4))
            )
            .put("tracks", tracksJson)
            .put("trackOrder", order)
    }

    /** 只有歌、没有朗读时的完整工程文件。 */
    fun buildProject(project: SongProject, appVersion: String = "0.25.2"): String =
        JSONObject()
            .put("appVersion", appVersion)
            .put(
                "talk",
                JSONObject()
                    .put("audioKeys", JSONArray())
                    .put("audioItems", JSONObject())
            )
            .put("song", buildSongSection(project))
            .toString(2)
}
