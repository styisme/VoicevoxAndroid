package com.styisme.voicevoxport

import android.content.Intent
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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textview.MaterialTextView
import java.util.concurrent.Executors

/**
 * 初次设置（OOBE，0.35.0）：五页，一页一件事。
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

    private var index = 0

    /** 每个页面只 inflate 一次：来回翻页时下拉框里已经填好的声库列表不该被清空重来。 */
    private val pages = mutableMapOf<Int, View>()

    private var voices: List<VoicevoxEngine.VoiceStyle> = emptyList()
    private var voicesRequested = false

    // 第 2 页（条款）
    private var termsAtBottom = false

    // 第 5 页（指南）
    private var wantGuide = true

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
        if (target == Oobe.indexOf(Oobe.Step.BANKS)) requestVoices()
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
        when (Oobe.at(index)) {
            Oobe.Step.WELCOME -> show(1, true)
            Oobe.Step.TERMS -> if (Oobe.termsAgreeEnabled(termsAtBottom)) show(2, true)
            Oobe.Step.APPEARANCE -> show(3, true)
            Oobe.Step.BANKS -> show(4, true)
            Oobe.Step.GUIDE -> if (wantGuide) startGuide() else show(5, true)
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
    // 第 4 页：默认声库
    // ------------------------------------------------------------------

    private fun bindBanks(page: View) {
        page.findViewById<MaterialButton>(R.id.oobeTtsOpen)?.setOnClickListener {
            openSystemTtsSettings()
        }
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
        val page = pages[Oobe.indexOf(Oobe.Step.BANKS)] ?: return
        page.findViewById<TextView>(R.id.oobeBankLoading)?.visibility =
            if (loading) View.VISIBLE else View.GONE
    }

    private fun fillVoices() {
        val page = pages[Oobe.indexOf(Oobe.Step.BANKS)] ?: return
        if (voices.isEmpty()) return
        val labels = voices.map { it.label }

        bindBank(page, R.id.oobeSpeakInput, labels, UiPrefs.styleId(this)) {
            if (it >= 0) UiPrefs.setStyleId(this, it)
        }
        bindBank(page, R.id.oobeSingInput, labels, UiPrefs.singStyleId(this)) {
            if (it >= 0) UiPrefs.setSingStyleId(this, it)
        }
        bindBank(page, R.id.oobeTtsInput, labels, TtsPrefs.of(this).styleId()) {
            if (it >= 0) TtsPrefs.of(this).setStyleId(it)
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
        val page = pages[Oobe.indexOf(Oobe.Step.BANKS)] ?: return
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
            Oobe.Step.APPEARANCE -> R.layout.view_oobe_appearance
            Oobe.Step.BANKS -> R.layout.view_oobe_banks
            Oobe.Step.GUIDE -> R.layout.view_oobe_guide
            Oobe.Step.DONE -> R.layout.view_oobe_done
        }
        val view = LayoutInflater.from(this).inflate(layout, host, false)
        pages[target] = view
        when (Oobe.at(target)) {
            Oobe.Step.TERMS -> bindTerms(view)
            Oobe.Step.APPEARANCE -> bindAppearance(view)
            Oobe.Step.BANKS -> bindBanks(view)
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
        worker.shutdownNow()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
