package com.styisme.voicevoxport

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.styisme.voicevoxport.databinding.ActivityMoraEditorBinding
import java.io.File
import java.util.concurrent.Executors

/**
 * 逐音节编辑页（对应 UtauTTS 的 `UtteranceEditorActivity`，从卡片**长按声库头像**进入）。
 *
 * UtauTTS 画的是钢琴卷帘（自绘曲线，改的是它引擎的逐音节音高/时长）；
 * VOICEVOX 这边的编辑单元同样是 mora，但数据源是 `AudioQuery`，所以界面改成
 * 「音节条 + 选中音节两个滑块 + 整句两个滑块」，改动通过 `VoiceEdit` 叠加回 query。
 *
 * 返回时用 `setResult` 把 `VoiceEdit` 交回对话页（对话页负责写进卡片、存草稿、下次按整句合成）。
 */
class MoraEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMoraEditorBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "mora-editor") }
    private val ui = Handler(Looper.getMainLooper())
    private val audioDir: File by lazy { File(cacheDir, "editor").apply { mkdirs() } }

    private var player: MediaPlayer? = null
    private var text: String = ""
    private var styleId: Int = 0

    private var moras: List<MoraInfo> = emptyList()
    /** 选中音节在列表里的位置（不是编辑下标；编辑下标取 `moras[selected].editIndex`）。 */
    private var selected = -1
    private var edit = VoiceEdit.NONE
    private var updating = false
    private val chips = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMoraEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        styleId = intent.getIntExtra(EXTRA_STYLE, 0)
        edit = VoiceEdit(
            pitchSemitones = intent.getDoubleExtra(EXTRA_PITCH, 0.0),
            lengthScale = intent.getDoubleExtra(EXTRA_SCALE, 1.0),
            moraPitch = parseMapJson(intent.getStringExtra(EXTRA_MORA_PITCH)),
            moraLength = parseMapJson(intent.getStringExtra(EXTRA_MORA_LENGTH)),
        )

        binding.editorText.text = text
        binding.editorBank.text = VoiceCatalog.labelOfStyleId(styleId, LocaleUtil.displayLanguage())
            ?: getString(R.string.editor_bank_unknown)

        bindSliders()
        binding.btnPreview.setOnClickListener { preview() }
        binding.btnSave.setOnClickListener { save(applyToAll = false) }
        binding.btnApplyAll.setOnClickListener { save(applyToAll = true) }
        binding.btnReset.setOnClickListener {
            edit = VoiceEdit.NONE
            applyValues()
            Toast.makeText(this, R.string.editor_reset_done, Toast.LENGTH_SHORT).show()
        }

        analyze()
    }

    // ------------------------------------------------------------------
    // 解析音节
    // ------------------------------------------------------------------

    private fun analyze() {
        if (text.isBlank()) {
            binding.editorStatus.setText(R.string.editor_empty)
            binding.btnPreview.isEnabled = false
            binding.btnSave.isEnabled = false
            return
        }
        binding.editorStatus.setText(R.string.editor_analyzing)
        worker.execute {
            val result = runCatching {
                VoicevoxRuntime.get(this).analyzeMoras(text, styleId)
            }
            ui.post {
                result.onSuccess { list ->
                    moras = list
                    buildChips()
                    binding.editorStatus.text = getString(R.string.editor_mora_count, list.count { !it.isPause })
                    // 默认选第一个可编辑音节，进来就能拖滑块
                    list.indexOfFirst { !it.isPause }.takeIf { it >= 0 }?.let { select(it) }
                    applyValues()
                }.onFailure { error ->
                    LogStore.error("editor", error)
                    binding.editorStatus.text = getString(R.string.editor_analyze_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun buildChips() {
        binding.moraRow.removeAllViews()
        chips.clear()
        moras.forEachIndexed { index, mora ->
            val chip = TextView(this).apply {
                text = if (mora.isPause) "、" else mora.text
                textSize = 14f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_mora_chip)
                isClickable = !mora.isPause
                isFocusable = !mora.isPause
                if (mora.isPause) alpha = 0.55f
                setOnClickListener {
                    if (mora.isPause) return@setOnClickListener
                    select(index)
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            binding.moraRow.addView(chip, params)
            chips.add(chip)
        }
    }

    private fun select(index: Int) {
        selected = index
        chips.forEachIndexed { i, chip -> chip.isSelected = (i == index) }
        applyValues()
        chips.getOrNull(index)?.let { chip ->
            binding.moraRow.post { chip.requestRectangleOnScreen(android.graphics.Rect(0, 0, chip.width, chip.height), false) }
        }
    }

    // ------------------------------------------------------------------
    // 滑块
    // ------------------------------------------------------------------

    private fun bindSliders() {
        // 选中音节的音高（音分，1 半音 = 100 音分）
        binding.sliderPitch.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating) return@addOnChangeListener
            moras.getOrNull(selected)?.editIndex?.takeIf { it >= 0 }?.let {
                edit = edit.setMoraPitch(it, value / 100.0)
            }
            binding.valuePitch.text = getString(R.string.editor_value_cents, value.toInt())
        }
        binding.sliderLength.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating) return@addOnChangeListener
            moras.getOrNull(selected)?.editIndex?.takeIf { it >= 0 }?.let {
                edit = edit.setMoraLength(it, value.toDouble())
            }
            binding.valueLength.text = String.format(java.util.Locale.US, "×%.2f", value)
        }
        binding.sliderShift.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating) return@addOnChangeListener
            edit = edit.withPitch(value.toDouble())
            binding.valueShift.text = String.format(java.util.Locale.US, "%+.1f", value)
        }
        binding.sliderScale.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating) return@addOnChangeListener
            edit = edit.withLength(value.toDouble())
            binding.valueScale.text = String.format(java.util.Locale.US, "×%.2f", value)
        }
    }

    /** 把 [edit] 写回界面；`updating` 标记避免程序赋值被当成用户拖动。 */
    private fun applyValues() {
        updating = true
        binding.sliderShift.value = edit.pitchSemitones.toFloat().coerceIn(-12f, 12f)
        binding.valueShift.text = String.format(java.util.Locale.US, "%+.1f", edit.pitchSemitones)
        binding.sliderScale.value = edit.lengthScale.toFloat().coerceIn(0.5f, 2.0f)
        binding.valueScale.text = String.format(java.util.Locale.US, "×%.2f", edit.lengthScale)

        val editIndex = moras.getOrNull(selected)?.editIndex ?: -1
        val cents = if (editIndex >= 0) (edit.moraPitch[editIndex] ?: 0.0) * 100.0 else 0.0
        binding.sliderPitch.value = cents.toFloat().coerceIn(-800f, 800f)
        binding.valuePitch.text = getString(R.string.editor_value_cents, cents.toInt())
        val scale = if (editIndex >= 0) (edit.moraLength[editIndex] ?: 1.0) else 1.0
        binding.sliderLength.value = scale.toFloat().coerceIn(0.3f, 3.0f)
        binding.valueLength.text = String.format(java.util.Locale.US, "×%.2f", scale)

        val enabled = editIndex >= 0
        binding.sliderPitch.isEnabled = enabled
        binding.sliderLength.isEnabled = enabled
        updating = false
    }

    // ------------------------------------------------------------------
    // 试听 / 保存
    // ------------------------------------------------------------------

    private fun preview() {
        binding.btnPreview.isEnabled = false
        binding.editorStatus.setText(R.string.editor_working)
        val snapshot = edit
        worker.execute {
            val started = System.currentTimeMillis()
            val result = runCatching {
                val wav = VoicevoxRuntime.get(this).synthesizeEdited(
                    text = text,
                    styleId = styleId,
                    speed = 1.0,
                    pitch = 0.0,
                    intonation = 1.0,
                    edit = snapshot,
                )
                val file = File(audioDir, "preview.wav")
                file.writeBytes(wav)
                file
            }
            ui.post {
                binding.btnPreview.isEnabled = true
                result.onSuccess { file ->
                    binding.editorStatus.text =
                        getString(R.string.editor_preview_ok, System.currentTimeMillis() - started)
                    play(file)
                }.onFailure { error ->
                    LogStore.error("editor", error)
                    binding.editorStatus.text = getString(R.string.editor_preview_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun play(file: File) {
        runCatching {
            player?.runCatching { stop(); release() }
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.start()
            player = mp
        }.onFailure { LogStore.error("editor", it) }
    }

    private fun save(applyToAll: Boolean) {
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(EXTRA_PITCH, edit.pitchSemitones)
                putExtra(EXTRA_SCALE, edit.lengthScale)
                putExtra(EXTRA_MORA_PITCH, mapJson(edit.moraPitch))
                putExtra(EXTRA_MORA_LENGTH, mapJson(edit.moraLength))
                // 「应用到全部卡片」只广播整句级的两个值；逐音节偏移留在本条
                putExtra(EXTRA_APPLY_ALL, applyToAll)
            },
        )
        finish()
    }

    override fun onDestroy() {
        player?.runCatching { stop(); release() }
        player = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_STYLE = "style"
        const val EXTRA_PITCH = "pitch"
        const val EXTRA_SCALE = "scale"
        const val EXTRA_MORA_PITCH = "mora_pitch"
        const val EXTRA_MORA_LENGTH = "mora_length"
        const val EXTRA_APPLY_ALL = "apply_all"

        fun intent(context: Context, text: String, styleId: Int, edit: VoiceEdit): Intent =
            Intent(context, MoraEditorActivity::class.java).apply {
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_STYLE, styleId)
                putExtra(EXTRA_PITCH, edit.pitchSemitones)
                putExtra(EXTRA_SCALE, edit.lengthScale)
                putExtra(EXTRA_MORA_PITCH, mapJson(edit.moraPitch))
                putExtra(EXTRA_MORA_LENGTH, mapJson(edit.moraLength))
            }
    }
}

/** 把逐音节映射写成 JSON 字符串（对话页、编辑页、批量页共用同一种格式）。 */
fun mapJson(map: Map<Int, Double>): String {
    val json = org.json.JSONObject()
    map.forEach { (key, value) -> json.put(key.toString(), value) }
    return json.toString()
}

/** 解析 [mapJson] 写出的字符串；坏数据一律当空表，不让一条脏草稿打断恢复。 */
fun parseMapJson(json: String?): Map<Int, Double> {
    if (json.isNullOrBlank()) return emptyMap()
    return runCatching {
        val objectJson = org.json.JSONObject(json)
        objectJson.keys().asSequence().associate { it.toInt() to objectJson.getDouble(it) }
    }.getOrDefault(emptyMap())
}