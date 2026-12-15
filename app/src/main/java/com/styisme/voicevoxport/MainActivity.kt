package com.styisme.voicevoxport

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.styisme.voicevoxport.databinding.ActivityMainBinding
import java.io.File
import java.util.concurrent.Executors

/**
 * 单句合成页（0.10.0 起与设置页分离）。
 *
 * 这里只做一件事：选声库 + 调三个参数 + 输入一段话 + 「合成并播放 / 导出 WAV」。
 * 端口、令牌、语言、声库下载、日志全部在 `SettingsActivity`，本页不再出现配置项。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "voicevox-worker") }
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var engine: VoicevoxEngine? = null
    private var voices: List<VoicevoxEngine.VoiceStyle> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        GuideTour.startIfRequested(this)
        // 0.47.3：「文本转语音」页的判定发生在 Settings 进程里，用客户端 API 自检一遍留证据
        TtsProbe.start(this)

        setSupportActionBar(binding.toolbar)
        // 从对话页的齿轮进来：给一个返回箭头，点它回对话页
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.progress.visibility = View.VISIBLE
        binding.btnSpeak.setOnClickListener { synthesize(export = false) }
        binding.btnExport.setOnClickListener { synthesize(export = true) }
        binding.btnPreset.setOnClickListener { showPresets() }
        binding.btnWrap.setOnClickListener { wrapLines() }
        listOf(binding.speed, binding.pitch, binding.intonation).forEach {
            it.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) = updateLabels()
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        updateLabels()

        // 断句开关：默认值随系统设置页里最近一次的选择（对话页也读同一个开关）
        binding.swSplit.isChecked = UiPrefs.autoSplit(this)
        // 断句开关 / 文本变化时刷新「N 句 · 最长 M 字」的提示
        binding.swSplit.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setAutoSplit(this, checked)
            updateSplitPreview()
        }
        binding.text.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = updateSplitPreview()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        initEngine()
    }

    // ------------------------------------------------------------------
    // 引擎初始化
    // ------------------------------------------------------------------

    private fun initEngine() {
        worker.execute {
            try {
                val created = VoicevoxRuntime.get(this) { pct ->
                    ui.post {
                        binding.progress.isIndeterminate = false
                        binding.progress.progress = pct
                        binding.status.text = getString(R.string.status_assets, pct)
                    }
                }
                ui.post {
                    binding.status.text = getString(R.string.status_loading_engine)
                    binding.progress.isIndeterminate = true
                }
                engine = created
                voices = created.localizedStyles(LocaleUtil.displayLanguage())
                ui.post {
                    binding.progress.visibility = View.GONE
                    binding.status.text =
                        getString(R.string.status_ready, created.characters.size, voices.size)
                    bindVoices()
                    refreshButtons()
                }
            } catch (t: Throwable) {
                LogStore.error("ui", t)
                ui.post {
                    binding.progress.visibility = View.GONE
                    binding.status.text = getString(R.string.status_init_failed)
                    refreshButtons()
                }
            }
        }
    }

    /** 角色/风格下拉。UtauTTS 用的是 ExposedDropdownMenu，这里保持一致，不再用 Spinner。 */
    private fun bindVoices() {
        val labels = voices.map { it.label }
        if (labels.isEmpty()) return
        binding.voiceInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, labels),
        )
        binding.voiceInput.setText(labels.first(), false)
    }

    private fun selectedStyleId(): Int? {
        val label = binding.voiceInput.text?.toString().orEmpty()
        val style = voices.firstOrNull { it.label == label } ?: voices.firstOrNull()
        return style?.styleId
    }

    // ------------------------------------------------------------------
    // 参数预设（0.44.0）
    // ------------------------------------------------------------------

    /**
     * 预设弹窗：点一项套用，长按删除，底部「保存当前」。
     *
     * 与官方编辑器的差别：官方把预设挂在整个编辑器上、随时可换；这里只管
     * 语速 / 音高 / 语调三个滑块与声库，够单句页用，也不假装支持「逐音节参数」。
     */
    private fun showPresets() {
        val store = PresetStore.open(this)
        val presets = store.all()
        val names = presets.map { "${it.name} · ${getString(R.string.preset_style_hint, it.styleId)}" }
            .ifEmpty { listOf(getString(R.string.preset_empty)) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.preset_title)
            .setItems(names.toTypedArray()) { d, which ->
                if (which < presets.size) {
                    applyPreset(presets[which])
                    Toast.makeText(this, getString(R.string.preset_applied, presets[which].name), Toast.LENGTH_SHORT).show()
                    d.dismiss()
                }
            }
            .setNeutralButton(R.string.preset_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                askPresetName(store) { dialog.dismiss() }
            }
            if (presets.isNotEmpty()) {
                dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
                    val preset = presets[position]
                    AlertDialog.Builder(this)
                        .setTitle(R.string.preset_delete)
                        .setMessage(getString(R.string.preset_delete_confirm, preset.name))
                        .setPositiveButton(R.string.preset_delete) { _, _ ->
                            store.remove(preset.id)
                            Toast.makeText(this, R.string.preset_deleted, Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    true
                }
            }
        }
        dialog.show()
    }

    private fun askPresetName(store: PresetStore, onSaved: () -> Unit) {
        val input = EditText(this).apply { hint = getString(R.string.preset_name) }
        AlertDialog.Builder(this)
            .setTitle(R.string.preset_save)
            .setView(input)
            .setPositiveButton(R.string.preset_save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val styleId = selectedStyleId() ?: -1
                store.upsert(
                    PresetStore.Preset(
                        id = store.nextId(),
                        name = name,
                        speakerUuid = "",
                        styleId = styleId,
                        speedScale = binding.speed.progress / 50.0,
                        pitchScale = (binding.pitch.progress - 50) / 50.0,
                        intonationScale = binding.intonation.progress / 50.0,
                        volumeScale = 1.0,
                        prePhonemeLength = 0.1,
                        postPhonemeLength = 0.1,
                    ),
                )
                Toast.makeText(this, R.string.preset_saved, Toast.LENGTH_SHORT).show()
                onSaved()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyPreset(preset: PresetStore.Preset) {
        binding.speed.progress = (preset.speedScale * 50.0).toInt().coerceIn(0, 100)
        binding.pitch.progress = (50.0 + preset.pitchScale * 50.0).toInt().coerceIn(0, 100)
        binding.intonation.progress = (preset.intonationScale * 50.0).toInt().coerceIn(0, 100)
        updateLabels()
        // 声库能对上就一并换掉；对不上（预设来自已删声库）只套参数，不动当前选择
        val picked = voices.firstOrNull { it.styleId == preset.styleId }
        if (picked != null) binding.voiceInput.setText(picked.label, false)
    }

    // ------------------------------------------------------------------
    // 自动断句 / 自动分行
    // ------------------------------------------------------------------

    private fun updateSplitPreview() {
        val text = binding.text.text?.toString().orEmpty()
        if (!binding.swSplit.isChecked || text.isBlank()) {
            binding.splitPreview.visibility = View.GONE
            return
        }
        val sentences = SentenceSplitter.split(text)
        binding.splitPreview.visibility = View.VISIBLE
        binding.splitPreview.text = getString(
            R.string.split_preview,
            sentences.size,
            sentences.maxOfOrNull { it.length } ?: 0,
        )
    }

    /** 自动分行：只在每个句末标点后补换行，不改动任何原有字符。 */
    private fun wrapLines() {
        val original = binding.text.text?.toString().orEmpty()
        if (original.isBlank()) {
            binding.status.text = getString(R.string.status_empty_text)
            return
        }
        val wrapped = SentenceSplitter.wrapAtSentenceEnds(original)
        binding.text.setText(wrapped)
        binding.text.setSelection(wrapped.length)
        LogStore.add("ui", "auto line break: ${original.count { it == '\n' }} → ${wrapped.count { it == '\n' }} breaks")
    }

    // ------------------------------------------------------------------
    // 合成
    // ------------------------------------------------------------------

    private fun updateLabels() {
        binding.speedLabel.text = getString(R.string.value_label, getString(R.string.speed), speedScale())
        binding.pitchLabel.text = getString(R.string.value_label, getString(R.string.pitch), pitchScale())
        binding.intonationLabel.text =
            getString(R.string.value_label, getString(R.string.intonation), intonationScale())
    }

    private fun speedScale() = String.format("%.2f", binding.speed.progress / 50.0)
    private fun pitchScale() = String.format("%.2f", (binding.pitch.progress - 50) / 50.0)
    private fun intonationScale() = String.format("%.2f", binding.intonation.progress / 50.0)

    private fun refreshButtons() {
        val can = engine != null
        binding.btnSpeak.isEnabled = can
        binding.btnExport.isEnabled = can
    }

    private fun synthesize(export: Boolean) {
        val eng = engine ?: return
        val text = binding.text.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            binding.status.text = getString(R.string.status_empty_text)
            return
        }
        val styleId = selectedStyleId() ?: return

        // 参数在 UI 线程一次取好，后台线程不再碰 View
        val speed = binding.speed.progress / 50.0
        val pitch = (binding.pitch.progress - 50) / 50.0
        val intonation = binding.intonation.progress / 50.0
        // 断句开：逐句合成再拼接；关：整段一次交给引擎
        val split = binding.swSplit.isChecked
        val sentences = if (split) SentenceSplitter.split(text) else listOf(text)
        if (sentences.isEmpty()) {
            binding.status.text = getString(R.string.status_empty_text)
            return
        }

        binding.btnSpeak.isEnabled = false
        binding.btnExport.isEnabled = false
        binding.status.text = getString(R.string.status_synth)

        worker.execute {
            val started = System.currentTimeMillis()
            try {
                val parts = ArrayList<ByteArray>(sentences.size)
                sentences.forEachIndexed { index, sentence ->
                    ui.post {
                        binding.status.text = getString(
                            R.string.status_synth_sentence,
                            index + 1, sentences.size, sentence.take(18),
                        )
                    }
                    parts.add(
                        eng.synthesizeWav(
                            // 中文先转片假名（ZH→JA），日语文本原样
                            text = ZhJa.engine(sentence),
                            styleId = styleId,
                            speed = speed,
                            pitch = pitch,
                            intonation = intonation,
                        ),
                    )
                }
                val wav = if (parts.size == 1) parts.first() else WavMux.concat(parts)
                val elapsed = System.currentTimeMillis() - started
                LogStore.add(
                    "ui",
                    "synthesized ${wav.size}B / ${WavMux.durationMs(wav)}ms / ${elapsed}ms " +
                        "(sentences=${sentences.size}, split=$split, style=$styleId)",
                )

                if (export) {
                    val out = newWavFile()
                    out.writeBytes(wav)
                    LogStore.add("ui", "exported ${out.absolutePath}")
                    ui.post { binding.status.text = getString(R.string.status_saved) }
                } else {
                    WavPlayer.play(wav)
                    ui.post { binding.status.text = getString(R.string.status_playing) }
                }
            } catch (t: Throwable) {
                LogStore.error("ui", t)
                ui.post { binding.status.text = getString(R.string.status_synth_failed) }
            } finally {
                ui.post { refreshButtons() }
            }
        }
    }

    private fun newWavFile(): File {
        val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
        return File(dir, "voicevox_${System.currentTimeMillis()}.wav")
    }

    // ------------------------------------------------------------------
    // 本地 API：把声库暴露给 UtauTTS（外部声库引擎）
    // ------------------------------------------------------------------

    override fun onDestroy() {
        WavPlayer.stop()
        worker.shutdownNow()
        super.onDestroy()
    }

    private companion object {
        const val UTAUTTS_PACKAGE = "org.utautts.mobile"
        const val REQUEST_NOTIFICATIONS = 41
    }
}