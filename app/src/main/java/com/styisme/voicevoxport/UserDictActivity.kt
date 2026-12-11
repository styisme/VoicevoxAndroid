package com.styisme.voicevoxport

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout
import com.styisme.voicevoxport.databinding.ActivityUserDictBinding
import org.json.JSONObject

/**
 * 用户词典页（0.43.0）。
 *
 * 为什么做在这一层而不是接到 CORE 的词典：CORE 的用户词典要单独生成 dict 文件并交给 OpenJTalk，
 * 本移植版用的是内存里的 `OpenJtalk` 实例、没有暴露词典路径。所以这里做「文本层最长匹配替换」，
 * 行为可解释、可测试；代价是 `accent_type` 只存不用（音调核仍由引擎自己算）。
 *
 * 导入/导出都走 SAF，格式与官方 `GET /user_dict` 一致（uuid → 词条），
 * 从官方编辑器导出的词典可以直接吃进来。
 */
class UserDictActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUserDictBinding
    private lateinit var dict: UserDict

    private val importLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        importFrom(uri)
    }

    private val exportLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        exportTo(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUserDictBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        dict = UserDict.open(this)

        binding.btnAdd.setOnClickListener { edit(null) }
        binding.btnImport.setOnClickListener { pickImport() }
        binding.btnExport.setOnClickListener { pickExport() }
        binding.btnClear.setOnClickListener { confirmClear() }

        refresh()
    }

    override fun onResume() {
        super.onResume()
        // 外部通过 /user_dict 改过词表时，回到这一页要看到最新内容
        dict.reload()
        refresh()
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    private fun refresh() {
        binding.list.removeAllViews()
        val entries = dict.all().sortedBy { it.surface }
        binding.emptyHint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        entries.forEach { entry ->
            binding.list.addView(row(entry))
        }
    }

    private fun row(entry: UserDict.Entry): View {
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
            isClickable = true
            isFocusable = true
            setOnClickListener { edit(entry) }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        column.addView(TextView(this).apply {
            text = getString(R.string.dict_row, entry.surface, entry.pronunciation)
            textSize = 17f
        })
        column.addView(TextView(this).apply {
            text = getString(R.string.dict_row_meta, entry.wordType, entry.priority)
            textSize = 13f
            alpha = 0.7f
        })
        card.addView(column)
        return card
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------
    // 添加 / 编辑
    // ------------------------------------------------------------------

    private fun edit(entry: UserDict.Entry?) {
        val surface = EditText(this).apply {
            hint = getString(R.string.dict_surface)
            setText(entry?.surface.orEmpty())
        }
        val pronunciation = EditText(this).apply {
            hint = getString(R.string.dict_pronunciation)
            setText(entry?.pronunciation.orEmpty())
        }
        val priority = EditText(this).apply {
            hint = getString(R.string.dict_priority)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText((entry?.priority ?: UserDict.PRIORITY_DEFAULT).toString())
        }
        var wordType = entry?.wordType ?: UserDict.WORD_TYPE_DEFAULT
        val typeButton = TextView(this).apply {
            textSize = 15f
            setPadding(dp(4), dp(12), dp(4), dp(4))
            setText(getString(R.string.dict_word_type, wordType))
            isClickable = true
            setOnClickListener {
                AlertDialog.Builder(this@UserDictActivity)
                    .setTitle(R.string.dict_word_type_title)
                    .setSingleChoiceItems(UserDict.WORD_TYPES.toTypedArray(), UserDict.WORD_TYPES.indexOf(wordType)) { d, which ->
                        wordType = UserDict.WORD_TYPES[which]
                        setText(getString(R.string.dict_word_type, wordType))
                        d.dismiss()
                    }
                    .show()
            }
        }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        listOf(surface, pronunciation, priority, typeButton).forEach { form.addView(it) }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (entry == null) R.string.dict_add else R.string.dict_edit)
            .setView(form)
            .setPositiveButton(R.string.dict_save, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (entry != null) builder.setNeutralButton(R.string.dict_delete, null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val word = surface.text.toString().trim()
                val kana = pronunciation.text.toString().trim()
                if (word.isEmpty()) {
                    surface.error = getString(R.string.dict_surface)
                    return@setOnClickListener
                }
                if (!UserDict.isKatakana(kana)) {
                    pronunciation.error = getString(R.string.dict_bad_katakana)
                    return@setOnClickListener
                }
                val prio = priority.text.toString().toIntOrNull() ?: UserDict.PRIORITY_DEFAULT
                if (prio !in UserDict.PRIORITY_MIN..UserDict.PRIORITY_MAX) {
                    priority.error = getString(R.string.dict_priority)
                    return@setOnClickListener
                }
                if (entry == null) {
                    dict.add(word, kana, 0, wordType, prio)
                } else {
                    dict.update(entry.id, word, kana, entry.accentType, wordType, prio)
                }
                VoicevoxRuntime.peek()?.reloadUserDict()
                Toast.makeText(this, R.string.dict_saved, Toast.LENGTH_SHORT).show()
                refresh()
                dialog.dismiss()
            }
            if (entry != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    AlertDialog.Builder(this)
                        .setMessage(getString(R.string.dict_delete_confirm, entry.surface))
                        .setPositiveButton(R.string.dict_delete) { _, _ ->
                            dict.remove(entry.id)
                            VoicevoxRuntime.peek()?.reloadUserDict()
                            refresh()
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------------
    // 导入 / 导出 / 清空
    // ------------------------------------------------------------------

    private fun pickImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "*/*"))
        }
        importLauncher.launch(intent)
    }

    private fun pickExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, UserDict.FILE_NAME)
        }
        exportLauncher.launch(intent)
    }

    private fun importFrom(uri: Uri) {
        val text = runCatching {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.dict_bad_file, Toast.LENGTH_SHORT).show()
            return
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
        if (root == null) {
            Toast.makeText(this, R.string.dict_bad_file, Toast.LENGTH_SHORT).show()
            return
        }
        val count = dict.importFrom(root, override = false)
        VoicevoxRuntime.peek()?.reloadUserDict()
        Toast.makeText(this, getString(R.string.dict_imported, count), Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun exportTo(uri: Uri) {
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(dict.export().toString(2).toByteArray(Charsets.UTF_8))
            } ?: false
        }.isSuccess
        Toast.makeText(
            this,
            if (ok) getString(R.string.dict_exported, uri.lastPathSegment.orEmpty())
            else getString(R.string.dict_bad_file),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun confirmClear() {
        if (dict.size == 0) return
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.dict_clear_confirm, dict.size))
            .setPositiveButton(R.string.dict_clear) { _, _ ->
                dict.clear()
                VoicevoxRuntime.peek()?.reloadUserDict()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
