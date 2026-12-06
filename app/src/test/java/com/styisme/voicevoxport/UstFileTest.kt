package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

/**
 * `.ust`（UTAU 老工程）导入回归，样本是内联的合成谱面——不含第三方作品的旋律或歌词。
 *
 * 重点盯三件事：位置靠 `Length` 累加（不是字段）、`Lyric=R` 的休止只推进位置不出音符、
 * 以及 UST 常见的 Shift-JIS 编码能解出来。
 */
class UstFileTest {

    /** 典型 UST：SETTING 段 + 三个编号块 + 工具链区块。 */
    private val sample = """
        [#SETTING]
        Tempo=164.00
        Tracks=1
        VoiceDir=%VOICE%\zundamon
        OutFile=out.wav
        CacheDir=UCache
        [#0000]
        Length=480
        Lyric=R
        NoteNum=60
        Intensity=100
        Modulation=0
        [#0001]
        Length=240
        Lyric=た
        NoteNum=70
        [#0002]
        Length=240
        Lyric=を
        NoteNum=72
        [#TRACKEND]
    """.trimIndent()

    @Test
    fun parsesNotesAndRests() {
        val result = UstFile.parse(sample)
        assertEquals(164.0, result.tempo, 0.001)
        // 开头 480 tick 的休止不产音符，但第二个音要落在 480 上
        assertEquals(2, result.notes.size)
        assertEquals(SongNote(480, 240, 70, "た"), result.notes[0])
        assertEquals(SongNote(720, 240, 72, "お"), result.notes[1])
        assertEquals(960, result.endTick)
        assertEquals(1, result.skipped)
    }

    /** UST 常被存成 Shift-JIS：严格 UTF-8 解不动，要自动降级。 */
    @Test
    fun decodesShiftJis() {
        val raw = "[#0001]\nLength=240\nLyric=ずんだ\nNoteNum=60\n"
        val bytes = raw.toByteArray(Charset.forName("Shift_JIS"))
        assertEquals(raw, UstFile.decode(bytes))
        val result = UstFile.parse(UstFile.decode(bytes))
        assertEquals("ずんだ", result.notes.single().lyric)
    }

    /** 带 BOM 的 UTF-8 不能把 BOM 当内容读进第一个键名。 */
    @Test
    fun decodesUtf8Bom() {
        val raw = "[#0001]\nLength=240\nLyric=も\nNoteNum=60\n"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + raw.toByteArray(Charsets.UTF_8)
        assertEquals(raw, UstFile.decode(bytes))
        assertEquals(1, UstFile.parse(UstFile.decode(bytes)).notes.size)
    }

    /** 没有音符的文件要给出「空结果」，由 Activity 报错，而不是抛异常。 */
    @Test
    fun emptyUst() {
        val result = UstFile.parse("[#SETTING]\nTempo=120\n[#TRACKEND]\n")
        assertTrue(result.notes.isEmpty())
        assertEquals(0, result.endTick)
        assertEquals(120.0, result.tempo, 0.001)
    }
}
