package com.styisme.voicevoxport

/**
 * 自动断句：把一段输入拆成适合逐句合成的短句。
 *
 * 规则与 UtauTTS 安卓移植版的 `SentenceSplitter.java` 一致（原文照搬，只把 API 改成 Kotlin）：
 * 1. 换行一律断开；
 * 2. 句末标点（。！？!?；;…）后断开，英文句点只在「后面是空白 / 结尾」时算句末，
 *    这样 `3.5` 和 `example.com` 不会被切开；
 * 3. 单句过长（> [MAX_LENGTH]）时，在最近的顿号 / 逗号 / 空格 / 冒号处再切一刀。
 *
 * 输出保留标点，Open JTalk 靠它判断句末语调。
 */
object SentenceSplitter {

    /** 单句最大字符数。UtauTTS 用 48；VOICEVOX 的 Open JTalk 前端同样吃不消超长句，沿用同一阈值。 */
    private const val MAX_LENGTH = 48

    fun split(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        val out = ArrayList<String>()
        val buffer = StringBuilder()
        for (index in text.indices) {
            val c = text[index]
            if (c == '\r') continue
            if (c == '\n') {
                flush(buffer, out)
                continue
            }
            buffer.append(c)
            if (isSentenceEnd(text, index)) flush(buffer, out)
        }
        flush(buffer, out)
        return out
    }

    /**
     * 输入框里的「自动分行」：每个句末标点后补一个换行，已换行或已在末尾则不动。
     * 只补 `\n`，不改动任何原有字符。
     */
    fun wrapAtSentenceEnds(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        val out = StringBuilder(text.length + 8)
        for (index in text.indices) {
            val c = text[index]
            out.append(c)
            if (c == '\n') continue
            if (!isSentenceEnd(text, index)) continue
            if (index + 1 >= text.length) continue
            if (text[index + 1] == '\n' || text[index + 1] == '\r') continue
            // 连续标点（「！？」「……」）只在其末尾换一次
            if (isSentenceEnd(text, index + 1)) continue
            out.append('\n')
        }
        return out.toString()
    }

    /** 一句话里有多少个「音节感」的单位，仅用于界面显示与日志，不参与合成。 */
    fun estimateUnits(sentence: String): Int =
        sentence.count { !it.isWhitespace() && it !in "。、，！？!?,.;；：:…「」『』（）()" }

    private fun isSentenceEnd(text: String, index: Int): Boolean {
        val c = text[index]
        if (c == '。' || c == '！' || c == '？' || c == '；' || c == '…' ||
            c == '!' || c == '?' || c == ';'
        ) {
            return true
        }
        if (c == '.') {
            // 「...」当作一个停顿，只在最后一个点上切
            if (index + 1 < text.length && text[index + 1] == '.') return false
            val next = index + 1
            return next >= text.length || text[next].isWhitespace()
        }
        return false
    }

    private fun flush(buffer: StringBuilder, out: MutableList<String>) {
        var sentence = buffer.toString().trim()
        buffer.setLength(0)
        if (sentence.isEmpty()) return
        while (sentence.length > MAX_LENGTH) {
            val cut = lastWeakBreak(sentence, MAX_LENGTH)
            if (cut <= 0) break
            out.add(sentence.substring(0, cut).trim())
            sentence = sentence.substring(cut).trim()
        }
        if (sentence.isNotEmpty()) out.add(sentence)
    }

    /** 在 limit 之前找最后一个弱断点（顿号 / 逗号 / 空格 / 冒号）；找不到就硬切在 limit。 */
    private fun lastWeakBreak(sentence: String, limit: Int): Int {
        for (index in minOf(limit, sentence.length - 1) downTo 1) {
            val c = sentence[index]
            if (c == '、' || c == '，' || c == ',' || c == ' ' || c == '　' || c == '：' || c == ':') {
                return index + 1
            }
        }
        return limit
    }
}