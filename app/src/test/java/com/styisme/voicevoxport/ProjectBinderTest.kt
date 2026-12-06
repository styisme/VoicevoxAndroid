package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 文件识别的测试。
 *
 * 这一层的价值全在「判错会把人送到错页面」：`.vvproj` 同一个扩展名装说话和唱歌两种工程，
 * 判成说话就会把一串没有音高的句子塞进钢琴帘，判成唱歌就会把歌词当文本念。
 * 所以每个用例都在钉一条判定规则，而不是「能跑就行」。
 */
class ProjectBinderTest {

    private fun talk(vararg texts: String): String {
        val items = texts.mapIndexed { index, text ->
            """"k$index": {"text": "$text", "voice": {"styleId": 3}}"""
        }.joinToString(",")
        val keys = texts.indices.joinToString(",") { """"k$it"""" }
        return """{"appVersion":"0.25.2","talk":{"audioKeys":[$keys],"audioItems":{$items}}}"""
    }

    private fun song(vararg noteCounts: Int): String {
        val tracks = noteCounts.mapIndexed { index, count ->
            val notes = (0 until count).joinToString(",") { """{"position":${it * 480},"duration":480,"noteNumber":60,"lyric":"ら"}""" }
            """"t$index": {"name":"T$index","singer":{"styleId":6000},"notes":[$notes]}"""
        }.joinToString(",")
        return """{"appVersion":"0.25.2","song":{"tpqn":480,"tracks":{$tracks},"trackOrder":[]}}"""
    }

    @Test
    fun `own format is recognised by content`() {
        val raw = """{"format":"voicevox-mobile-project","version":1,"tracks":[{},{}]}"""
        val detected = ProjectBinder.detect("whatever.bin", raw)
        assertEquals(ProjectBinder.Kind.VVM, detected.kind)
    }

    /** USTX 是 YAML 不是 JSON：真实文件以 `ustxVersion: 0.6` 开头，按 JSON 判会认不出来。 */
    @Test
    fun `ustx is recognised as yaml`() {
        val raw = listOf(
            "ustxVersion: 0.6",
            "name: \"AI\"",
            "resolution: 480",
            "tracks:",
            "  - trackName: \"Track 1\"",
            "    singer: \"a\"",
            "  - trackName: \"Track 2\"",
        ).joinToString("\n")
        val detected = ProjectBinder.detect("song.ustx", raw)
        assertEquals(ProjectBinder.Kind.USTX, detected.kind)
        assertEquals(true, detected.detail.contains("2 轨"))
    }

    @Test
    fun `vvproj with only talk is talk`() {
        assertEquals(ProjectBinder.Kind.VVPROJ_TALK, ProjectBinder.detect("a.vvproj", talk("こんにちは", "テスト")).kind)
    }

    @Test
    fun `vvproj with only song is song`() {
        assertEquals(ProjectBinder.Kind.VVPROJ_SONG, ProjectBinder.detect("a.vvproj", song(10)).kind)
    }

    /** 两种都写了内容（编辑器里既排过句子又画过音符）：按内容多的一边，并在 detail 里说清。 */
    @Test
    fun `vvproj with both sides picks the heavier one`() {
        val more = ProjectBinder.detect("a.vvproj", """{"talk":{"audioItems":{"a":{"text":"hi"}}},"song":{"tracks":{"t":{"notes":[1,2,3,4,5,6,7,8]}}}}""")
        assertEquals(ProjectBinder.Kind.VVPROJ_SONG, more.kind)
        assertEquals(true, more.detail.contains("两种都有"))

        val fewer = ProjectBinder.detect("a.vvproj", """{"talk":{"audioItems":{"a":{"text":"hi"},"b":{"text":"ho"},"c":{"text":"he"}}},"song":{"tracks":{"t":{"notes":[1]}}}}""")
        assertEquals(ProjectBinder.Kind.VVPROJ_TALK, fewer.kind)
        assertEquals(true, fewer.detail.contains("两种都有"))
    }

    /** 空工程（编辑器刚新建就存盘）：有 song 段按唱歌，否则按说话——至少别判成「认不出」。 */
    @Test
    fun `empty vvproj falls back to its sections`() {
        assertEquals(ProjectBinder.Kind.VVPROJ_SONG, ProjectBinder.detect("a.vvproj", """{"song":{"tracks":{}}}""").kind)
        assertEquals(ProjectBinder.Kind.VVPROJ_TALK, ProjectBinder.detect("a.vvproj", """{"talk":{"audioItems":{}}}""").kind)
    }

    /** 全空白的卡片不算内容：和 `VvProj.parse` 的跳过规则一致，否则空工程会被判成说话。 */
    @Test
    fun `blank talk items do not count`() {
        assertEquals(
            ProjectBinder.Kind.VVPROJ_SONG,
            ProjectBinder.detect("a.vvproj", """{"talk":{"audioItems":{"a":{"text":"  "}}},"song":{"tracks":{"t":{"notes":[1,2]}}}}""").kind,
        )
    }

    @Test
    fun `ust is recognised by its sections`() {
        val raw = "[#VERSION]\nUST Version1.2\n[#SETTING]\nTempo=120.00\n"
        assertEquals(ProjectBinder.Kind.UST, ProjectBinder.detect("a.ust", raw).kind)
    }

    @Test
    fun `unknown json is unknown`() {
        assertEquals(ProjectBinder.Kind.UNKNOWN, ProjectBinder.detect("a.json", """{"hello":1}""").kind)
    }

    /** 内容判不出来时才看扩展名，这是最后的兜底，不能反过来（扩展名可以随便改）。 */
    @Test
    fun `extension is only a fallback`() {
        assertEquals(ProjectBinder.Kind.VVM, ProjectBinder.detect("x.vvmproj", "not json").kind)
        assertEquals(ProjectBinder.Kind.USTX, ProjectBinder.detect("x.ustx", "garbage").kind)
        assertEquals(ProjectBinder.Kind.UNKNOWN, ProjectBinder.detect(null, "garbage").kind)
    }

    /** 认成说话工程的文件不能被唱歌页收下，反之亦然：页面靠这两个判断决定要不要转交。 */
    @Test
    fun `capability flags route the pages`() {
        val talk = ProjectBinder.detect("a.vvproj", talk("hi"))
        assertEquals(true, talk.isTalkCapable)
        assertEquals(false, talk.isSongCapable)

        val song = ProjectBinder.detect("a.ustx", "ustxVersion: 0.6")
        assertEquals(true, song.isSongCapable)
        assertEquals(false, song.isTalkCapable)
    }

    /**
     * 系统「用其他应用打开」的第一道过滤靠扩展名（`pathPattern` 只认后缀），
     * 所以这里钉死：认识的四种后缀都要放行、大小写不敏感、别的一律不放。
     */
    @Test
    fun `extension allow-list matches the manifest filters`() {
        for (ext in ProjectBinder.EXTENSIONS) {
            assertEquals(true, ProjectBinder.isSupportedName("song.$ext"))
            assertEquals(true, ProjectBinder.isSupportedName("SONG.${ext.uppercase()}"))
            assertEquals(true, ProjectBinder.guessByName("a/b/c.$ext") != ProjectBinder.Kind.UNKNOWN)
        }
        assertEquals(false, ProjectBinder.isSupportedName("song.txt"))
        assertEquals(false, ProjectBinder.isSupportedName("song.vvproj.bak"))
        assertEquals(false, ProjectBinder.isSupportedName(null))
        assertEquals(ProjectBinder.Kind.UNKNOWN, ProjectBinder.guessByName("song.wav"))
    }

    /**
     * 内容被截断/被别的工具改坏时，`detect` 会给 UNKNOWN；外壳据此退回扩展名，
     * 至少把文件送到对的页面，由页面自己去报解析失败。
     */
    @Test
    fun `truncated json falls back to the extension`() {
        val head = song(2).take(40)
        assertEquals(ProjectBinder.Kind.UNKNOWN, ProjectBinder.detect("song.vvproj", head).kind)
        assertEquals(ProjectBinder.Kind.VVPROJ_SONG, ProjectBinder.guessByName("song.vvproj"))
        assertEquals(ProjectBinder.Kind.VVM, ProjectBinder.guessByName("song.vvmproj"))
    }
}
