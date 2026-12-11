package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import jp.hiroshiba.voicevoxcore.Mora
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * VOICEVOX 工程文件（`.vvproj`）的对话轨道互操作。
 *
 * 格式取自 VOICEVOX 编辑器实际落盘的结构（0.25.x）：
 * ```
 * { "appVersion": "0.25.2",
 *   "talk": { "audioKeys": ["uuid", ...],
 *             "audioItems": { "uuid": { "text": "...",
 *                                       "voice": { "engineId": "", "speakerId": "", "styleId": 3 },
 *                                       "query": { "accentPhrases": [...], "speedScale": 1, ... } } } },
 *   "song": { "tpqn": 480, "tempos": [], "timeSignatures": [], "tracks": {}, "trackOrder": [] } }
 * ```
 *
 * 兼容两种历史结构：老版本把 `audioKeys` / `audioItems` 放在顶层，新版本放在 `talk` 下。
 * 只处理 talk，不碰 song（歌唱轨道）。
 */
object VvProj {

    /** 导入后的一条：只留我们真正用得上的字段，逐 mora 明细交给引擎在合成时重新分析。 */
    data class Item(
        val text: String,
        val styleId: Int?,
        val speedScale: Double,
        val pitchScale: Double,
        val intonationScale: Double,
        val volumeScale: Double,
        /**
         * 原始 `query` 对象（0.45.0）。导入时不再丢弃逐 mora 明细：
         * 句界、声调核、每个音节的辅音/元音长度都在这里，交给 [ProsodyModel.fromQueryJson] 变成可编辑结构。
         */
        val query: String? = null,
    )

    data class Document(val items: List<Item>, val skipped: Int)

    /** 导出的最小单元：一条文本 + 该条用的 style + 引擎算好的 AudioQuery。 */
    data class OutItem(val text: String, val styleId: Int, val query: AudioQuery)

    // ------------------------------------------------------------------
    // 导入
    // ------------------------------------------------------------------

    @Throws(Exception::class)
    fun parse(raw: String): Document {
        val root = JSONObject(raw)
        val talk = root.optJSONObject("talk")
        val container = talk ?: root
        val audioItems = container.optJSONObject("audioItems")
            ?: throw IllegalArgumentException("audioItems is missing (not a VOICEVOX talk project)")

        val order = mutableListOf<String>()
        container.optJSONArray("audioKeys")?.let { keys ->
            for (index in 0 until keys.length()) {
                val key = keys.optString(index, "")
                if (key.isNotEmpty() && audioItems.has(key)) order.add(key)
            }
        }
        if (order.isEmpty()) {
            // audioKeys 缺失或与 audioItems 不同步时，退回对象自身的键顺序
            val iterator = audioItems.keys()
            while (iterator.hasNext()) order.add(iterator.next())
        }

        val items = mutableListOf<Item>()
        var skipped = 0
        for (key in order) {
            val entry = audioItems.optJSONObject(key) ?: continue
            val text = entry.optString("text", "")
            if (text.trim().isEmpty()) {
                skipped++
                continue
            }
            val query = entry.optJSONObject("query") ?: JSONObject()
            val voice = entry.optJSONObject("voice")
            val styleId = voice?.optInt("styleId", -1)?.takeIf { it >= 0 }
                ?: entry.optInt("styleId", -1).takeIf { it >= 0 }
            items.add(
                Item(
                    text = text,
                    styleId = styleId,
                    speedScale = query.optDouble("speedScale", 1.0),
                    pitchScale = query.optDouble("pitchScale", 0.0),
                    intonationScale = query.optDouble("intonationScale", 1.0),
                    volumeScale = query.optDouble("volumeScale", 1.0),
                    query = query.toString(),
                )
            )
        }
        if (items.isEmpty()) throw IllegalArgumentException("no usable talk item")
        return Document(items, skipped)
    }

    // ------------------------------------------------------------------
    // 导出
    // ------------------------------------------------------------------

    /**
     * @param appVersion VOICEVOX 编辑器版本，不是本应用版本；写结构对应的版本号
     */
    fun build(items: List<OutItem>, appVersion: String = "0.25.2"): String {
        val keys = JSONArray()
        val audioItems = JSONObject()
        for (item in items) {
            val key = UUID.randomUUID().toString()
            keys.put(key)
            val voice = JSONObject()
                .put("engineId", "")
                .put("speakerId", "")
                .put("styleId", item.styleId)
            audioItems.put(
                key,
                JSONObject()
                    .put("text", item.text)
                    .put("voice", voice)
                    .put("query", queryToJson(item.query)),
            )
        }
        val talk = JSONObject().put("audioKeys", keys).put("audioItems", audioItems)
        val song = JSONObject()
            .put("tpqn", 480)
            .put("tempos", JSONArray())
            .put("timeSignatures", JSONArray())
            .put("tracks", JSONObject())
            .put("trackOrder", JSONArray())
        return JSONObject()
            .put("appVersion", appVersion)
            .put("talk", talk)
            .put("song", song)
            .toString(2)
    }

    /** AudioQuery -> vvproj 里的 query 对象。字段名与编辑器一致：accentPhrases 是 camelCase。 */
    private fun queryToJson(query: AudioQuery): JSONObject {
        val phrases = JSONArray()
        query.accentPhrases?.forEach { phrase -> phrases.put(phraseToJson(phrase)) }
        val json = JSONObject()
            .put("accentPhrases", phrases)
            .put("speedScale", query.speedScale)
            .put("pitchScale", query.pitchScale)
            .put("intonationScale", query.intonationScale)
            .put("volumeScale", query.volumeScale)
            .put("prePhonemeLength", query.prePhonemeLength)
            .put("postPhonemeLength", query.postPhonemeLength)
            .put("outputSamplingRate", query.outputSamplingRate)
            .put("outputStereo", query.outputStereo)
        // 编辑器接受的空值：pauseLength 可为 null
        json.put("pauseLength", JSONObject.NULL)
        json.put("pauseLengthScale", 1.0)
        query.kana?.let { json.put("kana", it) }
        return json
    }

    private fun phraseToJson(phrase: AccentPhrase): JSONObject {
        val moras = JSONArray()
        phrase.moras?.forEach { moras.put(moraToJson(it)) }
        val json = JSONObject()
            .put("moras", moras)
            .put("accent", phrase.accent)
            .put("isInterrogative", phrase.isInterrogative)
        phrase.pauseMora?.let { json.put("pauseMora", moraToJson(it)) }
        return json
    }

    private fun moraToJson(mora: Mora): JSONObject {
        val json = JSONObject()
            .put("text", mora.text)
            .put("vowel", mora.vowel)
            .put("vowelLength", mora.vowelLength)
            .put("pitch", mora.pitch)
        // consonant 为空时按格式要求可以省略
        if (!mora.consonant.isNullOrEmpty()) {
            json.put("consonant", mora.consonant)
            json.put("consonantLength", mora.consonantLength ?: 0.0)
        }
        return json
    }
}