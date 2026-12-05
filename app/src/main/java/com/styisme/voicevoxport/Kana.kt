package com.styisme.voicevoxport

/**
 * 歌词的假名处理。
 *
 * VOICEVOX 的 `Score` 里每个音只认**片假名**（`ド`、`ラ`、`ン`…），而 USTX/VOICEVOX 编辑器里
 * 歌词一般是平假名（`ら`）。所以统一在这里转一次；已经是片假名或不认识的字符原样保留。
 */
object Kana {

    private val hiraganaToKatakana: String by lazy {
        buildString {
            // ぁ..ゖ → ァ..ヶ，偏移固定 0x60
            for (code in 0x3041..0x3096) append((code + 0x60).toChar())
        }
    }

    private val smallKana = mapOf(
        'ぁ' to 'ァ', 'ぃ' to 'ィ', 'ぅ' to 'ゥ', 'ぇ' to 'ェ', 'ぉ' to 'ォ',
        'ゃ' to 'ャ', 'ゅ' to 'ュ', 'ょ' to 'ョ', 'っ' to 'ッ', 'ゎ' to 'ヮ',
    )

    /**
     * 平假名 → 片假名。非假名字符（英文、数字、标点）保持原样；
     * 空歌词给「ン」之外的一个占位：引擎不接受空歌词的音，用「ー」表示延音也不合法，
     * 所以空时返回「ン」并让上层提示用户补歌词。
     */
    fun toKana(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "ン"
        val builder = StringBuilder(text.length)
        text.forEach { ch ->
            when {
                ch in 'ぁ'..'ゖ' -> builder.append((ch.code + 0x60).toChar())
                ch == 'ゝ' -> builder.append('ヽ')
                ch == 'ゞ' -> builder.append('ヾ')
                else -> builder.append(ch)
            }
        }
        return builder.toString()
    }

    /** 界面上判断「这个歌词能不能唱」：片假名（含小写、长音、拨音）才算。 */
    fun isSingable(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text == "+") return true
        return text.all { ch ->
            ch in 'ァ'..'ヶ' || ch == 'ー' || ch == 'ン' || ch == 'ッ' || ch in 'ヽ'..'ヾ' ||
                ch in 'ぁ'..'ゖ' // 平假名会被转换成片假名，也算合法
        }
    }
}
