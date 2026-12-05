package com.styisme.voicevoxport

import android.content.Context

/**
 * 进程级引擎单例。
 *
 * 界面（MainActivity）与系统 TTS 服务（TtsService）跑在同一进程里，
 * 如果各自 new 一个引擎，等于同时驻留两份 ONNX 模型 + 词典（160MB+），
 * 低内存机型会直接 OOM，表现为「系统 TTS 完全没声音」。
 * 所以两条入口都必须走这里拿同一个实例。
 */
object VoicevoxRuntime {

    @Volatile private var engine: VoicevoxEngine? = null
    @Volatile var lastInitMillis: Long = 0
        private set
    private val lock = Any()

    fun get(context: Context, onProgress: ((Int) -> Unit)? = null): VoicevoxEngine {
        engine?.let { return it }
        synchronized(lock) {
            engine?.let { return it }
            val started = System.currentTimeMillis()
            val paths = AssetInstaller.ensureInstalled(context) { msg, pct ->
                LogStore.add("asset", "$msg ($pct%)")
                onProgress?.invoke(pct)
            }
            val created = VoicevoxEngine.create(
                context = context.applicationContext,
                dictDir = paths.dictDir,
                modelDir = paths.modelDir,
                onLog = { LogStore.add("engine", it) },
            )
            lastInitMillis = System.currentTimeMillis() - started
            engine = created
            LogStore.add("engine", "init done ${lastInitMillis}ms")
            return created
        }
    }

    /** 已经初始化过就直接返回，不触发加载。TTS 服务查声库列表时用。 */
    fun peek(): VoicevoxEngine? = engine
}