package com.styisme.voicevoxport

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.styisme.voicevoxport.databinding.ActivityGuideBinding

/**
 * 应用内操作指南（0.32.0）。
 *
 * 三个设计约束：
 * 1. **目录与正文同一个页面**。指南是给人边看边试的，多一层 Activity 只会让返回栈变乱
 *    （从第 5 节按返回，用户期待回目录，而不是回桌面）。
 * 2. **能从任意一节直接开始**。首次进来是目录，点哪节进哪节；「上一节/下一节」只在本节序列里走，
 *    走到头就是「完成」，不强制从头。
 * 3. **正文里带一个直达按钮**。看完第 3 节不知道去哪下载声库，是最常见的一类问题；
 *    每节末尾给一个「打开这个页面」，点下去直接落到那个 Activity。
 *
 * 文案全在三语 `strings.xml` 的 `guide_` 系列键；章节顺序与下标钳制在 `GuideCatalog`（纯 JVM，可单测）。
 */
class GuideActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_START = "com.styisme.voicevoxport.extra.GUIDE_START"

        /** -1 = 先看目录；0..n = 直接从某一节开始。 */
        fun intent(context: Context, start: Int = GuideCatalog.START_TOC): Intent =
            Intent(context, GuideActivity::class.java).putExtra(EXTRA_START, start)

        private const val MENU_TOC = 9201
        private const val KEY_INDEX = "guide_index"
    }

    private lateinit var binding: ActivityGuideBinding
    private var index: Int = GuideCatalog.START_TOC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGuideBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.toolbar.menu.add(0, MENU_TOC, 0, R.string.guide_toc)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == MENU_TOC) {
                showToc()
                true
            } else false
        }

        binding.btnPrev.setOnClickListener {
            val prev = GuideCatalog.previous(index)
            if (prev >= 0) showChapter(prev)
        }
        binding.btnNext.setOnClickListener {
            if (index == GuideCatalog.START_TOC) {
                showChapter(0)
            } else {
                val next = GuideCatalog.next(index)
                if (next >= 0) showChapter(next) else finish()
            }
        }

        // 旋转屏幕回来时保持原处：index 已随 Bundle 恢复，重画即可
        val start = savedInstanceState?.getInt(KEY_INDEX, GuideCatalog.START_TOC)
            ?: intent.getIntExtra(EXTRA_START, GuideCatalog.START_TOC)
        if (start == GuideCatalog.START_TOC) showToc() else showChapter(start)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
    }

    // ------------------------------------------------------------------
    // 目录
    // ------------------------------------------------------------------

    private fun showToc() {
        index = GuideCatalog.START_TOC
        binding.content.removeAllViews()
        binding.step.text = getString(R.string.guide_toc_hint)
        binding.progress.progress = 0
        binding.btnPrev.visibility = View.INVISIBLE
        binding.btnNext.text = getString(R.string.guide_begin)

        addHeading(getString(R.string.guide_intro_title))
        addParagraph(getString(R.string.guide_intro_body))
        addParagraph(getString(R.string.guide_intro_hint))

        for (i in 0 until GuideCatalog.count()) {
            val key = GuideCatalog.keyAt(i)
            val row = LayoutInflater.from(this)
                .inflate(R.layout.item_guide_chapter, binding.content, false)
            row.findViewById<TextView>(R.id.number).text = (i + 1).toString()
            row.findViewById<TextView>(R.id.title).text = titleOf(key)
            row.findViewById<TextView>(R.id.summary).text = summaryOf(key)
            row.setOnClickListener { showChapter(i) }
            binding.content.addView(row)
        }
        binding.scroll.scrollTo(0, 0)
    }

    // ------------------------------------------------------------------
    // 单章正文
    // ------------------------------------------------------------------

    private fun showChapter(rawIndex: Int) {
        index = GuideCatalog.clamp(rawIndex)
        val key = GuideCatalog.keyAt(index)

        binding.content.removeAllViews()
        binding.step.text = getString(R.string.guide_step_of, index + 1, GuideCatalog.count())
        binding.progress.max = GuideCatalog.count()
        binding.progress.progress = index + 1
        binding.btnPrev.visibility = View.VISIBLE
        binding.btnPrev.isEnabled = index > 0
        binding.btnNext.text =
            if (GuideCatalog.isLast(index)) getString(R.string.guide_done) else getString(R.string.guide_next)

        addHeading(titleOf(key))
        addParagraph(summaryOf(key))

        for (line in resources.getStringArray(bodyOf(key))) {
            if (line.startsWith("# ")) {
                addHeading(line.removePrefix("# "), small = true)
            } else {
                addParagraph(line)
            }
        }

        // 本章有对应页面就给一个直达按钮：讲完能立刻摸到，不必读完再自己找菜单
        actionFor(key)?.let { (labelRes, target) ->
            val button = MaterialButton(
                this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = getString(labelRes)
                setOnClickListener {
                    startActivity(Intent(this@GuideActivity, target))
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            binding.content.addView(button, lp)
        }

        binding.scroll.scrollTo(0, 0)
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private fun addHeading(text: String, small: Boolean = false) {
        val block = LayoutInflater.from(this).inflate(R.layout.item_guide_block, binding.content, false)
        val heading = block.findViewById<TextView>(R.id.heading)
        val body = block.findViewById<TextView>(R.id.body)
        heading.text = text
        heading.visibility = View.VISIBLE
        if (small) heading.textSize = 15f
        body.visibility = View.GONE
        binding.content.addView(block)
    }

    private fun addParagraph(text: String) {
        val block = LayoutInflater.from(this).inflate(R.layout.item_guide_block, binding.content, false)
        block.findViewById<TextView>(R.id.heading).visibility = View.GONE
        val body = block.findViewById<TextView>(R.id.body)
        body.text = text
        body.visibility = View.VISIBLE
        binding.content.addView(block)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun titleOf(key: String): String = getString(
        when (key) {
            "basics" -> R.string.guide_1_title
            "chat" -> R.string.guide_2_title
            "voicebank" -> R.string.guide_3_title
            "synth" -> R.string.guide_4_title
            "song" -> R.string.guide_5_title
            "project" -> R.string.guide_6_title
            "tts" -> R.string.guide_7_title
            "api" -> R.string.guide_8_title
            else -> R.string.guide_9_title
        }
    )

    private fun summaryOf(key: String): String = getString(
        when (key) {
            "basics" -> R.string.guide_1_sum
            "chat" -> R.string.guide_2_sum
            "voicebank" -> R.string.guide_3_sum
            "synth" -> R.string.guide_4_sum
            "song" -> R.string.guide_5_sum
            "project" -> R.string.guide_6_sum
            "tts" -> R.string.guide_7_sum
            "api" -> R.string.guide_8_sum
            else -> R.string.guide_9_sum
        }
    )

    private fun bodyOf(key: String): Int = when (key) {
        "basics" -> R.array.guide_1_body
        "chat" -> R.array.guide_2_body
        "voicebank" -> R.array.guide_3_body
        "synth" -> R.array.guide_4_body
        "song" -> R.array.guide_5_body
        "project" -> R.array.guide_6_body
        "tts" -> R.array.guide_7_body
        "api" -> R.array.guide_8_body
        else -> R.array.guide_9_body
    }

    /** 章节 → (按钮文案, 目标页面)。站内没有独立页的东西（工程文件、基础页）返回 null。 */
    private fun actionFor(key: String): Pair<Int, Class<*>>? = when (key) {
        "chat" -> R.string.guide_open_chat to ChatActivity::class.java
        "voicebank" -> R.string.guide_open_voicebanks to VoicebankActivity::class.java
        "synth" -> R.string.guide_open_synth to MainActivity::class.java
        "song" -> R.string.guide_open_song to SongActivity::class.java
        "tts" -> R.string.guide_open_tts to TtsSettingsActivity::class.java
        "api", "settings" -> R.string.guide_open_settings to SettingsActivity::class.java
        else -> null
    }
}
