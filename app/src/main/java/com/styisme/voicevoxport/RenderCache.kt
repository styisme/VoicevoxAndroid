package com.styisme.voicevoxport

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * 合成缓存（0.18.0）。
 *
 * 缓存粒度是**分段（chunk）**而不是整首：唱歌时一段约 40 秒、2MB，改一个音符只重算那一段；
 * 长歌反复播放、导出、边渲染边播都复用同一份结果。
 *
 * 键 = 音色 + 教师 + 速度 + 该段所有音符（位置/时长/音高/歌词）+ 该段的调音曲线，
 * 任何一项变了键就变，不存在「改了还拿旧音频」的问题。
 *
 * 存的是完整 WAV（44 字节头 + PCM），所以取出来可以直接拼进输出，或者直接丢给 MediaPlayer。
 * 目录放 `filesDir`（不是 `cacheDir`）：系统清缓存时不至于把用户刚合成的歌删掉，
 * 体积由 [maxBytes] 自己管，超了按最久未用删。
 */
class RenderCache(
    private val dir: File,
    private val maxBytes: Long = 512L * 1024 * 1024,
) {
    @Volatile
    var hits: Int = 0
        private set
    @Volatile
    var misses: Int = 0
        private set

    fun resetStats() {
        hits = 0
        misses = 0
    }

    /** 键：SHA-256 的前 32 位十六进制，够用且文件名短。 */
    fun key(material: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    fun get(key: String): ByteArray? {
        val file = File(dir, "$key.wav")
        if (!file.isFile) {
            misses++
            return null
        }
        return runCatching {
            file.setLastModified(System.currentTimeMillis())
            hits++
            file.readBytes()
        }.getOrNull()
    }

    fun put(key: String, bytes: ByteArray) {
        runCatching {
            dir.mkdirs()
            val target = File(dir, "$key.wav")
            val temp = File(dir, "$key.tmp")
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                target.delete()
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            trim()
        }.onFailure { LogStore.error("cache", it) }
    }

    fun sizeBytes(): Long =
        dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    fun clear() {
        runCatching {
            dir.listFiles()?.forEach { it.delete() }
        }
        resetStats()
        LogStore.add("cache", "cleared")
    }

    /** 超过上限就按「最久未访问」删，删到 80% 以下，避免每次写都删一遍。 */
    private fun trim() {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        val target = (maxBytes * 8 / 10)
        files.forEach { file ->
            if (total <= target) return@forEach
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    companion object {
        fun default(context: android.content.Context): RenderCache =
            RenderCache(File(context.filesDir, "rendercache"))

        /**
         * 句子合成缓存（0.22.0）。
         *
         * 与唱歌的分段缓存分开目录：唱歌一段几 MB、句子几十 KB，两者的淘汰节奏完全不同，
         * 混在一起时「清空唱歌缓存」会把刚缓好的句子也带走。
         * 上限 256MB：按 24kHz/16bit/单声道算，约合 1.5 小时的连续语音，日常朗读足够。
         */
        fun sentences(context: android.content.Context): RenderCache =
            RenderCache(File(context.filesDir, "sentencecache"), 256L * 1024 * 1024)

        /** 把「一段乐谱 + 音色」压成缓存键用的字符串。 */
        fun material(
            tempo: Double,
            tpq: Int,
            singer: Int,
            teacher: Int,
            score: SongScore,
        ): String = buildString {
            append("v1|").append(tempo).append('|').append(tpq).append('|')
            append(singer).append('|').append(teacher).append('|')
            score.notes.forEach { note ->
                append(note.position).append(':').append(note.duration).append(':')
                    .append(note.tone).append(':').append(note.lyric).append(':')
                    .append(fmt(note.vibratoDepth)).append(':')
                    .append(fmt(note.vibratoRate)).append(':')
                    .append(fmt(note.vibratoDelay)).append(':')
                    // 0.45.0 逐音素长度：改过辅音/元音长短的那一段不能复用旧音频
                    .append(fmt(note.consonantScale)).append(':')
                    .append(fmt(note.vowelScale)).append(';')
            }
            append('|')
            score.pitchEdit.forEach { point ->
                append(point.position).append(':')
                    .append(String.format(Locale.US, "%.4f", point.semitone)).append(';')
            }
            append('|')
            score.volumeEdit.forEach { point ->
                append(point.position).append(':')
                    .append(String.format(Locale.US, "%.4f", point.gain)).append(';')
            }
        }

        /** 颤音参数进缓存键：用 3 位小数，避免 5.4999999 这种浮点尾巴把键抖开。 */
        private fun fmt(value: Double): String = String.format(Locale.US, "%.3f", value)
    }
}
