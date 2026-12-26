package com.styisme.voicevoxport

import android.media.AudioFormat
import android.os.Build
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 安卓系统 TTS 引擎入口（`android.intent.action.TTS_SERVICE`）。
 *
 * 装上本应用后，系统「文字转语音」里会出现 VOICEVOX，选中它之后**任何应用**调
 * `TextToSpeech.speak()` 都会走到这里：文本 → VOICEVOX CORE → WAV → PCM → SynthesisCallback。
 *
 * 这套骨架直接沿用 UtauTTS 安卓移植版验证过的做法，VOICEVOX 的差异只在合成参数上：
 * 1. 合成必须离开 Binder 回调线程，否则 onSynthesizeText 阻塞会让调用方超时判「没声音」；
 * 2. onCreate 就预热引擎（解压资产 + 加载词典/模型要几秒到十几秒），首次 speak 才不用等；
 * 3. 系统的语速/音高必须真的生效：语速换算成 speedScale，音高换算成 pitchScale；
 * 4. 长文本按句子切块，边合成边送 PCM，把「首字出声」的延迟从整段降到一句；
 * 5. 任何失败都写进 LogStore，不再出现「显示已选中但完全没声音」的静默失败。
 */
class TtsService : TextToSpeechService() {

    private companion object {
        /** 单块最大字数；超过就按句号边界攒批，减少第一块出声的等待。 */
        const val CHUNK_CHARS = 60
        /** 一次请求最多切几块，防止超长文本把服务拖死。 */
        const val MAX_CHUNKS = 64
        /** VOICEVOX CORE 固定输出 16bit 单声道，采样率默认 24kHz。 */
        const val SAMPLE_RATE = 24000

        /** 语种表收在 TtsCompat 里，`CHECK_TTS_DATA` 与这里必须同源（单测钉着）。 */
        val TTS_LANGUAGES get() = TtsCompat.LANGUAGES
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val stopRequested = AtomicBoolean(false)
    @Volatile private var generation = 0

    /** 声库（角色/スタイル）列表，引擎就绪后填充；系统枚举 Voice 时用。 */
    @Volatile private var voiceStyles: List<VoicevoxEngine.VoiceStyle> = emptyList()
    @Volatile private var warmed = false
    /**
     * 当前语种。`onGetLanguage()` 要回 ISO 639-2/T + ISO 3166-1 alpha-3 三元组，
     * 只回语言码会让系统设置页拼不出 `jpn-JPN` / `zho-CHN`，直接判「不支持」。
     */
    @Volatile private var currentLanguage: TtsCompat.LanguageSpec? = null
    @Volatile private var loadedVoiceName: String? = null

    override fun onCreate() {
        super.onCreate()
        // 系统一绑定引擎就预热：解压 160MB 资产 + 载入词典/模型。
        // 不做这一步，用户点「聆听示例」时调用方往往等不到音频就放弃了。
        worker.execute {
            val started = System.currentTimeMillis()
            try {
                val engine = VoicevoxRuntime.get(this)
                voiceStyles = engine.styles
                warmed = true
                LogStore.add("tts", "engine warm ${System.currentTimeMillis() - started}ms, ${voiceStyles.size} styles")
            } catch (error: Throwable) {
                LogStore.error("tts warm", error)
            }
        }
    }

    // ------------------------------------------------------------------
    // 语言 / 声库（系统 TTS 设置里的「首选引擎」列表读这些）
    // ------------------------------------------------------------------

    override fun onGetLanguage(): Array<String> {
        val spec = currentLanguage ?: run {
            TtsCompat.specOfLanguage(systemLanguage()) ?: TtsCompat.LANGUAGES[0]
        }
        val triple = TtsCompat.languageTriple(spec)
        LogStore.add("tts", "onGetLanguage → ${triple[0]}-${triple[1]}")
        return triple
    }

    /**
     * 把每个 角色/スタイル 暴露成一个系统 Voice，用户在系统设置里就能直接选音色。
     *
     * 0.41.1：**每个音色都按三种语言各报一条**。原来的写法把 locale 一律写成
     * `Locale.JAPANESE`，系统语言是中文时「首选引擎」页面找不到一条 zh 的 voice，
     * 于是显示「默认语言状态：不支持中文（中国）」、聆听示例变灰。
     * 名字后缀区分语种（`voicevox-3` / `voicevox-3-zh` / `voicevox-3-en`），
     * 解析时只取 `voicevox-` 后面那段数字，旧版本存下的 `voicevox-3` 仍然有效。
     *
     * 顺序按「系统语言优先 → 日语 → 其它」排：部分 ROM 不解析默认 voice，
     * 直接拿列表第一条当默认，这样中文系统上第一条一定是 zh 的。
     */
    override fun onGetVoices(): MutableList<Voice> {
        val list = mutableListOf<Voice>()
        val styles = voiceStyles
        val ordered = TTS_LANGUAGES.sortedBy { spec ->
            when {
                spec.matches(systemLanguage()) -> 0   // 系统语言排最前
                spec.lang2 == "ja" -> 1                // 引擎本体是日语规则，其次
                else -> 2
            }
        }
        // 0.42.2：三条占位名**始终**在列表里，预热前后都给。
        // 系统客户端绑定时会缓存这份列表，之后再按名字回查默认音色；
        // 只要默认名的集合在两次枚举之间变了，回查就会落空（0.42.1 的失败原因）。
        ordered.forEach { spec ->
            list.add(newVoice(TtsCompat.placeholderVoiceName(spec.suffix), spec.locale, null))
        }
        ordered.forEach { spec ->
            styles.forEach { style ->
                list.add(newVoice("voicevox-${style.styleId}${spec.suffix}", spec.locale, style.label))
            }
        }
        LogStore.add("tts", "onGetVoices → ${list.size} (styles=${styles.size})")
        return list
    }

    private fun newVoice(name: String, locale: Locale, label: String? = null): Voice =
        Voice(
            name,
            locale,
            400,                        // quality
            400,                        // latency：本地推理，按高延迟如实上报
            false,                      // requiresNetwork
            setOf(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, label ?: name),
        )

    /**
     * VOICEVOX 的文本解析是 Open JTalk（日语规则）。ja 完整支持；
     * zh/en 也报「可用」，否则大量只认 zh 的国产朗读类应用会直接判定引擎不可用而静默跳过。
     * 代价是中文/英文按日语音韵读，发音不地道 —— 这一点在 README 里如实标注了。
     *
     * 0.47.5 的定论（有真机自检数据）：返回值只能落在 **0 / 1 / 2** 上。
     * `TextToSpeechService.getDefaultVoiceNameFor()` 拿到这三个值才继续问
     * `onGetDefaultVoiceNameFor()`，其它值一律 return null → 客户端 `setLanguage()` 回
     * `LANG_NOT_SUPPORTED(-2)` → 设置页「默认语言状态：不支持中文（中国）」、「聆听示例」置灰。
     * 0.47.4 真机日志：`zho-CHN → 3`（旧常量，非法值）、`setLanguage(zh-CN)=-2`、
     * `getDefaultVoice=null`；日语回 1 恰好合法所以一直正常，把问题藏了三个版本。
     *
     * 规则：语言 + 国家完全匹配 → 2；只给语言、或国家不匹配但语言可用 → 0；其它 → -2。
     */
    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val spec = specOf(lang) ?: run {
            LogStore.add("tts", "query $lang-$country → ${TtsCompat.LANG_NOT_SUPPORTED} (unknown)")
            return TtsCompat.LANG_NOT_SUPPORTED
        }
        // 0.42.1：国家码按 ISO 3166-1 alpha-3 + alpha-2 两种写法都认。
        // 系统（含 MIUI/HyperOS）传进来的是 `zho-CHN`，0.41.1 只认 `CN`，
        // 于是「完全匹配」判不出来、退化成了 1；判定逻辑收在 TtsCompat 里，有单测钉着。
        val result = TtsCompat.availability(
            languageMatched = true,
            country = country,
            expectedCountry = spec.country2,
        )
        LogStore.add("tts", "query $lang-$country → $result")
        return result
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val result = onIsLanguageAvailable(lang, country, variant)
        if (result != TtsCompat.LANG_NOT_SUPPORTED) {
            TtsCompat.specOfLanguage(lang)?.let { currentLanguage = it }
        }
        return result
    }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val spec = specOf(lang) ?: run {
            LogStore.add("tts", "default voice $lang-$country → null (unknown language)")
            return null
        }
        // 0.42.2：不再随预热状态改口。系统客户端缓存的是绑定那一刻的 voice 列表，
        // 这里若从占位名换成真实音色名，缓存里查不到，getDefaultVoice() 就成了 null。
        // 占位名在任何枚举里都存在，合成时再落到设置页选的声库（见 synthesize）。
        val name = TtsCompat.defaultVoiceName(spec.suffix)
        LogStore.add("tts", "default voice $lang-$country → $name")
        return name
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (resolveStyleId(voiceName) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int {
        val styleId = resolveStyleId(voiceName)
        if (styleId == null) {
            LogStore.add("tts", "onLoadVoice 未知音色: $voiceName")
            return TextToSpeech.ERROR
        }
        loadedVoiceName = voiceName
        LogStore.add("tts", "onLoadVoice $voiceName → styleId=$styleId")
        return TextToSpeech.SUCCESS
    }

    /**
     * voice 名字 → styleId。
     *
     * 0.42.1 的关键修复：**引擎预热未完成时，占位名也必须能解析出一个非 null 值**。
     * 系统 `TextToSpeech.setLanguage()` 的链路是
     * `isLanguageAvailable → getDefaultVoiceNameFor → loadVoice → getVoices()`，
     * 只要 `loadVoice` 回 ERROR 就判 `LANG_NOT_SUPPORTED`——
     * MIUI/HyperOS 的「默认语言状态：不支持中文（中国）」与「聆听示例」置灰就是这么来的。
     * 旧实现返回 null，于是页面一打开（引擎还在解压资产）就是「不支持」，且不会自己恢复。
     * 现在返回 [TtsCompat.PENDING_STYLE]，loadVoice 放行，合成时再回落到真实音色。
     */
    private fun resolveStyleId(voiceName: String?): Int? =
        TtsCompat.styleIdOf(voiceName, voiceStyles.map { it.styleId })

    /** 系统当前语言（取配置里的第一条），只用来把对应语种的 voice 排到最前。 */
    private fun systemLanguage(): String {
        val locales = resources.configuration.locales
        return if (locales.isEmpty) "ja" else locales.get(0).language
    }

    private fun specOf(lang: String?): TtsCompat.LanguageSpec? = TtsCompat.specOfLanguage(lang)

    override fun onStop() {
        stopRequested.set(true)
        generation++
    }

    // ------------------------------------------------------------------
    // 合成
    // ------------------------------------------------------------------

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        val text = request?.text?.toString().orEmpty()
        if (callback == null) return
        if (text.isBlank()) {
            callback.error(TextToSpeech.ERROR_SYNTHESIS)
            return
        }
        // 请求里带的语种就是「当前语种」：系统下次问 onGetLanguage() 时要能对上
        TtsCompat.specOfLanguage(request?.language)?.let { currentLanguage = it }
        stopRequested.set(false)
        val myGeneration = ++generation
        val rate = clamp(request?.speechRate ?: 100, 10, 400, 100)
        val pitch = clamp(request?.pitch ?: 100, 25, 400, 100)

        // Binder 线程立刻返回，真正的合成在 worker 上排队
        worker.execute {
            try {
                synthesize(text, rate, pitch, myGeneration, callback)
            } catch (error: Throwable) {
                LogStore.error("tts synth", error)
                safeError(callback)
            }
        }
    }

    private fun synthesize(
        text: String,
        rate: Int,
        pitch: Int,
        myGeneration: Int,
        callback: SynthesisCallback,
    ) {
        val startedAt = System.currentTimeMillis()
        val engine = VoicevoxRuntime.get(this)
        // 音色优先级：系统里选的 Voice > 本应用设置页选的声库 > 引擎第一个 style
        val configured = TtsPrefs.of(this).styleId()
        val available = engine.styles
        // 占位音色（TtsCompat.PENDING_STYLE = -1）只是为了让系统 loadVoice 通过，
        // 真正合成时按「设置页选的声库 → 引擎第一个 style」回落。
        val styleId = TtsCompat.chooseStyleId(
            voiceName = loadedVoiceName,
            configured = configured,
            availableIds = available.map { it.styleId },
        )
        if (styleId == null) {
            LogStore.add("tts", "no voice available (.vvm not loaded)")
            safeError(callback)
            return
        }

        val chunks = splitForEngine(text, CHUNK_CHARS, MAX_CHUNKS)
        // 0.47.10：超长文本会被 MAX_CHUNKS 截断，以前是静默丢句尾，用户只听到半句话
        val covered = chunks.sumOf { it.length }
        if (covered < text.length) {
            LogStore.add("tts", "text truncated: $covered/${text.length} chars, chunks=${chunks.size}")
        }
        // 0.11.0：合成参数全部来自 TtsPrefs（照 UtauTTS 的 SynthSettings 移植），
        // 语速作用到 mora 与停顿时长，音高作用到 pitchScale，都与 UtauTTS 保持一致
        val conf = TtsPrefs.of(this).conf()
        val speedMul = (rate / 100.0).coerceIn(0.3, 2.0)
        val pitchScale = pitchToScale(pitch)

        var started = false
        var framesSoFar = 0L
        var charOffset = 0
        var firstAudioAt = 0L
        var streamedChunks = 0

        // 首块音频一到就等于「开播」：start 只做一次，之后每个 chunk 用自己的 rangeStart
        fun startIfNeeded(): Boolean {
            if (started) return true
            if (callback.start(TtsPcm.SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
                != TextToSpeech.SUCCESS
            ) {
                LogStore.add("tts", "callback.start rejected")
                return false
            }
            started = true
            return true
        }

        for (chunk in chunks) {
            if (cancelled(myGeneration)) return

            val spoken = ZhJa.engine(chunk)

            // 0.48.0：先走流式（core 0.17.2 streamingSynthesis），首块音频立刻送出去；
            // 流式一个字都没吐出来（异常/空结果）才回退整句合成，避免重复朗读。
            // 设置页可以关掉流式，用于个别机型出现断续时退回整句路径
            val streamed = if (!conf.streaming) false else runCatching {
                engine.streamForTts(
                    text = spoken,
                    styleId = styleId,
                    conf = conf,
                    speedMul = speedMul,
                    pitchScale = pitchScale,
                ) { pcm ->
                    if (!cancelled(myGeneration) && startIfNeeded()) {
                        if (firstAudioAt == 0L) {
                            firstAudioAt = System.currentTimeMillis()
                            LogStore.add(
                                "tts-perf",
                                "first-audio ${firstAudioAt - startedAt}ms stream=true",
                            )
                        }
                        rangeStart(callback, charOffset, charOffset + chunk.length, framesSoFar, text.length)
                        val accepted = callback.audioAvailable(pcm, 0, pcm.size) == TextToSpeech.SUCCESS
                        if (accepted) {
                            framesSoFar += TtsPcm.framesOf(pcm.size)
                        } else {
                            LogStore.add("tts", "audioAvailable rejected (stream)")
                        }
                        accepted && !cancelled(myGeneration)
                    } else {
                        false
                    }
                }
            }.onFailure { LogStore.error("tts stream", it) }.getOrDefault(false)
            if (streamed) {
                streamedChunks++
                charOffset += chunk.length
                if (cancelled(myGeneration)) return
                continue
            }

            val wav = engine.synthesizeForTts(
                // 第三方应用传来的中文同样先转片假名；偏移量仍按原 chunk 计算
                text = spoken,
                styleId = styleId,
                conf = conf,
                speedMul = speedMul,
                pitchScale = pitchScale,
            )
            val info = readWav(wav) ?: run {
                // 0.47.10：已经 start 过就必须回 error，否则系统侧一直等 done，表现为「念一半卡住」
                LogStore.add("tts", "bad wav header chunk=${chunk.take(10)}")
                if (started) safeError(callback) else callback.error(TextToSpeech.ERROR_SYNTHESIS)
                return
            }

            if (!started) {
                if (callback.start(info.sampleRate, AudioFormat.ENCODING_PCM_16BIT, info.channels)
                    != TextToSpeech.SUCCESS
                ) {
                    LogStore.add("tts", "callback.start rejected")
                    return
                }
                started = true
            }
            if (firstAudioAt == 0L) {
                firstAudioAt = System.currentTimeMillis()
                LogStore.add("tts-perf", "first-audio ${firstAudioAt - startedAt}ms stream=false")
            }

            rangeStart(callback, charOffset, charOffset + chunk.length, framesSoFar, text.length)
            streamPcm(wav, info, callback, myGeneration)
            framesSoFar += info.dataLength / (info.channels * 2)
            charOffset += chunk.length

            if (cancelled(myGeneration)) return
        }

        if (!started) {
            LogStore.add("tts", "no chunk produced audio")
            safeError(callback)
            return
        }
        callback.done()
        LogStore.add(
            "tts",
            "ok chunks=${chunks.size} streamed=$streamedChunks chars=${text.length} " +
                "${System.currentTimeMillis() - startedAt}ms rate=$rate pitch=$pitch styleId=$styleId " +
                "mora=${conf.mora} pause=${conf.pause} lead=${conf.lead} intonation=${conf.intonation}",
        )
    }

    private fun cancelled(myGeneration: Int) =
        stopRequested.get() || myGeneration != generation

    /** 100 = 原调。VOICEVOX 的 pitchScale 是「2 的指数」：实测 ±0.5 → 约 1.37x / 0.71x 音高。 */
    private fun pitchToScale(pitch: Int): Double {
        if (pitch == 100) return 0.0
        val scale = kotlin.math.log2(pitch / 100.0)
        return scale.coerceIn(-1.0, 1.0)
    }

    private fun clamp(value: Int, min: Int, max: Int, fallback: Int): Int =
        if (value <= 0) fallback else value.coerceIn(min, max)

    /** 按句末标点攒批，单批不超过 maxChars；超长单句硬切，最多 maxChunks 批。 */
    private fun splitForEngine(text: String, maxChars: Int, maxChunks: Int): List<String> {
        val out = mutableListOf<String>()
        val builder = StringBuilder()
        text.split(Regex("(?<=[。！？!?；;\\n，,])")).forEach { sentence ->
            if (sentence.isEmpty()) return@forEach
            if (sentence.length > maxChars) {
                if (builder.isNotEmpty()) {
                    out.add(builder.toString()); builder.setLength(0)
                }
                var offset = 0
                while (offset < sentence.length) {
                    val end = minOf(offset + maxChars, sentence.length)
                    out.add(sentence.substring(offset, end))
                    offset = end
                }
                return@forEach
            }
            if (builder.isNotEmpty() && builder.length + sentence.length > maxChars) {
                out.add(builder.toString()); builder.setLength(0)
            }
            builder.append(sentence)
        }
        if (builder.isNotEmpty()) out.add(builder.toString())
        return if (out.size > maxChunks) out.subList(0, maxChunks).toList() else out
    }

    // ------------------------------------------------------------------
    // WAV(内存) → PCM 回调
    // ------------------------------------------------------------------

    private class WavInfo(
        val sampleRate: Int,
        val channels: Int,
        val dataOffset: Int,
        val dataLength: Int,
    )

    /** 只解析 VOICEVOX 会产出的 RIFF/PCM16 格式，顺带兼容 fmt 块里的扩展字段。 */
    private fun readWav(bytes: ByteArray): WavInfo? {
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var offset = 12
        var sampleRate = 0
        var channels = 0
        var bits = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = intLE(bytes, offset + 4)
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    channels = shortLE(bytes, body + 2)
                    sampleRate = intLE(bytes, body + 4)
                    bits = shortLE(bytes, body + 14)
                }
                "data" -> {
                    val len = if (size <= 0 || body + size > bytes.size) bytes.size - body else size
                    if (sampleRate <= 0 || channels <= 0 || bits != 16) return null
                    return WavInfo(sampleRate, channels, body, len)
                }
            }
            if (size <= 0) break
            offset = body + size + (size and 1)
        }
        return null
    }

    private fun streamPcm(
        bytes: ByteArray,
        info: WavInfo,
        callback: SynthesisCallback,
        myGeneration: Int,
    ) {
        val frameSize = info.channels * 2
        val step = maxOf(frameSize, 4096 / frameSize * frameSize)
        var cursor = info.dataOffset
        val end = info.dataOffset + info.dataLength
        while (cursor < end) {
            if (cancelled(myGeneration)) return
            val want = minOf(step, end - cursor)
            val aligned = want - (want % frameSize)
            if (aligned <= 0) break
            if (callback.audioAvailable(bytes, cursor, aligned) != TextToSpeech.SUCCESS) {
                LogStore.add("tts", "audioAvailable rejected")
                return
            }
            cursor += aligned
        }
    }

    private fun rangeStart(
        callback: SynthesisCallback,
        from: Int,
        to: Int,
        frames: Long,
        total: Int,
    ) {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            callback.rangeStart(maxOf(0, from), minOf(to, total), frames.toInt())
        }
    }

    private fun safeError(callback: SynthesisCallback) {
        runCatching { callback.error(TextToSpeech.ERROR_SYNTHESIS) }
    }

    private fun intLE(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)

    private fun shortLE(b: ByteArray, i: Int): Int =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

    override fun onDestroy() {
        stopRequested.set(true)
        generation++
        worker.shutdownNow()
        super.onDestroy()
    }
}