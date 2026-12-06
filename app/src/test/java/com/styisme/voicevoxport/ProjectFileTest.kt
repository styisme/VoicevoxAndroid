package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * `.vvmproj` 的读写测试。
 *
 * 这个格式存在的唯一理由是「装下 App 能编的全部表情」：颤音、力度逐点、调音、多轨、混音，
 * 所以测试重点不是「JSON 好不好看」，而是**存一遍再读回来，表情一个不差**。
 * 另外还要保证三件事：老草稿（0.26/0.27 的紧凑数组）照样能读、未知字段不炸、
 * 换台机器丢了音频缓存也不至于整份工程打不开。
 */
class ProjectFileTest {

    private fun project(): SongProject {
        val project = SongProject(title = "夜に駆ける", tempo = 132.0, tpq = 480)
        val track = SongTrack(name = "ミク", singerStyleId = 6000)
        track.score.notes.add(SongNote(0, 480, 60, "ら", vibratoDepth = 0.0))
        track.score.notes.add(SongNote(480, 960, 62, "ー", vibratoDepth = 0.4, vibratoRate = 5.8, vibratoDelay = 0.25))
        // 延音原样存 `+`，不在文件里预先合并（合并是渲染时的事）
        track.score.notes.add(SongNote(1440, 480, 62, "+"))
        track.score.pitchEdit.add(PitchPoint(0, 0.0))
        track.score.pitchEdit.add(PitchPoint(720, -0.5))
        track.score.volumeEdit.add(VolumePoint(0, 1.0))
        track.score.volumeEdit.add(VolumePoint(480, 1.35))
        project.tracks.add(track)

        val audio = SongTrack(name = "伴奏", audioPath = "/tmp/does-not-matter.wav", audioSeconds = 12.5)
        audio.mute = true
        audio.gainDb = -3.5
        audio.pan = 20.0
        audio.peaks = floatArrayOf(0.1f, 0.5f, 1f)
        project.tracks.add(audio)
        project.activeIndex = 0
        return project
    }

    /** 音频轨只在文件真实存在时才保留，所以测试里造一个真文件出来。 */
    private fun tempWav(): File = File.createTempFile("vvmproj-test", ".wav").apply {
        writeBytes(ByteArray(64))
        deleteOnExit()
    }

    @Test
    fun `round trip keeps vibrato and volume curves`() {
        val source = project()
        val wav = tempWav()
        source.tracks[1].audioPath = wav.absolutePath
        val raw = ProjectFile.build(source, "test")

        val loaded = ProjectFile.parse(raw)
        assertEquals(0, loaded.skippedAudio)
        assertEquals("夜に駆ける", loaded.project.title)
        assertEquals(132.0, loaded.project.tempo, 1e-6)
        assertEquals(480, loaded.project.tpq)
        assertEquals(2, loaded.project.tracks.size)

        val sing = loaded.project.tracks[0]
        assertEquals("ミク", sing.name)
        assertEquals(6000, sing.singerStyleId)
        assertEquals(3, sing.score.notes.size)
        assertEquals(0.0, sing.score.notes[0].vibratoDepth, 1e-9)
        assertEquals(0.4, sing.score.notes[1].vibratoDepth, 1e-6)
        assertEquals(5.8, sing.score.notes[1].vibratoRate, 1e-6)
        assertEquals(0.25, sing.score.notes[1].vibratoDelay, 1e-6)
        assertEquals("+", sing.score.notes[2].lyric)
        assertEquals(2, sing.score.pitchEdit.size)
        assertEquals(-0.5, sing.score.pitchEdit[1].semitone, 1e-6)
        assertEquals(2, sing.score.volumeEdit.size)
        assertEquals(1.35, sing.score.volumeEdit[1].gain, 1e-6)

        val audio = loaded.project.tracks[1]
        assertTrue(audio.isAudio)
        assertTrue(audio.mute)
        assertEquals(-3.5, audio.gainDb, 1e-6)
        assertEquals(20.0, audio.pan, 1e-6)
        assertEquals(12.5, audio.audioSeconds, 1e-6)
        assertEquals(3, audio.peaks.size)
        assertEquals(1f, audio.peaks[2], 1e-6f)
    }

    /** 存 → 读 → 再存，两次文本要完全一致：否则自动保存会一直改文件、git diff 永远脏。 */
    @Test
    fun `rebuild is stable`() {
        val wav = tempWav()
        val source = project()
        source.tracks[1].audioPath = wav.absolutePath
        val first = ProjectFile.build(source, "test")
        val second = ProjectFile.build(ProjectFile.parse(first).project, "test")
        // savedAt 每次都变，去掉这一行再比
        fun strip(raw: String) = raw.lines().filterNot { it.contains("\"savedAt\"") }.joinToString("\n")
        assertEquals(strip(first), strip(second))
    }

    @Test
    fun `vibrato block is omitted when there is no vibrato`() {
        val project = SongProject()
        val track = SongTrack()
        track.score.notes.add(SongNote(0, 480, 60, "ら"))
        project.tracks.add(track)
        assertTrue(!ProjectFile.build(project, "test").contains("\"vibrato\""))
    }

    /** 0.26/0.27 的草稿：`schema` + 紧凑数组，升级后必须还能恢复。 */
    @Test
    fun `reads legacy draft`() {
        val raw = """
            {
              "schema": "voicevox-mobile-song-draft",
              "version": 1,
              "savedAt": "12-05 20:11:33",
              "title": "旧草稿",
              "tempo": 150.0,
              "tpq": 480,
              "active": 0,
              "tracks": [
                {
                  "name": "Track 1",
                  "singer": 8,
                  "notes": [[0, 480, 60, "ら", 0.3, 5.5, 0.2], [480, 240, 61, "ら", 0, 5.5, 0.2]],
                  "pitch": [[0, 0.2]],
                  "volume": [[0, 0.8], [480, 1.2]]
                }
              ]
            }
        """.trimIndent()

        val loaded = ProjectFile.parse(raw)
        assertEquals("旧草稿", loaded.project.title)
        assertEquals(150.0, loaded.project.tempo, 1e-6)
        assertEquals("12-05 20:11:33", loaded.savedAt)
        val track = loaded.project.tracks.single()
        assertEquals(8, track.singerStyleId)
        assertEquals(2, track.score.notes.size)
        assertEquals(0.3, track.score.notes[0].vibratoDepth, 1e-6)
        assertEquals(0.2, track.score.pitchEdit.single().semitone, 1e-6)
        assertEquals(1.2, track.score.volumeEdit[1].gain, 1e-6)
        assertEquals(2, loaded.volumePoints)
    }

    /** 未来版本多出来的字段不能让旧版本崩。 */
    @Test
    fun `unknown fields are ignored`() {
        val raw = """
            {
              "format": "voicevox-mobile-project",
              "version": 7,
              "whatever": {"nested": [1, 2, 3]},
              "tempo": 100.0,
              "tracks": [
                {
                  "name": "T", "kind": "sing", "singer": 3,
                  "automation": [{"type": "accent"}],
                  "notes": [{"position": 0, "duration": 120, "tone": 64, "lyric": "か", "timbre": 0.5}]
                }
              ]
            }
        """.trimIndent()

        val loaded = ProjectFile.parse(raw)
        assertEquals(1, loaded.project.tracks.size)
        assertEquals(64, loaded.project.tracks[0].score.notes.single().tone)
        assertEquals(0.0, loaded.project.tracks[0].score.notes.single().vibratoDepth, 1e-9)
    }

    /** 0 长度音符引擎会拒唱，读进来就该丢掉，而不是留给渲染去崩。 */
    @Test
    fun `zero length notes are dropped`() {
        val raw = """
            {
              "format": "voicevox-mobile-project",
              "tracks": [
                { "name": "T", "notes": [
                  {"position": 0, "duration": 0, "tone": 60, "lyric": "ら"},
                  {"position": 480, "duration": 240, "tone": 60, "lyric": "ら"}
                ] }
              ]
            }
        """.trimIndent()
        assertEquals(1, ProjectFile.parse(raw).project.tracks[0].score.notes.size)
    }

    /** 音频缓存被系统清掉：只丢那条音频轨，歌唱轨必须还在。 */
    @Test
    fun `missing audio is skipped not fatal`() {
        val raw = """
            {
              "format": "voicevox-mobile-project",
              "tracks": [
                { "name": "唱", "notes": [{"position": 0, "duration": 480, "tone": 60, "lyric": "ら"}] },
                { "name": "伴奏", "kind": "audio", "audio": {"file": "x.wav", "path": "/nope/x.wav", "seconds": 3.0} }
              ]
            }
        """.trimIndent()

        val loaded = ProjectFile.parse(raw)
        assertEquals(1, loaded.skippedAudio)
        assertEquals(1, loaded.project.tracks.size)
        assertEquals("唱", loaded.project.tracks.single().name)
    }

    /** 别的 JSON（比如随手拖进来一份 .vvproj）不能被当成工程文件读，否则用户会以为“打开成功但内容没了”。 */
    @Test
    fun `foreign json is rejected`() {
        try {
            ProjectFile.parse("""{"version":"0.5.0","tracks":[]}""")
            fail("should have thrown")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(expected.message)
        }
    }

    /** 力度点被手改成负值/爆炸值时要夹住：音量倍率 0 是静音、4 倍已经够响，再大就是爆音。 */
    @Test
    fun `volume points are clamped`() {
        val raw = """
            {
              "format": "voicevox-mobile-project",
              "tracks": [
                { "name": "T", "notes": [], "volume": [
                  {"position": 0, "gain": -2.0}, {"position": 10, "gain": 99.0}
                ] }
              ]
            }
        """.trimIndent()
        val points = ProjectFile.parse(raw).project.tracks.single().score.volumeEdit
        assertEquals(0.0, points[0].gain, 1e-9)
        assertEquals(4.0, points[1].gain, 1e-9)
    }

    /** 绑定表：`.vvmproj` 记住写出去的 `.ustx` / `.vvproj`，重开工程后同步项还在。 */
    @Test
    fun `links survive a round trip`() {
        val source = SongProject()
        source.tracks.add(SongTrack())
        source.links["ustx"] = ProjectLink("song.ustx", "content://doc/ustx-1")
        source.links["vvproj"] = ProjectLink("song.vvproj", "content://doc/vvproj-1")

        val loaded = ProjectFile.parse(ProjectFile.build(source, "test"))
        assertEquals("song.ustx", loaded.project.links["ustx"]?.name)
        assertEquals("content://doc/ustx-1", loaded.project.links["ustx"]?.uri)
        assertEquals("song.vvproj", loaded.project.links["vvproj"]?.name)
        assertEquals(2, loaded.project.links.size)
    }

    /** 没有 uri 的绑定不写进文件：空串会让下次同步去打开一个不存在的路径。 */
    @Test
    fun `links without uri are not written`() {
        val source = SongProject()
        source.tracks.add(SongTrack())
        source.links["ustx"] = ProjectLink("song.ustx", "")
        val raw = ProjectFile.build(source, "test")
        assertEquals(false, raw.contains("song.ustx"))
        assertEquals(0, ProjectFile.parse(raw).project.links.size)
    }

    /** 空工程也要能存能读（用户新建就导出，不该崩）。 */
    @Test
    fun `empty project survives`() {
        val loaded = ProjectFile.parse(ProjectFile.build(SongProject(), "test"))
        assertEquals(0, loaded.project.tracks.size)
        assertEquals("Song", loaded.project.title)
    }
}
