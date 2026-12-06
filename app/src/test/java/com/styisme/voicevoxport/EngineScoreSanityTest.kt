package com.styisme.voicevoxport

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 送进 voicevox_core 之前必须成立的假设：歌词能解析成假名、音高在 0..127、时长为正、切段后段长合理。
 * 任何一条不成立，core 的 `Score::validate()` 会失败，JNI 层直接 panic → 进程 abort，用户看到的就是闪退。
 * 这里只用纯 Kotlin 侧的数据结构，不实例化 native 的 Score，所以能在 JVM 单测里跑。
 */
class EngineScoreSanityTest {

    private val dir = File("/home/user/Doubao/chats/38458592486633730/ustx")

    @Test
    fun samplesProduceValidEngineScores() {
        val files = dir.listFiles { f -> f.name.endsWith(".ustx") } ?: return
        if (files.isEmpty()) return
        val problems = mutableListOf<String>()

        files.forEach { file ->
            val parsed = UstxFile.parse(file.readText())
            parsed.project.tracks.forEachIndexed { ti, track ->
                val score = track.score
                score.notes.filter { Kana.toKana(it.lyric).isEmpty() }
                    .take(8)
                    .forEach { problems += "${file.name} 轨$ti 歌词『${it.lyric}』解析为空（tick ${it.position}，音高 ${it.tone}）" }
                score.notes.filter { it.tone < 0 || it.tone > 127 }
                    .take(8)
                    .forEach { problems += "${file.name} 轨$ti 音高 ${it.tone} 越界（tick ${it.position}）" }
                score.notes.filter { it.duration <= 0 }
                    .take(8)
                    .forEach { problems += "${file.name} 轨$ti 时长 ${it.duration} 非法（tick ${it.position}）" }

                val chunks = score.chunks(4096)
                if (chunks.isEmpty()) problems += "${file.name} 轨$ti 切段为空"
                chunks.forEachIndexed { ci, chunk ->
                    if (chunk.startTick > chunk.endTick) problems += "${file.name} 轨$ti 段$ci 起止颠倒"
                    // 0.27.0：长休止会被切成「纯静音段」，它们没有音符、不进引擎，帧数为 0 是正常的
                    if (chunk.score.notes.isEmpty()) return@forEachIndexed
                    val frames = chunk.score.notes.sumOf { score.framesOf(it.duration).toLong() }
                    if (frames <= 0L) problems += "${file.name} 轨$ti 段$ci 总帧数为 0"
                }
            }
        }

        if (problems.isNotEmpty()) println(problems.joinToString("\n"))
        assertTrue("Score 前置条件不满足：\n" + problems.joinToString("\n"), problems.isEmpty())
    }
}
