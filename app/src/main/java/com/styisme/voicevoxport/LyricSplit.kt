package com.styisme.voicevoxport

/**
 * 自动拆音：把一个音符里写的多个音节拆成多个音符（对标 OpenUtau 的 auto-split）。
 *
 * 两种写法都认：
 *  - 空格分隔：`か え る`（半角/全角空格、多个空格都行）—— 最稳，永远按这个切；
 *  - 没空格但整串是假名：`かえる` → `か` `え` `る`，按**拍**（mora）切，`きょ` `っ` `ー`
 *    这类小假名与长音符跟着前一个走，不会被切成半截。
 *
 * 拆完每个音符分到这个音符时长的 1/n，除不尽的余量堆到最后一个音上，
 * 保证「拆前拆后总时长一模一样」，不会把后面的音符挤歪。
 */
object LyricSplit {

    /** 不能独立成音、必须粘在前一个音后面的字符。 */
    private const val ATTACH = "ゃゅょぁぃぅぇぉゎっャュョァィゥェォヮッー"

    private val spaces = Regex("[\\s\\u3000]+")

    /** 拆出音节列表。空歌词返回空列表，单音节返回 1 个元素。 */
    fun tokens(raw: String): List<String> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val bySpace = text.split(spaces).filter { it.isNotEmpty() }
        return if (bySpace.size > 1) bySpace else morae(text)
    }

    /** 按拍切假名串：小假名、促音、长音符都挂到前一个音节上。 */
    fun morae(text: String): List<String> {
        val out = mutableListOf<String>()
        val buffer = StringBuilder()
        text.forEach { ch ->
            if (buffer.isEmpty()) {
                buffer.append(ch)
            } else if (ch in ATTACH) {
                buffer.append(ch)
            } else {
                out.add(buffer.toString())
                buffer.setLength(0)
                buffer.append(ch)
            }
        }
        if (buffer.isNotEmpty()) out.add(buffer.toString())
        return out
    }

    /**
     * 把一个音符拆成 n 个。音节数 ≤ 1、或者音符短到「每个音不足 1 tick」时原样返回——
     * 0 长度音符引擎会拒唱，宁可不动。
     */
    fun explode(note: SongNote): List<SongNote> {
        val parts = tokens(note.lyric)
        val count = parts.size
        if (count <= 1) return listOf(note)
        val base = note.duration / count
        if (base <= 0) return listOf(note)
        val last = note.duration - base * (count - 1)
        val result = ArrayList<SongNote>(count)
        var position = note.position
        parts.forEachIndexed { index, part ->
            val duration = if (index == count - 1) last else base
            result.add(SongNote(position, duration, note.tone, part))
            position += duration
        }
        return result
    }
}
