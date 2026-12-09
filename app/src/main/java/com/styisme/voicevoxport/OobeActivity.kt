package com.styisme.voicevoxport

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textview.MaterialTextView
import java.util.concurrent.Executors
import android.widget.Toast

/**
 * 初次设置（OOBE，0.35.0）：九页（0.40.0），一页一件事。
 *
 * 为什么不做成一个 ViewPager：这五页不是并列的「广告页」，后一页依赖前一页的结果
 * （条款没同意不许往下、指南要跨 Activity 再回来），按钮也要跟着页换文案。
 * 手动管当前页 + 一次只挂一个子视图，比给 Pager 加一堆拦截简单，也不会两侧滑动误触。
 *
 * 页面本身由 `Oobe.kt` 排好序；这里只管「把第 i 页挂上来、按钮点了该干什么」。
 */
class OobeActivity : AppCompatActivity() {

    private lateinit var host: FrameLayout
    private lateinit var stepLabel: TextView
    private lateinit var langButton: MaterialButton
    private lateinit var backButton: MaterialButton
    private lateinit var primaryButton: MaterialButton

    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "oobe-worker") }

    /** 第 5 页试听用完就放；页面切走时释放，别让 MediaPlayer 拖着 Activity。 */
    private var player: android.media.MediaPlayer? = null
    private val audioDir by lazy { java.io.File(cacheDir, "oobe_tts").apply { mkdirs() } }

    private var index = 0

    /** 每个页面只 inflate 一次：来回翻页时下拉框里已经填好的声库列表不该被清空重来。 */
    private val pages = mutableMapOf<Int, View>()

    private var voices: List<VoicevoxEngine.VoiceStyle> = emptyList()
    private var voicesRequested = false

    // 第 2 页（条款）
    private var termsAtBottom = false

    // 第 8 页（指南）
    private var wantGuide = true

    /** 第 7 页切加速时挡掉「初始化勾选」触发的回调，并在切换期间禁用单选。 */
    private var suppressAccel = false
    private var accelBusy = false

    // ------------------------------------------------------------------
    // 第 3 页：导入 / 导出（0.40.0，SAF）
    // ------------------------------------------------------------------

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> if (uri != null) readSettings(uri) }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? -> if (uri != null) writeSettings(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_oobe)

        host = findViewById(R.id.oobeHost)
        stepLabel = findViewById(R.id.oobeStepLabel)
        langButton = findViewById(R.id.oobeLangButton)
        // 语言放在顶栏：从头到尾都在，不用翻到页面底部去找（0.38.2）
        langButton.setOnClickListener { showLanguageMenu() }
        backButton = findViewById(R.id.oobeBack)
        primaryButton = findViewById(R.id.oobePrimary)

        backButton.setOnClickListener { goTo(index - 1) }
        primaryButton.setOnClickListener { onPrimary() }

        index = intent.getIntExtra(Oobe.EXTRA_STEP, UiPrefs.oobeStep(this))
            .coerceIn(0, Oobe.COUNT - 1)
        show(index, animate = false)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        val step = intent.getIntExtra(Oobe.EXTRA_STEP, -1)
        if (step < 0) return
        // 指南回来 / 启动拦截补页：换页即可，不重新走 onCreate（那样会把已经选好的声库丢掉）
        setIntent(intent)
        show(step.coerceIn(0, Oobe.COUNT - 1), animate = true)
    }

    // ------------------------------------------------------------------
    // 翻页
    // ------------------------------------------------------------------

    private fun goTo(target: Int) {
        if (target < 0) return
        if (target >= Oobe.COUNT) return
        // 条款页回退时不清掉「已到底」，但再往后走必须重新过门禁——它是同一份页面实例
        show(target, animate = true)
    }

    private fun show(target: Int, animate: Boolean) {
        val previous = index
        index = target
        UiPrefs.setOobeStep(this, target)
        // 0.38.0：把当前页写回 Intent。第 3 页切语言/切深浅色都会让本 Activity 重建，
        // 重建时 onCreate 会先读 EXTRA_STEP——不写回去的话，从设置页重置（extra=0）
        // 进来的那次会被每次重建打回欢迎页。
        intent.putExtra(Oobe.EXTRA_STEP, target)

        val incoming = pageView(target)
        if (incoming.parent == null) host.addView(incoming)
        if (animate && previous != target) {
            // 只滑一屏：方向感来自位移，不需要给远景也做动画
            val from = if (target > previous) host.width.toFloat() else -host.width.toFloat()
            incoming.translationX = from
            incoming.animate().translationX(0f).setDuration(180).start()
        } else {
            incoming.translationX = 0f
        }
        // 旧页面让位：直接摘掉。淡出反而会和进场的那一页叠在一起，看着更乱
        for (i in host.childCount - 1 downTo 0) {
            val child = host.getChildAt(i)
            if (child !== incoming) host.removeView(child)
        }
        incoming.alpha = 1f

        stepLabel.text = Oobe.stepLabel(target)
        langButton.text = languageName(LocaleUtil.current())
        backButton.visibility = if (target == 0) View.GONE else View.VISIBLE
        refreshPrimary()
        // 条款页要等这一页量过高度再判「到底没到底」：没量之前 canScrollVertically 恒为 false，
        // 会把按钮先点亮一下再变灰，看着像闪了一下
        if (target == Oobe.indexOf(Oobe.Step.TERMS)) {
            incoming.post { checkTermsScroll(initial = true) }
        }
        if (target == Oobe.indexOf(Oobe.Step.BANKS) || target == Oobe.indexOf(Oobe.Step.TTS)) {
            // 两页都要声库列表：一页填「说话/唱歌」，一页填「朗读」，共用同一份请求
            requestVoices()
        }
        if (target == Oobe.indexOf(Oobe.Step.TTS)) {
            refreshTtsEngineStatus()
        }
        if (target == Oobe.indexOf(Oobe.Step.EXTRAS)) {
            refreshAccelStatus()
        }
        if (target != Oobe.indexOf(Oobe.Step.TTS)) stopPreview()
    }

    private fun refreshPrimary() {
        val step = Oobe.at(index)
        primaryButton.text = getString(Oobe.primaryLabel(index, wantGuide))
        primaryButton.isEnabled = if (step == Oobe.Step.TERMS) {
            Oobe.termsAgreeEnabled(termsAtBottom)
        } else {
            true
        }
    }

    private fun onPrimary() {
        // 0.39.0：页数变成七页，这里不再写死序号——插一页只改 `Oobe.steps` 就够
        val next = (index + 1).coerceAtMost(Oobe.COUNT - 1)
        when (Oobe.at(index)) {
            Oobe.Step.WELCOME -> show(next, true)
            Oobe.Step.TERMS -> if (Oobe.termsAgreeEnabled(termsAtBottom)) show(next, true)
            // 第 3 页：不导入就直接往下；导入成功已经在 handleImport 里跳到最后一页了
            Oobe.Step.TRANSFER -> show(next, true)
            Oobe.Step.APPEARANCE -> show(next, true)
            Oobe.Step.BANKS -> show(next, true)
            Oobe.Step.TTS -> show(next, true)
            Oobe.Step.EXTRAS -> show(next, true)
            Oobe.Step.GUIDE -> if (wantGuide) startGuide() else show(next, true)
            Oobe.Step.DONE -> finishOobe()
        }
    }

    override fun onBackPressed() {
        when {
            index > 0 -> show(index - 1, true)
            else -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.oobe_quit_title)
                .setMessage(R.string.oobe_quit_message)
                .setPositiveButton(R.string.oobe_quit_yes) { _, _ -> finish() }
                .setNegativeButton(R.string.oobe_quit_no, null)
                .show()
        }
    }

    /**
     * 第 5 页按下「进入应用」：先落标记，再把人送到主页。
     *
     * 用 `CLEAR_TOP|SINGLE_TOP` 回对话页：从设置页重置进来时，栈里本来就有对话页，
     * 这样能把设置页和 OOBE 一起清掉，不会留下「返回键又回到欢迎页」的怪路径。
     */
    private fun finishOobe() {
        UiPrefs.setOobeDone(this, true)
        UiPrefs.setOobeStep(this, 0)
        startActivity(
            Intent(this, ChatActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    // ------------------------------------------------------------------
    // 第 2 页：条款
    // ------------------------------------------------------------------

    private fun bindTerms(page: View) {
        val scroll = page.findViewById<NestedScrollView>(R.id.oobeTermsScroll)
        val hint = page.findViewById<TextView>(R.id.oobeTermsHint)
        val decline = page.findViewById<MaterialButton>(R.id.oobeDecline)

        page.findViewById<MaterialButton>(R.id.oobeTermsMore)?.setOnClickListener {
            startActivity(Intent(this, LicenseActivity::class.java))
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> checkTermsScroll(initial = false) }
        decline.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.oobe_decline_title)
                .setMessage(R.string.oobe_decline_message)
                .setPositiveButton(R.string.oobe_decline_quit) { _, _ -> finishAffinity() }
                .setNegativeButton(R.string.oobe_decline_back, null)
                .show()
        }
        // 布局完成后再判定一次：条款短到不用滚动时，容器本身就在底部，按钮应当直接可点
        scroll.post { checkTermsScroll(initial = true) }
        hint.visibility = if (Oobe.termsAgreeEnabled(termsAtBottom)) View.GONE else View.VISIBLE
    }

    /**
     * 判断「到底了没有」。
     *
     * 不能拿「滑过 90%」当条件：条款文本会随系统字号变大变长，百分比判断会在小屏上提前放行。
     * `canScrollVertically(1)` 是控件自己算的「往下还能不能滚」，正好是我们要的语义。
     */
    private fun checkTermsScroll(initial: Boolean) {
        val page = pages[Oobe.indexOf(Oobe.Step.TERMS)] ?: return
        val scroll = page.findViewById<NestedScrollView>(R.id.oobeTermsScroll)
        val atBottom = !scroll.canScrollVertically(1)
        if (atBottom == termsAtBottom && !initial) return
        termsAtBottom = atBottom
        page.findViewById<TextView>(R.id.oobeTermsHint)?.visibility =
            if (atBottom) View.GONE else View.VISIBLE
        refreshPrimary()
    }

    // ------------------------------------------------------------------
    // 界面语言（顶栏按钮）
    // ------------------------------------------------------------------

    private fun languageName(tag: String): String = when (tag) {
        LocaleUtil.JA -> getString(R.string.lang_ja)
        LocaleUtil.ZH -> getString(R.string.lang_zh)
        LocaleUtil.EN -> getString(R.string.lang_en)
        else -> getString(R.string.lang_system)
    }

    /**
     * 和设置页同一个四选一菜单，只是挂在顶栏上。
     *
     * 选完 `LocaleUtil.apply` 会让 AppCompat 重建本 Activity；页码靠 `oobeStep` 与 Intent extra
     * 记住，所以重建后仍停在当前这页，界面已经换成新语言。
     */
    private fun showLanguageMenu() {
        val menu = PopupMenu(this, langButton)
        val items = listOf(
            LocaleUtil.AUTO to getString(R.string.lang_system),
            LocaleUtil.ZH to getString(R.string.lang_zh),
            LocaleUtil.JA to getString(R.string.lang_ja),
            LocaleUtil.EN to getString(R.string.lang_en),
        )
        val current = LocaleUtil.current()
        items.forEachIndexed { index, (tag, label) ->
            menu.menu.add(0, index, index, if (tag == current) "✓ $label" else label)
        }
        menu.setOnMenuItemClickListener { item ->
            val tag = items[item.itemId].first
            if (tag != current) {
                LogStore.add("locale", "switch to '${tag.ifEmpty { "auto" }}' (oobe header)")
                LocaleUtil.apply(tag)
            }
            true
        }
        menu.show()
    }

    // ------------------------------------------------------------------
    // 第 3 页：外观（0.38.1，语言已移到第 1 页）
    // ------------------------------------------------------------------

    /**
     * 两组控件都「改了就生效」，没有「稍后应用」这种中间态：
     * 这一页的意义就是让人先看到自己想要的样子，再往下走。
     *
     * 深浅色会让本页重建（AppCompat 自己做的），动态取色要手动 `recreate()`
     * 才能重新走一遍 `onActivityPreCreated` 里的主题覆盖。重建后靠 `oobeStep` + Intent extra
     * 回到同一页，所以这一页不放任何未保存的输入。
     */
    private fun bindAppearance(page: View) {
        val themeGroup = page.findViewById<RadioGroup>(R.id.oobeThemeGroup)
        val dynamic = page.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.oobeDynamicSwitch,
        )
        val dynamicHint = page.findViewById<TextView>(R.id.oobeDynamicHint)

        // 先把勾选摆好再挂监听：否则「初始化勾选」会被当成用户点了一下
        themeGroup?.check(themeRadioOf(AppearancePrefs.themeMode(this)))
        dynamic?.isChecked = AppearancePrefs.dynamicColor(this)

        themeGroup?.setOnCheckedChangeListener { _, checkedId ->
            val mode = themeModeOf(checkedId)
            if (mode != AppearancePrefs.themeMode(this)) {
                LogStore.add("ui", "theme_mode=$mode (oobe)")
                AppearancePrefs.setThemeMode(this, mode)
                // 交给 AppCompat：它会重建正在显示的 Activity，包括本页
                AppearancePrefs.applyTheme(this)
            }
        }

        val supported = AppearancePrefs.dynamicSupported()
        dynamic?.isEnabled = supported
        dynamicHint?.visibility = View.VISIBLE
        if (!supported) {
            dynamic?.isChecked = false
            dynamicHint?.text = getString(R.string.settings_dynamic_unsupported)
        }
        dynamic?.setOnCheckedChangeListener { _, checked ->
            if (checked == AppearancePrefs.dynamicColor(this)) return@setOnCheckedChangeListener
            LogStore.add("ui", "dynamic_color=$checked (oobe)")
            AppearancePrefs.setDynamicColor(this, checked)
            // 主题覆盖是在 Activity 创建时套的，只能重建一次才看得见
            page.post { recreate() }
        }
    }

    private fun themeModeOf(radioId: Int): Int = when (radioId) {
        R.id.oobeThemeLight -> AppearancePrefs.MODE_LIGHT
        R.id.oobeThemeDark -> AppearancePrefs.MODE_DARK
        else -> AppearancePrefs.MODE_AUTO
    }

    private fun themeRadioOf(mode: Int): Int = when (AppearancePrefs.clamp(mode)) {
        AppearancePrefs.MODE_LIGHT -> R.id.oobeThemeLight
        AppearancePrefs.MODE_DARK -> R.id.oobeThemeDark
        else -> R.id.oobeThemeAuto
    }

    // ------------------------------------------------------------------
    // 第 5 页：安卓朗读（0.39.0）
    // ------------------------------------------------------------------

    /**
     * 三个滑块直接写 [TtsPrefs]，松手才落盘（和朗读设置页同一套做法）。
     *
     * 之所以只放这三个：初次设置里用户还没听过自己的声音，
     * 「音节时长 / 句间停顿 / 语调强度」是唯一能当场听出差别、又不用解释的三项；
     * 前置静音和五个波形开关都留在朗读设置页，从这一页底部一步就能进去。
     */
    private fun bindTts(page: View) {
        val prefs = TtsPrefs.of(this)
        val mora = page.findViewById<Slider>(R.id.oobeTtsMora)
        val pause = page.findViewById<Slider>(R.id.oobeTtsPause)
        val intonation = page.findViewById<Slider>(R.id.oobeTtsIntonation)
        val valueMora = page.findViewById<TextView>(R.id.oobeTtsValueMora)
        val valuePause = page.findViewById<TextView>(R.id.oobeTtsValuePause)
        val valueIntonation = page.findViewById<TextView>(R.id.oobeTtsValueIntonation)

        // 先摆值再挂监听，否则「初始化」会被当成用户拖动而多写一次
        mora?.value = prefs.mora().toFloat().coerceIn(20f, 1000f)
        pause?.value = prefs.pause().toFloat().coerceIn(0f, 3000f)
        intonation?.value = prefs.intonation().coerceIn(0f, 8f)
        valueMora?.text = getString(R.string.tts_value_ms, prefs.mora())
        valuePause?.text = getString(R.string.tts_value_ms, prefs.pause())
        valueIntonation?.text = String.format(java.util.Locale.US, "%.2f", prefs.intonation())
        page.findViewById<TextView>(R.id.oobeTtsLoading)?.visibility =
            if (voices.isEmpty()) View.VISIBLE else View.GONE

        fun persist() {
            val current = TtsPrefs.of(this)
            current.save(
                mora = mora?.value?.toInt() ?: current.mora(),
                pause = pause?.value?.toInt() ?: current.pause(),
                lead = current.lead(),
                intonation = intonation?.value ?: current.intonation(),
                boundary = current.boundary(),
                stretch = current.stretch(),
                pauseContext = current.pauseContext(),
                timingWarp = current.timingWarp(),
                microProsody = current.microProsody(),
            )
        }

        mora?.addOnChangeListener { _, v, _ -> valueMora?.text = getString(R.string.tts_value_ms, v.toInt()) }
        pause?.addOnChangeListener { _, v, _ -> valuePause?.text = getString(R.string.tts_value_ms, v.toInt()) }
        intonation?.addOnChangeListener { _, v, _ ->
            valueIntonation?.text = String.format(java.util.Locale.US, "%.2f", v)
        }
        listOfNotNull(mora, pause, intonation).forEach { slider ->
            slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) = Unit
                override fun onStopTrackingTouch(slider: Slider) = persist()
            })
        }

        page.findViewById<MaterialButton>(R.id.oobeTtsPreview)?.setOnClickListener {
            previewTts(page)
        }
        page.findViewById<MaterialButton>(R.id.oobeTtsOpen)?.setOnClickListener {
            openSystemTtsSettings()
        }
        page.findViewById<MaterialButton>(R.id.oobeTtsMore)?.setOnClickListener {
            startActivity(Intent(this, TtsSettingsActivity::class.java))
        }

        // 声库列表可能已经在第 4 页加载好了，直接填；没加载完由 requestVoices 回来补
        if (voices.isNotEmpty()) fillVoices()
        refreshTtsEngineStatus()
    }

    /**
     * 当场用当前参数合成一句并播放——这一页存在的意义就是这个。
     *
     * 引擎在第 4 页就已经被 `requestVoices` 拉起来了，所以这里通常不用再等模型加载；
     * 万一用户跳着进到这一页，`VoicevoxRuntime.get` 自己会把引擎起起来。
     */
    private fun previewTts(page: View) {
        val prefs = TtsPrefs.of(this)
        val styleId = prefs.styleId().takeIf { it >= 0 }
            ?: voices.firstOrNull()?.styleId
            ?: VoicevoxRuntime.peek()?.styles?.firstOrNull()?.styleId
        if (styleId == null || styleId < 0) {
            // 还没选出声库：让状态行说清楚，而不是静默什么都不发生
            page.findViewById<TextView>(R.id.oobeTtsPreviewStatus)?.apply {
                visibility = View.VISIBLE
                text = getString(R.string.oobe_tts_no_voice)
            }
            return
        }
        val button = page.findViewById<MaterialButton>(R.id.oobeTtsPreview)
        val status = page.findViewById<TextView>(R.id.oobeTtsPreviewStatus)
        status?.visibility = View.VISIBLE
        status?.text = getString(R.string.tts_preview_working)
        button?.isEnabled = false
        worker.execute {
            val started = System.currentTimeMillis()
            val result = runCatching {
                val engine = VoicevoxRuntime.get(applicationContext)
                val wav = engine.synthesizeForTts(
                    text = getString(R.string.tts_preview_text),
                    styleId = styleId,
                    conf = prefs.conf(),
                    speedMul = 1.0,
                )
                java.io.File(audioDir, "preview.wav").apply { writeBytes(wav) }
            }
            ui.post {
                button?.isEnabled = true
                result.onSuccess { file ->
                    status?.text = getString(R.string.tts_preview_ok, System.currentTimeMillis() - started)
                    playPreview(file)
                }.onFailure { error ->
                    LogStore.error("oobe-tts", error)
                    status?.text = getString(R.string.tts_preview_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun playPreview(file: java.io.File) {
        runCatching {
            player?.runCatching { stop(); release() }
            val mp = android.media.MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            mp.start()
            player = mp
        }.onFailure { LogStore.error("oobe-tts", it) }
    }

    private fun stopPreview() {
        player?.runCatching { if (isPlaying) stop(); release() }
        player = null
    }

    // ------------------------------------------------------------------
    // 第 4 页：默认声库
    // ------------------------------------------------------------------

    private fun bindBanks(page: View) {
        // 0.39.0：朗读的声库与语音参数搬到了下一页，这里不再有按钮要接
        page.findViewById<TextView>(R.id.oobeBankLoading)?.visibility = View.VISIBLE
    }

    /**
     * 声库列表来自运行时引擎，第一次加载要读模型（几秒），所以只请求一次、回来再填。
     *
     * 三处下拉共用同一份列表：说话走 [UiPrefs.styleId]，唱歌走 [UiPrefs.singStyleId]，
     * 安卓朗读走 [TtsPrefs.styleId]——三者互不影响，否则「说话想换一个人、朗读不想动」就做不到。
     */
    private fun requestVoices() {
        if (voicesRequested) {
            if (voices.isNotEmpty()) fillVoices()
            return
        }
        voicesRequested = true
        setBankLoading(true)
        // 用 applicationContext：引擎是进程级单例，持有 Activity 会在转屏后被拖住
        val app = applicationContext
        worker.execute {
            val list = runCatching {
                val engine = VoicevoxRuntime.get(app)
                engine.localizedStyles(LocaleUtil.displayLanguage())
            }.getOrElse { error ->
                LogStore.error("oobe", error)
                emptyList()
            }
            ui.post {
                voices = list
                setBankLoading(false)
                if (list.isNotEmpty()) fillVoices()
            }
        }
    }

    private fun setBankLoading(loading: Boolean) {
        listOf(Oobe.Step.BANKS, Oobe.Step.TTS).forEach { step ->
            val page = pages[Oobe.indexOf(step)] ?: return@forEach
            val id = if (step == Oobe.Step.BANKS) R.id.oobeBankLoading else R.id.oobeTtsLoading
            page.findViewById<TextView>(id)?.visibility =
                if (loading) View.VISIBLE else View.GONE
        }
    }

    private fun fillVoices() {
        if (voices.isEmpty()) return
        val labels = voices.map { it.label }

        pages[Oobe.indexOf(Oobe.Step.BANKS)]?.let { page ->
            bindBank(page, R.id.oobeSpeakInput, labels, UiPrefs.styleId(this)) {
                if (it >= 0) UiPrefs.setStyleId(this, it)
            }
            bindBank(page, R.id.oobeSingInput, labels, UiPrefs.singStyleId(this)) {
                if (it >= 0) UiPrefs.setSingStyleId(this, it)
            }
        }
        // 朗读的声库跟着 TTS 页：这一页可能还没 inflate 过，那就等它挂上来时再填
        pages[Oobe.indexOf(Oobe.Step.TTS)]?.let { page ->
            bindBank(page, R.id.oobeTtsInput, labels, TtsPrefs.of(this).styleId()) {
                if (it >= 0) TtsPrefs.of(this).setStyleId(it)
            }
        }
    }

    /**
     * 填一个下拉框。保存值为 -1（没选过）时落到第 0 项，并把选中项写回去——
     * 让人看到「默认是谁」，而不是空着一个框等他猜。
     */
    private fun bindBank(
        page: View,
        id: Int,
        labels: List<String>,
        saved: Int,
        onPick: (Int) -> Unit,
    ) {
        val input = page.findViewById<MaterialAutoCompleteTextView>(id) ?: return
        input.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, labels))
        val position = voices.indexOfFirst { it.styleId == saved }.takeIf { it >= 0 } ?: 0
        input.setText(labels.getOrNull(position).orEmpty(), false)
        input.setOnItemClickListener { _, _, which, _ ->
            voices.getOrNull(which)?.let { onPick(it.styleId) }
        }
        // 一开始就没选过的人，把「第 0 项」当成他的选择落盘，后面唱歌页才有默认值可用
        voices.getOrNull(position)?.let { if (saved < 0) onPick(it.styleId) }
    }

    private fun refreshTtsEngineStatus() {
        // 0.39.0：状态行跟着朗读页走，声库页不再提系统引擎
        val page = pages[Oobe.indexOf(Oobe.Step.TTS)] ?: return
        val status = page.findViewById<TextView>(R.id.oobeTtsStatus) ?: return
        val current = currentSystemTtsEngine()
        status.text = when {
            current == null -> getString(R.string.oobe_tts_unknown)
            current == packageName -> getString(R.string.oobe_tts_is_default)
            else -> getString(R.string.oobe_tts_not_default, current)
        }
    }

    /** 系统当前选中的朗读引擎包名；读不到（个别 ROM 限制）就返回 null 交给文案解释。 */
    private fun currentSystemTtsEngine(): String? = runCatching {
        Settings.Secure.getString(contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)
    }.getOrNull()

    private fun openSystemTtsSettings() {
        // 先试各家 ROM 认的私有 Action，再退回通用设置页（与朗读设置页的做法一致）
        val candidates = listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_SETTINGS)
        candidates.forEach { action ->
            val launched = runCatching {
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (launched) return
        }
        ui.post { refreshTtsEngineStatus() }
    }

    // ------------------------------------------------------------------
    // 第 3 页：导入 / 导出（0.40.0）
    // ------------------------------------------------------------------

    /**
     * 四个入口都放在这一页：导入两个（文件、剪贴板），导出两个（文件、剪贴板）。
     *
     * 导出也放这里，是因为「先备份再换机」和「在新机上恢复」是同一件事的两半；
     * 让用户在这一页就能把旧机器的设置存下来，比让他先去设置页再回来少绕一趟。
     */
    private fun bindTransfer(page: View) {
        page.findViewById<MaterialButton>(R.id.oobeTransferImportFile)?.setOnClickListener {
            launchPicker { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
        }
        page.findViewById<MaterialButton>(R.id.oobeTransferImportClip)?.setOnClickListener {
            val text = SettingsTransferFiles.clipboardText(this)
            if (text.isNullOrBlank()) {
                transferStatus(getString(R.string.transfer_empty_clip))
            } else {
                handleImport(text)
            }
        }
        page.findViewById<MaterialButton>(R.id.oobeTransferExportFile)?.setOnClickListener {
            launchPicker { exportLauncher.launch(SettingsTransfer.FILE_NAME) }
        }
        page.findViewById<MaterialButton>(R.id.oobeTransferExportClip)?.setOnClickListener {
            val text = SettingsTransfer.encode(SettingsTransfer.capture(this), UpdateService.currentVersion(this))
            SettingsTransferFiles.copyToClipboard(this, text)
            transferStatus(getString(R.string.transfer_exported_clip))
        }
    }

    /** 少数精简 ROM 没有文件选择器：别让点击静默失效，给一句人话。 */
    private fun launchPicker(block: () -> Unit) {
        runCatching(block).onFailure {
            LogStore.error("oobe-transfer", it)
            transferStatus(getString(R.string.transfer_no_picker))
        }
    }

    private fun transferStatus(text: String) {
        val page = pages[Oobe.indexOf(Oobe.Step.TRANSFER)] ?: return
        page.findViewById<TextView>(R.id.oobeTransferStatus)?.apply {
            visibility = View.VISIBLE
            this.text = text
        }
    }

    private fun readSettings(uri: Uri) {
        val text = SettingsTransferFiles.readText(this, uri)
        if (text.isNullOrBlank()) {
            transferStatus(getString(R.string.transfer_bad_file))
            return
        }
        handleImport(text)
    }

    private fun writeSettings(uri: Uri) {
        val text = SettingsTransfer.encode(SettingsTransfer.capture(this), UpdateService.currentVersion(this))
        val ok = SettingsTransferFiles.writeText(this, uri, text)
        transferStatus(
            if (ok) getString(R.string.transfer_exported_file, uri.lastPathSegment ?: SettingsTransfer.FILE_NAME)
            else getString(R.string.transfer_bad_write),
        )
    }

    /**
     * 导入成功 = **后面的选项都不用问了**：按用户要求直接跳到最后一页。
     *
     * 先 `show()` 再套主题/语言：这两件事会触发 Activity 重建，重建时靠 `oobeStep` 与 Intent extra
     * 回到「最后一页」，所以页码必须先落盘。
     */
    private fun handleImport(text: String) {
        when (val decoded = SettingsTransfer.decode(text)) {
            is SettingsTransfer.Decoded.Ok -> {
                // 先把「最后一页」落盘再写偏好：导入的语言/夜间模式会让本页重建，
                // 重建时靠 oobeStep 与 Intent extra 定位，顺序反了就会退回第 3 页
                val done = Oobe.indexOf(Oobe.Step.DONE)
                UiPrefs.setOobeStep(this, done)
                intent.putExtra(Oobe.EXTRA_STEP, done)
                SettingsTransfer.apply(this, decoded.snapshot)
                LogStore.add("settings", "import settings (oobe): ${text.length} chars")
                transferStatus(getString(R.string.transfer_imported))
                Toast.makeText(this, getString(R.string.oobe_transfer_done), Toast.LENGTH_SHORT).show()
                show(done, animate = true)
                AppearancePrefs.applyTheme(this)
            }
            is SettingsTransfer.Decoded.Failed -> {
                transferStatus(
                    getString(
                        R.string.transfer_failed,
                        getString(SettingsTransfer.messageOf(decoded.code)),
                    )
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 第 7 页：加速 / 中文读音 / 自动更新（0.40.0）
    // ------------------------------------------------------------------

    /**
     * 三项都是「改一下就生效」，和设置页同一套语义，不另造一套：
     * 加速改的是引擎后端（要重建引擎，几秒），中文读音与自动更新只写偏好。
     */
    private fun bindExtras(page: View) {
        val group = page.findViewById<RadioGroup>(R.id.oobeAccelGroup)
        suppressAccel = true
        if (EnginePrefs.acceleration(this) == Acceleration.GPU) {
            page.findViewById<MaterialRadioButton>(R.id.oobeAccelGpu)?.isChecked = true
        } else {
            page.findViewById<MaterialRadioButton>(R.id.oobeAccelCpu)?.isChecked = true
        }
        suppressAccel = false
        refreshAccelStatus()

        group?.setOnCheckedChangeListener { _, checkedId ->
            if (suppressAccel) return@setOnCheckedChangeListener
            val mode = if (checkedId == R.id.oobeAccelGpu) Acceleration.GPU else Acceleration.CPU
            if (mode != EnginePrefs.acceleration(this)) switchAcceleration(mode)
        }

        val zh = page.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.oobeZhSwitch,
        )
        zh?.isChecked = UiPrefs.zhToJa(this)
        zh?.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setZhToJa(this, checked)
            LogStore.add("settings", "zh_to_ja=$checked (oobe)")
        }

        val update = page.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.oobeAutoUpdateSwitch,
        )
        update?.isChecked = UiPrefs.autoUpdateCheck(this)
        update?.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setAutoUpdateCheck(this, checked)
            LogStore.add("settings", "auto_update=$checked (oobe)")
        }
    }

    private fun extrasStatus(): TextView? =
        pages[Oobe.indexOf(Oobe.Step.EXTRAS)]?.findViewById(R.id.oobeAccelStatus)

    /** 与设置页同一条状态文案：请求 GPU 但引擎回退了，就必须如实写 CPU 和原因。 */
    private fun refreshAccelStatus() {
        val status = extrasStatus() ?: return
        val engine = VoicevoxRuntime.peek()
        val actual = engine?.activeAcceleration
        status.text = when {
            engine == null -> getString(R.string.accel_status_pending)
            actual == Acceleration.GPU -> getString(R.string.accel_status, "GPU")
            EnginePrefs.acceleration(this) == Acceleration.GPU && engine.gpuFallbackReason != null ->
                getString(R.string.accel_gpu_fallback, engine.gpuFallbackReason)
            else -> getString(R.string.accel_status, "CPU")
        }
    }

    private fun switchAcceleration(mode: Acceleration) {
        if (accelBusy) return
        accelBusy = true
        EnginePrefs.setAcceleration(this, mode)
        val page = pages[Oobe.indexOf(Oobe.Step.EXTRAS)]
        page?.findViewById<MaterialRadioButton>(R.id.oobeAccelCpu)?.isEnabled = false
        page?.findViewById<MaterialRadioButton>(R.id.oobeAccelGpu)?.isEnabled = false
        extrasStatus()?.text = getString(R.string.accel_switching)
        LogStore.add("engine", "accel switch (oobe) -> ${mode.label}")

        // 重建会话 + 重新装 .vvm 是重活，必须离开主线程；回来再把勾选与状态对齐
        worker.execute {
            val started = System.currentTimeMillis()
            val result = runCatching { VoicevoxRuntime.switchAcceleration(applicationContext, mode) }
            val actual = result.getOrNull()
            LogStore.add(
                "engine",
                "accel switch (oobe) done: ${actual?.label ?: "failed"} (${System.currentTimeMillis() - started}ms)",
            )
            ui.post {
                accelBusy = false
                page?.findViewById<MaterialRadioButton>(R.id.oobeAccelCpu)?.isEnabled = true
                page?.findViewById<MaterialRadioButton>(R.id.oobeAccelGpu)?.isEnabled = true
                if (actual != mode) {
                    // 设备不支持 GPU：偏好落回 CPU，勾选跟着变，界面与实际一致
                    EnginePrefs.setAcceleration(applicationContext, Acceleration.CPU)
                    suppressAccel = true
                    page?.findViewById<MaterialRadioButton>(R.id.oobeAccelCpu)?.isChecked = true
                    suppressAccel = false
                }
                refreshAccelStatus()
            }
        }
    }

    // ------------------------------------------------------------------
    // 第 5 页：指南
    // ------------------------------------------------------------------

    private fun bindGuide(page: View) {
        val want = page.findViewById<MaterialRadioButton>(R.id.oobeGuideYes)
        val skip = page.findViewById<MaterialRadioButton>(R.id.oobeGuideNo)
        val group = page.findViewById<ViewGroup>(R.id.oobeGuideGroup)
        wantGuide = want?.isChecked ?: true
        fun sync() {
            wantGuide = want?.isChecked ?: true
            refreshPrimary()
        }
        want?.setOnClickListener { sync() }
        skip?.setOnClickListener { sync() }
        group?.let { sync() }
    }

    /**
     * 从第 5 页直接进真实页面走一遍。
     *
     * 关键是带上 `EXTRA_SEGMENT`：对话页看到它就知道「这是导览，不是普通启动」，
     * 才不会因为「OOBE 没做完」把人又弹回欢迎页。
     * 走完之后由 `GuideTour` 用 `CLEAR_TOP` 回到本页的第 6 页。
     */
    private fun startGuide() {
        UiPrefs.setGuideAsked(this, true)
        val intent = Intent(this, ChatActivity::class.java)
            .putExtra(GuideTour.EXTRA_SEGMENT, 0)
            .putExtra(GuideTour.EXTRA_OOBE, true)
        startActivity(intent)
    }

    // ------------------------------------------------------------------
    // 页面实例
    // ------------------------------------------------------------------

    private fun pageView(target: Int): View {
        pages[target]?.let { return it }
        val layout = when (Oobe.at(target)) {
            Oobe.Step.WELCOME -> R.layout.view_oobe_welcome
            Oobe.Step.TERMS -> R.layout.view_oobe_terms
            Oobe.Step.TRANSFER -> R.layout.view_oobe_transfer
            Oobe.Step.APPEARANCE -> R.layout.view_oobe_appearance
            Oobe.Step.BANKS -> R.layout.view_oobe_banks
            Oobe.Step.TTS -> R.layout.view_oobe_tts
            Oobe.Step.EXTRAS -> R.layout.view_oobe_extras
            Oobe.Step.GUIDE -> R.layout.view_oobe_guide
            Oobe.Step.DONE -> R.layout.view_oobe_done
        }
        val view = LayoutInflater.from(this).inflate(layout, host, false)
        pages[target] = view
        when (Oobe.at(target)) {
            Oobe.Step.TERMS -> bindTerms(view)
            Oobe.Step.TRANSFER -> bindTransfer(view)
            Oobe.Step.APPEARANCE -> bindAppearance(view)
            Oobe.Step.BANKS -> bindBanks(view)
            Oobe.Step.TTS -> bindTts(view)
            Oobe.Step.EXTRAS -> bindExtras(view)
            Oobe.Step.GUIDE -> bindGuide(view)
            else -> Unit
        }
        return view
    }

    override fun onResume() {
        super.onResume()
        // 从系统朗读设置回来：引擎可能刚被选中，状态行要跟着变
        refreshTtsEngineStatus()
    }

    override fun onDestroy() {
        stopPreview()
        worker.shutdownNow()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
