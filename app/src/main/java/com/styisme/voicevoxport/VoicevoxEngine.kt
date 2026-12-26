package com.styisme.voicevoxport

import android.content.Context
import android.system.Os
import android.util.Log
import jp.hiroshiba.voicevoxcore.AccelerationMode
import jp.hiroshiba.voicevoxcore.AccentPhrase
import jp.hiroshiba.voicevoxcore.AudioQuery
import jp.hiroshiba.voicevoxcore.CharacterMeta
import jp.hiroshiba.voicevoxcore.Mora
import jp.hiroshiba.voicevoxcore.FrameAudioQuery
import jp.hiroshiba.voicevoxcore.Score
import jp.hiroshiba.voicevoxcore.StyleType
import jp.hiroshiba.voicevoxcore.blocking.Onnxruntime
import jp.hiroshiba.voicevoxcore.blocking.OpenJtalk
import jp.hiroshiba.voicevoxcore.blocking.Synthesizer
import jp.hiroshiba.voicevoxcore.blocking.VoiceModelFile
import java.io.File
import java.util.Locale

/**
 * 推理加速方式（0.22.0）。
 *
 * VOICEVOX CORE 只暴露 CPU / GPU 两个枚举（`Synthesizer.Builder.accelerationMode`），
 * 具体落到哪个后端由 native 层的 ONNX Runtime 决定（CUDA / DirectML / …）；
 * Android 上绝大多数设备没有这些 EP，构建会抛 `GpuSupportException`。
 * 所以这里把 GPU 当成**尽力而为**：请求 GPU，失败就自动回退 CPU，并把原因记下来给设置页显示。
 */
enum class Acceleration(val coreMode: AccelerationMode, val label: String) {
    CPU(AccelerationMode.CPU, "CPU"),
    GPU(AccelerationMode.GPU, "GPU"),
}

/**
 * VOICEVOX CORE 的 Android 封装。
 *
 * 调用链：ONNX Runtime -> Open JTalk(词典) -> Synthesizer -> .vvm 音声模型。
 * 四个对象里 Synthesizer 是有状态的、且**非线程安全**，所有合成调用必须串行。
 *
 * 0.22.0 起多做了两件事：
 * 1. **可切换加速方式**：`switchAcceleration()` 在原地重建 `Synthesizer`（引擎对象身份不变，
 *    界面/服务持有的引用无需刷新），并把已加载的模型重新装回去。
 * 2. **句子级合成缓存**：文本 → WAV 这条路径命中的结果直接读盘，不再跑一遍推理。
 */
class VoicevoxEngine private constructor(
    private val context: Context,
    private val dictDir: File,
    private val modelDir: File,
    private val ort: Onnxruntime,
    private val openJtalk: OpenJtalk,
    private val threads: Int,
    private val cache: RenderCache?,
    requested: Acceleration,
) {

    data class VoiceStyle(val label: String, val styleId: Int)

    /** 引擎里当前已加载的角色列表。可以在运行中加模型，所以是可变的。 */
    @Volatile
    var characters: List<CharacterMeta> = emptyList()
        private set

    /**
     * 底层句柄。切换加速方式期间会被置空（先放掉旧 native 内存再建新的），
     * 此时对它的访问只可能发生在已持有同一把锁的线程之后，不会读到半初始化状态。
     */
    @Volatile
    private var synth: Synthesizer? = null

    /** 实际生效的加速方式（请求 GPU 但设备不支持时这里是 CPU）。 */
    @Volatile
    var activeAcceleration: Acceleration = Acceleration.CPU
        private set

    /** 请求 GPU 但被回退时的原因，设置页展示用；正常为 null。 */
    @Volatile
    var gpuFallbackReason: String? = null
        private set

    /**
     * 用户词典（0.43.0）。懒加载：只有真的要合成文本时才去读盘，
     * 词典文件被 `/user_dict` 改动后调用 [reloadUserDict] 换掉实例。
     */
    @Volatile
    private var userDict: UserDict? = null

    /** 应用上下文，给 [EngineApi] 读写词典/预设这类与引擎句柄无关的文件用。 */
    val appContext: Context get() = context

    private fun dict(): UserDict =
        userDict ?: UserDict.open(context).also { userDict = it }

    /** 词典写在别处（HTTP 或词典页）之后必须调一次，否则仍用旧词条替换。 */
    fun reloadUserDict() {
        userDict = UserDict.open(context)
    }

    /** 文本进引擎前的唯一入口：所有「文本 → AudioQuery」的路径都必须经过它。 */
    private fun dictated(text: String): String = dict().apply(text)

    /** 启动时请求的方式，用于设置页判断「用户要的是 GPU，实际是 CPU」。 */
    val requestedAcceleration: Acceleration = requested

    /** 已装进引擎的 .vvm，重建时必须原样装回，否则运行中下载的声库会凭空消失。 */
    private val loadedModels = mutableListOf<File>()

    /**
     * 0.47.8：首句优先。
     *
     * 启动时把每个 `.vvm` 都装进 synthesizer，实测 8.5 s —— 其中 s0.vvm 一个就占 6.8 s，
     * 而用户点「聆听示例」时根本等不到。现在第一次只装「含有当前选中声库」的那个文件，
     * 引擎可用后再由 [VoicevoxRuntime] 在首句合成结束后把剩下的补上。
     */
    private var deferredModels: List<File> = emptyList()

    /** 已经合成过一句话（延迟加载的等待条件）。 */
    @Volatile var firstSpeechDone: Boolean = false
        private set

    /** 最近一次合成的时刻。延迟加载要等这里「安静下来」再动手，否则补装会卡住用户的下一次合成。 */
    @Volatile var lastSynthMillis: Long = 0
        private set

    /** 距上次合成过去了多少毫秒（没人合成过就返回 Long.MAX_VALUE）。 */
    fun idleMillis(): Long {
        val last = lastSynthMillis
        return if (last == 0L) Long.MAX_VALUE else System.currentTimeMillis() - last
    }

    /**
     * 已加载的 model id（0.31.0）。
     *
     * `loadedModels` 按文件名去重，挡不住「同一个声库换个文件名再导一次」：CORE 对同 id 的
     * `loadVoiceModel` 会抛 `OnExistingVoiceModelId`。导入前先用 id 判一次，能给出
     * 「这个声库已经装过了」而不是一句 native 异常。
     */
    private val loadedIds = HashSet<java.util.UUID>()

    /** 最近一次建 synthesizer 的失败原因（GPU 回退时转写进 [gpuFallbackReason]）。 */
    @Volatile
    private var lastBuildError: String? = null

    private val synthesizer: Synthesizer
        get() = synth ?: throw IllegalStateException("engine is rebuilding")

    /**
     * 下拉框用的 角色/スタイル 列表，按角色顺序展开所有 style。
     * 是 **计算属性**：新下载的声库热加载进来之后，这里会自动跟着变。
     */
    val styles: List<VoiceStyle>
        get() = characters.flatMap { character ->
            character.styles.map { style -> VoiceStyle("${character.name} / ${style.name}", style.id) }
        }

    /**
     * 能唱的声库（0.14.0）。
     *
     * VOICEVOX 的 singing 模型里 style 有三种类型：
     * - `singing_teacher`：只能把乐谱解析成 FrameAudioQuery（教师）；
     * - `frame_decode`：只能合成音频（学到的歌声）；
     * - `sing`：两者都能做。
     * 官方 `s0.vvm` 里每个角色都是 `frame_decode`，外加「波音リツ ノーマル 6000」是 `sing`。
     */
    val singingStyles: List<VoiceStyle>
        get() = characters.flatMap { character ->
            character.styles
                .filter { style ->
                    style.type == StyleType.SING ||
                        style.type == StyleType.SINGING_TEACHER ||
                        style.type == StyleType.FRAME_DECODE
                }
                .map { style ->
                    VoiceStyle(
                        VoiceCatalog.labelOfStyleId(style.id, "ja")
                            ?: "${character.name} / ${style.name}",
                        style.id,
                    )
                }
        }

    /** 乐谱解析用的教师 style：优先 `sing`（能自己唱），否则找 `singing_teacher`。 */
    fun singingTeacherStyleId(): Int? {
        val all = characters.flatMap { it.styles.toList() }
        // 注意：s0.vvm 里只有「波音リツ/ノーマル」(id 6000) 是 sing 类型，其余都是 frame_decode。
        // frame_decode 的 id 只能当歌手（frameSynthesis 的第二参数），拿它当教师会报
        // StyleNotFoundException，所以不能把 frame_decode 折进来兜底。
        return all.firstOrNull { it.type == StyleType.SING }?.id
            ?: all.firstOrNull { it.type == StyleType.SINGING_TEACHER }?.id
    }

    /**
     * 0.41.1：歌唱声库（`s0.vvm`）的风格 id **不在** `VoiceCatalog.packs` 里，
     * 所以 `labelOfStyleId()` 对它们一律返回 null，界面就退回到引擎给的「角色 / 风格」日文原名——
     * 说话页已经是中文，唱歌页还是日文，一眼就能看出两套表没接上。
     *
     * 这里改成直接用 `character()` / `style()` 两张译名表拼标签：
     * 表里没有的名字照样回落到原文，不会再出现「有译名却没用上」。
     */
    fun localizedSingingStyles(lang: String): List<VoiceStyle> = characters.flatMap { character ->
        character.styles
            .filter { style ->
                style.type == StyleType.SING ||
                    style.type == StyleType.SINGING_TEACHER ||
                    style.type == StyleType.FRAME_DECODE
            }
            .map { style ->
                VoiceStyle(VoiceCatalog.label(character.name, style.name, lang), style.id)
            }
    }

    /**
     * 唱歌合成：乐谱 → FrameAudioQuery（要教师 style）→ 音频（要用歌手的 style）。
     *
     * 这两个 style 在官方 `s0.vvm` 里不是同一个，所以签名里分开传；
     * 160MB 的模型 + 长句的注意力是 O(n²)，超过 1 分钟的歌请分段（界面上给了「从头唱」的整段入口）。
     */
    @Synchronized
    fun synthesizeSong(score: Score, singerStyleId: Int, teacherStyleId: Int): ByteArray {
        val query = createSingFrameQuery(score, teacherStyleId)
        return frameSynthesize(query, singerStyleId)
    }

    /**
     * 乐谱 -> 歌唱用查询。拆出来是为了**调音铅笔**：`f0` 是可写的 `float[]`（单位 Hz），
     * 编辑完再交给 [frameSynthesize]，否则这个中间结果永远拿不到。
     */
    @Synchronized
    fun createSingFrameQuery(score: Score, teacherStyleId: Int): FrameAudioQuery {
        val query = synthesizer.createSingFrameAudioQuery(score, teacherStyleId)
        query.outputSamplingRate = TtsPcm.SAMPLE_RATE
        query.outputStereo = false
        return query
    }

    /** 查询 -> WAV（16bit PCM / 24kHz / 单声道）。 */
    @Synchronized
    fun frameSynthesize(query: FrameAudioQuery, singerStyleId: Int): ByteArray =
        synthesizer.frameSynthesis(query, singerStyleId)

    /** 本地化后的列表：日语给原文，其它语言给译名（目录里没有的名字回落到引擎原名）。 */
    fun localizedStyles(lang: String): List<VoiceStyle> = styles.map { style ->
        VoiceStyle(VoiceCatalog.labelOfStyleId(style.styleId, lang) ?: style.label, style.styleId)
    }

    /**
     * 运行中加载一个 `.vvm`（新下载的声库）。
     *
     * 与启动时那条路径完全一样：VoiceModelFile 只解析文件头，load 完即可关闭。
     * 加载后重新取一次 metas，让 `characters` / `styles` 立刻包含新角色。
     * 返回加载后的角色总数。
     */
    @Synchronized
    fun loadModel(file: File): Int {
        loadModelInternal(file)
        characters = synthesizer.metas().toList()
        return characters.size
    }

    /** 这个 model id 是不是已经在引擎里了（导入声库前的判重，见 [VoicebankImporter]）。 */
    @Synchronized
    fun isModelLoaded(id: java.util.UUID): Boolean = id in loadedIds

    /** 真正装模型的私有版本：不重置 characters，重建时批量用。 */
    private fun loadModelInternal(file: File) {
        VoiceModelFile(file.absolutePath).use { model ->
            synthesizer.loadVoiceModel(model).perform()
            loadedIds.add(model.id)
        }
        if (file !in loadedModels) loadedModels.add(file)
    }

    /**
     * 文本 -> WAV(16bit PCM)。返回的是完整 WAV 字节流，可直接写文件或丢给 AudioTrack。
     *
     * 之所以不用 tts() 一步到位：tts() 内部固定 speed/pitch 为默认值，
     * 想要调参必须走 createAudioQuery -> 改参数 -> synthesis。
     *
     * @Synchronized：Synthesizer 的句柄是有状态的，界面与系统 TTS 服务会并发调用，
     * 不做串行会直接把 native 层踩崩。
     *
     * 0.22.0：命中句子缓存时完全不进 native，同一句话重复朗读/导出直接读盘。
     */
    @Synchronized
    fun synthesizeWav(
        text: String,
        styleId: Int,
        speed: Double,
        pitch: Double,
        intonation: Double,
        volume: Double = 1.0,
    ): ByteArray {
        val material = buildString {
            append("wav|").append(activeAcceleration.name).append('|').append(styleId).append('|')
            append(fmt(speed)).append('|').append(fmt(pitch)).append('|')
            append(fmt(intonation)).append('|').append(fmt(volume)).append('|')
            append(toneMaterial()).append('|').append(dictMaterial()).append('|').append(text)
        }
        return cached("sentence", material) {
            val query: AudioQuery = speechQuery(text, styleId)
            query.speedScale = speed
            query.pitchScale = pitch
            query.intonationScale = intonation
            query.volumeScale = volume
            query.outputSamplingRate = TtsPcm.SAMPLE_RATE
            query.outputStereo = false
            synthesizer.synthesis(query, styleId).perform()
        }.also {
            // 0.47.9：界面/聊天/导出的合成同样算「第一句已经过去」，否则懒加载要空等 30 s
            lastSynthMillis = System.currentTimeMillis()
            firstSpeechDone = true
        }
    }

    /**
     * 朗读前的统一入口（0.42.0）：走 ZH→JA 时如果开了「中文语调」，就用带声调的朗读计划建 query。
     *
     * 计划里音节之间被 `、` 切开（理由见 [ZhJa.SpeechPlan]），所以建完 query 要做两件事：
     * 1. 把声调写进 mora 音高（[ZhTone.apply]）；
     * 2. 把我们自己插进去的那些停顿压短到 60 ms —— 引擎默认的逗号停顿约 0.3 s，
     *    不压的话每个字之间都会拖一下，听起来像在念电报。
     * 标点本身的停顿（plan.synthetic=false）不动。
     *
     * 返回是否真的用了计划，缓存键要用它。
     */
    private fun speechQuery(rawText: String, styleId: Int): AudioQuery {
        // 词典替换放在最前面：中文/日文两条路径共用同一份词表，用户只需要登记一次
        val text = dictated(rawText)
        val plan = ZhJa.speechPlan(text)
        if (plan == null) {
            return synthesizer.createAudioQuery(text, styleId)
        }
        val query = synthesizer.createAudioQuery(plan.kana, styleId)
        ZhTone.apply(query, plan, UiPrefs.zhToneStrength(context))
        query.accentPhrases.forEachIndexed { index, phrase ->
            val pause = phrase.pauseMora ?: return@forEachIndexed
            if (plan.synthetic.getOrNull(index) == true) {
                pause.vowelLength = minOf(pause.vowelLength, 0.06)
            }
        }
        return query
    }

    /** 词典里每个词条的指纹，只给缓存键用；不会写进日志。 */
    private fun dictMaterial() = "dict|" + dict().material()

    /** 缓存键里的语调标记：开关与强度变了必须重新合成。 */
    private fun toneMaterial(): String =
        if (UiPrefs.zhTone(context)) ZhTone.material(UiPrefs.zhToneStrength(context)) else "zh-tone|off"

    // ------------------------------------------------------------------
    // 官方 VOICEVOX ENGINE API 需要的能力（0.18.0）
    // 都是对 core 的薄封装，参数语义和官方 /audio_query、/synthesis 完全一致
    // ------------------------------------------------------------------

    /** 文本 → AudioQuery（官方 `/audio_query`）。`isKana=true` 走 AquesTalk 风假名前端。 */
    @Synchronized
    fun audioQuery(text: String, styleId: Int, isKana: Boolean): AudioQuery {
        val query = if (isKana) synthesizer.createAudioQueryFromKana(text, styleId)
        // is_kana 的调用方已经给出假名，再替换只会把假名读坏；只处理普通文本
        else synthesizer.createAudioQuery(dictated(text), styleId)
        query.outputSamplingRate = TtsPcm.SAMPLE_RATE
        query.outputStereo = false
        return query
    }

    /** 只解析韵律（官方 `/accent_phrases`）。 */
    @Synchronized
    fun accentPhrases(text: String, styleId: Int, isKana: Boolean): List<AccentPhrase> =
        if (isKana) synthesizer.createAccentPhrasesFromKana(text, styleId)
        else synthesizer.createAccentPhrases(text, styleId)

    /** AudioQuery → WAV（官方 `/synthesis`）：请求里带的速度/音高/停顿原样生效。 */
    @Synchronized
    fun synthesizeQuery(query: AudioQuery, styleId: Int): ByteArray {
        query.outputSamplingRate = TtsPcm.SAMPLE_RATE
        query.outputStereo = false
        return synthesizer.synthesis(query, styleId).perform()
    }

    /** 歌唱的音高曲线（官方 `/sing_frame_f0`），单位 Hz。 */
    @Synchronized
    fun singFrameF0(score: Score, query: FrameAudioQuery, styleId: Int): FloatArray =
        synthesizer.createSingFrameF0(score, query, styleId)

    /** 歌唱的响度曲线（官方 `/sing_frame_volume`）。 */
    @Synchronized
    fun singFrameVolume(score: Score, query: FrameAudioQuery, styleId: Int): FloatArray =
        synthesizer.createSingFrameVolume(score, query, styleId)

    /**
     * 只做文本解析，不合成：拿到 AudioQuery（含 accentPhrases / 每个 mora 的时长与音高）。
     *
     * 导出 `.vvproj` 时用得上——工程文件里存的正是这份 query，编辑器打开后
     * 音高曲线、mora 时长都直接来自它，而不是我们这边再编一遍。
     * 同样是 @Synchronized：底层 Synthesizer 非线程安全。
     */
    @Synchronized
    fun createQuery(
        text: String,
        styleId: Int,
        speed: Double = 1.0,
        pitch: Double = 0.0,
        intonation: Double = 1.0,
        volume: Double = 1.0,
    ): AudioQuery {
        val query = synthesizer.createAudioQuery(dictated(text), styleId)
        query.speedScale = speed
        query.pitchScale = pitch
        query.intonationScale = intonation
        query.volumeScale = volume
        query.outputSamplingRate = TtsPcm.SAMPLE_RATE
        query.outputStereo = false
        return query
    }

    /** 只取一份带手动编辑的 AudioQuery（导出 `.vvproj` 时用，让工程文件里的曲线就是听得到的曲线）。 */
    @Synchronized
    fun createEditedQuery(text: String, styleId: Int, edit: VoiceEdit): AudioQuery {
        val query = synthesizer.createAudioQuery(dictated(text), styleId)
        // 0.45.0：导出的工程文件要带着手动改过的句界与声调核，否则在官方编辑器里打开就变回自动韵律
        edit.prosodyModel()?.let { ProsodyModel.applyTo(query, it) }
        applyEdit(query, edit)
        return query
    }

    /**
     * 带「手动编辑」的合成：在自动解析出的曲线上叠加整句/逐音节的音高与时长偏移。
     *
     * 音高偏移以**半音**为单位，换算成比例 `2^(n/12)` 直接乘到每个 `mora.pitch`；
     * 时长偏移是倍率，乘到 `vowelLength`（`consonantLength` 同比）。
     * 这些改动发生在 `createAudioQuery` 之后、`synthesis` 之前，所以与自动韵律是叠加关系。
     *
     * 缓存键里必须带上整份 [VoiceEdit]，否则「改了音高还听到旧音频」。
     */
    @Synchronized
    fun synthesizeEdited(
        text: String,
        styleId: Int,
        speed: Double,
        pitch: Double,
        intonation: Double,
        edit: VoiceEdit,
        volume: Double = 1.0,
    ): ByteArray {
        val material = buildString {
            append("edited|").append(activeAcceleration.name).append('|').append(styleId).append('|')
            append(fmt(speed)).append('|').append(fmt(pitch)).append('|')
            append(fmt(intonation)).append('|').append(fmt(volume)).append('|')
            append(edit.material()).append('|').append(toneMaterial()).append('|')
            append(dictMaterial()).append('|').append(text)
        }
        return cached("sentence", material) {
            val query = speechQuery(text, styleId)
            edit.prosodyModel()?.let { ProsodyModel.applyTo(query, it) }
            applyEdit(query, edit)
            query.speedScale = speed
            query.pitchScale = pitch
            query.intonationScale = intonation
            query.volumeScale = volume
            query.outputSamplingRate = TtsPcm.SAMPLE_RATE
            query.outputStereo = false
            synthesizer.synthesis(query, styleId).perform()
        }.also {
            // 0.47.9：界面/聊天/导出的合成同样算「第一句已经过去」，否则懒加载要空等 30 s
            lastSynthMillis = System.currentTimeMillis()
            firstSpeechDone = true
        }
    }

    /**
     * 取一份原始韵律（0.45.0）：编辑页要在它上面做切分/合并/改声调核。
     *
     * 与 [analyzeMoras] 的区别是给的是**完整结构**（含每句的 accent、句尾停顿、辅音/元音长度），
     * 而不只是摊平后的一串音节；编辑页拿它当草稿，保存时序列化进 `VoiceEdit.prosody`。
     */
    @Synchronized
    fun prosodyOf(text: String, styleId: Int): ProsodyModel {
        val query = speechQuery(text, styleId)
        return ProsodyModel.fromQuery(query)
    }

    /**
     * 只解析、不改写：给编辑页列出每个音节的假名、音高（Hz）、长度（ms）。
     *
     * 返回值里 pause（标点处停顿）也会带上，`isPause=true`，编辑页只当分隔符显示，不让选。
     */
    @Synchronized
    fun analyzeMoras(text: String, styleId: Int): List<MoraInfo> {
        val query = synthesizer.createAudioQuery(dictated(text), styleId)
        val result = mutableListOf<MoraInfo>()
        // 注意：applyEdit 只遍历 phrase.moras，不数 pauseMora，
        // 所以这里的 editIndex 也必须只按 moras 递增，否则编辑结果会整体错位一格。
        var editIndex = 0
        query.accentPhrases.forEach { phrase ->
            phrase.moras.forEach { mora ->
                result.add(
                    MoraInfo(
                        text = mora.text,
                        // exp(对数音高) 才是 Hz；无声化音节给 0
                        pitchHz = if (mora.pitch > 0.0) Math.exp(mora.pitch) else 0.0,
                        lengthMs = mora.vowelLength * 1000.0 + (mora.consonantLength ?: 0.0) * 1000.0,
                        isPause = false,
                        editIndex = editIndex++,
                    )
                )
            }
            phrase.pauseMora?.let { pause ->
                result.add(
                    MoraInfo(
                        text = "、",
                        pitchHz = 0.0,
                        lengthMs = pause.vowelLength * 1000.0,
                        isPause = true,
                        editIndex = -1,
                    )
                )
            }
        }
        return result
    }

    /** 把 [VoiceEdit] 叠加到 query 上；编辑页与合成用同一套换算，保证「听到的就是看到的」。 */
    private fun applyEdit(query: AudioQuery, edit: VoiceEdit) {
        if (edit.isEmpty) return
        // 对数域里「升 n 个半音」= 加 n·ln2/12；注意不是把 ln(Hz) 乘 2^(n/12)（那会变成指数级跑飞）
        val logStep = Math.log(2.0) / 12.0
        var index = 0
        query.accentPhrases.forEach { phrase ->
            phrase.moras.forEach { mora ->
                val semitone = (edit.moraPitch[index] ?: 0.0) + edit.pitchSemitones
                // AudioQuery 的 mora.pitch 是**对数音高**（ln Hz，实测 300Hz ≈ 5.70），
                // 0.0 表示无声化音节：这种音节不改音高，免得把清音抬成浊音。
                if (mora.pitch > 0.0) {
                    mora.pitch = (mora.pitch + semitone * logStep).coerceIn(2.0, 9.0)
                }
                val scale = (edit.lengthScale * (edit.moraLength[index] ?: 1.0)).coerceIn(0.2, 5.0)
                mora.vowelLength = (mora.vowelLength * scale).coerceIn(0.02, 3.0)
                mora.consonantLength?.let { it * scale }?.coerceIn(0.0, 2.0)?.let { mora.consonantLength = it }
                index++
            }
        }
    }

    /**
     * 系统朗读（Android TTS）专用合成：把 `TtsPrefs` 的每一项真正落到 `AudioQuery` 上。
     *
     * 为什么不复用 `synthesizeWav`：那只是「文本 + 三个系数」，而系统朗读要控制的是
     * **逐 mora 的时长**、句间停顿、句尾是否上扬这类 `AudioQuery` 级别的细节。
     * 这些字段 VOICEVOX CORE 全部公开可写（`Mora.vowelLength` / `pauseMora` /
     * `isInterrogative` / `prePhonemeLength`），所以能如实映射，不是「假装生效」。
     *
     * @param speedMul 系统语速倍数（`speechRate / 100`），1.0 为原速
     * @param pitchScale 系统音高，VOICEVOX 的 `pitchScale` 是 2 的指数（±0.5 ≈ 1.37×/0.71×）
     *
     * 缓存键带上整套 [TtsPrefs.Conf]：任何一项改动都会换键，不会读出旧参数的音频。
     */
    @Synchronized
    fun synthesizeForTts(
        text: String,
        styleId: Int,
        conf: TtsPrefs.Conf,
        speedMul: Double,
        pitchScale: Double = 0.0,
    ): ByteArray {
        return cached("tts", ttsMaterial(styleId, conf, speedMul, pitchScale, text)) {
            val query = ttsQuery(text, styleId, conf, speedMul, pitchScale)
            val synthStarted = System.currentTimeMillis()
            val wav = synthesizer.synthesis(query, styleId).perform()
            LogStore.add(
                "tts-perf",
                "inference=${System.currentTimeMillis() - synthStarted}ms " +
                    "styleId=$styleId chars=${text.length}",
            )
            wav
        }.also {
            lastSynthMillis = System.currentTimeMillis()
            firstSpeechDone = true
        }
    }

    /**
     * 流式朗读（0.48.0）：用 core 0.17.2 的 `streamingSynthesis` 边算边吐，
     * 首块音频不必等整句推理完成——这正是「合成几千毫秒」的直接解法。
     *
     * 为什么不能只是把 `synthesis` 的返回值切块：整句推理是「全部算完才返回」，
     * 切块只能省传输，省不了等待；流式则按 segment（默认约 0.5 s 音频）逐段出结果。
     *
     * 返回 `true` 表示**已经往 [onPcm] 送出过音频**（调用方不要再整句重合成，否则重复念）；
     * 返回 `false` 表示流式这条路没出过声（异常、空结果），调用方可以安全回退到
     * [synthesizeForTts]。
     *
     * @param onPcm 每块 16 bit PCM、24000 Hz、单声道；返回 `false` 表示调用方要中断（用户点了停止）
     */
    @Synchronized
    fun streamForTts(
        text: String,
        styleId: Int,
        conf: TtsPrefs.Conf,
        speedMul: Double,
        pitchScale: Double = 0.0,
        onPcm: (ByteArray) -> Boolean,
    ): Boolean {
        val material = ttsMaterial(styleId, conf, speedMul, pitchScale, text)
        // 命中缓存就别跑推理了：整段一次回调，等于「零延迟」
        val cacheHit = cache?.get(cache.key("tts|$material"))
        if (cacheHit != null) {
            val pcm = TtsPcm.dataOf(cacheHit)
            LogStore.add("cache", "tts hit(stream) ${cacheHit.size}B")
            val delivered = if (pcm == null || pcm.isEmpty()) false else onPcm(pcm)
            lastSynthMillis = System.currentTimeMillis()
            firstSpeechDone = true
            return delivered || pcm != null
        }

        val query = ttsQuery(text, styleId, conf, speedMul, pitchScale)
        val startedAt = System.currentTimeMillis()
        var firstBlockAt = 0L
        var blocks = 0
        var bytes = 0
        // 只有「整段流完」才允许落缓存：被用户中途停掉的半截音频进缓存，下次就会只念一半
        var completed = false
        val collected = java.io.ByteArrayOutputStream()

        val delivered = runCatching {
            synthesizer.streamingSynthesis(query, styleId).perform().use { stream ->
                var interrupted = false
                while (stream.hasNext()) {
                    val block = stream.next()
                    if (block.size < TtsPcm.FRAME_BYTES) continue
                    // 16 bit 单声道：末尾若夹了半个采样，宁可丢这 1 字节，也不要让 AudioTrack 错位
                    val aligned = if (block.size % TtsPcm.FRAME_BYTES == 0) block
                    else block.copyOf(block.size - block.size % TtsPcm.FRAME_BYTES)
                    if (blocks == 0) firstBlockAt = System.currentTimeMillis()
                    blocks++
                    bytes += aligned.size
                    collected.write(aligned)
                    if (!onPcm(aligned)) {
                        interrupted = true
                        break
                    }
                }
                completed = !interrupted && blocks > 0
            }
            blocks > 0
        }.onFailure { error ->
            LogStore.error("tts stream", error)
            LogStore.add(
                "tts-perf",
                "stream failed after $blocks blocks: ${error.javaClass.simpleName}: ${error.message}",
            )
        }.getOrDefault(false)

        if (delivered && blocks > 0) {
            LogStore.add(
                "tts-perf",
                "stream first=${firstBlockAt - startedAt}ms total=${System.currentTimeMillis() - startedAt}ms " +
                    "blocks=$blocks bytes=$bytes styleId=$styleId chars=${text.length}",
            )
            // 整段流完才落盘：被用户中途停掉的半截音频不能进缓存，否则下次「只念一半」
            if (completed) {
                runCatching {
                    cache?.put(cache.key("tts|$material"), TtsPcm.wrapWav(collected.toByteArray()))
                }
            }
        }
        lastSynthMillis = System.currentTimeMillis()
        firstSpeechDone = true
        return delivered
    }

    /** TTS 合成参数的缓存指纹：任何一项改动都会换键，不会读出旧参数的音频。 */
    private fun ttsMaterial(
        styleId: Int,
        conf: TtsPrefs.Conf,
        speedMul: Double,
        pitchScale: Double,
        text: String,
    ): String = buildString {
        append("tts|").append(activeAcceleration.name).append('|').append(styleId).append('|')
        append(fmt(speedMul)).append('|').append(fmt(pitchScale)).append('|')
        append(fmt(conf.mora)).append('|').append(fmt(conf.pause)).append('|')
        append(fmt(conf.lead)).append('|').append(fmt(conf.intonation)).append('|')
        append(conf.boundary).append('|').append(conf.stretch).append('|')
        append(conf.pauseContext).append('|').append(conf.timingWarp).append('|')
        append(conf.microProsody).append('|').append(conf.streaming).append('|')
        append(toneMaterial()).append('|')
        append(dictMaterial()).append('|').append(text)
    }

    /** `TtsPrefs` 的全部项落到 `AudioQuery` 上；批量与流式两条路径共用。 */
    private fun ttsQuery(
        text: String,
        styleId: Int,
        conf: TtsPrefs.Conf,
        speedMul: Double,
        pitchScale: Double,
    ): AudioQuery {
        val queryStarted = System.currentTimeMillis()
        val query = speechQuery(text, styleId)
        val queryMs = System.currentTimeMillis() - queryStarted
        query.outputSamplingRate = TtsPcm.SAMPLE_RATE
        query.outputStereo = false
        // 语调：UtauTTS 的 4.0 是中性，映射到 VOICEVOX 的 1.0；区间 0..8 → 0..2
        query.intonationScale = (conf.intonation / 4.0).coerceIn(0.0, 2.0)
        query.pitchScale = pitchScale.coerceIn(-1.0, 1.0)
        // 前置静音（第一个音节之前的空白）
        query.prePhonemeLength = (conf.lead / 1000.0).coerceIn(0.0, 0.5)

        // 语速：开启「拉伸适配」时由我们改 mora 时长；关闭时交给 speedScale，保留自然节奏
        if (conf.stretch) {
            applyMoraTiming(query, conf, speedMul)
            query.speedScale = 1.0
        } else {
            query.speedScale = speedMul.coerceIn(0.3, 2.0)
        }
        applyPause(query, conf, speedMul)
        if (conf.microProsody) applyMicroProsody(query)
        if (!conf.boundary) applyFlatEnding(query)
        LogStore.add("tts-perf", "query=${queryMs}ms chars=${text.length}")
        return query
    }

    /**
     * 原地切换加速方式：放掉旧 synthesizer（让 native 内存能回收），按新模式重建，
     * 再把已加载的模型逐个装回去。
     *
     * 返回实际生效的方式。引擎对象本身不变，所以各界面/服务持有的引用不用刷新。
     * @Synchronized：重建期间其它合成调用会阻塞（而不是读到 null 句柄）。
     */
    @Synchronized
    fun switchAcceleration(mode: Acceleration, onLog: (String) -> Unit = {}): Acceleration {
        if (synth != null && activeAcceleration == mode) {
            onLog("acceleration already ${mode.label}")
            return activeAcceleration
        }
        // 已经试过 GPU 且确认不支持：不要每次切换都再建一次必然失败的大会话
        if (synth != null && mode == Acceleration.GPU && gpuFallbackReason != null) {
            onLog("skip GPU retry: $gpuFallbackReason")
            return activeAcceleration
        }

        onLog("switching acceleration ${activeAcceleration.label} -> ${mode.label}")
        val models = loadedModels.toList()
        // 先丢掉引用：Synthesizer 的 native 内存由 finalizer 释放，尽早让 GC 看到它
        synth = null
        // 下面会把 models 逐个装回；旧 id 先清掉，否则已删除文件对应的 id 会一直留在判重集合里
        loadedIds.clear()
        System.gc()
        Thread.sleep(120)
        System.gc()

        switchAccelerationInternal(mode, onLog)

        models.forEach { file ->
            if (file.isFile) {
                runCatching { loadModelInternal(file) }
                    .onFailure { LogStore.add("engine", "reload ${file.name} failed: ${it.message}") }
            }
        }
        characters = synthesizer.metas().toList()
        onLog("acceleration now ${activeAcceleration.label}, models=${models.size}, characters=${characters.size}")
        return activeAcceleration
    }

    /**
     * 按请求的方式建 synthesizer；GPU 失败就退到 CPU。
     * 这里的 try/catch 是必须的：Android 上建 GPU 会话通常直接抛 `GpuSupportException`
     * （甚至 `InitInferenceRuntimeException`），不兜住会让整个应用在设置页闪退。
     */
    private fun switchAccelerationInternal(mode: Acceleration, onLog: (String) -> Unit) {
        if (mode == Acceleration.GPU) {
            val gpu = build(Acceleration.GPU)
            if (gpu != null) {
                activeAcceleration = Acceleration.GPU
                gpuFallbackReason = null
                onLog("GPU synthesizer built, isGpuMode=${runCatching { synthesizer.isGpuMode() }.getOrDefault(false)}")
                return
            }
            gpuFallbackReason = lastBuildError ?: "GPU not supported on this device"
            onLog("GPU unavailable: $gpuFallbackReason")
        }
        build(Acceleration.CPU) ?: throw IllegalStateException("cannot build CPU synthesizer: $lastBuildError")
        activeAcceleration = Acceleration.CPU
    }

    /** 真正建一个 synthesizer；失败返回 null，原因留在 [lastBuildError]。 */
    private fun build(mode: Acceleration): Synthesizer? {
        lastBuildError = null
        val created = runCatching {
            Synthesizer.builder(ort, openJtalk)
                .accelerationMode(mode.coreMode)
                .cpuNumThreads(threads)
                .build()
        }.onFailure { error ->
            lastBuildError = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            LogStore.add("engine", "build ${mode.label} failed: ${error.javaClass.simpleName}: ${error.message}")
        }.getOrNull()
        if (created != null) synth = created
        return created
    }

    // ------------------------------------------------------------------
    // 句子缓存（0.22.0）
    // ------------------------------------------------------------------

    /** 统一入口：查缓存 → 未命中才算 → 落盘。缓存目录不可用时退化为直通。 */
    private fun cached(kind: String, material: String, block: () -> ByteArray): ByteArray {
        val cache = cache ?: return block()
        val key = cache.key("$kind|$material")
        cache.get(key)?.let { bytes ->
            LogStore.add("cache", "$kind hit ${key.take(8)} ${bytes.size}B")
            return bytes
        }
        val started = System.currentTimeMillis()
        val bytes = block()
        cache.put(key, bytes)
        LogStore.add("cache", "$kind miss ${key.take(8)} ${bytes.size}B ${System.currentTimeMillis() - started}ms")
        return bytes
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.5f", value)

    /** 整份编辑结果的稳定序列化：map 必须按 key 排序，否则同一次编辑会算出不同的缓存键。 */
    private fun VoiceEdit.material(): String = buildString {
        append("edit").append(fmt(pitchSemitones)).append(',').append(fmt(lengthScale)).append(',')
        moraPitch.entries.sortedBy { it.key }.forEach { (index, value) ->
            append(index).append(':').append(fmt(value)).append(';')
        }
        append(',')
        moraLength.entries.sortedBy { it.key }.forEach { (index, value) ->
            append(index).append(':').append(fmt(value)).append(';')
        }
        // 韵律结构（0.45.0）：切分/合并/声调核都会改变听感，必须进缓存键
        append(",p").append(prosody?.hashCode() ?: 0)
    }

    /** 把每个 mora 拉/压到目标时长，并在末句写 postPhonemeLength。 */
    private fun applyMoraTiming(query: AudioQuery, conf: TtsPrefs.Conf, speedMul: Double) {
        val targetMs = (conf.mora / speedMul.coerceAtLeast(0.1)).coerceIn(20.0, 1000.0)
        val moras = query.accentPhrases.flatMap { it.moras }
        if (moras.isEmpty()) return

        if (conf.timingWarp) {
            // 时域弯曲：按「原节奏」等比缩放，长元音仍然长，只是整体贴合目标
            val average = moras.map { it.vowelLength.coerceAtLeast(0.02) }.average()
            val factor = (targetMs / 1000.0 / average).coerceIn(0.2, 5.0)
            moras.forEach { mora ->
                mora.vowelLength = (mora.vowelLength * factor).coerceIn(0.02, 3.0)
                mora.consonantLength?.let { it * factor }
                    ?.coerceIn(0.0, 2.0)
                    ?.let { mora.consonantLength = it }
            }
        } else {
            // 关闭时域弯曲：所有 mora 等长，机械但可控（适合逐字校对）
            val seconds = (targetMs / 1000.0).coerceIn(0.02, 3.0)
            moras.forEach { mora ->
                mora.vowelLength = seconds
                if (mora.consonantLength != null) {
                    mora.consonantLength = minOf(seconds, 0.6)
                }
            }
        }
    }

    /** 句间停顿：写到每句的 pauseMora；末句没有 pauseMora，用 postPhonemeLength。 */
    private fun applyPause(query: AudioQuery, conf: TtsPrefs.Conf, speedMul: Double) {
        val base = (conf.pause / speedMul.coerceAtLeast(0.1)).coerceIn(0.0, 3000.0) / 1000.0
        val phrases = query.accentPhrases
        phrases.forEachIndexed { index, phrase ->
            // 停顿上下文：疑问句的停顿略长、探测句（普通陈述）用基准值
            val factor = when {
                !conf.pauseContext -> 1.0
                phrase.isInterrogative -> 1.3
                index == 0 -> 0.9
                else -> 1.0
            }
            val seconds = (base * factor).coerceIn(0.0, 3.0)
            if (index == phrases.lastIndex) {
                query.postPhonemeLength = seconds
            } else {
                phrase.pauseMora?.vowelLength = seconds
            }
        }
    }

    /**
     * 微观韵律：给每个 mora 的音高加 ±3% 的确定性抖动。
     * 用文本长度与序号做种子，同一句话每次合成结果一致，不会「同一句两次听起来不同」。
     */
    private fun applyMicroProsody(query: AudioQuery) {
        var index = 0
        query.accentPhrases.forEach { phrase ->
            phrase.moras.forEach { mora ->
                val wobble = ((index * 31) % 7 - 3) / 100.0 // -0.03 .. +0.03
                mora.pitch = (mora.pitch * (1.0 + wobble)).coerceIn(0.0, 10000.0)
                index++
            }
        }
    }

    /** 关闭边界声调：抹掉疑问句标记，句尾不再自动上扬。 */
    private fun applyFlatEnding(query: AudioQuery) {
        query.accentPhrases.forEach { it.isInterrogative = false }
    }

    companion object {
        private const val TAG = "VoicevoxEngine"

        fun create(
            context: Context,
            dictDir: File,
            modelDir: File,
            acceleration: Acceleration = Acceleration.CPU,
            preferredStyleId: Int = -1,
            onLog: (String) -> Unit = {},
        ): VoicevoxEngine {
            // OpenJtalk.useUserDict() 在 Android 上要求 TMPDIR 可写，提前设好，避免用到用户词典时炸掉。
            runCatching { Os.setenv("TMPDIR", context.cacheDir.absolutePath, true) }

            onLog("loading onnxruntime")
            val ort = loadOnnxruntime(context)

            onLog("loading open_jtalk dictionary (${dictDir.absolutePath})")
            val openJtalk = OpenJtalk(dictDir.absolutePath)

            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            onLog("building synthesizer (threads=$threads, acceleration=${acceleration.label})")

            val engine = VoicevoxEngine(
                context = context.applicationContext,
                dictDir = dictDir,
                modelDir = modelDir,
                ort = ort,
                openJtalk = openJtalk,
                threads = threads,
                cache = RenderCache.sentences(context.applicationContext),
                requested = acceleration,
            )
            engine.init(acceleration, onLog, preferredStyleId)
            return engine
        }

        /**
         * ONNX Runtime 的加载。VoicevoxCore 内部用 dlopen，所以要给它一个能找到的「文件名或绝对路径」。
         *
         * 注意这里加载的是 **voicevox_onnxruntime**（VOICEVOX 自建，支持 vv-bin 量化模型），
         * 不是微软的 libonnxruntime.so —— 用错会报
         * `This ONNX Runtime does not support "vv-bin" format`。
         *
         * manifest 里开了 useLegacyPackaging，.so 会被解压到 nativeLibraryDir，
         * 优先用绝对路径（最稳）；拿不到时退化为 soname，走已加载库的句柄。
         */
        private fun loadOnnxruntime(context: Context): Onnxruntime {
            val cached = Onnxruntime.get()
            if (cached.isPresent) return cached.get()

            val libName = "libvoicevox_onnxruntime.so"
            val candidates = listOfNotNull(
                context.applicationInfo.nativeLibraryDir?.let { File(it, libName) },
                File(context.filesDir, libName).takeIf { it.isFile },
            )
            val existing = candidates.firstOrNull { it.isFile }
            if (existing != null) {
                Log.i(TAG, "dlopen by path: ${existing.absolutePath}")
                return Onnxruntime.loadOnce().filename(existing.absolutePath).perform()
            }

            // 兜底：先让系统把库映射进来，再用 soname 让 dlopen 命中已加载的句柄
            System.loadLibrary("voicevox_onnxruntime")
            Log.i(TAG, "dlopen by soname: $libName")
            return Onnxruntime.loadOnce().filename(libName).perform()
        }
    }

    /**
     * 首次构建：按请求的加速方式建 synthesizer，逐个装模型。
     * 单独抽成 @Synchronized 私有方法，避免构造器里就调外部可观察的方法。
     */
    @Synchronized
    private fun init(acceleration: Acceleration, onLog: (String) -> Unit, preferredStyleId: Int) {
        activeAcceleration = Acceleration.CPU
        switchAccelerationInternal(acceleration, onLog)

        val models = modelDir.listFiles { f -> f.extension.equals("vvm", ignoreCase = true) }
            .orEmpty()
            .sortedBy { it.name }
        require(models.isNotEmpty()) { "no .vvm in ${modelDir.absolutePath}" }

        // 0.47.8：先装「含当前声库」的那个文件，其余延迟到首句合成之后再装。
        // 只用 VoiceModelFile 读文件头拿 metas，不 loadVoiceModel，几乎不花时间。
        val ordered = models.sortedByDescending { styleIdsOf(it).contains(preferredStyleId) }
        // 0.47.10：用户自己导入的 .vvm 可能是坏的，以前第一个加载失败就整个引擎起不来
        var first: File? = null
        for (file in ordered) {
            onLog("loading voice model: ${file.name} (first, preferredStyle=$preferredStyleId)")
            val outcome = runCatching { loadModelInternal(file) }
            if (outcome.isSuccess) {
                first = file
                break
            }
            LogStore.error("engine", outcome.exceptionOrNull()!!)
            onLog("skip broken model ${file.name}: ${outcome.exceptionOrNull()?.message}")
        }
        require(first != null) { "no usable .vvm in ${modelDir.absolutePath}" }

        characters = synthesizer.metas().toList()
        deferredModels = models - first!!
        onLog(
            "characters=${characters.size} styles=${styles.size} accel=${activeAcceleration.label} " +
                "deferred=${deferredModels.map { it.name }}",
        )
    }

    /** 只读文件头拿这个 `.vvm` 里的 style 列表（不解码模型）。 */
    private fun styleIdsOf(file: File): Set<Int> = runCatching<Set<Int>> {
        VoiceModelFile(file.absolutePath).use { model ->
            model.metas.flatMap { meta -> meta.styles.map { style -> style.id } }.toSet()
        }
    }.getOrDefault(emptySet())

    /**
     * 后台补齐剩下的 `.vvm`（由 [VoicevoxRuntime] 在首句合成之后调用）。
     *
     * `loadVoiceModel` 与合成共用同一把锁：这里每装一个文件会短暂挡住合成，
     * 所以调用方要等到「首句已经念完」再进来，避免用户刚听第一句就卡住。
     */
    @Synchronized
    fun loadDeferredModels(onLog: (String) -> Unit) {
        val pending = deferredModels
        if (pending.isEmpty()) return
        pending.forEach { file ->
            val started = System.currentTimeMillis()
            onLog("loading voice model (deferred): ${file.name}")
            val outcome = runCatching { loadModelInternal(file) }
            characters = synthesizer.metas().toList()
            outcome.onFailure {
                // 0.47.10：失败以前被吞掉，日志还写 done，排查时完全看不到
                LogStore.error("engine", it)
                onLog("deferred FAILED ${file.name} ${System.currentTimeMillis() - started}ms: ${it.message}")
            }
            if (outcome.isSuccess) {
                onLog("deferred done ${file.name} ${System.currentTimeMillis() - started}ms, ${styles.size} styles")
            }
        }
        deferredModels = emptyList()
    }
}
