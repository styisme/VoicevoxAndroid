package com.styisme.voicevoxport

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 中文 → 日语假名（ZH→JA）音素器。
 *
 * 移植自 cn2kana 0.1.1 的音节表与标点表（`kana.py`）：
 * 每个普通话音节（声母 + 韵母）直接对应一串片假名，标点换成日文标点。
 * 汉字读音取自随包内置的 pypinyin 0.55.0 单字表（2.7 万字）与两到四字词组表
 * （3.6 万条，只收含多音字的词），这样「银行 / 行长 / 重要 / 音乐」不会读错。
 *
 * 注意这是**音段近似**，不是标准日语借音：一律短元音、`-n/-ng` 都收 `ン`、
 * `e` 归 `オ` 列，也没有声调。目的是让日语音库把中文读得能听懂，
 * 而不是把中文读成日语汉字音。
 *
 * 含假名的文本一律按日语处理、不转换——否则日文里的汉字会被按中文读。
 */
object ZhJa {

    /** 应用级上下文，[VoicevoxApp] 启动时挂上；[engine] 需要它读偏好与内置词表。 */
    @Volatile private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    // ------------------------------------------------------------------
    // 音节表（移植自 cn2kana，规则见其 kana.py 顶部注释）
    // ------------------------------------------------------------------

    private val syllables: Map<String, String> = mapOf(
        "a" to "ア",
        "ai" to "アイ",
        "an" to "アン",
        "ang" to "アン",
        "ao" to "アオ",
        "ba" to "バ",
        "bai" to "バイ",
        "ban" to "バン",
        "bang" to "バン",
        "bao" to "バオ",
        "bei" to "ベイ",
        "ben" to "ベン",
        "beng" to "ボン",
        "bi" to "ビ",
        "bian" to "ビェン",
        "biao" to "ビャオ",
        "bie" to "ビェ",
        "bin" to "ビン",
        "bing" to "ビン",
        "bo" to "ボ",
        "bu" to "ブ",
        "ca" to "ツァ",
        "cai" to "ツァイ",
        "can" to "ツァン",
        "cang" to "ツァン",
        "cao" to "ツァオ",
        "ce" to "ツォ",
        "cen" to "ツェン",
        "ceng" to "ツォン",
        "cha" to "チャ",
        "chai" to "チャイ",
        "chan" to "チャン",
        "chang" to "チャン",
        "chao" to "チャオ",
        "che" to "チェ",
        "chen" to "チェン",
        "cheng" to "チョン",
        "chi" to "チィ",
        "chong" to "チョン",
        "chou" to "チュウ",
        "chu" to "チュ",
        "chua" to "チュァ",
        "chuai" to "チュァイ",
        "chuan" to "チュァン",
        "chuang" to "チュァン",
        "chui" to "チュェイ",
        "chun" to "チュン",
        "chuo" to "チュォ",
        "ci" to "ツィ",
        "cong" to "ツォン",
        "cou" to "ツォウ",
        "cu" to "ツ",
        "cuan" to "ツァン",
        "cui" to "ツェイ",
        "cun" to "ツン",
        "cuo" to "ツォ",
        "da" to "ダ",
        "dai" to "ダイ",
        "dan" to "ダン",
        "dang" to "ダン",
        "dao" to "ダオ",
        "de" to "ド",
        "dei" to "デイ",
        "den" to "デン",
        "deng" to "ドン",
        "di" to "ヂ",
        "dia" to "ヂャ",
        "dian" to "ヂェン",
        "diao" to "ヂャオ",
        "die" to "ヂェ",
        "din" to "ヂン",
        "ding" to "ヂン",
        "diu" to "ヂュウ",
        "dong" to "ドン",
        "dou" to "ドウ",
        "du" to "ド",
        "duan" to "ドァン",
        "dui" to "ドェイ",
        "dun" to "ドン",
        "duo" to "ドォ",
        "e" to "オ",
        "ei" to "エイ",
        "en" to "エン",
        "eng" to "オン",
        "er" to "アル",
        "fa" to "ファ",
        "fan" to "ファン",
        "fang" to "ファン",
        "fei" to "フェイ",
        "fen" to "フェン",
        "feng" to "フォン",
        "fo" to "フォ",
        "fou" to "フォウ",
        "fu" to "フ",
        "ga" to "ガ",
        "gai" to "ガイ",
        "gan" to "ガン",
        "gang" to "ガン",
        "gao" to "ガオ",
        "ge" to "ゴ",
        "gei" to "ゲイ",
        "gen" to "ゲン",
        "geng" to "ゴン",
        "gong" to "ゴン",
        "gou" to "ゴウ",
        "gu" to "グ",
        "gua" to "グァ",
        "guai" to "グァイ",
        "guan" to "グァン",
        "guang" to "グァン",
        "gui" to "グェイ",
        "gun" to "グン",
        "guo" to "グォ",
        "ha" to "ハ",
        "hai" to "ハイ",
        "han" to "ハン",
        "hang" to "ハン",
        "hao" to "ハオ",
        "he" to "ホ",
        "hei" to "ヘイ",
        "hen" to "ヘン",
        "heng" to "ホン",
        "hong" to "ホン",
        "hou" to "ホウ",
        "hu" to "フ",
        "hua" to "ファ",
        "huai" to "ファイ",
        "huan" to "ファン",
        "huang" to "ファン",
        "hui" to "フェイ",
        "hun" to "フン",
        "huo" to "ホォ",
        "ji" to "ヂ",
        "jia" to "ヂャ",
        "jian" to "ヂェン",
        "jiang" to "ヂャン",
        "jiao" to "ヂャオ",
        "jie" to "ヂェ",
        "jin" to "ヂン",
        "jing" to "ヂン",
        "jiong" to "ヂョン",
        "jiu" to "ヂュウ",
        "ju" to "ヂュ",
        "juan" to "ヂュエン",
        "jue" to "ヂュエ",
        "jun" to "ヂュン",
        "jv" to "ヂュ",
        "jvan" to "ヂュエン",
        "jve" to "ヂュエ",
        "jvn" to "ヂュン",
        "ka" to "カ",
        "kai" to "カイ",
        "kan" to "カン",
        "kang" to "カン",
        "kao" to "カオ",
        "ke" to "コ",
        "ken" to "ケン",
        "keng" to "コン",
        "kong" to "コン",
        "kou" to "コウ",
        "ku" to "ク",
        "kua" to "クァ",
        "kuai" to "クァイ",
        "kuan" to "クァン",
        "kuang" to "クァン",
        "kui" to "クェイ",
        "kun" to "クン",
        "kuo" to "クォ",
        "la" to "ラ",
        "lai" to "ライ",
        "lan" to "ラン",
        "lao" to "ラオ",
        "le" to "ロ",
        "lei" to "レイ",
        "leng" to "ロン",
        "li" to "リ",
        "lia" to "リャ",
        "lian" to "リェン",
        "liang" to "リャン",
        "liao" to "リャオ",
        "lie" to "リェ",
        "lin" to "リン",
        "ling" to "リン",
        "liu" to "リュウ",
        "long" to "ロン",
        "lou" to "ロウ",
        "lu" to "ル",
        "luan" to "ルァン",
        "lun" to "ルン",
        "luo" to "ルォ",
        "lv" to "ルュ",
        "lve" to "ルュエ",
        "m" to "ム",
        "ma" to "マ",
        "mai" to "マイ",
        "man" to "マン",
        "mang" to "マン",
        "mao" to "マオ",
        "me" to "マ",
        "mei" to "メイ",
        "men" to "メン",
        "meng" to "モン",
        "mi" to "ミ",
        "mian" to "ミェン",
        "miao" to "ミャオ",
        "mie" to "ミェ",
        "min" to "ミン",
        "ming" to "ミン",
        "miu" to "ミュウ",
        "mo" to "モ",
        "mou" to "モウ",
        "mu" to "ム",
        "n" to "ン",
        "na" to "ナ",
        "nai" to "ナイ",
        "nan" to "ナン",
        "nang" to "ナン",
        "nao" to "ナオ",
        "ne" to "ノ",
        "nei" to "ネイ",
        "nen" to "ネン",
        "neng" to "ノン",
        "ng" to "ン",
        "ni" to "ニ",
        "nian" to "ニェン",
        "niang" to "ニャン",
        "niao" to "ニャオ",
        "nie" to "ニェ",
        "nin" to "ニン",
        "ning" to "ニン",
        "niu" to "ニュウ",
        "nong" to "ノン",
        "nou" to "ノウ",
        "nu" to "ヌ",
        "nuan" to "ヌァン",
        "nuo" to "ヌォ",
        "nv" to "ヌュ",
        "nve" to "ヌュエ",
        "o" to "オ",
        "ou" to "オウ",
        "pa" to "パ",
        "pai" to "パイ",
        "pan" to "パン",
        "pang" to "パン",
        "pao" to "パオ",
        "pei" to "ペイ",
        "pen" to "ペン",
        "peng" to "ポン",
        "pi" to "ピ",
        "pian" to "ピェン",
        "piao" to "ピャオ",
        "pie" to "ピェ",
        "pin" to "ピン",
        "ping" to "ピン",
        "po" to "ポ",
        "pu" to "プ",
        "qi" to "チ",
        "qia" to "チャ",
        "qian" to "チェン",
        "qiang" to "チャン",
        "qiao" to "チャオ",
        "qie" to "チェ",
        "qin" to "チン",
        "qing" to "チン",
        "qiong" to "チョン",
        "qiu" to "チュウ",
        "qu" to "チュ",
        "quan" to "チュエン",
        "que" to "チュエ",
        "qun" to "チュン",
        "qv" to "チュ",
        "qvan" to "チュエン",
        "qve" to "チュエ",
        "qvn" to "チュン",
        "ran" to "ルャン",
        "rang" to "ルャン",
        "rao" to "ルャオ",
        "re" to "ルェ",
        "ren" to "ルェン",
        "reng" to "ルョン",
        "ri" to "ルィ",
        "rong" to "ロン",
        "rou" to "ルュウ",
        "ru" to "ル",
        "ruan" to "ルァン",
        "rui" to "ルェイ",
        "run" to "ルン",
        "ruo" to "ルォ",
        "sa" to "サ",
        "sai" to "サイ",
        "san" to "サン",
        "sang" to "サン",
        "sao" to "サオ",
        "se" to "ソ",
        "sen" to "セン",
        "seng" to "ソン",
        "sha" to "シャ",
        "shai" to "シャイ",
        "shan" to "シャン",
        "shang" to "シャン",
        "shao" to "シャオ",
        "she" to "シェ",
        "shen" to "シェン",
        "sheng" to "ション",
        "shi" to "シィ",
        "shou" to "シュウ",
        "shu" to "シュ",
        "shua" to "シュァ",
        "shuai" to "シュァイ",
        "shuan" to "シュァン",
        "shuang" to "シュァン",
        "shui" to "シュェイ",
        "shun" to "シュン",
        "shuo" to "シュォ",
        "si" to "スィ",
        "song" to "ソン",
        "sou" to "ソウ",
        "su" to "ス",
        "suan" to "スァン",
        "sui" to "スェイ",
        "sun" to "スン",
        "suo" to "ソォ",
        "ta" to "タ",
        "tai" to "タイ",
        "tan" to "タン",
        "tang" to "タン",
        "tao" to "タオ",
        "te" to "ト",
        "teng" to "トン",
        "ti" to "ティ",
        "tian" to "ティェン",
        "tiao" to "ティャオ",
        "tie" to "ティェ",
        "ting" to "ティン",
        "tong" to "トン",
        "tou" to "トウ",
        "tu" to "ト",
        "tuan" to "トァン",
        "tui" to "トェイ",
        "tun" to "トン",
        "tuo" to "トォ",
        "wa" to "ワ",
        "wai" to "ワイ",
        "wan" to "ワン",
        "wang" to "ワン",
        "wei" to "ウェイ",
        "wen" to "ウン",
        "weng" to "ウォン",
        "wo" to "ウォ",
        "wu" to "ウ",
        "xi" to "シ",
        "xia" to "シャ",
        "xian" to "シェン",
        "xiang" to "シャン",
        "xiao" to "シャオ",
        "xie" to "シェ",
        "xin" to "シン",
        "xing" to "シン",
        "xiong" to "ション",
        "xiu" to "シュウ",
        "xu" to "シュ",
        "xuan" to "シュエン",
        "xue" to "シュエ",
        "xun" to "シュン",
        "xv" to "シュ",
        "xvan" to "シュエン",
        "xve" to "シュエ",
        "xvn" to "シュン",
        "ya" to "ヤ",
        "yan" to "イェン",
        "yang" to "ヤン",
        "yao" to "ヤオ",
        "ye" to "イェ",
        "yi" to "イ",
        "yin" to "イン",
        "ying" to "イン",
        "yong" to "ヨン",
        "you" to "ヨウ",
        "yu" to "ユ",
        "yuan" to "ユエン",
        "yue" to "ユエ",
        "yun" to "ユン",
        "za" to "ザ",
        "zai" to "ザイ",
        "zan" to "ザン",
        "zang" to "ザン",
        "zao" to "ザオ",
        "ze" to "ゾ",
        "zei" to "ゼイ",
        "zen" to "ゼン",
        "zeng" to "ゾン",
        "zha" to "ヂャ",
        "zhai" to "ヂャイ",
        "zhan" to "ヂャン",
        "zhang" to "ヂャン",
        "zhao" to "ヂャオ",
        "zhe" to "ヂェ",
        "zhen" to "ヂェン",
        "zheng" to "ヂョン",
        "zhi" to "ヂィ",
        "zhong" to "ヂョン",
        "zhou" to "ヂュウ",
        "zhu" to "ヂュ",
        "zhua" to "ヂュァ",
        "zhuai" to "ヂュァイ",
        "zhuan" to "ヂュァン",
        "zhuang" to "ヂュァン",
        "zhui" to "ヂュェイ",
        "zhun" to "ヂュン",
        "zhuo" to "ヂュォ",
        "zi" to "ザィ",
        "zong" to "ゾン",
        "zou" to "ゾウ",
        "zu" to "ズ",
        "zuan" to "ズァン",
        "zui" to "ズェイ",
        "zun" to "ズン",
        "zuo" to "ズァ",
    )

    /** 中文标点 → 日文标点。 */
    private val punctuation: Map<Char, Char> = mapOf(
        '，' to '、', '。' to '。', '！' to '!', '？' to '?',
        '：' to ':', '；' to ';', '、' to '、',
    )

    /** 带调拼音的字母 → 不带调的字母；`ü` 统一写成 `v`（音节表用 v 表示撮口）。 */
    private val toneMarks: Map<Char, Char> = mapOf(
        'ā' to 'a', 'á' to 'a', 'ǎ' to 'a', 'à' to 'a',
        'ē' to 'e', 'é' to 'e', 'ě' to 'e', 'è' to 'e',
        'ī' to 'i', 'í' to 'i', 'ǐ' to 'i', 'ì' to 'i',
        'ō' to 'o', 'ó' to 'o', 'ǒ' to 'o', 'ò' to 'o',
        'ū' to 'u', 'ú' to 'u', 'ǔ' to 'u', 'ù' to 'u',
        'ǖ' to 'v', 'ǘ' to 'v', 'ǚ' to 'v', 'ǜ' to 'v',
        'ü' to 'v', 'ń' to 'n', 'ň' to 'n', 'ǹ' to 'n', 'ḿ' to 'm',
    )

    // ------------------------------------------------------------------
    // 拼音 / 文本判定
    // ------------------------------------------------------------------

    /** 去声调、去数字、统一小写。`líng` → `ling`，`nǚ` → `nv`。 */
    fun stripTones(raw: String): String {
        val out = StringBuilder(raw.length)
        for (original in raw.trim()) {
            val ch = original.lowercaseChar()
            val mapped = toneMarks[ch]
            when {
                mapped != null -> out.append(mapped)
                ch.isDigit() -> Unit // 尾部声调数字
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    /** 一个拼音音节 → 片假名；表里没有的音节原样保留（和 cn2kana 的回退一致）。 */
    fun pinyinToKana(pinyin: String): String {
        val units = stripTones(pinyin).split(' ').filter { it.isNotEmpty() }
        if (units.isEmpty()) return ""
        return buildString {
            units.forEach { unit -> append(syllables[unit] ?: unit) }
        }
    }

    fun hasHan(text: String): Boolean = text.any { isHan(it) }

    /** 文本里有没有假名——有的话就是日语，不能按中文读。 */
    fun hasKana(text: String): Boolean = text.any { ch ->
        ch in 'ぁ'..'ゖ' || ch in 'ァ'..'ヶ' || ch == 'ー' || ch == 'ヽ' || ch == 'ヾ'
    }

    fun isHan(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF
    }

    /** 判断文本要不要走普通话近似：有汉字、且一个假名都没有。 */
    fun shouldConvert(text: String): Boolean = hasHan(text) && !hasKana(text)

    /**
     * 歌词编辑框的单音节校验：假名照旧；纯汉字（没有假名）也算合法，
     * 因为它会被转成片假名再唱。
     */
    fun singablePart(part: String): Boolean =
        Kana.isSingable(part) || (hasHan(part) && !hasKana(part))

    // ------------------------------------------------------------------
    // 转换
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 朗读用的语音计划（0.42.0）
    // ------------------------------------------------------------------

    /** 一个普通话音节：片假名 + 声调（1–4，轻声 0）。 */
    data class Syllable(val kana: String, val tone: Int)

    /**
     * 朗读计划：`kana` 里音节之间插入了 `、`，让引擎把每个音节切成独立 accent phrase。
     *
     * 为什么要插：桌面实测（2026-12-10）表明同一个 accent phrase 内的音高会被插值抹平，
     * 「妈麻马骂」写进去的四个声调目标最后只剩一条平线；切成短语后每个目标点才落得下来。
     * [synthetic] 记录每个分隔符是不是我们插的（true），标点带来的停顿（false）不动它。
     */
    data class SpeechPlan(
        val kana: String,
        val syllables: List<Syllable>,
        val synthetic: List<Boolean>,
    )

    /**
     * 把一段文本转成片假名。
     *
     * 汉字按「最长四字词组 → 单字」的顺序查表：先试当前位置起 4/3/2 个字是否命中词组，
     * 命中就整词按词组读音转，否则退回单字表。词表里查不到的字原样保留（引擎会按日语读它）。
     * 非汉字字符只做标点替换，其他（字母、数字、换行）原样透传。
     */
    /** 文本扫描结果：一边是假名，一边是声调；两者只在汉字处推进。 */
    private sealed class Token {
        data class Han(val kana: String, val tone: Int) : Token()
        data class Raw(val text: String) : Token()
    }

    private fun tokenize(
        text: String,
        chars: Map<Char, String>,
        phrases: Map<String, List<String>>,
    ): List<Token> {
        val out = mutableListOf<Token>()
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (!isHan(ch)) {
                out.add(Token.Raw(punctuation[ch]?.toString() ?: ch.toString()))
                index++
                continue
            }
            var consumed = 0
            val maxLength = minOf(4, text.length - index)
            for (length in maxLength downTo 2) {
                val word = text.substring(index, index + length)
                if (!word.all { isHan(it) }) continue
                val reading = phrases[word]
                if (reading != null) {
                    // 词组里的每个音节单独成项，声调也逐个跟着走
                    reading.forEach { pinyin ->
                        out.add(Token.Han(pinyinToKana(pinyin), tonedTone(pinyin)))
                    }
                    consumed = length
                    break
                }
            }
            if (consumed == 0) {
                val reading = chars[ch]
                out.add(
                    Token.Han(
                        reading?.let { pinyinToKana(it) } ?: ch.toString(),
                        reading?.let { tonedTone(it) } ?: 0,
                    )
                )
                consumed = 1
            }
            index += consumed
        }
        return out
    }

    /** `ma4` → 4，`ma` → 0（轻声）。 */
    fun tonedTone(pinyin: String): Int {
        val last = pinyin.trim().lastOrNull() ?: return 0
        val tone = last - '0'
        return if (tone in 1..4) tone else 0
    }

    fun convert(
        text: String,
        chars: Map<Char, String>,
        phrases: Map<String, List<String>>,
    ): String {
        val out = StringBuilder(text.length * 2)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (!isHan(ch)) {
                out.append(punctuation[ch] ?: ch)
                index++
                continue
            }
            var consumed = 0
            val maxLength = minOf(4, text.length - index)
            for (length in maxLength downTo 2) {
                val word = text.substring(index, index + length)
                if (!word.all { isHan(it) }) continue
                val reading = phrases[word]
                if (reading != null) {
                    reading.forEach { out.append(pinyinToKana(it)) }
                    consumed = length
                    break
                }
            }
            if (consumed == 0) {
                val reading = chars[ch]
                if (reading != null) out.append(pinyinToKana(reading)) else out.append(ch)
                consumed = 1
            }
            index += consumed
        }
        return out.toString()
    }

    /**
     * 朗读用的计划（0.42.0）：假名 + 每个音节的声调 + 哪些停顿是我们插的。
     *
     * 与 [engine] 的区别：这里在音节之间插入 `、`，让引擎把每个音节切成独立 accent phrase，
     * 声调才不会被句内插值抹平；唱歌链路仍然走 [engine]，歌词不能被切开。
     *
     * 开关（[UiPrefs.zhTone]）关着、文本里没有汉字、词表没加载好时返回 null，调用方回落到原路径。
     */
    fun speechPlan(text: String): SpeechPlan? {
        val context = appContext ?: return null
        if (!UiPrefs.zhTone(context)) return null
        if (!shouldConvert(text)) return null
        val dictionary = dictionary() ?: return null
        return planOf(text, dictionary.chars, dictionary.phrases)
    }

    /**
     * [speechPlan] 的纯函数版本：只吃词表和文本，不读偏好、不碰 Context，方便单测。
     * 没有汉字可转时返回 null。
     */
    fun planOf(
        text: String,
        chars: Map<Char, String>,
        phrases: Map<String, List<String>>,
    ): SpeechPlan? {
        val tokens = tokenize(text, chars, phrases)
        if (tokens.none { it is Token.Han }) return null

        val kana = StringBuilder(text.length * 3)
        val syllables = mutableListOf<Syllable>()
        val synthetic = mutableListOf<Boolean>()
        var previousWasHan = false
        tokens.forEach { token ->
            when (token) {
                is Token.Han -> {
                    if (previousWasHan) {
                        kana.append('、')
                        synthetic.add(true)
                    }
                    kana.append(token.kana)
                    syllables.add(Syllable(token.kana, token.tone))
                    previousWasHan = true
                }
                is Token.Raw -> {
                    kana.append(token.text)
                    when (token.text) {
                        "、", "。", "?", "!", ":", ";" -> synthetic.add(false)
                    }
                    previousWasHan = false
                }
            }
        }
        return SpeechPlan(kana.toString(), syllables, synthetic)
    }

    /**
     * 合成前的入口：满足「开了开关、有汉字、没有假名、词表可用」才替换，否则原样返回。
     *
     * 聊天、单句合成、安卓 TTS、唱歌四条链路都走这里，行为才一致。
     */
    fun engine(text: String): String {
        val context = appContext ?: return text
        if (!UiPrefs.zhToJa(context)) return text
        if (!shouldConvert(text)) return text
        val dictionary = dictionary() ?: return text
        return convert(text, dictionary.chars, dictionary.phrases)
    }

    // ------------------------------------------------------------------
    // 内置词表（assets/zh/*.tsv，构建时由 pypinyin 数据生成）
    // ------------------------------------------------------------------

    private class Dictionary(
        val chars: Map<Char, String>,
        val phrases: Map<String, List<String>>,
    )

    @Volatile private var loaded: Dictionary? = null

    private fun dictionary(): Dictionary? {
        loaded?.let { return it }
        val context = appContext ?: return null
        synchronized(this) {
            loaded?.let { return it }
            val parsed = runCatching { load(context) }.getOrNull() ?: return null
            loaded = parsed
            return parsed
        }
    }

    private fun load(context: Context): Dictionary {
        val chars = HashMap<Char, String>(28000)
        context.assets.open("zh/chars.tsv").use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    if (line.length >= 3 && line[1] == '\t') {
                        chars[line[0]] = line.substring(2)
                    }
                }
            }
        }
        val phrases = HashMap<String, List<String>>(40000)
        context.assets.open("zh/phrases.tsv").use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || tab >= line.length - 1) return@forEach
                    val word = line.substring(0, tab)
                    val reading = line.substring(tab + 1).split(' ')
                    if (word.all { isHan(it) } && reading.all { it.isNotEmpty() }) {
                        phrases[word] = reading
                    }
                }
            }
        }
        return Dictionary(chars, phrases)
    }
}
