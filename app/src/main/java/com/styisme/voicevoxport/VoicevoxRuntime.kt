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

    /** 首句合成结束后再补装剩下的 `.vvm`；最多等 30 s，免得没人出声时永远不补。 */
    private fun startDeferredLoad(engine: VoicevoxEngine) {
        Thread {
            val deadline = System.currentTimeMillis() + 30_000
            while (!engine.firstSpeechDone && System.currentTimeMillis() < deadline) {
                Thread.sleep(200)
            }
            // 0.47.9：补装要拿同一把锁，正在朗读时插进去会卡住用户；先等合成安静 2 s
            while (engine.firstSpeechDone && engine.idleMillis() < 2_000 &&
                System.currentTimeMillis() < deadline + 20_000
            ) {
                Thread.sleep(200)
            }
            runCatching {
                engine.loadDeferredModels { LogStore.add("engine", it) }
            }.onFailure { LogStore.error("engine deferred", it) }
        }.start()
    }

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
                acceleration = EnginePrefs.acceleration(context),
                // 0.47.8：先装含当前声库的那个 .vvm，其余首句之后再补
                preferredStyleId = runCatching {
                    TtsPrefs.of(context).styleId().takeIf { it >= 0 } ?: UiPrefs.styleId(context)
                }.getOrDefault(-1),
                onLog = { LogStore.add("engine", it) },
            )
            lastInitMillis = System.currentTimeMillis() - started
            engine = created
            LogStore.add("engine", "init done ${lastInitMillis}ms")
            startDeferredLoad(created)
            return created
        }
    }

    /**
     * 按偏好切换加速后端（0.22.0）。
     *
     * 引擎对象身份不变，只是内部 `Synthesizer` 被换掉，所以已经持有引用的界面/服务
     * 立刻就用上新后端，不需要重启，也不需要各自刷新引用。
     * 必须放在后台线程调用：要重建会话并把所有 .vvm 重新装回去，几秒钟。
     *
     * @return 实际生效的方式（请求 GPU 但设备不支持时会是 CPU）
     */
    fun switchAcceleration(context: Context, mode: Acceleration): Acceleration {
        val engine = get(context)
        return engine.switchAcceleration(mode) { LogStore.add("engine", it) }
    }

    /** 已经初始化过就直接返回，不触发加载。TTS 服务查声库列表时用。 */
    fun peek(): VoicevoxEngine? = engine
}