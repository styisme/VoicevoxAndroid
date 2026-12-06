package com.styisme.voicevoxport

/**
 * `.ustx`（OpenUtau 工程）的读写，0.16.0 起支持多轨。
 *
 * USTX 是 YAML，但本工程不想为了它引一整套 YAML 库，所以这里只按 USTX 的实际结构做
 * **行级解析**：只认 `tempos` / `tracks` / `voiceParts` 三段，其余字段（表达式、渲染器、混音 FX）
 * 读到就跳过。写出去的是**最小可加载**工程：缺的字段走 OpenUtau 自己的默认值
 * （`tracks[].singer` 为空时它走 `USinger.CreateMissing()`，不会报错）。
 *
 * 注意：音频轨（`waveParts`）要求音频文件在工程文件旁边，SAF 导出的工程给不了这个前提，所以不写。
 */
object UstxFile {

    data class Result(val project: SongProject, val skipped: Int)

    private class Part(var trackNo: Int) {
        var name: String = ""
        var position: Int = 0
        val notes: MutableList<SongNote> = mutableListOf()
        /** 调音点（绝对 tick），来自音符里的 `pitch.data`。 */
        val pitch: MutableList<PitchPoint> = mutableListOf()
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /**
     * USTX 的键名有两套写法，必须都认。
     *
     * - OpenUtau **实际写盘**的是 snake_case：`voice_parts` / `track_name` / `track_no` / `snap_first`；
     * - 而 C# 侧属性名是 CamelCase/PascalCase：`voiceParts` / `TrackName` / `trackNo` / `snapFirst`。
     *
     * 0.22.0 及以前的本文件只认后者（当时连测试样本和导出都用后者写），于是**真正的 OpenUtau 工程
     * 一个 part 都匹配不上**，直接抛 `no note found in .ustx`——0.22.1 修的就是这个。
     * 这里统一去掉 `_`/空格再转小写，两套写法落到同一条分支。
     */
    private fun normKey(text: String): String =
        text.trim().removePrefix("-").trim().lowercase().replace("_", "").replace(" ", "")

    /** `notes:` / `pitch:` / `data:` 这类「键 + 冒号」的行，兼容两套写法。 */
    private fun isKeyLine(body: String, name: String): Boolean =
        body.endsWith(":") && normKey(body.removeSuffix(":")) == name

    fun parse(raw: String): Result {
        val lines = raw.split('\n')
        var tempo = 120.0
        var tpq = 480
        var skipped = 0

        val trackNames = mutableListOf<String>()
        val trackMutes = mutableListOf<Boolean>()
        val trackSolos = mutableListOf<Boolean>()
        val trackVolumes = mutableListOf<Double>()
        val trackPans = mutableListOf<Double>()

        val parts = mutableListOf<Part>()
        var section = ""
        var inNotes = false
        var inPitch = false
        var inPitchData = false
        /** `data:` 那一行的缩进；pitch 点必须比它更深，才不会把音符里别的嵌套列表当成调音点。 */
        var dataIndent = -1
        /** 音符行 `- position:` 的缩进；用来区分「新音符」和「新 part」。 */
        var noteIndent = -1
        /** part 行 / track 行的缩进；列表项内部还有嵌套列表（`voice_color_names: - ""`），不能误判成新对象。 */
        var partIndent = -1
        var trackIndent = -1
        var part: Part? = null
        var note: SongNote? = null
        var trackIndex = -1

        fun flushNote() {
            note?.let { current ->
                if (current.duration > 0 && (current.lyric.isNotEmpty() || current.tone in 0..127)) {
                    part?.notes?.add(current)
                } else {
                    skipped++
                }
            }
            note = null
        }

        for (line in lines) {
            val text = line.trimEnd()
            if (text.isBlank() || text.trimStart().startsWith("#")) continue
            val indent = text.length - text.trimStart().length
            val body = text.trimStart()

            if (indent == 0 && body.endsWith(":")) {
                flushNote()
                section = normKey(body.removeSuffix(":"))
                inNotes = false
                inPitch = false
                inPitchData = false
                continue
            }
            // 顶层标量。必须先排除以 `-` 开头的行：OpenUtau 写出的 `tracks` / `voice_parts`
            // 列表项是**顶格**的（indent 0），早先这里把它们当标量 `- duration: xxx` 吞掉，
            // 于是 part 和 track 一个都建不出来——这是 0.22.0 导入真工程失败的第二个坑。
            if (indent == 0 && !body.startsWith("-") && body.contains(":")) {
                val scalar = normKey(body.substringBefore(":"))
                val value = body.substringAfter(":").trim()
                when (scalar) {
                    "resolution", "tpqn" -> value.toIntOrNull()?.let { tpq = it }
                    // `wave_parts: []` 顶格但值不为空，也切段落，免得后面的音频轨被当成声部解析
                    "waveparts" -> section = "waveparts"
                }
                continue
            }

            when (section) {
                "tempos" -> {
                    if (body.contains("bpm")) {
                        tempo = body.substringAfter("bpm").removePrefix(":").trim().toDoubleOrNull() ?: tempo
                    }
                }
                "tracks" -> {
                    if (body.startsWith("-") && (trackIndent < 0 || indent == trackIndent)) {
                        if (trackIndent < 0) trackIndent = indent
                        trackIndex++
                        trackNames.add("")
                        trackMutes.add(false)
                        trackSolos.add(false)
                        trackVolumes.add(0.0)
                        trackPans.add(0.0)
                        // 列表项也可能自带字段：`- singer: xxx`；`- track_name:` 这种行首字段同样要接
                        val rest = body.removePrefix("-").trim()
                        if (rest.contains(":")) {
                            val inlineKey = normKey(rest.substringBefore(":"))
                            val inlineValue = rest.substringAfter(":", "").trim().trim('"')
                            if (inlineKey == "trackname") trackNames[trackIndex] = inlineValue
                        }
                    } else if (trackIndex >= 0) {
                        val name = normKey(body.substringBefore(":"))
                        val value = body.substringAfter(":", "").trim().trim('"')
                        // snake_case（track_name / mute / solo / volume / pan）与 PascalCase 共用一套判断
                        when (name) {
                            "trackname" -> trackNames[trackIndex] = value
                            "mute" -> trackMutes[trackIndex] = value.equals("true", true)
                            "solo" -> trackSolos[trackIndex] = value.equals("true", true)
                            "volume" -> value.toDoubleOrNull()?.let { trackVolumes[trackIndex] = it }
                            "pan" -> value.toDoubleOrNull()?.let { trackPans[trackIndex] = it }
                        }
                    }
                }
                "voiceparts" -> {
                    // 结构：voiceParts[] → { position / duration / trackNo / name / notes: [ - position ... ] }
                    // 音符行与 part 行都以 `-` 开头，只能靠缩进区分：
                    //   OpenUtau 原版 part 顶格（0 格）、音符 2 格、pitch.data 点 6 格；
                    //   本工程旧导出 part 2 格、音符 6 格、调音点 12 格。
                    // 早先只看「以 - 开头」，结果第一个音符的 pitch.data 之后，**后面所有音符的
                    // `- position` 都被当成调音点吞掉**，整首只剩一个音符（0.20.2 修过一轮）。
                    // 0.22.1 起音符判定改成「缩进与首个音符相同」，pitch 块里的
                    // `- {index: 0, abbr: mod}` / phoneme_overrides 里的 `-` 行才不会冒充新音符。
                    val isPitchPoint = inPitchData && body.startsWith("-") &&
                        indent >= dataIndent.coerceAtLeast(0) && indent > noteIndent.coerceAtLeast(0)
                    when {
                        isKeyLine(body, "notes") -> {
                            inNotes = true
                            inPitch = false
                            inPitchData = false
                        }
                        isPitchPoint -> {
                            // - {x: 12.0, y: -3.0, shape: io}：x 是相对音符起点的毫秒，y 是 0.1 半音
                            val owner = note
                            val bucket = part?.pitch
                            if (owner != null && bucket != null) {
                                val pair = parsePitchPoint(body.removePrefix("-").trim())
                                if (pair != null) {
                                    val msPerTick = 60000.0 / tempo / tpq.coerceAtLeast(1)
                                    val tick = owner.position + Math.round(pair.first / msPerTick).toInt()
                                    bucket.add(PitchPoint(tick, pair.second / 10.0))
                                }
                            }
                            continue
                        }
                        isKeyLine(body, "pitch") -> {
                            inPitch = true
                            continue
                        }
                        (inPitch || inPitchData) && isKeyLine(body, "data") -> {
                            inPitchData = true
                            dataIndent = indent
                            continue
                        }
                        body.startsWith("-") -> {
                            val isNote = inNotes && (noteIndent < 0 || indent == noteIndent)
                            if (isNote) {
                                if (noteIndent < 0) noteIndent = indent
                                flushNote()
                                // 新音符开始，上一个音符的 pitch 块到此为止
                                inPitch = false
                                inPitchData = false
                                dataIndent = -1
                                val value = SongNote(part?.position ?: 0, 0, 60, "")
                                note = value
                                applyField(value, body.removePrefix("-").trim())
                            } else if (partIndent < 0 || indent == partIndent) {
                                if (partIndent < 0) partIndent = indent
                                flushNote()
                                val created = Part(trackNo = 0)
                                part = created
                                parts.add(created)
                                inNotes = false
                                inPitch = false
                                inPitchData = false
                                dataIndent = -1
                                noteIndent = -1
                                // 顶格的 part 行：`- duration: 181440` / `- position: 0`
                                val rest = body.removePrefix("-").trim()
                                when (normKey(rest.substringBefore(":"))) {
                                    "position" -> created.position = rest.substringAfter(":").trim().toIntOrNull() ?: 0
                                    "trackno" -> created.trackNo = rest.substringAfter(":").trim().toIntOrNull() ?: 0
                                    "name" -> created.name = rest.substringAfter(":").trim().trim('"')
                                }
                            }
                            // 剩下的是「以 `-` 开头的嵌套列表项」——音符里的
                            // `phoneme_expressions: [- {index: 0, abbr: mod, value: 0}]` 就是这种。
                            // 它既不是音符也不是声部，缩进比音符深，落到这里直接忽略；
                            // 早先会被当成新 part，把后面的音符全部改挂到错误的轨道上。
                        }
                        inNotes -> note?.let { applyField(it, body) }
                        else -> {
                            val name = normKey(body.substringBefore(":"))
                            val value = body.substringAfter(":", "").trim().trim('"')
                            when (name) {
                                "position" -> part?.let { it.position = value.toIntOrNull() ?: 0 }
                                "trackno" -> part?.let { it.trackNo = value.toIntOrNull() ?: 0 }
                                "name" -> part?.let { it.name = value }
                            }
                        }
                    }
                }
            }
        }
        flushNote()

        if (parts.all { it.notes.isEmpty() }) throw IllegalArgumentException("no note found in .ustx")

        val project = SongProject(tempo = tempo, tpq = tpq.coerceAtLeast(1))
        val byTrack = parts.groupBy { it.trackNo }
        val maxTrack = maxOf(byTrack.keys.maxOrNull() ?: 0, trackNames.size - 1)
        for (index in 0..maxTrack) {
            val group = byTrack[index].orEmpty()
            val notes = mutableListOf<SongNote>()
            group.forEach { p -> notes.addAll(p.notes) }
            notes.sortBy { it.position }
            val pitch = mutableListOf<PitchPoint>()
            group.forEach { pitch.addAll(it.pitch) }
            pitch.sortBy { it.position }
            val track = SongTrack(
                name = trackNames.getOrNull(index)?.takeIf { it.isNotEmpty() }
                    ?: group.firstOrNull()?.name?.takeIf { it.isNotEmpty() }
                    ?: "Track ${index + 1}",
                score = SongScore(tempo = tempo, tpq = tpq.coerceAtLeast(1), notes = notes).also {
                    it.pitchEdit.addAll(pitch)
                },
                mute = trackMutes.getOrNull(index) ?: false,
                solo = trackSolos.getOrNull(index) ?: false,
                gainDb = trackVolumes.getOrNull(index) ?: 0.0,
                pan = (trackPans.getOrNull(index) ?: 0.0).coerceIn(-100.0, 100.0),
            )
            project.tracks.add(track)
        }
        if (project.tracks.isEmpty()) throw IllegalArgumentException("no track found in .ustx")
        project.activeIndex = 0
        return Result(project, skipped)
    }

    /** 解析 `.ustx` 的 `{x: 12.0, y: -3.0}` 行 → (毫秒, 0.1 半音)。 */
    private fun parsePitchPoint(text: String): Pair<Double, Double>? {
        val body = text.removePrefix("{").removeSuffix("}").trim()
        var x: Double? = null
        var y: Double? = null
        body.split(',').forEach { pair ->
            val key = pair.substringBefore(":").trim()
            val value = pair.substringAfter(":", "").trim().toDoubleOrNull()
            if (value != null) {
                when (key) {
                    "x" -> x = value
                    "y" -> y = value
                }
            }
        }
        val px = x ?: return null
        return px to (y ?: 0.0)
    }

    private fun applyField(note: SongNote, body: String) {
        val key = body.substringBefore(":").trim()
        val value = body.substringAfter(":", "").trim().trim('"', '\'')
        when (key) {
            "position" -> value.toIntOrNull()?.let { note.position += it }
            "duration" -> value.toIntOrNull()?.let { note.duration = it }
            "tone" -> value.toIntOrNull()?.let { note.tone = it }
            "lyric" -> note.lyric = value
        }
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    fun build(project: SongProject): String {
        val builder = StringBuilder()
        // 写出的是 **OpenUtau 原版写盘用的 snake_case 键名**（0.22.1 起）。
        // 早先这里写的是 C# 属性名（ustxVersion / TrackName / voiceParts），OpenUtau 认不出来：
        // 轨名全空、voiceParts 整段被忽略，等于导出一个在电脑上打不开的空工程。
        builder.append("ustx_version: \"0.7\"\n")
        builder.append("name: ").append(quoted(project.title)).append('\n')
        builder.append("comment: \"\"\n")
        builder.append("output_dir: \"Vocal\"\n")
        builder.append("cache_dir: \"UCache\"\n")
        builder.append("resolution: ").append(project.tpq).append('\n')
        builder.append("key: 0\n")
        builder.append("time_signatures:\n")
        builder.append("  - bar_position: 0\n    beat_per_bar: 4\n    beat_unit: 4\n")
        builder.append("tempos:\n")
        builder.append("  - position: 0\n    bpm: ").append(fmt(project.tempo)).append('\n')

        builder.append("tracks:\n")
        project.tracks.forEach { track ->
            builder.append("  - singer: \"\"\n")
            builder.append("    phonemizer: \"\"\n")
            builder.append("    track_name: ").append(quoted(track.name)).append('\n')
            builder.append("    track_color: \"Blue\"\n")
            builder.append("    mute: ").append(track.mute).append('\n')
            builder.append("    solo: ").append(track.solo).append('\n')
            builder.append("    volume: ").append(fmt(track.gainDb)).append('\n')
            builder.append("    pan: ").append(fmt(track.pan)).append('\n')
        }

        builder.append("voice_parts:\n")
        var trackNo = 0
        project.tracks.forEach { track ->
            val number = trackNo++
            if (track.isAudio) return@forEach
            val notes = track.score.notes.sortedBy { it.position }
            if (notes.isEmpty()) return@forEach
            builder.append("  - position: 0\n")
            builder.append("    duration: ").append(maxOf(track.score.endTick, project.tpq)).append('\n')
            builder.append("    track_no: ").append(number).append('\n')
            builder.append("    name: ").append(quoted(track.name)).append('\n')
            builder.append("    comment: \"\"\n")
            builder.append("    notes:\n")
            notes.forEach { note ->
                builder.append("      - position: ").append(note.position).append('\n')
                builder.append("        duration: ").append(note.duration).append('\n')
                builder.append("        tone: ").append(note.tone).append('\n')
                builder.append("        lyric: ").append(quoted(note.lyric)).append('\n')
                if (track.score.pitchEdit.isNotEmpty()) {
                    builder.append("        pitch:\n")
                    builder.append("          data:\n")
                    pitchPointsOf(track.score, note).forEach { (x, y) ->
                        builder.append("            - {x: ").append(fmt(x)).append(", y: ")
                            .append(fmt(y)).append(", shape: io}\n")
                    }
                    builder.append("          snap_first: false\n")
                }
            }
        }
        return builder.toString()
    }

    /** 一个音符内的调音点（首尾各补一个，音符之间才连得上）。 */
    private fun pitchPointsOf(score: SongScore, note: SongNote): List<Pair<Double, Double>> {
        val points = mutableListOf<Pair<Double, Double>>()
        points.add(0.0 to score.semitoneAt(note.position) * 10.0)
        score.pitchEdit.sortedBy { it.position }
            .filter { it.position > note.position && it.position < note.position + note.duration }
            .forEach { point ->
                val x = score.secondsOf(point.position - note.position) * 1000.0
                points.add(x to point.semitone * 10.0)
            }
        points.add(score.secondsOf(note.duration) * 1000.0 to score.semitoneAt(note.position + note.duration) * 10.0)
        return points
    }

    private fun quoted(text: String): String = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun fmt(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else String.format(java.util.Locale.US, "%.3f", value)
}
