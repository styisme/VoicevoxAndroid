package com.styisme.voicevoxport

import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import jp.hiroshiba.voicevoxcore.FramePhoneme
import jp.hiroshiba.voicevoxcore.Mora
import jp.hiroshiba.voicevoxcore.Note
import jp.hiroshiba.voicevoxcore.Score
import jp.hiroshiba.voicevoxcore.StyleType
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * VOICEVOX ENGINE 官方 HTTP API 的**服务端实现**（0.18.0）。
 *
 * 与 [LocalApiServer] 里那套 `/v1/…`（UtauTTS 外部声库协议）并存：
 * `/v1/…` 是给 UtauTTS 用的私有形状，这里是给「任何按 VOICEVOX ENGINE 协议写的客户端」用的官方形状，
 * 路径、字段名、状态码都照 ENGINE 0.17.1 的 `openapi.json` 来，根路径下直接暴露，
 * 所以 `http://127.0.0.1:8765/audio_query?text=...&speaker=0` 这类请求可以直接打到手机上。
 *
 * 覆盖的端点（够让 VOICEVOX 客户端 / 各类朗读插件走完「查询 → 改参数 → 合成」）：
 *
 * - `GET  /version` `/supported_devices` `/engine_manifest` `/speakers` `/speaker_info` `/models` `/setting`
 * - `POST /audio_query` `/accent_phrases` `/morphable_targets` `/validate_kana` `/audio_query_from_preset`
 * - `POST /synthesis` `/multi_synthesis` `/cancellable_synthesis` `/connect_waves`
 * - `POST /sing_frame_audio_query` `/frame_synthesis` `/sing_frame_f0` `/sing_frame_volume`
 * - `POST /initialize_speaker` `GET /is_initialized_speaker`
 *
 * 没做的：`/user_dict*`（用户词典写在 core 里要单独的 dict 文件，本 App 的朗读参数走自己的设置页），
 * 以及 `/add_preset` 之类的预设管理——它们都返回 501 并带明确的 `error_name`，客户端不会崩。
 */
object EngineApi {

    /** 与 `voicevoxcore` 的版本保持一致；官方客户端只在 `/version` 上做展示。 */
    const val ENGINE_VERSION = "0.17.1"

    data class Reply(val status: Int, val contentType: String, val bytes: ByteArray)

    private class ApiError(
        val status: Int,
        val errorName: String,
        val detail: String,
    ) : RuntimeException(detail)

    /** 官方 API 的路径集合；命中就交给本对象，不再走 UtauTTS 那套 `/v1/…`。 */
    private val ROUTES = setOf(
        "/version", "/supported_devices", "/engine_manifest", "/speakers", "/speaker_info", "/models",
        "/audio_query", "/accent_phrases", "/morphable_targets", "/validate_kana", "/audio_query_from_preset",
        "/synthesis", "/multi_synthesis", "/cancellable_synthesis", "/connect_waves",
        "/sing_frame_audio_query", "/frame_synthesis", "/sing_frame_f0", "/sing_frame_volume",
        "/initialize_speaker", "/is_initialized_speaker", "/setting", "/user_dict", "/user_dict_word",
        "/presets", "/add_preset", "/delete_preset",
        "/import_user_dict",
    )

    fun handles(path: String): Boolean = path.lowercase(Locale.ROOT) in ROUTES

    fun handle(
        engine: VoicevoxEngine?,
        method: String,
        path: String,
        query: Map<String, String>,
        body: String,
    ): Reply {
        return try {
            route(engine, method, path.lowercase(Locale.ROOT), query, body)
        } catch (e: ApiError) {
            error(e.status, e.errorName, e.detail)
        } catch (e: Throwable) {
            LogStore.error("api", e)
            error(500, "internal_error", e.message ?: e.javaClass.simpleName)
        }
    }

    private fun route(
        engine: VoicevoxEngine?,
        method: String,
        path: String,
        query: Map<String, String>,
        body: String,
    ): Reply = when (path) {
        "/version" -> {
            need(method, "GET")
            jsonString(ENGINE_VERSION)
        }
        "/supported_devices" -> {
            need(method, "GET")
            json(JSONObject().put("cpu", true).put("cuda", false).put("dml", false))
        }
        "/engine_manifest" -> {
            need(method, "GET")
            json(manifest())
        }
        "/speakers" -> {
            need(method, "GET")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            json(speakers(engine))
        }
        "/models" -> {
            // 已废弃，但老客户端还在用
            need(method, "GET")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val array = JSONArray()
            for (character in engine.characters) {
                val styles = JSONArray()
                character.styles.forEach { style ->
                    styles.put(JSONObject().put("name", style.name).put("id", style.id))
                }
                array.put(JSONObject().put("name", character.name).put("styles", styles))
            }
            json(array)
        }
        "/speaker_info" -> {
            need(method, "GET")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            json(speakerInfo(engine, query["speaker_uuid"] ?: ""))
        }
        "/audio_query" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val text = query["text"]?.trim().orEmpty()
            if (text.isEmpty()) throw ApiError(400, "text_required", "query parameter \"text\" is required")
            val style = styleOf(engine, query["speaker"])
            val kana = query["is_kana"]?.toBoolean() == true
            json(audioQueryJson(engine.audioQuery(text, style, kana)))
        }
        "/accent_phrases" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val text = query["text"]?.trim().orEmpty()
            if (text.isEmpty()) throw ApiError(400, "text_required", "query parameter \"text\" is required")
            val style = styleOf(engine, query["speaker"])
            val kana = query["is_kana"]?.toBoolean() == true
            val array = JSONArray()
            engine.accentPhrases(text, style, kana).forEach { array.put(accentPhraseJson(it)) }
            json(array)
        }
        "/morphable_targets" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            // 本移植版没有「スタイル融合」的模型信息，就如实回「都不可变形」，客户端只是不会显示该功能
            val result = JSONObject()
            for (character in engine.characters) {
                val list = JSONArray()
                character.styles.forEach { style ->
                    list.put(JSONObject().put("name", style.name).put("id", style.id))
                }
                result.put(character.speakerUuid, list)
            }
            json(result)
        }
        "/validate_kana" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val text = query["text"]?.trim().orEmpty()
            if (text.isEmpty()) throw ApiError(400, "text_required", "query parameter \"text\" is required")
            val style = styleOf(engine, query["speaker"])
            val ok = runCatching { engine.accentPhrases(text, style, true) }.isSuccess
            if (!ok) throw ApiError(422, "parse_kana", "AquesTalk 风假名写法不合法")
            json(true)
        }
        "/synthesis" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val style = styleOf(engine, query["speaker"])
            val audioQuery = parseAudioQuery(JSONObject(body.ifBlank { "{}" }))
            val wav = engine.synthesizeQuery(audioQuery, style)
            Reply(200, "audio/wav", wav)
        }
        "/cancellable_synthesis" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val style = styleOf(engine, query["speaker"])
            val audioQuery = parseAudioQuery(JSONObject(body.ifBlank { "{}" }))
            Reply(200, "audio/wav", engine.synthesizeQuery(audioQuery, style))
        }
        "/multi_synthesis" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val style = styleOf(engine, query["speaker"])
            val array = JSONArray(body.ifBlank { "[]" })
            val zip = ByteArrayOutputStream()
            ZipOutputStream(zip).use { stream ->
                for (index in 0 until array.length()) {
                    val audioQuery = parseAudioQuery(array.getJSONObject(index))
                    val wav = engine.synthesizeQuery(audioQuery, style)
                    stream.putNextEntry(ZipEntry("%03d.wav".format(index)))
                    stream.write(wav)
                    stream.closeEntry()
                }
            }
            Reply(200, "application/zip", zip.toByteArray())
        }
        "/connect_waves" -> {
            need(method, "POST")
            val array = JSONArray(body.ifBlank { "[]" })
            Reply(200, "audio/wav", connectWaves(array))
        }
        "/sing_frame_audio_query" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val teacher = styleOf(engine, query["speaker"])
            val score = parseScore(JSONObject(body.ifBlank { "{}" }))
            json(frameQueryJson(engine.createSingFrameQuery(score, teacher)))
        }
        "/frame_synthesis" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val singer = styleOf(engine, query["speaker"])
            val frameQuery = parseFrameQuery(JSONObject(body.ifBlank { "{}" }))
            Reply(200, "audio/wav", engine.frameSynthesize(frameQuery, singer))
        }
        "/sing_frame_f0" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val root = JSONObject(body.ifBlank { "{}" })
            val score = parseScore(root.getJSONObject("score"))
            val frameQuery = parseFrameQuery(root.getJSONObject("frame_audio_query"))
            val style = styleOf(engine, query["speaker"])
            val f0 = engine.singFrameF0(score, frameQuery, style)
            val array = JSONArray()
            f0.forEach { array.put(it.toDouble()) }
            json(array)
        }
        "/sing_frame_volume" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val root = JSONObject(body.ifBlank { "{}" })
            val score = parseScore(root.getJSONObject("score"))
            val frameQuery = parseFrameQuery(root.getJSONObject("frame_audio_query"))
            val style = styleOf(engine, query["speaker"])
            val volume = engine.singFrameVolume(score, frameQuery, style)
            val array = JSONArray()
            volume.forEach { array.put(it.toDouble()) }
            json(array)
        }
        "/initialize_speaker" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            styleOf(engine, query["speaker"])
            Reply(204, "text/plain; charset=utf-8", ByteArray(0))
        }
        "/is_initialized_speaker" -> {
            need(method, "GET")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            styleOf(engine, query["speaker"])
            // 模型是常驻内存的，没有「逐个说话人预热」这一步，一律 true
            json(true)
        }
        "/setting" -> {
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            when (method) {
                "GET" -> {
                    val gpu = EnginePrefs.acceleration(engine.appContext) == Acceleration.GPU
                    json(JSONObject().put("use_gpu", gpu))
                }
                "POST" -> {
                    // 官方 /setting 的请求体是 {"use_gpu": bool}。这里只改偏好，
                    // 真正的后端重建由设置页（可立刻切换）或下次启动完成——
                    // 在 HTTP 线程里重建会话要几秒，会把这次请求挂住，客户端只会看到超时。
                    val want = parseSettingWantsGpu(body, query)
                        ?: throw ApiError(400, "invalid_setting", "body must be {\"use_gpu\": true|false}")
                    EnginePrefs.setAcceleration(engine.appContext, if (want) Acceleration.GPU else Acceleration.CPU)
                    LogStore.add("api", "setting use_gpu=$want (applies on next launch or from Settings)")
                    Reply(204, "text/plain; charset=utf-8", ByteArray(0))
                }
                else -> throw ApiError(405, "method_not_allowed", "use GET or POST")
            }
        }
        "/user_dict" -> {
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val dict = UserDict.open(engine.appContext)
            when (method) {
                "GET" -> json(dict.export())
                "POST" -> {
                    val word = arg(query, "word", "surface")
                        ?: throw ApiError(400, "word_required", "query parameter \"word\" is required")
                    val pronunciation = query["pronunciation"]
                        ?: throw ApiError(400, "pronunciation_required", "query parameter \"pronunciation\" is required")
                    val entry = createEntry(dict, word, pronunciation, query)
                    engine.reloadUserDict()
                    jsonString(entry.id)
                }
                else -> throw ApiError(405, "method_not_allowed", "use GET or POST")
            }
        }
        "/user_dict_word" -> {
            // PUT 更新 / DELETE 删除，形如 /user_dict_word?uuid=...
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val dict = UserDict.open(engine.appContext)
            val uuid = query["uuid"] ?: throw ApiError(400, "uuid_required", "query parameter \"uuid\" is required")
            when (method) {
                "PUT" -> {
                    val pronunciation = query["pronunciation"]
                    if (pronunciation != null && !UserDict.isKatakana(pronunciation)) {
                        throw ApiError(422, "invalid_pronunciation", "pronunciation must be katakana: $pronunciation")
                    }
                    val type = query["word_type"]
                    if (type != null && type !in UserDict.WORD_TYPES) {
                        throw ApiError(422, "invalid_word_type", "unknown word_type: $type")
                    }
                    if (!dict.update(uuid, arg(query, "word", "surface"), pronunciation,
                            query["accent_type"]?.toIntOrNull(), type, query["priority"]?.toIntOrNull())) {
                        throw ApiError(404, "word_not_found", "no such user_dict word: $uuid")
                    }
                    engine.reloadUserDict()
                    Reply(204, "text/plain; charset=utf-8", ByteArray(0))
                }
                "DELETE" -> {
                    if (!dict.remove(uuid)) throw ApiError(404, "word_not_found", "no such user_dict word: $uuid")
                    engine.reloadUserDict()
                    Reply(204, "text/plain; charset=utf-8", ByteArray(0))
                }
                else -> throw ApiError(405, "method_not_allowed", "use PUT or DELETE")
            }
        }
        "/import_user_dict" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val root = runCatching { JSONObject(body) }.getOrElse {
                throw ApiError(400, "invalid_dict", "body must be a JSON object of uuid → word")
            }
            val override = query["override"]?.toBooleanStrictOrNull() ?: false
            val count = UserDict.open(engine.appContext).importFrom(root, override)
            engine.reloadUserDict()
            LogStore.add("api", "user_dict imported $count entries (override=$override)")
            Reply(204, "text/plain; charset=utf-8", ByteArray(0))
        }
        "/presets" -> {
            need(method, "GET")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val store = PresetStore.open(engine.appContext)
            val array = JSONArray()
            store.all().forEach { array.put(store.toJson(it)) }
            json(array)
        }
        "/add_preset" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val store = PresetStore.open(engine.appContext)
            val input = body.takeIf { it.isNotBlank() }?.let {
                runCatching { JSONObject(it) }.getOrElse {
                    throw ApiError(400, "invalid_preset", "body must be a Preset JSON object")
                }
            } ?: JSONObject()
            val name = input.optString("name").ifBlank {
                throw ApiError(400, "name_required", "preset name is required")
            }
            val preset = PresetStore.Preset(
                id = input.optInt("id", store.nextId()),
                name = name,
                speakerUuid = input.optString("speaker_uuid", ""),
                styleId = input.optInt("style_id", query["style_id"]?.toIntOrNull() ?: 0),
                speedScale = input.optDouble("speedScale", 1.0),
                pitchScale = input.optDouble("pitchScale", 0.0),
                intonationScale = input.optDouble("intonationScale", 1.0),
                volumeScale = input.optDouble("volumeScale", 1.0),
                prePhonemeLength = input.optDouble("prePhonemeLength", 0.1),
                postPhonemeLength = input.optDouble("postPhonemeLength", 0.1),
            )
            store.upsert(preset)
            LogStore.add("api", "add_preset ${preset.id} ${preset.name}")
            Reply(204, "text/plain; charset=utf-8", ByteArray(0))
        }
        "/delete_preset" -> {
            // 官方用 POST + preset_id；这里 DELETE 也收，两边都不难
            if (method != "POST" && method != "DELETE") throw ApiError(405, "method_not_allowed", "use POST or DELETE")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val store = PresetStore.open(engine.appContext)
            val id = (query["preset_id"] ?: query["id"])?.toIntOrNull()
                ?: throw ApiError(400, "preset_id_required", "query parameter \"preset_id\" is required")
            if (!store.remove(id)) throw ApiError(404, "preset_not_found", "no such preset: $id")
            Reply(204, "text/plain; charset=utf-8", ByteArray(0))
        }
        "/audio_query_from_preset" -> {
            need(method, "POST")
            val engine = engine ?: throw ApiError(503, "engine_not_ready", "no .vvm loaded")
            val text = query["text"]?.trim().orEmpty()
            if (text.isEmpty()) throw ApiError(400, "text_required", "query parameter \"text\" is required")
            val id = query["preset_id"]?.toIntOrNull()
                ?: throw ApiError(400, "preset_id_required", "query parameter \"preset_id\" is required")
            val preset = PresetStore.open(engine.appContext).find(id)
                ?: throw ApiError(404, "preset_not_found", "no such preset: $id")
            val styleId = preset.styleId.takeIf { it >= 0 } ?: styleOf(engine, query["speaker"])
            val audio = engine.audioQuery(text, styleId, isKana = false)
            audio.speedScale = preset.speedScale
            audio.pitchScale = preset.pitchScale
            audio.intonationScale = preset.intonationScale
            audio.volumeScale = preset.volumeScale
            audio.prePhonemeLength = preset.prePhonemeLength
            audio.postPhonemeLength = preset.postPhonemeLength
            json(audioQueryJson(audio))
        }
        else -> throw ApiError(404, "not_found", "unknown path $path")
    }

    // ------------------------------------------------------------------
    // 数据结构 → JSON
    // ------------------------------------------------------------------

    private fun speakers(engine: VoicevoxEngine): JSONArray {
        val array = JSONArray()
        engine.characters.forEachIndexed { index, character ->
            val styles = JSONArray()
            character.styles.forEach { style ->
                styles.put(
                    JSONObject()
                        .put("name", style.name)
                        .put("id", style.id)
                        .put("type", typeName(style.type)),
                )
            }
            array.put(
                JSONObject()
                    .put("name", character.name)
                    .put("speaker_uuid", character.speakerUuid)
                    .put("styles", styles)
                    .put("version", character.version ?: "0.0.0")
                    .put("order", character.order ?: index),
            )
        }
        return array
    }

    private fun speakerInfo(engine: VoicevoxEngine, uuid: String): JSONObject {
        val character = engine.characters.firstOrNull { it.speakerUuid == uuid || it.name == uuid }
            ?: throw ApiError(404, "speaker_not_found", "no such speaker_uuid: $uuid")
        val styleInfos = JSONArray()
        character.styles.forEach { style ->
            styleInfos.put(
                JSONObject()
                    .put("id", style.id)
                    .put("icon", "")
                    .put("portrait", JSONObject.NULL)
                    .put("voice_samples", JSONArray()),
            )
        }
        // 说实话：图标 / 立绘 / 试听是官网素材，本移植版不打包，字段留空而不是塞假图
        return JSONObject()
            .put("policy", "")
            .put("portrait", "")
            .put("style_infos", styleInfos)
    }

    private fun manifest(): JSONObject {
        val features = JSONObject()
            .put("supported_features", JSONObject())
        return JSONObject()
            .put("manifest_version", 2.0)
            .put("name", "VOICEVOX Android")
            .put("brand_name", "VOICEVOX")
            .put("uuid", "com.styisme.voicevoxport")
            .put("url", "https://github.com/styisme/VoicevoxAndroid")
            .put("icon", "")
            .put("default_sampling_rate", 24000)
            .put("frame_rate", 24000.0 / 256.0)
            .put("vvc", JSONObject().put("version", ENGINE_VERSION))
            .put(
                "dependency",
                JSONObject()
                    .put("voicevox_core", JSONObject().put("version", ENGINE_VERSION))
                    .put("onnxruntime", JSONObject().put("version", "1.17.3"))
                    .put("open_jtalk_dic", JSONObject().put("version", "1.11.1")),
            )
            .put(
                "supported_features",
                JSONObject()
                    .put("permitted_synthesis_morphing", "NOTHING")
                    .put("library_download", false),
            )
            .put("update_infos", JSONArray())
            .put("bank_infos", JSONArray())
            .put("features", features)
    }

    private fun audioQueryJson(query: AudioQuery): JSONObject {
        val phrases = JSONArray()
        query.accentPhrases.forEach { phrases.put(accentPhraseJson(it)) }
        return JSONObject()
            .put("accent_phrases", phrases)
            .put("speedScale", query.speedScale)
            .put("pitchScale", query.pitchScale)
            .put("intonationScale", query.intonationScale)
            .put("volumeScale", query.volumeScale)
            .put("prePhonemeLength", query.prePhonemeLength)
            .put("postPhonemeLength", query.postPhonemeLength)
            .put("outputSamplingRate", query.outputSamplingRate)
            .put("outputStereo", query.outputStereo)
            .put("kana", query.kana)
    }

    private fun accentPhraseJson(phrase: AccentPhrase): JSONObject {
        val moras = JSONArray()
        phrase.moras.forEach { moras.put(moraJson(it)) }
        return JSONObject()
            .put("moras", moras)
            .put("accent", phrase.accent)
            .put("pause_mora", phrase.pauseMora?.let { moraJson(it) } ?: JSONObject.NULL)
            .put("is_interrogative", phrase.isInterrogative)
    }

    private fun moraJson(mora: Mora): JSONObject = JSONObject()
        .put("text", mora.text)
        .put("consonant", mora.consonant)
        .put("consonant_length", mora.consonantLength)
        .put("vowel", mora.vowel)
        .put("vowel_length", mora.vowelLength)
        .put("pitch", mora.pitch)

    private fun frameQueryJson(query: FrameAudioQuery): JSONObject {
        val f0 = JSONArray()
        query.f0.forEach { f0.put(it.toDouble()) }
        val volume = JSONArray()
        query.volume.forEach { volume.put(it.toDouble()) }
        val phonemes = JSONArray()
        query.phonemes.forEach { phoneme ->
            phonemes.put(
                JSONObject()
                    .put("phoneme", phoneme.phoneme)
                    .put("frame_length", phoneme.frameLength)
                    .put("note_id", phoneme.noteId),
            )
        }
        return JSONObject()
            .put("f0", f0)
            .put("volume", volume)
            .put("phonemes", phonemes)
            .put("volumeScale", query.volumeScale)
            .put("outputSamplingRate", query.outputSamplingRate)
            .put("outputStereo", query.outputStereo)
    }

    // ------------------------------------------------------------------
    // JSON → 数据结构
    // ------------------------------------------------------------------

    private fun parseAudioQuery(root: JSONObject): AudioQuery {
        val phrases = JSONArray().let { _ -> root.optJSONArray("accent_phrases") ?: JSONArray() }
        val list = mutableListOf<AccentPhrase>()
        for (i in 0 until phrases.length()) {
            list.add(parseAccentPhrase(phrases.getJSONObject(i)))
        }
        if (list.isEmpty()) throw ApiError(400, "invalid_audio_query", "accent_phrases is empty")
        val query = AudioQuery.fromAccentPhrases(list)
        query.speedScale = root.optDouble("speedScale", 1.0)
        query.pitchScale = root.optDouble("pitchScale", 0.0)
        query.intonationScale = root.optDouble("intonationScale", 1.0)
        query.volumeScale = root.optDouble("volumeScale", 1.0)
        query.prePhonemeLength = root.optDouble("prePhonemeLength", 0.1)
        query.postPhonemeLength = root.optDouble("postPhonemeLength", 0.1)
        query.outputSamplingRate = root.optInt("outputSamplingRate", 24000)
        query.outputStereo = root.optBoolean("outputStereo", false)
        runCatching { query.validate() }.onFailure {
            throw ApiError(400, "invalid_audio_query", it.message ?: "audio query rejected")
        }
        return query
    }

    private fun parseAccentPhrase(object_: JSONObject): AccentPhrase {
        val phrase = AccentPhrase()
        phrase.moras = mutableListOf<Mora>().also { list ->
            val moras = object_.optJSONArray("moras") ?: JSONArray()
            for (i in 0 until moras.length()) list.add(parseMora(moras.getJSONObject(i)))
        }
        phrase.accent = object_.optInt("accent", 1)
        val pause = object_.optJSONObject("pause_mora")
        phrase.pauseMora = pause?.let { parseMora(it) }
        phrase.isInterrogative = object_.optBoolean("is_interrogative", false)
        return phrase
    }

    private fun parseMora(object_: JSONObject): Mora {
        val mora = Mora()
        mora.text = object_.optString("text", "・")
        mora.consonant = if (object_.isNull("consonant")) null else object_.optString("consonant", "")
        mora.consonantLength = if (object_.isNull("consonant_length")) null else object_.optDouble("consonant_length", 0.0)
        mora.vowel = object_.optString("vowel", "a")
        mora.vowelLength = object_.optDouble("vowel_length", 0.0)
        mora.pitch = object_.optDouble("pitch", 0.0)
        return mora
    }

    private fun parseScore(root: JSONObject): Score {
        val notes = JSONArray().let { _ -> root.optJSONArray("notes") ?: JSONArray() }
        val list = mutableListOf<Note>()
        for (i in 0 until notes.length()) {
            val note = notes.getJSONObject(i)
            val key = if (note.isNull("key")) null else note.optInt("key", 60).toByte()
            val id = if (note.isNull("id")) null else note.optString("id", "")
            list.add(Note(id, key, note.optString("lyric", ""), note.optLong("frame_length", 0L)))
        }
        if (list.isEmpty()) throw ApiError(400, "invalid_score", "notes is empty")
        val score = Score(list)
        runCatching { score.validate() }.onFailure {
            throw ApiError(400, "invalid_score", it.message ?: "score rejected")
        }
        return score
    }

    private fun parseFrameQuery(root: JSONObject): FrameAudioQuery {
        val f0Array = root.optJSONArray("f0") ?: JSONArray()
        val f0 = FloatArray(f0Array.length()) { f0Array.optDouble(it, 0.0).toFloat() }
        val volumeArray = root.optJSONArray("volume") ?: JSONArray()
        val volume = FloatArray(volumeArray.length()) { volumeArray.optDouble(it, 0.0).toFloat() }
        val phonemes = mutableListOf<FramePhoneme>()
        val phonemeArray = root.optJSONArray("phonemes") ?: JSONArray()
        for (i in 0 until phonemeArray.length()) {
            val item = phonemeArray.getJSONObject(i)
            phonemes.add(
                FramePhoneme(
                    item.optString("phoneme", "pau"),
                    item.optLong("frame_length", 0L),
                    if (item.isNull("note_id")) null else item.optString("note_id", ""),
                ),
            )
        }
        if (f0.isEmpty() || phonemes.isEmpty()) {
            throw ApiError(400, "invalid_frame_audio_query", "f0 / phonemes is empty")
        }
        return FrameAudioQuery(
            f0,
            volume,
            phonemes,
            root.optDouble("volumeScale", 1.0).toFloat(),
            root.optInt("outputSamplingRate", 24000),
            root.optBoolean("outputStereo", false),
        )
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun styleOf(engine: VoicevoxEngine, raw: String?): Int {
        val id = raw?.toIntOrNull()
            ?: throw ApiError(400, "speaker_required", "query parameter \"speaker\" is required")
        if (engine.styles.none { it.styleId == id }) {
            throw ApiError(404, "style_not_found", "no such speaker / style id: $id")
        }
        return id
    }

    private fun typeName(type: StyleType): String = when (type) {
        StyleType.TALK -> "talk"
        StyleType.SINGING_TEACHER -> "singing_teacher"
        StyleType.FRAME_DECODE -> "frame_decode"
        StyleType.SING -> "sing"
        StyleType.STREAMING_TALK -> "talk"
        else -> "talk"
    }

    /** `/connect_waves`：把 base64 编码的多段 WAV 首尾接起来（官方用它拼接分段合成结果）。 */
    private fun connectWaves(array: JSONArray): ByteArray {
        val pcm = ByteArrayOutputStream()
        var rate = 24000
        var channels = 1
        for (i in 0 until array.length()) {
            val bytes = android.util.Base64.decode(array.getString(i), android.util.Base64.DEFAULT)
            val range = dataRange(bytes) ?: throw ApiError(400, "invalid_wave", "wave #$i has no data chunk")
            rate = readIntLe(bytes, 24)
            channels = readShortLe(bytes, 22)
            pcm.write(bytes, range.first, range.last - range.first + 1)
        }
        val body = pcm.toByteArray()
        val out = ByteArray(44 + body.size)
        "RIFF".toByteArray().copyInto(out, 0)
        putInt(out, 4, 36 + body.size)
        "WAVE".toByteArray().copyInto(out, 8)
        "fmt ".toByteArray().copyInto(out, 12)
        putInt(out, 16, 16)
        putShort(out, 20, 1)
        putShort(out, 22, channels)
        putInt(out, 24, rate)
        putInt(out, 28, rate * 2 * channels)
        putShort(out, 32, 2 * channels)
        putShort(out, 34, 16)
        "data".toByteArray().copyInto(out, 36)
        putInt(out, 40, body.size)
        body.copyInto(out, 44)
        return out
    }

    private fun dataRange(wav: ByteArray): IntRange? {
        var position = 12
        while (position + 8 <= wav.size) {
            val id = String(wav, position, 4, Charsets.US_ASCII)
            val size = readIntLe(wav, position + 4)
            if (id == "data") {
                val start = position + 8
                return start until (start + size).coerceAtMost(wav.size)
            }
            position += 8 + size + (size and 1)
        }
        return null
    }

    private fun readIntLe(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or
            ((source[offset + 1].toInt() and 0xFF) shl 8) or
            ((source[offset + 2].toInt() and 0xFF) shl 16) or
            ((source[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLe(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or ((source[offset + 1].toInt() and 0xFF) shl 8)

    private fun putInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun putShort(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun need(method: String, expected: String) {
        if (!method.equals(expected, true)) throw ApiError(405, "method_not_allowed", "use $expected")
    }

    private fun json(value: Any): Reply =
        Reply(200, "application/json", value.toString().toByteArray(Charsets.UTF_8))

    /** `/setting` 的写入：body 支持 JSON，也允许 `use_gpu=true` 这种老式查询参数。 */
    private fun parseSettingWantsGpu(body: String, query: Map<String, String>): Boolean? {
        if (body.isNotBlank()) {
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
            if (!o.has("use_gpu")) return null
            return o.optBoolean("use_gpu")
        }
        return query["use_gpu"]?.toBooleanStrictOrNull()
    }

    /** 兼容官方的两套参数名（`word` / 老版本的 `surface`）。 */
    private fun arg(query: Map<String, String>, vararg names: String): String? =
        names.firstNotNullOfOrNull { query[it]?.takeIf { v -> v.isNotBlank() } }

    private fun createEntry(
        dict: UserDict,
        word: String,
        pronunciation: String,
        query: Map<String, String>,
    ): UserDict.Entry {
        if (!UserDict.isKatakana(pronunciation)) {
            throw ApiError(422, "invalid_pronunciation", "pronunciation must be katakana: $pronunciation")
        }
        val type = query["word_type"] ?: UserDict.WORD_TYPE_DEFAULT
        if (type !in UserDict.WORD_TYPES) throw ApiError(422, "invalid_word_type", "unknown word_type: $type")
        val priority = query["priority"]?.toIntOrNull() ?: UserDict.PRIORITY_DEFAULT
        if (priority !in UserDict.PRIORITY_MIN..UserDict.PRIORITY_MAX) {
            throw ApiError(422, "invalid_priority", "priority must be ${UserDict.PRIORITY_MIN}..${UserDict.PRIORITY_MAX}")
        }
        val accent = query["accent_type"]?.toIntOrNull() ?: 0
        return dict.add(word, pronunciation, accent, type, priority)
    }

    private fun jsonString(value: String): Reply =
        Reply(200, "application/json", JSONObject.quote(value).toByteArray(Charsets.UTF_8))

    private fun error(status: Int, name: String, detail: String): Reply =
        Reply(
            status,
            "application/json",
            JSONObject().put("error_name", name).put("detail", detail).toString().toByteArray(Charsets.UTF_8),
        )

    /** `a=1&b=2` → map；值按 UTF-8 百分号解码，`+` 当空格。 */
    fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val map = HashMap<String, String>()
        raw.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            map[decode(key)] = decode(value)
        }
        return map
    }

    private fun decode(text: String): String =
        runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
}
