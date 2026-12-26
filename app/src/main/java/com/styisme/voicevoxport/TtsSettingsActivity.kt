package com.styisme.voicevoxport

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.slider.Slider
import com.google.android.material.snackbar.Snackbar
import com.styisme.voicevoxport.databinding.ActivityTtsSettingsBinding
import java.io.File
import java.util.concurrent.Executors

/**
 * 系统朗读设置页：把 UtauTTS 设置页里 TTS 的那四张卡片整套搬过来。
 *
 * 卡片顺序与原版一致：系统朗读（声库 + 打开系统设置）→ 时长（mora / pause / lead）→
 * 语调（intonation + 边界声调 + 拉伸适配）→ 波形（停顿上下文 / 时域弯曲 / 微观韵律）。
 * 每项都真的写进 `TtsPrefs`，再由 `VoicevoxEngine.synthesizeForTts` 落到 `AudioQuery` 上，
 * 关掉 App 也不会丢，系统下一次朗读立即生效。
 */
class TtsSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTtsSettingsBinding
    private val prefs by lazy { TtsPrefs.of(this) }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "tts-settings") }
    private val ui = Handler(Looper.getMainLooper())

    private var voices: List<VoicevoxEngine.VoiceStyle> = emptyList()
    private var player: android.media.MediaPlayer? = null
    private val audioDir: File by lazy { File(cacheDir, "tts_preview").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTtsSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        GuideTour.startIfRequested(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        bindVoiceList()
        bindSliders()
        bindSwitches()

        binding.btnTtsSystem.setOnClickListener { openSystemTtsSettings() }
        binding.btnTtsPreview.setOnClickListener { preview() }
        binding.btnReset.setOnClickListener {
            prefs.reset()
            applyValues()
            Snackbar.make(binding.root, R.string.tts_reset_done, Snackbar.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------------
    // 音色
    // ------------------------------------------------------------------

    private fun bindVoiceList() {
        val fallback = listOf(VoicevoxEngine.VoiceStyle(getString(R.string.tts_bank_loading), -1))
        voices = VoicevoxRuntime.peek()?.let { engine ->
            engine.localizedStyles(LocaleUtil.displayLanguage())
        } ?: fallback
        val labels = voices.map { it.label }
        binding.ttsBankInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, labels))
        val saved = prefs.styleId()
        val index = voices.indexOfFirst { it.styleId == saved }.takeIf { it >= 0 } ?: 0
        binding.ttsBankInput.setText(labels.getOrNull(index).orEmpty(), false)
        binding.ttsBankInput.setOnItemClickListener { _, _, position, _ ->
            voices.getOrNull(position)?.let {
                if (it.styleId >= 0) prefs.setStyleId(it.styleId)
            }
        }
        // 引擎可能还没加载完（第一次冷启动），加载完再换完整列表
        if (voices.size <= 1) {
            worker.execute {
                val engine = VoicevoxRuntime.get(this)
                val list = engine.localizedStyles(LocaleUtil.displayLanguage())
                ui.post {
                    voices = list
                    binding.ttsBankInput.setAdapter(
                        ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { it.label })
                    )
                    val savedIndex = list.indexOfFirst { it.styleId == prefs.styleId() }.takeIf { it >= 0 } ?: 0
                    binding.ttsBankInput.setText(list.getOrNull(savedIndex)?.label.orEmpty(), false)
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 滑块
    // ------------------------------------------------------------------

    private fun bindSliders() {
        binding.sliderMora.addOnChangeListener { _, value, _ ->
            binding.valueMora.text = getString(R.string.tts_value_ms, value.toInt())
        }
        binding.sliderPause.addOnChangeListener { _, value, _ ->
            binding.valuePause.text = getString(R.string.tts_value_ms, value.toInt())
        }
        binding.sliderLead.addOnChangeListener { _, value, _ ->
            binding.valueLead.text = getString(R.string.tts_value_ms, value.toInt())
        }
        binding.sliderIntonation.addOnChangeListener { _, value, _ ->
            binding.valueIntonation.text = String.format(java.util.Locale.US, "%.2f", value)
        }
        // 用户松手才落盘，避免拖动过程中频繁写 SharedPreferences
        listOf<Slider>(binding.sliderMora, binding.sliderPause, binding.sliderLead, binding.sliderIntonation)
            .forEach { slider ->
                slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                    override fun onStartTrackingTouch(slider: Slider) = Unit
                    override fun onStopTrackingTouch(slider: Slider) = persist()
                })
            }
    }

    private fun bindSwitches() {
        listOf(
            binding.swBoundary, binding.swStretch, binding.swPauseContext,
            binding.swTimingWarp, binding.swMicroProsody, binding.swStreaming,
        ).forEach { it.setOnCheckedChangeListener { _, _ -> persist() } }
    }

    private fun applyValues() {
        binding.sliderMora.value = prefs.mora().toFloat().coerceIn(20f, 1000f)
        binding.sliderPause.value = prefs.pause().toFloat().coerceIn(0f, 3000f)
        binding.sliderLead.value = prefs.lead().toFloat().coerceIn(0f, 300f)
        binding.sliderIntonation.value = prefs.intonation().coerceIn(0f, 8f)
        binding.swBoundary.isChecked = prefs.boundary()
        binding.swStretch.isChecked = prefs.stretch()
        binding.swPauseContext.isChecked = prefs.pauseContext()
        binding.swTimingWarp.isChecked = prefs.timingWarp()
        binding.swMicroProsody.isChecked = prefs.microProsody()
        binding.swStreaming.isChecked = prefs.streaming()
        binding.valueMora.text = getString(R.string.tts_value_ms, prefs.mora())
        binding.valuePause.text = getString(R.string.tts_value_ms, prefs.pause())
        binding.valueLead.text = getString(R.string.tts_value_ms, prefs.lead())
        binding.valueIntonation.text = String.format(java.util.Locale.US, "%.2f", prefs.intonation())
    }

    private fun persist() {
        prefs.save(
            mora = binding.sliderMora.value.toInt(),
            pause = binding.sliderPause.value.toInt(),
            lead = binding.sliderLead.value.toInt(),
            intonation = binding.sliderIntonation.value,
            boundary = binding.swBoundary.isChecked,
            stretch = binding.swStretch.isChecked,
            pauseContext = binding.swPauseContext.isChecked,
            timingWarp = binding.swTimingWarp.isChecked,
            microProsody = binding.swMicroProsody.isChecked,
            streaming = binding.swStreaming.isChecked,
        )
    }

    // ------------------------------------------------------------------
    // 试听 / 跳系统设置
    // ------------------------------------------------------------------

    /** 用当前参数合成一句，直接放出来——改完立刻能听出差别，不用切到别的应用试。 */
    private fun preview() {
        val styleId = prefs.styleId().takeIf { it >= 0 }
            ?: VoicevoxRuntime.peek()?.styles?.firstOrNull()?.styleId
            ?: return
        binding.ttsPreviewStatus.visibility = View.VISIBLE
        binding.ttsPreviewStatus.text = getString(R.string.tts_preview_working)
        binding.btnTtsPreview.isEnabled = false
        worker.execute {
            val started = System.currentTimeMillis()
            val result = runCatching {
                val engine = VoicevoxRuntime.get(this)
                val wav = engine.synthesizeForTts(
                    text = getString(R.string.tts_preview_text),
                    styleId = styleId,
                    conf = prefs.conf(),
                    speedMul = 1.0,
                )
                val file = File(audioDir, "preview.wav")
                file.writeBytes(wav)
                file
            }
            ui.post {
                binding.btnTtsPreview.isEnabled = true
                result.onSuccess { file ->
                    binding.ttsPreviewStatus.text =
                        getString(R.string.tts_preview_ok, System.currentTimeMillis() - started)
                    play(file)
                }.onFailure { error ->
                    LogStore.error("tts", error)
                    binding.ttsPreviewStatus.text =
                        getString(R.string.tts_preview_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun play(file: File) {
        runCatching {
            player?.runCatching { stop(); release() }
            val mp = android.media.MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.start()
            player = mp
        }.onFailure { LogStore.error("tts", it) }
    }

    private fun openSystemTtsSettings() {
        // 先试各家 ROM 认的私有 Action，再退回通用设置页（与 UtauTTS 的做法一致）
        val candidates = listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_SETTINGS)
        candidates.forEach { action ->
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching { startActivity(intent); true }.getOrDefault(false)
            if (launched) return
        }
        Snackbar.make(binding.root, R.string.tts_open_failed, Snackbar.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        applyValues()
        binding.ttsBankInput.setText(
            voices.firstOrNull { it.styleId == prefs.styleId() }?.label
                ?: voices.firstOrNull()?.label.orEmpty(),
            false,
        )
    }

    override fun onDestroy() {
        player?.runCatching { stop(); release() }
        player = null
        worker.shutdownNow()
        super.onDestroy()
    }
}