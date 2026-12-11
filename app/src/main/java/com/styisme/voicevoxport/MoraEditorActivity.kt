package com.styisme.voicevoxport

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.styisme.voicevoxport.databinding.ActivityMoraEditorBinding
import java.io.File
import java.util.concurrent.Executors

/**
 * 逐音节编辑页（0.12.0；0.45.0 起补上句界、声调核与逐音素长度）。
 *
 * 对应 UtauTTS 的 `UtteranceEditorActivity`，从卡片**长按声库头像**进入。
 * UtauTTS 画的是钢琴卷帘（自绘频率曲线）；VOICEVOX 的编辑单元是 mora，数据源是 `AudioQuery`，
 * 所以界面是「音节条 + 滑块」，改动通过 [VoiceEdit] 叠加回 query。
 *
 * 0.45.0 的三处扩展：
 * - 句界：在选中音节处切分、与下一句合并（改的是 `accentPhrase` 结构，不只是数值）；
 * - 声调核：每句的 `accent` 位置可以前移/后移，听感上就是「高平调在哪里落下」；
 * - 逐音素长度：辅音、元音、句尾停顿分别拖，对应官方编辑器的音素长编辑。
 *
 * 返回时用 `setResult` 把 [VoiceEdit] 交回对话页（含序列化的韵律结构）。
 */
class MoraEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMoraEditorBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "mora-editor") }
    private val ui = Handler(Looper.getMainLooper())
    private val audioDir: File by lazy { File(cacheDir, "editor").apply { mkdirs() } }

    private var player: MediaPlayer? = null
    private var text: String = ""
    private var styleId: Int = 0

    /** 当前编辑中的韵律结构；切分/合并/改核都作用在它上面，保存时序列化进 [VoiceEdit.prosody]。 */
    private var model: ProsodyModel = ProsodyModel.EMPTY
    /** 进来时的自动解析结果：用户没动过结构时，保存就交回原样，不留一份「假编辑」。 */
    private var original: ProsodyModel = ProsodyModel.EMPTY
    private var prosodyDirty = false

    /** 选中的位置：第几句、句内第几个音节；[pauseSelected] 为 true 时选的是句尾停顿。 */
    private var phraseIndex = 0
    private var moraIndex = 0
    private var pauseSelected = false

    private var edit = VoiceEdit.NONE
    private var initialProsody: String? = null
    private var updating = false
    private val chips = mutableListOf<Chip>()

    /** 音节条上的一格；pause 格不可拖音高，只用来选「停顿」。 */
    private data class Chip(val view: TextView, val phrase: Int, val mora: Int, val isPause: Boolean)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMoraEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        styleId = intent.getIntExtra(EXTRA_STYLE, 0)
        initialProsody = intent.getStringExtra(EXTRA_PROSODY)?.takeIf { it.isNotBlank() }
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
            model = original
            prosodyDirty = false
            buildChips()
            select(0, 0)
            Toast.makeText(this, R.string.editor_reset_done, Toast.LENGTH_SHORT).show()
        }
        binding.btnSplit.setOnClickListener { splitHere() }
        binding.btnMerge.setOnClickListener { mergeNext() }
        binding.btnAccentDown.setOnClickListener { shiftAccent(-1) }
        binding.btnAccentUp.setOnClickListener { shiftAccent(+1) }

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
                val auto = VoicevoxRuntime.get(this).prosodyOf(text, styleId)
                auto
            }
            ui.post {
                result.onSuccess { auto ->
                    original = auto
                    // 卡片上已经有手动韵律时优先用它：重新分析会把用户的切分与声调核抹掉
                    model = ProsodyModel.fromJson(initialProsody) ?: auto
                    prosodyDirty = ProsodyModel.fromJson(initialProsody) != null
                    buildChips()
                    if (model.moraCount > 0) select(0, 0)
                    binding.editorStatus.text = getString(R.string.editor_mora_count, model.moraCount)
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
        if (model.phrases.isEmpty()) {
            binding.editorStatus.setText(R.string.editor_empty)
            return
        }
        val density = resources.displayMetrics.density
        model.phrases.forEachIndexed { p, phrase ->
            if (p > 0) {
                // 句界：一条竖线，读得出「切口在哪」，也提醒这里已经是一句新韵律
                val divider = View(this)
                divider.setBackgroundColor(0x33FFFFFF)
                val params = LinearLayout.LayoutParams(
                    (2 * density).toInt(),
                    LinearLayout.LayoutParams.MATCH_PARENT,
                ).apply { marginStart = (8 * density).toInt(); marginEnd = (8 * density).toInt() }
                binding.moraRow.addView(divider, params)
            }
            phrase.moras.forEachIndexed { m, mora ->
                val chip = TextView(this).apply {
                    text = mora.text.ifEmpty { "?" }
                    textSize = 14f
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_mora_chip)
                    isClickable = true
                    isFocusable = true
                    // 声调核之前的音节加粗：改核位置时不用来回数个数
                    if (m < phrase.accent) typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setOnClickListener { select(p, m) }
                }
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                binding.moraRow.addView(chip, params)
                chips.add(Chip(chip, p, m, false))
            }
            phrase.pause?.let {
                val chip = TextView(this).apply {
                    text = "、"
                    textSize = 14f
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    gravity = Gravity.CENTER
                    alpha = 0.55f
                    setBackgroundResource(R.drawable.bg_mora_chip)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { selectPause(p) }
                    contentDescription = getString(R.string.editor_pause)
                }
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                binding.moraRow.addView(chip, params)
                chips.add(Chip(chip, p, -1, true))
            }
        }
        refreshPhraseStatus()
    }

    private fun refreshPhraseStatus() {
        val phrase = model.phrases.getOrNull(phraseIndex) ?: return
        binding.phraseStatus.text = getString(
            R.string.editor_phrase_status,
            phraseIndex + 1,
            model.phrases.size,
            phrase.accent.coerceIn(1, phrase.moras.size.coerceAtLeast(1)),
        )
        binding.btnMerge.isEnabled = phraseIndex + 1 < model.phrases.size
        binding.btnSplit.isEnabled = !pauseSelected && moraIndex in 1 until phrase.moras.size
    }

    // ------------------------------------------------------------------
    // 选择
    // ------------------------------------------------------------------

    private fun select(phrase: Int, mora: Int) {
        phraseIndex = phrase
        moraIndex = mora
        pauseSelected = false
        chips.forEach { it.view.isSelected = !it.isPause && it.phrase == phrase && it.mora == mora }
        applyValues()
        chips.firstOrNull { it.phrase == phrase && it.mora == mora && !it.isPause }?.view?.let { chip ->
            binding.moraRow.post {
                chip.requestRectangleOnScreen(android.graphics.Rect(0, 0, chip.width, chip.height), false)
            }
        }
        refreshPhraseStatus()
    }

    private fun selectPause(phrase: Int) {
        phraseIndex = phrase
        moraIndex = -1
        pauseSelected = true
        chips.forEach { it.view.isSelected = it.isPause && it.phrase == phrase }
        applyValues()
        refreshPhraseStatus()
    }

    // ------------------------------------------------------------------
    // 结构操作
    // ------------------------------------------------------------------

    private fun splitHere() {
        val phrase = model.phrases.getOrNull(phraseIndex) ?: return
        if (pauseSelected || moraIndex !in 1 until phrase.moras.size) {
            Toast.makeText(this, R.string.editor_split_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        model = model.split(phraseIndex, moraIndex)
        prosodyDirty = true
        // 切完停在右句的第一个音节，正常下一步就是改它的声调核
        buildChips()
        select(phraseIndex + 1, 0)
        Toast.makeText(this, R.string.editor_split_done, Toast.LENGTH_SHORT).show()
    }

    private fun mergeNext() {
        if (phraseIndex + 1 >= model.phrases.size) {
            Toast.makeText(this, R.string.editor_merge_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        model = model.merge(phraseIndex)
        prosodyDirty = true
        buildChips()
        select(phraseIndex, moraIndex.coerceAtLeast(0))
        Toast.makeText(this, R.string.editor_merge_done, Toast.LENGTH_SHORT).show()
    }

    private fun shiftAccent(delta: Int) {
        val phrase = model.phrases.getOrNull(phraseIndex) ?: return
        model = model.withAccent(phraseIndex, phrase.accent + delta)
        prosodyDirty = true
        buildChips()
        select(phraseIndex, if (moraIndex >= 0) moraIndex else 0)
    }

    // ------------------------------------------------------------------
    // 滑块
    // ------------------------------------------------------------------

    /** 摊平后的音节下标（与 [VoiceEdit] 的逐音节表一致；pause 不占位）。 */
    private fun flatIndex(phrase: Int, mora: Int): Int {
        var index = 0
        for (p in 0 until phrase) index += model.phrases.getOrNull(p)?.moras?.size ?: 0
        return index + mora
    }

    private fun bindSliders() {
        binding.sliderPitch.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating || pauseSelected || moraIndex < 0) return@addOnChangeListener
            edit = edit.setMoraPitch(flatIndex(phraseIndex, moraIndex), value / 100.0)
            binding.valuePitch.text = getString(R.string.editor_value_cents, value.toInt())
        }
        binding.sliderLength.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating || pauseSelected || moraIndex < 0) return@addOnChangeListener
            edit = edit.setMoraLength(flatIndex(phraseIndex, moraIndex), value.toDouble())
            binding.valueLength.text = String.format(java.util.Locale.US, "×%.2f", value)
        }
        binding.sliderConsonant.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating || pauseSelected || moraIndex < 0) return@addOnChangeListener
            model = model.withMoraLengths(phraseIndex, moraIndex, consonantLength = value / 1000.0)
            prosodyDirty = true
            binding.valueConsonant.text = getString(R.string.editor_value_ms, value.toInt())
        }
        binding.sliderVowel.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating || pauseSelected || moraIndex < 0) return@addOnChangeListener
            model = model.withMoraLengths(phraseIndex, moraIndex, vowelLength = value / 1000.0)
            prosodyDirty = true
            binding.valueVowel.text = getString(R.string.editor_value_ms, value.toInt())
        }
        binding.sliderPause.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || updating) return@addOnChangeListener
            model = model.withPauseLength(phraseIndex, value / 1000.0)
            prosodyDirty = true
            binding.valuePause.text = getString(R.string.editor_value_ms, value.toInt())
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

    /** 把 [edit] 与 [model] 写回界面；`updating` 标记避免程序赋值被当成用户拖动。 */
    private fun applyValues() {
        updating = true
        binding.sliderShift.value = edit.pitchSemitones.toFloat().coerceIn(-12f, 12f)
        binding.valueShift.text = String.format(java.util.Locale.US, "%+.1f", edit.pitchSemitones)
        binding.sliderScale.value = edit.lengthScale.toFloat().coerceIn(0.5f, 2.0f)
        binding.valueScale.text = String.format(java.util.Locale.US, "×%.2f", edit.lengthScale)

        val mora = model.phrases.getOrNull(phraseIndex)?.moras?.getOrNull(moraIndex)
        val hasMora = mora != null && !pauseSelected
        val flat = if (hasMora) flatIndex(phraseIndex, moraIndex) else -1
        val cents = if (flat >= 0) (edit.moraPitch[flat] ?: 0.0) * 100.0 else 0.0
        binding.sliderPitch.value = cents.toFloat().coerceIn(-800f, 800f)
        binding.valuePitch.text = getString(R.string.editor_value_cents, cents.toInt())
        val scale = if (flat >= 0) (edit.moraLength[flat] ?: 1.0) else 1.0
        binding.sliderLength.value = scale.toFloat().coerceIn(0.3f, 3.0f)
        binding.valueLength.text = String.format(java.util.Locale.US, "×%.2f", scale)

        binding.sliderPitch.isEnabled = hasMora
        binding.sliderLength.isEnabled = hasMora

        // 音素长度：没有辅音的音节（あ/い/う…）拖辅音没有意义，直接禁用
        val consonantMs = ((mora?.consonantLength ?: 0.0) * 1000.0).toFloat()
        binding.sliderConsonant.isEnabled = hasMora && mora?.consonant != null
        binding.sliderConsonant.value = consonantMs.coerceIn(0f, 300f)
        binding.valueConsonant.text = getString(R.string.editor_value_ms, consonantMs.toInt())

        val vowelMs = ((mora?.vowelLength ?: 0.1) * 1000.0).toFloat()
        binding.sliderVowel.isEnabled = hasMora
        binding.sliderVowel.value = vowelMs.coerceIn(20f, 1000f)
        binding.valueVowel.text = getString(R.string.editor_value_ms, vowelMs.toInt())

        val pause = model.phrases.getOrNull(phraseIndex)?.pause
        val pauseMs = ((pause?.vowelLength ?: 0.0) * 1000.0).toFloat()
        binding.sliderPause.isEnabled = pause != null
        binding.sliderPause.value = pauseMs.coerceIn(0f, 2000f)
        binding.valuePause.text =
            if (pause == null) getString(R.string.editor_pause_none)
            else getString(R.string.editor_value_ms, pauseMs.toInt())

        updating = false
    }

    // ------------------------------------------------------------------
    // 试听 / 保存
    // ------------------------------------------------------------------

    /** 当前编辑结果：韵律结构与逐音节偏移一起交给引擎，缓存键才算得对。 */
    private fun currentEdit(): VoiceEdit =
        edit.copy(prosody = if (prosodyDirty) model.toJson() else initialProsody)

    private fun preview() {
        binding.btnPreview.isEnabled = false
        binding.editorStatus.setText(R.string.editor_working)
        val snapshot = currentEdit()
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
                putExtra(EXTRA_PROSODY, if (prosodyDirty) model.toJson() else initialProsody)
                // 「应用到全部卡片」只广播整句级的两个值；逐音节与韵律结构留在本条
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
        const val EXTRA_PROSODY = "prosody"
        const val EXTRA_APPLY_ALL = "apply_all"

        fun intent(context: Context, text: String, styleId: Int, edit: VoiceEdit): Intent =
            Intent(context, MoraEditorActivity::class.java).apply {
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_STYLE, styleId)
                putExtra(EXTRA_PITCH, edit.pitchSemitones)
                putExtra(EXTRA_SCALE, edit.lengthScale)
                putExtra(EXTRA_MORA_PITCH, mapJson(edit.moraPitch))
                putExtra(EXTRA_MORA_LENGTH, mapJson(edit.moraLength))
                putExtra(EXTRA_PROSODY, edit.prosody)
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
