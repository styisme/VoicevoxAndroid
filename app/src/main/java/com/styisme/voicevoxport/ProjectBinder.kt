package com.styisme.voicevoxport

import org.json.JSONObject

/**
 * 文件识别层：判断一个文件到底是哪种工程。
 *
 * 0.28.0 之前每种格式各有一个菜单项、各走一个导入函数，用户得先知道自己手里是 `.ustx`、
 * `.vvproj` 还是 `.vvmproj`；而 `.vvproj` 更麻烦——VOICEVOX 编辑器**同一个扩展名装两种工程**，
 * 说话（`talk`）和唱歌（`song`）只是顶层键不同，选错页面必然失败。
 *
 * 所以这里统一判一次，规则只有一条：**看内容，不看扩展名**（扩展名只在内容判不出来时兜底）。
 * `.vvproj` 的说话/唱歌按**实际内容量**判定：talk 有几条能念的文本、song 有几条带音符的轨，
 * 哪边有内容算哪边；两边都有内容时取多的一边，并把这个事实写进 [Detected.detail]，
 * 界面上能如实告诉用户「这个文件两种都有，按唱歌打开」。
 */
object ProjectBinder {

    enum class Kind {
        /** USTX（OpenUtau / UTAU 的 yaml 工程，多轨） */
        USTX,

        /** UST（UTAU 单轨文本工程），可多选 */
        UST,

        /** `.vvproj` 里含说话工程 */
        VVPROJ_TALK,

        /** `.vvproj` 里含歌唱工程 */
        VVPROJ_SONG,

        /** 本项目自创的完整工程（`.vvmproj`），颤音与力度只在这里 */
        VVM,

        /** 认不出来 */
        UNKNOWN,
    }

    /** 判定结果：[detail] 是给人看的依据，例如「song：1 轨 / 128 个音符」。 */
    data class Detected(val kind: Kind, val detail: String = "") {
        val isSongCapable: Boolean
            get() = kind == Kind.USTX || kind == Kind.UST || kind == Kind.VVPROJ_SONG || kind == Kind.VVM

        val isTalkCapable: Boolean get() = kind == Kind.VVPROJ_TALK
    }

    fun detect(fileName: String?, raw: String): Detected {
        val text = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (text.isEmpty()) return Detected(Kind.UNKNOWN, "empty")

        if (text.startsWith("{")) {
            val found = runCatching { detectJson(JSONObject(text)) }.getOrNull()
            if (found != null && found.kind != Kind.UNKNOWN) return found
            // JSON 但结构不认识：回到扩展名兜底，至少能给出「大概是 vvproj」这种提示
            return Detected(Kind.UNKNOWN, "json")
        }

        // UST 是 ini 风格文本，必带 [#VERSION] / [#SETTING] 段
        if (text.contains("[#VERSION]") || text.contains("[#SETTING]")) {
            return Detected(Kind.UST, "ust")
        }
        // USTX 是 YAML（`ustxVersion: 0.6` 开头），不是 JSON；`trackOrder` / `tempos` 也很有辨识度
        if (text.contains("ustxVersion:") || text.contains("trackOrder:") || text.contains("tempos:")) {
            val tracks = Regex("^\\s*-\\s*trackName:", RegexOption.MULTILINE).findAll(text).count()
            return Detected(Kind.USTX, if (tracks > 0) "ustx：$tracks 轨" else "ustx")
        }
        return Detected(byExtension(fileName), "name")
    }

    /** 只判 `.vvproj` 是说话还是唱歌；判定失败返 [Kind.UNKNOWN]。 */
    fun vvprojKind(raw: String): Detected =
        runCatching { detectJson(JSONObject(raw)) }
            .getOrNull()
            ?.takeIf { it.kind == Kind.VVPROJ_TALK || it.kind == Kind.VVPROJ_SONG }
            ?: Detected(Kind.UNKNOWN, "vvproj")

    // ------------------------------------------------------------------

    private fun detectJson(root: JSONObject): Detected {
        // 1. 自家格式：有 format 就最可信
        if (root.optString("format", "") == ProjectFile.FORMAT) {
            val tracks = root.optJSONArray("tracks")?.length() ?: 0
            return Detected(Kind.VVM, "vvmproj：$tracks 轨")
        }

        // 2. USTX：顶层有 ustxVersion 或 ustx 段
        if (root.has("ustxVersion") || root.has("ustx")) {
            val tracks = root.optJSONArray("tracks")?.length() ?: 0
            return Detected(Kind.USTX, "ustx：$tracks 轨")
        }

        // 3. VOICEVOX 工程：talk / song / 老版顶层 audioItems 三种写法都见过
        val talkCount = countTalkItems(root)
        val songNotes = countSongNotes(root)
        if (talkCount > 0 || songNotes > 0 || root.has("talk") || root.has("song") || root.has("audioItems")) {
            return when {
                talkCount > 0 && songNotes > 0 ->
                    if (songNotes >= talkCount) {
                        Detected(Kind.VVPROJ_SONG, "vvproj：两种都有（talk $talkCount 条 / song $songNotes 音），按唱歌打开")
                    } else {
                        Detected(Kind.VVPROJ_TALK, "vvproj：两种都有（talk $talkCount 条 / song $songNotes 音），按说话打开")
                    }
                songNotes > 0 -> Detected(Kind.VVPROJ_SONG, "vvproj：song $songNotes 音")
                talkCount > 0 -> Detected(Kind.VVPROJ_TALK, "vvproj：talk $talkCount 条")
                // 空工程（编辑器刚新建就存盘）：有 song 段按唱歌、有 talk 段按说话
                root.has("song") -> Detected(Kind.VVPROJ_SONG, "vvproj：song 空")
                else -> Detected(Kind.VVPROJ_TALK, "vvproj：talk 空")
            }
        }

        return Detected(Kind.UNKNOWN, "json")
    }

    /** 能念的文本条数（空文本不算，和 `VvProj.parse` 的跳过规则一致）。 */
    private fun countTalkItems(root: JSONObject): Int {
        val container = root.optJSONObject("talk") ?: root
        val items = container.optJSONObject("audioItems") ?: return 0
        var count = 0
        val iterator = items.keys()
        while (iterator.hasNext()) {
            val entry = items.optJSONObject(iterator.next()) ?: continue
            if (entry.optString("text", "").isNotBlank()) count++
        }
        return count
    }

    /** 带音符的歌唱轨数 × 里的音符总数：只看「有没有内容」，不用完整解析。 */
    private fun countSongNotes(root: JSONObject): Int {
        val song = root.optJSONObject("song") ?: return 0
        val tracks = song.optJSONObject("tracks") ?: return 0
        var notes = 0
        val iterator = tracks.keys()
        while (iterator.hasNext()) {
            val track = tracks.optJSONObject(iterator.next()) ?: continue
            notes += track.optJSONArray("notes")?.length() ?: 0
        }
        return notes
    }

    /**
     * 认识的后缀（小写、不带点）。系统级「用其他应用打开」的 `pathPattern` 与
     * [OpenWithActivity] 的第一道判断都用它，免得清单和代码各写一份、日后走散。
     */
    val EXTENSIONS: List<String> = listOf("vvproj", "vvmproj", "ustx", "ust")

    /** 文件名是不是我们认识的后缀（大小写不敏感，允许带路径）。 */
    fun isSupportedName(fileName: String?): Boolean = byExtensionOrUnknown(fileName) != Kind.UNKNOWN

    /**
     * 只看扩展名的猜测。内容判不出来时（被截断、被别的工具改坏）用它兜底——
     * 至少把文件送到对的页面，由页面自己报解析失败，比「认不出来，什么都不做」强。
     */
    fun guessByName(fileName: String?): Kind = byExtensionOrUnknown(fileName)

    private fun byExtension(fileName: String?): Kind = byExtensionOrUnknown(fileName)

    private fun byExtensionOrUnknown(fileName: String?): Kind {
        val name = fileName?.lowercase() ?: return Kind.UNKNOWN
        return when {
            name.endsWith(".vvmproj") -> Kind.VVM
            name.endsWith(".ustx") -> Kind.USTX
            name.endsWith(".ust") -> Kind.UST
            name.endsWith(".vvproj") -> Kind.VVPROJ_SONG
            else -> Kind.UNKNOWN
        }
    }
}
