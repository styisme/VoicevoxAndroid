package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import jp.hiroshiba.voicevoxcore.Mora
import org.json.JSONArray
import org.json.JSONObject

/**
 * 韵律（アクセント句）的结构化模型（0.45.0）。
 *
 * 为什么不用 `AudioQuery` 直接做编辑载体：
 * 1. 它是 JNI 对象，单元测试里造不出来；把「改成什么样」的逻辑放在纯数据层，才能被 180+ 例单测覆盖；
 * 2. 编辑页需要「先改结构、再试听、再决定保存」，中间态必须能落盘（`VoiceEdit.prosody` 存 JSON），
 *    JNI 对象没法序列化进草稿。
 *
 * 语义与 VOICEVOX 编辑器一致：
 * - [ProsodyPhrase.accent] 是**声调核**的位置，1 起算（= 1 表示第一个音节就是核，之后下降）；
 * - 切分（[split]）把一句断成两句，右边那句的核按原位置折算；
 * - 合并（[merge]）把两句接成一句，核的序号相加（后句的核相对后句 1 起算，接到前句后面就变成 `a1 + a2 - 1`）；
 * - 停顿 mora 只挂在句尾，切分时跟着右句走，合并时取右句的（左句原来那个句尾停顿就不存在了）。
 */
data class ProsodyMora(
    val text: String,
    val vowel: String,
    val vowelLength: Double,
    /** 对数音高（ln Hz）；0.0 = 无声化音节。 */
    val pitch: Double,
    val consonant: String? = null,
    val consonantLength: Double? = null,
)

data class ProsodyPhrase(
    val moras: List<ProsodyMora>,
    val accent: Int = 1,
    val pause: ProsodyMora? = null,
    val interrogative: Boolean = false,
)

data class ProsodyModel(val phrases: List<ProsodyPhrase>) {

    /** 所有音节（不含停顿）按句顺序摊平后的数量；`VoiceEdit` 的逐音节下标就按这个数计。 */
    val moraCount: Int get() = phrases.sumOf { it.moras.size }

    // ------------------------------------------------------------------
    // 结构编辑
    // ------------------------------------------------------------------

    /**
     * 在第 [phraseIndex] 句的第 [moraIndex] 个音节**前面**切一刀，断成两句。
     *
     * `moraIndex` 取 1..size-1：0 会把前半句切成空句，等于凭空插一个句界，没有意义，直接拒绝。
     */
    fun split(phraseIndex: Int, moraIndex: Int): ProsodyModel {
        val phrase = phrases.getOrNull(phraseIndex) ?: return this
        if (moraIndex !in 1 until phrase.moras.size) return this
        val left = phrase.moras.take(moraIndex)
        val right = phrase.moras.drop(moraIndex)
        // 核在左半句就留在左句；落在被切走的音节上，则右句第一个音节接核
        val leftAccent = phrase.accent.coerceIn(1, left.size)
        val rightAccent = if (phrase.accent > left.size) phrase.accent - left.size else 1
        val replacement = listOf(
            phrase.copy(moras = left, accent = leftAccent, pause = null, interrogative = false),
            ProsodyPhrase(
                moras = right,
                accent = rightAccent.coerceIn(1, right.size),
                pause = phrase.pause,
                interrogative = phrase.interrogative,
            ),
        )
        return ProsodyModel(phrases.take(phraseIndex) + replacement + phrases.drop(phraseIndex + 1))
    }

    /** 把第 [phraseIndex] 句与下一句接成一句。核序号相加，句尾换下一句的停顿。 */
    fun merge(phraseIndex: Int): ProsodyModel {
        val left = phrases.getOrNull(phraseIndex) ?: return this
        val right = phrases.getOrNull(phraseIndex + 1) ?: return this
        val total = left.moras.size + right.moras.size
        if (total == 0) return this
        val accent = (left.accent + right.accent - 1).coerceIn(1, total)
        val merged = ProsodyPhrase(
            moras = left.moras + right.moras,
            accent = accent,
            pause = right.pause,
            interrogative = right.interrogative,
        )
        return ProsodyModel(
            phrases.take(phraseIndex) + merged + phrases.drop(phraseIndex + 2),
        )
    }

    /** 改声调核位置（1 起算，超出范围的按句长夹住）。 */
    fun withAccent(phraseIndex: Int, accent: Int): ProsodyModel {
        val phrase = phrases.getOrNull(phraseIndex) ?: return this
        val safe = accent.coerceIn(1, phrase.moras.size.coerceAtLeast(1))
        return ProsodyModel(
            phrases.mapIndexed { index, item -> if (index == phraseIndex) item.copy(accent = safe) else item },
        )
    }

    /**
     * 单独改某个音节的**辅音**、**元音**长度（[moraIndex] 是句内下标）。
     *
     * 与 `VoiceEdit.moraLength` 的区别：那个是整音节等比缩放（曲线上的一个点），
     * 这里可以只拉长辅音、不动元音——「は」拉长 ⇄「あ」拉长，听感完全不同。
     */
    fun withMoraLengths(
        phraseIndex: Int,
        moraIndex: Int,
        consonantLength: Double? = null,
        vowelLength: Double? = null,
    ): ProsodyModel {
        val phrase = phrases.getOrNull(phraseIndex) ?: return this
        val mora = phrase.moras.getOrNull(moraIndex) ?: return this
        val next = mora.copy(
            consonantLength = consonantLength?.coerceIn(0.0, 2.0) ?: mora.consonantLength,
            vowelLength = vowelLength?.coerceIn(0.02, 3.0) ?: mora.vowelLength,
        )
        return replaceMora(phraseIndex, moraIndex, next)
    }

    /** 改句尾停顿长度（对应 `pauseMora.vowelLength`）。 */
    fun withPauseLength(phraseIndex: Int, seconds: Double): ProsodyModel {
        val phrase = phrases.getOrNull(phraseIndex) ?: return this
        val pause = phrase.pause ?: return this
        return ProsodyModel(
            phrases.mapIndexed { index, item ->
                if (index == phraseIndex) item.copy(pause = pause.copy(vowelLength = seconds.coerceIn(0.0, 5.0)))
                else item
            },
        )
    }

    private fun replaceMora(phraseIndex: Int, moraIndex: Int, mora: ProsodyMora): ProsodyModel =
        ProsodyModel(
            phrases.mapIndexed { index, phrase ->
                if (index != phraseIndex) phrase
                else phrase.copy(moras = phrase.moras.mapIndexed { i, item -> if (i == moraIndex) mora else item })
            },
        )

    // ------------------------------------------------------------------
    // 序列化（存进 VoiceEdit，跟着卡片走）
    // ------------------------------------------------------------------

    fun toJson(): String {
        val phrasesJson = JSONArray()
        phrases.forEach { phrase ->
            val moras = JSONArray()
            phrase.moras.forEach { moras.put(moraToJson(it)) }
            val json = JSONObject()
                .put("moras", moras)
                .put("accent", phrase.accent)
                .put("isInterrogative", phrase.interrogative)
            phrase.pause?.let { json.put("pauseMora", moraToJson(it)) }
            phrasesJson.put(json)
        }
        return JSONObject().put("accentPhrases", phrasesJson).toString()
    }

    private fun moraToJson(mora: ProsodyMora): JSONObject {
        val json = JSONObject()
            .put("text", mora.text)
            .put("vowel", mora.vowel)
            .put("vowelLength", mora.vowelLength)
            .put("pitch", mora.pitch)
        if (!mora.consonant.isNullOrEmpty()) {
            json.put("consonant", mora.consonant!!)
            json.put("consonantLength", mora.consonantLength ?: 0.0)
        }
        return json
    }

    companion object {
        val EMPTY = ProsodyModel(emptyList())

        /** 解析 [toJson] 写出的字符串；坏数据返回 null，调用方按「没有手动韵律」处理。 */
        fun fromJson(raw: String?): ProsodyModel? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(raw)
                val array = root.optJSONArray("accentPhrases") ?: return null
                val phrases = mutableListOf<ProsodyPhrase>()
                for (i in 0 until array.length()) {
                    val phrase = array.optJSONObject(i) ?: continue
                    val moras = mutableListOf<ProsodyMora>()
                    phrase.optJSONArray("moras")?.let { list ->
                        for (j in 0 until list.length()) list.optJSONObject(j)?.let { moras.add(moraFromJson(it)) }
                    }
                    if (moras.isEmpty()) continue
                    phrases.add(
                        ProsodyPhrase(
                            moras = moras,
                            accent = phrase.optInt("accent", 1).coerceIn(1, moras.size),
                            pause = phrase.optJSONObject("pauseMora")?.let { moraFromJson(it) },
                            interrogative = phrase.optBoolean("isInterrogative", false),
                        )
                    )
                }
                if (phrases.isEmpty()) null else ProsodyModel(phrases)
            }.getOrNull()
        }

        /**
         * 从 `.vvproj` 里的 `query` 对象还原结构（0.45.0）。
         *
         * 官方工程文件里每条文本都带着完整 `query`——句界、声调核、逐 mora 的辅音/元音长度都在。
         * 0.44.0 之前我们只取 text + 三个系数，等于把用户在官方编辑器里调好的语调丢了；
         * 现在把它转成 [ProsodyModel]，导入后逐 mora 明细直接变成可编辑、可合成的结构。
         *
         * @param raw [VvProj.Item.query] 存下来的 JSON；也接受直接给整份工程对象
         */
        fun fromQueryJson(raw: String?): ProsodyModel? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(raw)
                val query = if (root.has("accentPhrases")) root else root.optJSONObject("query") ?: return null
                val array = query.optJSONArray("accentPhrases") ?: return null
                if (array.length() == 0) return null
                val phrases = mutableListOf<ProsodyPhrase>()
                for (i in 0 until array.length()) {
                    val phrase = array.optJSONObject(i) ?: continue
                    val moras = mutableListOf<ProsodyMora>()
                    phrase.optJSONArray("moras")?.let { list ->
                        for (j in 0 until list.length()) list.optJSONObject(j)?.let { moras.add(moraFromJson(it)) }
                    }
                    if (moras.isEmpty()) continue
                    phrases.add(
                        ProsodyPhrase(
                            moras = moras,
                            accent = phrase.optInt("accent", 1).coerceIn(1, moras.size),
                            pause = phrase.optJSONObject("pauseMora")?.let { moraFromJson(it) },
                            interrogative = phrase.optBoolean("isInterrogative", false),
                        )
                    )
                }
                if (phrases.isEmpty()) null else ProsodyModel(phrases)
            }.getOrNull()
        }

        private fun moraFromJson(json: JSONObject): ProsodyMora = ProsodyMora(            text = json.optString("text", ""),
            vowel = json.optString("vowel", ""),
            vowelLength = json.optDouble("vowelLength", 0.05).coerceIn(0.02, 3.0),
            pitch = json.optDouble("pitch", 0.0),
            consonant = json.optString("consonant", "").takeIf { it.isNotEmpty() },
            consonantLength = if (json.has("consonantLength")) json.optDouble("consonantLength", 0.0) else null,
        )

        // ------------------------------------------------------------------
        // 与引擎对象互转
        // ------------------------------------------------------------------

        fun fromQuery(query: AudioQuery): ProsodyModel {
            val phrases = query.accentPhrases.orEmpty().map { phrase ->
                ProsodyPhrase(
                    moras = phrase.moras.orEmpty().map {
                        ProsodyMora(
                            text = it.text.orEmpty(),
                            vowel = it.vowel.orEmpty(),
                            vowelLength = it.vowelLength,
                            pitch = it.pitch,
                            consonant = it.consonant?.takeIf { name -> name.isNotEmpty() },
                            consonantLength = it.consonantLength,
                        )
                    },
                    accent = phrase.accent,
                    pause = phrase.pauseMora?.let {
                        ProsodyMora(
                            text = it.text.orEmpty(),
                            vowel = it.vowel.orEmpty(),
                            vowelLength = it.vowelLength,
                            pitch = it.pitch,
                            consonant = it.consonant?.takeIf { name -> name.isNotEmpty() },
                            consonantLength = it.consonantLength,
                        )
                    },
                    interrogative = phrase.isInterrogative,
                )
            }
            return ProsodyModel(phrases)
        }

        /**
         * 把编辑后的结构写回 `AudioQuery`。
         *
         * 只覆盖结构字段（accent / moras / 停顿 / 各音节长度），**不动** `speedScale` 等系数——
         * 那些由设置页与 `VoiceEdit` 负责，混在一起会让「语速」在两处打架。
         */
        fun applyTo(query: AudioQuery, model: ProsodyModel) {
            if (model.phrases.isEmpty()) return
            val phrases = model.phrases.map { phrase ->
                AccentPhrase().apply {
                    moras = phrase.moras.map { mora ->
                        Mora().apply {
                            text = mora.text
                            vowel = mora.vowel
                            vowelLength = mora.vowelLength.coerceIn(0.02, 3.0)
                            pitch = mora.pitch.coerceIn(0.0, 9.0)
                            mora.consonant?.let {
                                consonant = it
                                consonantLength = (mora.consonantLength ?: 0.0).coerceIn(0.0, 2.0)
                            }
                        }
                    }
                    accent = phrase.accent.coerceIn(1, phrase.moras.size.coerceAtLeast(1))
                    isInterrogative = phrase.interrogative
                    phrase.pause?.let { pause ->
                        pauseMora = Mora().apply {
                            text = pause.text
                            vowel = pause.vowel
                            vowelLength = pause.vowelLength.coerceIn(0.0, 5.0)
                            pitch = pause.pitch.coerceIn(0.0, 9.0)
                            pause.consonant?.let {
                                consonant = it
                                consonantLength = (pause.consonantLength ?: 0.0).coerceIn(0.0, 2.0)
                            }
                        }
                    }
                }
            }
            query.accentPhrases = phrases
            runCatching { query.validate() }
        }
    }
}
