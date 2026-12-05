package com.styisme.voicevoxport

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.styisme.voicevoxport.databinding.ActivityBatchEditBinding

/**
 * 批量编辑页（UtauTTS 原版没有这个功能，是本次新增）。
 *
 * 做法保持「只改偏移、不动文本」：勾选若干条，统一叠加整句音高偏移 / 时长倍率，
 * 可选把声库统一成某一个 style，或者一键清掉所有手动编辑（回到引擎自动韵律）。
 *
 * 结果通过 `setResult` 回传：`EXTRA_TARGETS`（被勾选卡片的下标，逗号分隔）、
 * `EXTRA_PITCH`、`EXTRA_SCALE`、`EXTRA_REPLACE`（true = 覆盖而非叠加）、
 * `EXTRA_STYLE`（-1 表示不改声库）、`EXTRA_CLEAR`（true = 清掉逐音节与整句偏移）。
 */
class BatchEditActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBatchEditBinding
    private val checked = mutableSetOf<Int>()
    private var selectedStyleId = -1
    private var styleIds: IntArray = IntArray(0)
    private var labels: Array<String> = emptyArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBatchEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        val count = intent.getIntExtra(EXTRA_COUNT, 0)
        val texts = intent.getStringArrayExtra(EXTRA_TEXT) ?: emptyArray()
        labels = intent.getStringArrayExtra(EXTRA_LABELS) ?: emptyArray()
        styleIds = intent.getIntArrayExtra(EXTRA_STYLE_IDS) ?: IntArray(0)

        buildList(count, texts)
        bindBank()

        binding.btnSelectAll.setOnClickListener {
            if (checked.size == count) {
                checked.clear()
            } else {
                for (i in 0 until count) checked.add(i)
            }
            refreshChecks()
            updateSummary()
        }

        binding.sliderShift.addOnChangeListener { _, value, _ ->
            binding.valueShift.text = String.format(java.util.Locale.US, "%+.1f", value)
        }
        binding.sliderScale.addOnChangeListener { _, value, _ ->
            binding.valueScale.text = String.format(java.util.Locale.US, "×%.2f", value)
        }
        // 滑块语义：短按「应用」= 在现有值上叠加（0 半音 / ×1.00 即无变化），长按 = 直接覆盖成滑块值
        binding.valueShift.text = String.format(java.util.Locale.US, "%+.1f", 0.0)
        binding.valueScale.text = String.format(java.util.Locale.US, "×%.2f", 1.0)

        binding.btnApply.setOnClickListener { apply(replace = false) }
        // 长按「应用」= 覆盖（把偏移直接设成滑块值，而不是在当前值上再叠一层）
        binding.btnApply.setOnLongClickListener {
            apply(replace = true)
            true
        }
        binding.btnClearEdits.setOnClickListener { clearEdits() }
        updateSummary()
    }

    private fun buildList(count: Int, texts: Array<String>) {
        binding.batchList.removeAllViews()
        for (i in 0 until count) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val box = CheckBox(this).apply {
                isChecked = false
                setOnCheckedChangeListener { _, value ->
                    if (value) checked.add(i) else checked.remove(i)
                    updateSummary()
                }
            }
            val label = TextView(this).apply {
                text = "${i + 1}. ${texts.getOrElse(i) { "" }.take(40)}"
                textSize = 14f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            row.addView(box, LinearLayout.LayoutParams(dp(40), LinearLayout.LayoutParams.WRAP_CONTENT))
            row.addView(
                label,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.setOnClickListener { box.isChecked = !box.isChecked }
            binding.batchList.addView(row)
        }
    }

    private fun refreshChecks() {
        for (i in 0 until binding.batchList.childCount) {
            val row = binding.batchList.getChildAt(i)
            (row as? LinearLayout)?.getChildAt(0)?.let { (it as CheckBox).isChecked = checked.contains(i) }
        }
    }

    private fun bindBank() {
        val options = labels.toList()
        binding.batchBankInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, options)
        )
        binding.batchBankInput.setText(getString(R.string.batch_bank_keep), false)
        binding.batchBankInput.setOnItemClickListener { _, _, position, _ ->
            selectedStyleId = styleIds.getOrElse(position) { -1 }
        }
        binding.swUseBank.setOnCheckedChangeListener { _, value ->
            binding.batchBankField.isEnabled = value
            if (!value) {
                selectedStyleId = -1
                binding.batchBankInput.setText(getString(R.string.batch_bank_keep), false)
            }
        }
        binding.batchBankField.isEnabled = false
    }

    private fun updateSummary() {
        binding.batchSummary.text = getString(R.string.batch_selected, checked.size)
        val enabled = checked.isNotEmpty()
        binding.btnApply.isEnabled = enabled
        binding.btnClearEdits.isEnabled = enabled
    }

    private fun apply(replace: Boolean) {
        if (checked.isEmpty()) return
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(OUT_TARGETS, checked.sorted().joinToString(","))
                putExtra(OUT_PITCH, binding.sliderShift.value.toDouble())
                putExtra(OUT_SCALE, binding.sliderScale.value.toDouble())
                putExtra(OUT_REPLACE, replace)
                putExtra(OUT_STYLE, if (binding.swUseBank.isChecked) selectedStyleId else -1)
                putExtra(OUT_CLEAR, false)
            },
        )
        Toast.makeText(
            this,
            getString(if (replace) R.string.batch_done_replace else R.string.batch_done_add, checked.size),
            Toast.LENGTH_SHORT,
        ).show()
        finish()
    }

    private fun clearEdits() {
        if (checked.isEmpty()) return
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(OUT_TARGETS, checked.sorted().joinToString(","))
                putExtra(OUT_CLEAR, true)
            },
        )
        Toast.makeText(this, R.string.batch_done_clear, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_COUNT = "count"
        const val EXTRA_TEXT = "texts"
        const val EXTRA_LABELS = "labels"
        const val EXTRA_STYLE_IDS = "style_ids"

        const val OUT_TARGETS = "targets"
        const val OUT_PITCH = "pitch"
        const val OUT_SCALE = "scale"
        const val OUT_REPLACE = "replace"
        const val OUT_STYLE = "style"
        const val OUT_CLEAR = "clear"

        fun intent(
            context: android.content.Context,
            texts: List<String>,
            styleLabels: List<String>,
            styleIds: List<Int>,
        ): Intent = Intent(context, BatchEditActivity::class.java).apply {
            putExtra(EXTRA_COUNT, texts.size)
            putExtra(EXTRA_TEXT, texts.toTypedArray())
            putExtra(EXTRA_LABELS, styleLabels.toTypedArray())
            putExtra(EXTRA_STYLE_IDS, styleIds.toIntArray())
        }

        fun parseTargets(raw: String?): List<Int> =
            raw.orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }
    }
}
