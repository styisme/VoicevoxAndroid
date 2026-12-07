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
 * 形态是「老师带着做」而不是「读一篇说明」：每章拆成一串动作步骤，屏幕上永远只有当前这一步，
 * 一条指令 + 一条「做完会看到什么」，按掉「做完了，下一步」才翻到下一步。全部做完给一句收尾和
 * 一个直达按钮，让用户立刻去真实页面复现一遍。
 *
 * 四个设计约束：
 * 1. **目录与正文同一个页面**。多一层 Activity 会让返回栈变乱：从第 5 节按返回，用户期待回目录。
 * 2. **能从任意一节、任意一步开始**。目录里点哪节进哪节；步进只在本章序列里走。
 * 3. **每步给一个可验证的结果**。「做完会看到」不是客套：它让用户自己判断这一步成没成，
 *    而不是点了按钮也不知道对不对。
 * 4. **文案不写死在代码里**。三语 `string-array`，一条 item 用 `§` 分成「动作 / 提示」两半，
 *    解析与下标钳制在 `GuideSteps`（纯 JVM，可单测）。
 */
class GuideActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_START = "com.styisme.voicevoxport.extra.GUIDE_START"

        /** -1 = 先看目录；0..n = 直接从某一节开始。 */
        fun intent(context: Context, start: Int = GuideCatalog.START_TOC): Intent =
            Intent(context, GuideActivity::class.java).putExtra(EXTRA_START, start)

        private const val MENU_TOC = 9201
        private const val KEY_INDEX = "guide_index"
        private const val KEY_STEP = "guide_step"
    }

    private lateinit var binding: ActivityGuideBinding
    private var index: Int = GuideCatalog.START_TOC
    private var step: Int = 0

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
            if (prev >= 0) showChapter(prev) else showToc()
        }
        binding.btnNext.setOnClickListener {
            when {
                index == GuideCatalog.START_TOC -> showChapter(0)
                GuideCatalog.next(index) >= 0 -> showChapter(GuideCatalog.next(index))
                else -> finish()
            }
        }

        // 旋转屏幕回来时停在原来那一步，而不是退回本章第 1 步
        val start = savedInstanceState?.getInt(KEY_INDEX, GuideCatalog.START_TOC)
            ?: intent.getIntExtra(EXTRA_START, GuideCatalog.START_TOC)
        val startStep = savedInstanceState?.getInt(KEY_STEP, 0) ?: 0
        if (start == GuideCatalog.START_TOC) showToc() else showChapter(start, startStep)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
        outState.putInt(KEY_STEP, step)
    }

    // ------------------------------------------------------------------
    // 目录
    // ------------------------------------------------------------------

    private fun showToc() {
        index = GuideCatalog.START_TOC
        step = 0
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
    // 单章：一步一步
    // ------------------------------------------------------------------

    private fun showChapter(rawIndex: Int, rawStep: Int = 0) {
        index = GuideCatalog.clamp(rawIndex)
        val key = GuideCatalog.keyAt(index)
        val steps = GuideSteps.parseAll(resources.getStringArray(bodyOf(key)))
        step = GuideSteps.clamp(rawStep, steps.size)

        binding.content.removeAllViews()
        binding.step.text = getString(
            R.string.guide_steps_of, step + 1, steps.size
        ) + " · " + getString(R.string.guide_step_of, index + 1, GuideCatalog.count())
        binding.progress.max = steps.size
        binding.progress.progress = step + 1
        binding.btnPrev.visibility = View.VISIBLE
        binding.btnPrev.isEnabled = true
        binding.btnNext.text =
            if (GuideCatalog.isLast(index)) getString(R.string.guide_done) else getString(R.string.guide_next)

        addHeading(titleOf(key))
        addParagraph(summaryOf(key))

        // 已经做完的步骤折成一行一行的对勾：让「我做到哪了」一眼可见
        for (i in 0 until step) {
            addCompleted(steps[i].action)
        }
        if (step > 0) binding.content.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(4)
            )
        })

        if (steps.isEmpty()) {
            addParagraph(getString(R.string.guide_no_steps))
        } else {
            addStepCard(steps[step], isLast = GuideSteps.isLast(step, steps.size))
        }

        binding.scroll.scrollTo(0, 0)
    }

    /** 当前这一步：编号 + 指令 + 「做完会看到」+ 主按钮。 */
    private fun addStepCard(current: GuideSteps.Step, isLast: Boolean) {
        val card = LayoutInflater.from(this)
            .inflate(R.layout.item_guide_step, binding.content, false)
        card.findViewById<TextView>(R.id.label).text = getString(R.string.guide_step_label, step + 1)
        card.findViewById<TextView>(R.id.action).text = current.action

        val hintBox = card.findViewById<LinearLayout>(R.id.hintBox)
        if (current.hint.isEmpty()) {
            hintBox.visibility = View.GONE
        } else {
            card.findViewById<TextView>(R.id.hint).text = current.hint
        }

        card.findViewById<MaterialButton>(R.id.btnStep).apply {
            text = getString(if (isLast) R.string.guide_do_finish else R.string.guide_do_next)
            setOnClickListener {
                if (isLast) showChapterDone() else showChapter(index, step + 1)
            }
        }
        binding.content.addView(card)
    }

    /** 本章最后一步的收尾：一句「干得好」+ 直达真实页面的按钮。 */
    private fun showChapterDone() {
        binding.content.removeAllViews()
        binding.step.text = getString(R.string.guide_step_of, index + 1, GuideCatalog.count())
        binding.progress.progress = binding.progress.max

        addHeading(getString(R.string.guide_chapter_done_title))
        addParagraph(getString(R.string.guide_chapter_done_body))

        actionFor(GuideCatalog.keyAt(index))?.let { (labelRes, target) ->
            val chapterKey = GuideCatalog.keyAt(index)
            val button = MaterialButton(
                this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = getString(labelRes)
                setOnClickListener {
                    // 0.33.0：进页面后直接在那个界面上对照着点一遍（没有 tour 的页面就只打开）
                    val intent = Intent(this@GuideActivity, target)
                    if (GuideTour.hasTour(chapterKey)) {
                        intent.putExtra(GuideTour.EXTRA_SEGMENT, GuideTour.indexOfPage(chapterKey))
                        intent.putExtra(GuideTour.EXTRA_SINGLE, true)
                    }
                    startActivity(intent)
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            binding.content.addView(button, lp)
        }

        val replay = MaterialButton(this, null, android.R.attr.borderlessButtonStyle)
            .apply {
                text = getString(R.string.guide_replay_chapter)
                setOnClickListener { showChapter(index, 0) }
            }
        val replayLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        replayLp.topMargin = dp(4)
        binding.content.addView(replay, replayLp)

        binding.btnNext.text =
            if (GuideCatalog.isLast(index)) getString(R.string.guide_done) else getString(R.string.guide_next)
        binding.scroll.scrollTo(0, 0)
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private fun addCompleted(action: String) {
        // 用主题的 onSurfaceVariant 而不是写死的灰：深色模式下写死的灰会糊成一片
        val barColor = com.google.android.material.color.MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF888888.toInt()
        )
        val row = TextView(this).apply {
            text = getString(R.string.guide_completed_prefix, shorten(action))
            textSize = 13.5f
            setTextColor(barColor)
            setPadding(0, dp(3), 0, dp(3))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        binding.content.addView(row)
    }

    /** 对勾行只留一句开头，避免把已完成的长指令再铺一遍。 */
    private fun shorten(text: String): String {
        val flat = text.replace("\n", " ").trim()
        return if (flat.length <= 34) flat else flat.substring(0, 33) + "…"
    }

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
