package com.styisme.voicevoxport

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipOutputStream

/**
 * 对话页面，移植自 UtauTTS 的 ChatActivity。
 *
 * 结构照原版：**一条消息 = 一张卡片**（圆形头像 + 本条声库下拉 + 可编辑正文 + 状态行 + 朗读 + ⋮ 菜单），
 * 一条输入按自动断句切成多张卡片，按队列「合成一句 → 播完 → 下一句」往下走。
 *
 * 在原版基础上补齐的三件事：
 *  1. 草稿持久化：退出再进来按原顺序恢复卡片，状态行显示「已恢复 N 条。」；
 *  2. `.vvproj` 导入 / 导出，走 SAF，不申请存储权限；
 *  3. 与系统 TTS、本地 API 共用同一个进程级引擎单例，不会多占一份 160MB 模型。
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var voiceField: TextInputLayout
    private lateinit var voiceInput: MaterialAutoCompleteTextView
    private lateinit var statusText: TextView
    private lateinit var chatScroll: NestedScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var progress: LinearProgressIndicator
    private lateinit var chatField: TextInputLayout
    private lateinit var chatInput: TextInputEditText
    private lateinit var buttonSend: MaterialButton
    private lateinit var buttonStop: MaterialButton

    /** 合成必须串行（native 层非线程安全）。 */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "chat-worker") }
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var engine: VoicevoxEngine? = null
    private var voices: List<VoicevoxEngine.VoiceStyle> = emptyList()

    private val cards = mutableListOf<Card>()
    private val queue = ArrayDeque<Card>()
    private var player: MediaPlayer? = null

    /** 每次停止/重播自增；异步结果对不上就丢弃。 */
    @Volatile private var generation = 0
    private var activeCard: Card? = null

    /** 用户最后一次手动滑动的时刻；自动追踪靠它避让（原版是 2.5 秒）。 */
    private var lastUserScrollAt = 0L

    private val draftFile: File by lazy { File(filesDir, "chat_draft.json") }
    private val audioDir: File by lazy { File(cacheDir, "chat").apply { mkdirs() } }

    /** 一张卡片：一条要念的文本 + 它自己锁定的声库 + 界面引用。 */
    private inner class Card(
        var text: String,
        var styleId: Int,
        val root: View,
        val body: TextInputEditText,
        val avatar: TextView,
        val bankInput: MaterialAutoCompleteTextView,
        val status: TextView,
    ) {
        val sentences = mutableListOf<String>()
        var index = 0
        var revision = 0
        var syncing = false

        /** 手动编辑结果（长按头像进来的编辑器产出）；非空即「编辑过」→ 必须整句合成。 */
        var edit: VoiceEdit = VoiceEdit.NONE

        /** 正在朗读那句的底色 span；清高亮时按它 removeSpan，不用重建整个文本。 */
        var sentenceSpan: android.text.style.BackgroundColorSpan? = null
    }

    // ------------------------------------------------------------------
    // SAF：导入 / 导出 .vvproj
    // ------------------------------------------------------------------

    /** 从唱歌页跳过来时带着的说话工程；引擎与声库列表就绪后再导，否则 styleId 对不上会落到默认声。 */
    private var pendingImport: Uri? = null

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) writeProject(uri)
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) readProject(uri)
    }

    private val zipLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) writeAllAudio(uri)
    }

    // 逐音节编辑：从编辑器回来把 VoiceEdit 写进卡片；「应用到全部」再把整句两个值广播出去
    private val editorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val target = editingCard
        editingCard = null
        if (target == null) return@registerForActivityResult
        val edit = VoiceEdit(
            pitchSemitones = data.getDoubleExtra(MoraEditorActivity.EXTRA_PITCH, 0.0),
            lengthScale = data.getDoubleExtra(MoraEditorActivity.EXTRA_SCALE, 1.0),
            moraPitch = parseMapJson(data.getStringExtra(MoraEditorActivity.EXTRA_MORA_PITCH)),
            moraLength = parseMapJson(data.getStringExtra(MoraEditorActivity.EXTRA_MORA_LENGTH)),
            // 0.45.0：手动改过的句界/声调核/停顿跟着卡片走，下次整句合成时才有同样的语调
            prosody = data.getStringExtra(MoraEditorActivity.EXTRA_PROSODY),
        )
        target.edit = edit
        target.revision++
        refreshEditedBadge(target)
        if (!target.syncing) target.status.setText(R.string.card_edited)
        // 整句级的两个值广播给其它卡片，逐音节偏移只跟着本条走
        if (data.getBooleanExtra(MoraEditorActivity.EXTRA_APPLY_ALL, false)) {
            cards.filter { it !== target }.forEach { other ->
                other.edit = other.edit
                    .withPitch(edit.pitchSemitones)
                    .withLength(edit.lengthScale)
                other.revision++
                refreshEditedBadge(other)
                if (!other.syncing) other.status.setText(R.string.card_edited)
            }
        }
        saveDraft()
        showStatus(getString(R.string.editor_saved))
    }

    // 批量编辑：一次改多条
    private val batchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val targets = BatchEditActivity.parseTargets(data.getStringExtra(BatchEditActivity.OUT_TARGETS))
        val picked = targets.mapNotNull { cards.getOrNull(it) }
        if (picked.isEmpty()) return@registerForActivityResult
        if (data.getBooleanExtra(BatchEditActivity.OUT_CLEAR, false)) {
            picked.forEach { it.edit = VoiceEdit.NONE; it.revision++; refreshEditedBadge(it) }
            saveDraft()
            showStatus(getString(R.string.batch_done_clear))
            return@registerForActivityResult
        }
        val pitch = data.getDoubleExtra(BatchEditActivity.OUT_PITCH, 0.0)
        val scale = data.getDoubleExtra(BatchEditActivity.OUT_SCALE, 1.0)
        val replace = data.getBooleanExtra(BatchEditActivity.OUT_REPLACE, false)
        val styleId = data.getIntExtra(BatchEditActivity.OUT_STYLE, -1)
        picked.forEach { card ->
            card.edit = if (replace) {
                card.edit.withPitch(pitch).withLength(scale)
            } else {
                card.edit.withPitch(card.edit.pitchSemitones + pitch)
                    .withLength(card.edit.lengthScale * scale)
            }
            if (styleId >= 0 && voiceOf(styleId) != null) {
                card.styleId = styleId
                card.bankInput.setText(labelOf(styleId), false)
                applyAvatar(card)
            }
            card.revision++
            refreshEditedBadge(card)
            if (!card.syncing) card.status.setText(R.string.card_edited)
        }
        saveDraft()
        showStatus(getString(R.string.batch_applied, picked.size))
    }

    /** 编辑器打开的这张卡（回填时用；不能靠 activeCard，朗读中可能是别的卡）。 */
    private var editingCard: Card? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 0.35.0：新装第一次打开，先把初次设置那五页走完，再让人面对一个空输入框。
        // 放在最前面（setContentView 之前）：否则会先闪一下对话页再被跳走。
        if (shouldDetourToOobe()) {
            startActivity(
                Intent(this, OobeActivity::class.java)
                    .putExtra(Oobe.EXTRA_STEP, UiPrefs.oobeStep(this))
            )
            finish()
            return
        }

        setContentView(R.layout.activity_chat)
        GuideTour.startIfRequested(this)

        toolbar = findViewById(R.id.toolbar)
        voiceField = findViewById(R.id.voiceField)
        voiceInput = findViewById(R.id.voiceInput)
        statusText = findViewById(R.id.status)
        chatScroll = findViewById(R.id.chatScroll)
        chatContainer = findViewById(R.id.chatContainer)
        progress = findViewById(R.id.progress)
        chatField = findViewById(R.id.chatField)
        chatInput = findViewById(R.id.chatInput)
        buttonSend = findViewById(R.id.buttonSend)
        buttonStop = findViewById(R.id.buttonStop)

        setSupportActionBar(toolbar)
        toolbar.setTitle(R.string.app_name)

        // 自动追踪时，用户手动滑动后短时间内不抢滚动（照 UtauTTS：只记时间，不消费事件）
        chatScroll.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_DOWN ||
                event.action == android.view.MotionEvent.ACTION_MOVE
            ) {
                lastUserScrollAt = System.currentTimeMillis()
            }
            false
        }

        buttonSend.isEnabled = false
        buttonSend.setOnClickListener { submit() }
        buttonStop.setOnClickListener { stopAll() }

        @Suppress("DEPRECATION")
        pendingImport = intent?.getParcelableExtra(EXTRA_IMPORT_URI) as? Uri

        warmUpEngine()
        // 0.37.0：每天一次的静默更新检查；出错不打扰人，检查到新版本才弹窗
        UpdateFlow.autoCheck(this)
    }

    /**
     * 这次启动要不要先去走初次设置。
     *
     * 三种情况**不拦**：
     *  - 已经做完（含 0.35.0 之前就在用的老用户，判定见 `UiPrefs.oobeDone`）；
     *  - 这次是被导览带过来的（带 `EXTRA_SEGMENT`）——初次设置第 4 页正是靠这条路把遮罩铺上来；
     *  - 从外部打开文件（action 不是 MAIN）：用户点了一个 .vvproj，先给他看文件，别拿欢迎词挡住。
     */
    private fun shouldDetourToOobe(): Boolean {
        if (UiPrefs.oobeDone(this)) return false
        val intent = intent ?: return true
        if (intent.getIntExtra(GuideTour.EXTRA_SEGMENT, -1) >= 0) return false
        if (intent.action != null && intent.action != Intent.ACTION_MAIN) return false
        return true
    }

    // 0.41.0：删掉「首次启动问一次要不要看指南」。
    // 同一件事原来有四个入口（首次询问、菜单图标、设置页卡片、初次设置第 8 页），
    // 用户跳过一次之后就再也没人告诉他哪里有；现在只留设置页那一张卡（外加初次设置里的那一步），
    // 点了就直接在这一页上带他点，不再先跳一个文字目录。

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.chat_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_auto_follow)?.isChecked = UiPrefs.autoFollow(this)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_song -> {
            startActivity(android.content.Intent(this, SongActivity::class.java))
            true
        }
        R.id.action_settings -> {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        R.id.action_synth -> {
            startActivity(Intent(this, MainActivity::class.java))
            true
        }
        R.id.action_clear_chat -> {
            clearConversation()
            showStatus(getString(R.string.cards_left, cards.size))
            true
        }
        R.id.action_play_all -> {
            playAll()
            true
        }
        R.id.action_export_audio -> {
            startAudioExport()
            true
        }
        R.id.action_import_vvproj -> {
            importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
            true
        }
        R.id.action_export_vvproj -> {
            startExport()
            true
        }
        R.id.action_auto_follow -> {
            val next = !UiPrefs.autoFollow(this)
            UiPrefs.setAutoFollow(this, next)
            item.isChecked = next
            showStatus(getString(if (next) R.string.auto_follow_on else R.string.auto_follow_off))
            // 刚打开时如果正在朗读，立刻把当前卡片追过来
            if (next) {
                activeCard?.let { followCard(it, it.index) }
            }
            true
        }
        R.id.action_voicebanks -> {
            startActivity(android.content.Intent(this, VoicebankActivity::class.java))
            true
        }
        R.id.action_language -> {
            showLanguageDialog()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        refreshVoiceList()
    }

    /**
     * 从声库页回来时刷新下拉框：新下载的 `.vvm` 已经热加载进引擎，
     * 这里把 `styles` 重新取一遍并按当前语言本地化。尺寸没变就不动界面，避免打断输入。
     */
    private fun refreshVoiceList() {
        val loaded = engine ?: return
        val list = loaded.localizedStyles(LocaleUtil.displayLanguage())
        if (list.size == voices.size && list.map { it.styleId } == voices.map { it.styleId }) {
            voices = list
            return
        }
        voices = list
        fillTopDropdown(list)
        cards.forEach { card ->
            if (voiceOf(card.styleId) == null && list.isNotEmpty()) {
                card.styleId = list.first().styleId
            }
            card.bankInput.setAdapter(
                ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { it.label })
            )
            card.bankInput.setText(labelOf(card.styleId), false)
            applyAvatar(card)
        }
    }

    // ------------------------------------------------------------------
    // 引擎
    // ------------------------------------------------------------------

    private fun warmUpEngine() {
        showStatus(getString(R.string.status_loading_engine))
        worker.execute {
            try {
                val loaded = VoicevoxRuntime.get(applicationContext)
                // 下拉框按界面语言显示：日语原文，中文/英文走 VoiceCatalog 里的译名
                val list = loaded.localizedStyles(LocaleUtil.displayLanguage())
                ui.post {
                    engine = loaded
                    voices = list
                    fillTopDropdown(list)
                    restoreDraft()
                    showStatus(
                        if (cards.isEmpty()) getString(R.string.status_ready, characters(list), list.size)
                        else getString(R.string.draft_restored, cards.size)
                    )
                    buttonSend.isEnabled = true
                    // 从唱歌页送过来的工程优先于草稿：它才是用户刚刚要打开的东西
                    pendingImport?.let { uri ->
                        pendingImport = null
                        readProject(uri)
                    }
                }
            } catch (error: Throwable) {
                LogStore.add("chat", "engine init failed: ${error.message}")
                ui.post {
                    showStatus(getString(R.string.status_init_failed))
                    buttonSend.isEnabled = false
                }
            }
        }
    }

    private fun characters(list: List<VoicevoxEngine.VoiceStyle>): Int =
        list.map { characterOf(it.label) }.distinct().size

    /** 「四国めたん / ノーマル」→「四国めたん」。 */
    private fun characterOf(label: String): String = label.substringBefore(" / ")

    /** 按 styleId 找列表里那一条；列表里没有（例如刚卸载了声库）返回 null。 */
    private fun voiceOf(styleId: Int): VoicevoxEngine.VoiceStyle? =
        voices.firstOrNull { it.styleId == styleId }

    private fun labelOf(styleId: Int): String =
        voiceOf(styleId)?.label ?: voices.firstOrNull()?.label.orEmpty()

    /** 角色在「角色列表」里的序号：头像配色按它轮换，同一个角色颜色固定。 */
    private fun characterIndex(styleId: Int): Int {
        val name = voiceOf(styleId)?.let { characterOf(it.label) } ?: return 0
        return voices.map { characterOf(it.label) }.distinct().indexOf(name).coerceAtLeast(0)
    }

    private fun fillTopDropdown(list: List<VoicevoxEngine.VoiceStyle>) {
        voiceInput.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { it.label })
        )
        val saved = UiPrefs.styleId(this)
        val current = list.firstOrNull { it.styleId == saved } ?: list.firstOrNull()
        if (current != null) voiceInput.setText(current.label, false)
        voiceInput.setOnItemClickListener { _, _, position, _ ->
            list.getOrNull(position)?.let { UiPrefs.setStyleId(this, it.styleId) }
        }
    }

    private fun currentStyleId(): Int {
        val saved = UiPrefs.styleId(this)
        return if (voices.any { it.styleId == saved }) saved else voices.firstOrNull()?.styleId ?: 0
    }

    private fun styleIdOf(card: Card): Int = card.styleId.takeIf { voiceOf(it) != null }
        ?: voices.firstOrNull()?.styleId
        ?: 0

    // ------------------------------------------------------------------
    // 卡片
    // ------------------------------------------------------------------

    private fun submit() {
        val raw = chatInput.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            chatField.error = getString(R.string.status_empty_text)
            return
        }
        if (engine == null || voices.isEmpty()) {
            showStatus(getString(R.string.chat_not_ready))
            return
        }
        chatField.error = null
        chatInput.setText("")

        // 自动断句：一句一张卡片（原版行为）；关闭时整段一张卡片，内部仍逐句合成。
        val lines = if (UiPrefs.autoSplit(this)) {
            SentenceSplitter.split(raw).ifEmpty { listOf(raw) }
        } else {
            listOf(raw)
        }
        val styleId = currentStyleId()
        val added = mutableListOf<Card>()
        lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            addCard(line, styleId)?.let { added.add(it) }
        }
        if (added.isEmpty()) return
        saveDraft()
        scrollToBottom()
        queue.clear()
        queue.addAll(added)
        startNext()
    }

    private fun addCard(text: String, requestedStyleId: Int): Card? {
        if (voices.isEmpty()) return null
        val styleId = if (voiceOf(requestedStyleId) != null) requestedStyleId
        else voices.first().styleId
        val root = LayoutInflater.from(this).inflate(R.layout.item_chat_card, chatContainer, false)
        val body = root.findViewById<TextInputEditText>(R.id.cardText)
        val avatar = root.findViewById<TextView>(R.id.cardAvatar)
        val bankInput = root.findViewById<MaterialAutoCompleteTextView>(R.id.cardBankInput)
        val status = root.findViewById<TextView>(R.id.cardStatus)
        val play = root.findViewById<MaterialButton>(R.id.cardPlay)
        val menu = root.findViewById<ImageButton>(R.id.cardMenu)

        val card = Card(text, styleId, root, body, avatar, bankInput, status)
        body.setText(text)
        status.setText(R.string.card_waiting)

        val labels = voices.map { it.label }
        bankInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, labels))
        bankInput.setText(labelOf(styleId), false)
        bankInput.setOnItemClickListener { _, _, position, _ ->
            val picked = voices.getOrNull(position) ?: return@setOnItemClickListener
            card.styleId = picked.styleId
            card.revision++
            applyAvatar(card)
            if (!card.syncing) status.setText(R.string.card_edited)
            saveDraft()
        }

        // 先 setText 再挂监听，避免初始化本身被当成「用户修改」
        body.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(editable: Editable?) {
                val value = editable?.toString().orEmpty()
                if (value == card.text) return
                card.text = value
                card.revision++
                if (!card.syncing) {
                    status.setText(
                        if (value.trim().isEmpty()) R.string.card_waiting else R.string.card_edited
                    )
                }
                saveDraft()
            }
        })

        play.setOnClickListener { replayCard(card) }
        menu.setOnClickListener { showCardMenu(card) }

        // 长按声库头像进详细编辑（照 UtauTTS：avatar.setOnLongClickListener → openEditor）
        avatar.setOnLongClickListener {
            openEditor(card)
            true
        }

        cards.add(card)
        chatContainer.addView(root)
        applyAvatar(card)
        return card
    }

    /**
     * 头像：没有随包立绘，用角色首字 + 主题容器色轮换出的圆底代替立绘。
     *
     * 之前这里写死了六个浅色（0xFFCDEBCF 之类），动态取色打开后只有头像不跟着变，
     * 一眼就能看出「这一块是另一个主题」。现在改成从主题属性取三组容器色 / 前景色，
     * 同一角色名依旧稳定落在同一种容器色上。
     */
    private fun applyAvatar(card: Card) {
        val name = voiceOf(card.styleId)?.let { characterOf(it.label) } ?: "?"
        card.avatar.text = name.take(1)
        val slot = characterIndex(card.styleId).mod(3)
        val backgroundAttr = when (slot) {
            0 -> com.google.android.material.R.attr.colorPrimaryContainer
            1 -> com.google.android.material.R.attr.colorSecondaryContainer
            else -> com.google.android.material.R.attr.colorTertiaryContainer
        }
        val foregroundAttr = when (slot) {
            0 -> com.google.android.material.R.attr.colorOnPrimaryContainer
            1 -> com.google.android.material.R.attr.colorOnSecondaryContainer
            else -> com.google.android.material.R.attr.colorOnTertiaryContainer
        }
        // 用 tint 而不是 setBackgroundColor：后者会把 oval 形状的 drawable 换成纯色矩形，头像就变方了
        card.avatar.backgroundTintList =
            android.content.res.ColorStateList.valueOf(themeColor(backgroundAttr))
        card.avatar.setTextColor(themeColor(foregroundAttr))
    }

    /**
     * 取当前主题的一个颜色属性。
     *
     * 动态取色是 Material3 在 Activity 创建时把系统配色写进同一个主题属性里的，
     * 所以只要从这里读，动态取色关掉（绿色基线）和打开（系统色）都能拿到正确的值；
     * 只有属性缺失才用 [fallback] 兜底。
     */
    private fun themeColor(attr: Int, fallback: Int = 0xFF2E6B45.toInt()): Int {
        val typed = obtainStyledAttributes(intArrayOf(attr))
        return try {
            typed.getColor(0, fallback)
        } finally {
            typed.recycle()
        }
    }

    /** 打开逐音节编辑器（长按头像入口）。 */
    private fun openEditor(card: Card) {
        if (engine == null || card.text.isBlank()) return
        editingCard = card
        editorLauncher.launch(MoraEditorActivity.intent(this, card.text, styleIdOf(card), card.edit))
    }

    /** 编辑过的卡片在状态行上留个记号，免得看不出哪条被手动改过。 */
    private fun refreshEditedBadge(card: Card) {
        if (card.syncing) return
        card.status.text = when {
            card.text.isBlank() -> getString(R.string.card_waiting)
            card.edit.isEdited -> getString(R.string.card_edited_manual)
            else -> getString(R.string.card_play)
        }
    }

    /** 打开批量编辑页：把当前所有卡片（按序号）交给它勾选。 */
    private fun openBatchEdit() {
        if (engine == null || cards.isEmpty()) {
            showStatus(getString(R.string.batch_nothing))
            return
        }
        val labels = voices.map { it.label }
        batchLauncher.launch(
            BatchEditActivity.intent(
                context = this,
                texts = cards.map { it.text },
                styleLabels = labels,
                styleIds = voices.map { it.styleId },
            )
        )
    }

    private fun showCardMenu(card: Card) {
        val popup = PopupMenu(this, card.root.findViewById<ImageButton>(R.id.cardMenu))
        popup.menu.add(0, 1, 0, R.string.card_replay)
        popup.menu.add(0, 2, 1, R.string.card_play_from_here)
        popup.menu.add(0, 3, 2, R.string.card_move_up)
        popup.menu.add(0, 4, 3, R.string.card_move_down)
        popup.menu.add(0, 5, 4, R.string.card_delete)
        popup.menu.add(0, 6, 5, R.string.card_detail_edit)
        popup.menu.add(0, 7, 6, R.string.card_batch_edit)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> replayCard(card)
                2 -> playFrom(card)
                3 -> moveCard(card, -1)
                4 -> moveCard(card, 1)
                5 -> deleteCard(card)
                6 -> openEditor(card)
                7 -> openBatchEdit()
            }
            true
        }
        popup.show()
    }

    private fun moveCard(card: Card, delta: Int) {
        val from = cards.indexOf(card)
        val to = from + delta
        if (from < 0 || to !in cards.indices) return
        cards.removeAt(from)
        cards.add(to, card)
        chatContainer.removeView(card.root)
        chatContainer.addView(card.root, to)
        saveDraft()
    }

    private fun deleteCard(card: Card) {
        if (activeCard === card) stopAll(notify = false)
        cards.remove(card)
        chatContainer.removeView(card.root)
        saveDraft()
        showStatus(getString(R.string.cards_left, cards.size))
    }

    private fun clearConversation() {
        stopAll(notify = false)
        cards.clear()
        chatContainer.removeAllViews()
        saveDraft()
    }

    // ------------------------------------------------------------------
    // 播放
    // ------------------------------------------------------------------

    /** 「朗读」：只念这一张。 */
    private fun replayCard(card: Card) {
        if (engine == null || card.text.isBlank()) return
        stopAll(notify = false)
        queue.clear()
        queue.add(card)
        startNext()
    }

    /** 「从这句开始播放」：这张以及它后面的全部。 */
    private fun playFrom(card: Card) {
        if (engine == null) return
        val from = cards.indexOf(card)
        if (from < 0) return
        stopAll(notify = false)
        queue.clear()
        cards.subList(from, cards.size)
            .filter { it.text.isNotBlank() }
            .forEach { queue.add(it) }
        if (queue.isEmpty()) return
        startNext()
    }

    /** 连续播放：把现有卡片按顺序全部念一遍（等价于对第一条「从这句开始播放」）。 */
    private fun playAll() {
        if (engine == null) return
        val targets = cards.filter { it.text.isNotBlank() }
        if (targets.isEmpty()) {
            showStatus(getString(R.string.vvproj_nothing))
            return
        }
        stopAll(notify = false)
        queue.clear()
        targets.forEach { queue.add(it) }
        startNext()
    }

    private fun startNext() {
        val card = queue.removeFirstOrNull()
        if (card == null) {
            finishConversation()
            return
        }
        if (card.text.isBlank()) {
            startNext()
            return
        }
        beginCard(card)
    }

    private fun beginCard(card: Card) {
        val token = ++generation
        activeCard = card
        card.syncing = true
        card.index = 0
        card.sentences.clear()
        // 手动编辑过的卡片必须整句合成：逐音节下标是按**整句** AudioQuery 编的，
        // 再走自动断句会把下标错位（UtauTTS 那边也是这个规矩）。
        val manual = card.edit.isEdited
        card.sentences.addAll(
            when {
                manual -> listOf(card.text)
                UiPrefs.autoSplit(this) -> SentenceSplitter.split(card.text).ifEmpty { listOf(card.text) }
                else -> listOf(card.text)
            }
        )
        buttonSend.isEnabled = false
        buttonStop.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        // 自动追踪：把这张卡滚到眼前，而不是一味滚到底（长对话里滚到底会把正在读的卡顶出屏幕）
        if (UiPrefs.autoFollow(this)) {
            setActiveCard(card)
            chatScroll.post { scrollCardIntoView(card) }
        }
        synthNext(card, token)
    }

    private fun synthNext(card: Card, token: Int) {
        if (token != generation) return
        if (card.index >= card.sentences.size) {
            finishCard(card)
            return
        }
        val sentence = card.sentences[card.index]
        val position = card.index + 1
        card.status.text = getString(R.string.card_progress_synth, position, card.sentences.size)
        worker.execute {
            val startedAt = System.currentTimeMillis()
            try {
                val styleId = styleIdOf(card)
                val snapshot = card.edit
                // 没手动调过韵律的句子先过 ZH→JA：中文转片假名，日语文本原样
                val spoken = if (snapshot.isEdited) sentence else ZhJa.engine(sentence)
                val wav = if (snapshot.isEdited) {
                    engine?.synthesizeEdited(spoken, styleId, 1.0, 0.0, 1.0, snapshot)
                } else {
                    engine?.synthesizeWav(spoken, styleId, 1.0, 0.0, 1.0)
                } ?: throw IllegalStateException("engine not ready")
                val file = File(audioDir, "card_${System.currentTimeMillis()}.wav")
                file.writeBytes(wav)
                LogStore.add("chat", "synth ${wav.size}B ${System.currentTimeMillis() - startedAt}ms")
                ui.post {
                    if (token != generation) return@post
                    playFile(card, file, token, position)
                }
            } catch (error: Throwable) {
                LogStore.add("chat", "synth failed: ${error.message}")
                ui.post {
                    if (token != generation) return@post
                    card.status.text = getString(R.string.chat_failed, error.message ?: "?")
                    card.syncing = false
                    startNext()
                }
            }
        }
    }

    private fun playFile(card: Card, file: File, token: Int, position: Int) {
        releasePlayer()
        card.status.text = getString(R.string.card_progress_speak, position, card.sentences.size)
        try {
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                if (token != generation) return@setOnCompletionListener
                card.index++
                synthNext(card, token)
            }
            mp.prepare()
            mp.start()
            player = mp
            followCard(card, position - 1)
        } catch (error: Throwable) {
            card.status.text = getString(R.string.chat_failed, error.message ?: "?")
            card.syncing = false
            startNext()
        }
    }

    private fun finishCard(card: Card) {
        card.syncing = false
        card.status.setText(R.string.card_play)
        clearFollow(card)
        activeCard = null
        startNext()
    }

    private fun finishConversation() {
        releasePlayer()
        activeCard?.status?.setText(R.string.card_play)
        clearFollow(null)
        activeCard = null
        progress.visibility = View.GONE
        buttonStop.visibility = View.GONE
        buttonSend.isEnabled = voices.isNotEmpty()
    }

    /** 停止：作废在途结果 + 放播放器 + 清队列，把被打断的卡片复位成「朗读」。 */
    private fun stopAll(notify: Boolean = true) {
        ++generation
        releasePlayer()
        queue.forEach {
            it.syncing = false
            it.status.setText(R.string.card_play)
        }
        queue.clear()
        activeCard?.let {
            it.syncing = false
            it.status.setText(R.string.card_play)
        }
        clearFollow(null)
        activeCard = null
        progress.visibility = View.GONE
        buttonStop.visibility = View.GONE
        buttonSend.isEnabled = voices.isNotEmpty()
        if (notify) showStatus(getString(R.string.chat_stopped))
    }

    private fun releasePlayer() {
        player?.runCatching { stop(); release() }
        player = null
    }

    // ------------------------------------------------------------------
    // 草稿
    // ------------------------------------------------------------------

    /** 每次增删改都落一次草稿；文件很小，丢到 worker 线程写，不卡输入。 */
    private fun saveDraft() {
        val snapshot = JSONArray()
        cards.forEach { card ->
            snapshot.put(
                JSONObject()
                    .put("text", card.text)
                    .put("style", styleIdOf(card))
                    // 编辑结果要跟草稿走：重启后重新合成才能还原用户手动调的音高
                    .put("pitch", card.edit.pitchSemitones)
                    .put("scale", card.edit.lengthScale)
                    .put("mora_pitch", mapJson(card.edit.moraPitch))
                    .put("mora_length", mapJson(card.edit.moraLength))
                    // 0.45.0：手动韵律（句界/声调核/停顿）也要落草稿，否则重启后语调白调
                    .also { json -> card.edit.prosody?.let { json.put("prosody", it) } }
            )
        }
        val text = JSONObject().put("cards", snapshot).toString()
        worker.execute {
            runCatching { draftFile.writeText(text) }
                .onFailure { LogStore.add("chat", "draft save failed: ${it.message}") }
        }
    }

    private fun restoreDraft() {
        if (!draftFile.isFile) return
        val parsed = runCatching { JSONObject(draftFile.readText()) }.getOrNull() ?: return
        val array = parsed.optJSONArray("cards") ?: return
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val text = entry.optString("text", "")
            if (text.isBlank()) continue
            val loadedStyleId = entry.optInt("style", -1)
            val card = addCard(text, if (loadedStyleId >= 0) loadedStyleId else currentStyleId())
            card?.let {
                it.edit = VoiceEdit(
                    pitchSemitones = entry.optDouble("pitch", 0.0),
                    lengthScale = entry.optDouble("scale", 1.0),
                    moraPitch = parseMapJson(entry.optString("mora_pitch", "")),
                    moraLength = parseMapJson(entry.optString("mora_length", "")),
                    prosody = entry.optString("prosody", "").takeIf { it.isNotEmpty() },
                )
                refreshEditedBadge(it)
            }
        }
        if (cards.isNotEmpty()) scrollToBottom()
    }

    // ------------------------------------------------------------------
    // 导出全部音频
    // ------------------------------------------------------------------

    private fun startAudioExport() {
        if (cards.none { it.text.isNotBlank() }) {
            showStatus(getString(R.string.vvproj_nothing))
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        zipLauncher.launch("voicevox-chat-audio-$stamp.zip")
    }

    /**
     * 把每张卡片的全部句子合成后拼成一个 WAV，再整体打成一个 zip。
     *
     * 一张卡片一个文件（而不是一句一个）：和卡片在界面上的粒度一致，
     * 句子之间由 WavMux 直接做 PCM 拼接，不重采样也不补静音，音质无损。
     */
    private fun writeAllAudio(uri: Uri) {
        val targets = cards.filter { it.text.isNotBlank() }
        if (targets.isEmpty()) {
            showStatus(getString(R.string.vvproj_nothing))
            return
        }
        stopAll(notify = false)
        progress.visibility = View.VISIBLE
        showStatus(getString(R.string.audio_export_progress, 0, targets.size))
        worker.execute {
            var failure: String? = null
            var written = 0
            try {
                val output = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("cannot open $uri")
                output.use { raw ->
                    ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                        targets.forEachIndexed { index, card ->
                            val sentences = if (card.edit.isEdited) {
                                listOf(card.text)
                            } else {
                                SentenceSplitter.split(card.text).ifEmpty { listOf(card.text) }
                            }
                            val parts = sentences.map { sentence ->
                                val snapshot = card.edit
                                val spoken = if (snapshot.isEdited) sentence else ZhJa.engine(sentence)
                                if (snapshot.isEdited) {
                                    engine!!.synthesizeEdited(spoken, styleIdOf(card), 1.0, 0.0, 1.0, snapshot)
                                } else {
                                    engine!!.synthesizeWav(spoken, styleIdOf(card), 1.0, 0.0, 1.0)
                                }
                            }
                            val wav = WavMux.concat(parts)
                            val name = String.format(
                                Locale.US, "%02d_%s.wav", index + 1, safeFileName(card.text)
                            )
                            zip.putNextEntry(java.util.zip.ZipEntry(name))
                            zip.write(wav)
                            zip.closeEntry()
                            written++
                            ui.post {
                                showStatus(
                                    getString(R.string.audio_export_progress, written, targets.size)
                                )
                            }
                        }
                    }
                }
            } catch (error: Throwable) {
                failure = error.message ?: error.toString()
                LogStore.error("chat", error)
            }
            val problem = failure
            ui.post {
                progress.visibility = View.GONE
                showStatus(
                    if (problem == null) getString(R.string.audio_exported, written)
                    else getString(R.string.audio_export_failed, problem)
                )
            }
        }
    }

    /** SAF 里的显示名：判断扩展名、也用来在提示里说清是哪个文件。 */
    private fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "project"

    /** 文件名里只留安全字符，避免 zip 条目名带路径分隔符或非法字符。 */
    private fun safeFileName(text: String): String =
        text.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(16).ifEmpty { "line" }

    // ------------------------------------------------------------------
    // .vvproj 导入 / 导出
    // ------------------------------------------------------------------

    private fun startExport() {
        if (cards.none { it.text.isNotBlank() }) {
            showStatus(getString(R.string.vvproj_nothing))
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        exportLauncher.launch("voicevox-chat-$stamp.vvproj")
    }

    /** 导出：每张卡片都让引擎现算一份 AudioQuery，工程文件里的 mora 与音高就是引擎的真实结果。 */
    private fun writeProject(uri: Uri) {
        val targets = cards.filter { it.text.isNotBlank() }
        if (targets.isEmpty()) {
            showStatus(getString(R.string.vvproj_nothing))
            return
        }
        progress.visibility = View.VISIBLE
        showStatus(getString(R.string.vvproj_export_progress, 0, targets.size))
        worker.execute {
            val built = mutableListOf<VvProj.OutItem>()
            var failure: String? = null
            targets.forEachIndexed { index, card ->
                try {
                    val styleId = styleIdOf(card)
                    val snapshot = card.edit
                    val query = if (snapshot.isEdited) {
                        engine!!.createEditedQuery(card.text, styleId, snapshot)
                    } else {
                        engine!!.createQuery(card.text, styleId)
                    }
                    built.add(VvProj.OutItem(card.text, styleId, query))
                } catch (error: Throwable) {
                    // 单句解析失败（未知词、空白等）只跳过这一句，其余照常导出
                    LogStore.add("vvproj", "skip card: ${error.message}")
                }
                ui.post { showStatus(getString(R.string.vvproj_export_progress, index + 1, targets.size)) }
            }
            try {
                if (built.isEmpty()) throw IllegalStateException("no analyzable item")
                val data = VvProj.build(built)
                val stream = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("cannot open $uri")
                stream.use { it.write(data.toByteArray(Charsets.UTF_8)) }
            } catch (error: Throwable) {
                failure = error.message ?: error.toString()
                LogStore.error("vvproj", error)
            }
            val problem = failure
            ui.post {
                progress.visibility = View.GONE
                showStatus(
                    if (problem == null) getString(R.string.vvproj_exported, built.size)
                    else getString(R.string.vvproj_export_failed, problem)
                )
            }
        }
    }

    private fun readProject(uri: Uri) {
        progress.visibility = View.VISIBLE
        showStatus(getString(R.string.vvproj_import_reading))
        worker.execute {
            var document: VvProj.Document? = null
            var failure: String? = null
            try {
                val raw = contentResolver.openInputStream(uri)
                    ?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw IllegalStateException("cannot open $uri")
                // 同一个扩展名装两种工程：先判是说话还是唱歌，唱歌的就交回唱歌页，
                // 别在这里当成「说话工程」解析出一堆没有音高的卡片
                val detected = ProjectBinder.detect(displayName(uri), raw)
                LogStore.add("vvproj", "import ${displayName(uri)} -> ${detected.kind} (${detected.detail})")
                if (detected.isSongCapable) {
                    ui.post {
                        progress.visibility = View.GONE
                        showStatus(getString(R.string.chat_song_forward, displayName(uri)))
                        Toast.makeText(this, getString(R.string.chat_song_forward, displayName(uri)), Toast.LENGTH_LONG).show()
                        startActivity(SongActivity.intentForProject(this, uri))
                    }
                    return@execute
                }
                document = VvProj.parse(raw)
            } catch (error: Throwable) {
                failure = error.message ?: error.toString()
                LogStore.error("vvproj", error)
            }
            val parsed = document
            val problem = failure
            ui.post {
                progress.visibility = View.GONE
                if (problem != null || parsed == null) {
                    showStatus(getString(R.string.vvproj_import_failed, problem ?: "?"))
                    return@post
                }
                clearConversation()
                var restored = 0
                parsed.items.forEach { item ->
                    val styleId = item.styleId
                        ?.takeIf { id -> voices.any { it.styleId == id } }
                        ?: currentStyleId()
                    val card = addCard(item.text, styleId) ?: return@forEach
                    // 0.45.0：工程文件里的逐 mora 明细（句界、声调核、辅音/元音长度）落进卡片，
                    // 不是「导进来再自动重分析一遍」——那等于把别人的调音全抹掉。
                    ProsodyModel.fromQueryJson(item.query)?.let { model ->
                        card.edit = VoiceEdit(prosody = model.toJson())
                        refreshEditedBadge(card)
                    }
                    restored++
                }
                saveDraft()
                scrollToBottom()
                val message = getString(R.string.vvproj_imported, restored, parsed.skipped)
                showStatus(message)
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    // ------------------------------------------------------------------
    // 杂项
    // ------------------------------------------------------------------

    private fun showLanguageDialog() {
        val tags = listOf(
            LocaleUtil.AUTO, LocaleUtil.JA, LocaleUtil.ZH, LocaleUtil.ZH_TW, LocaleUtil.KO, LocaleUtil.EN,
        )
        val labels = listOf(
            getString(R.string.lang_system),
            getString(R.string.lang_ja),
            getString(R.string.lang_zh),
            getString(R.string.lang_zh_tw),
            getString(R.string.lang_ko),
            getString(R.string.lang_en),
        )
        val current = tags.indexOf(LocaleUtil.current()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.language)
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                val tag = tags[which]
                if (tag != LocaleUtil.current()) {
                    LogStore.add("locale", "switch to '${tag.ifEmpty { "auto" }}'")
                    LocaleUtil.apply(tag)
                }
                dialog.dismiss()
            }
            .show()
    }

    // ------------------------------------------------------------------
    // 自动追踪（移植自 UtauTTS：followCard / setActiveCard / highlightSentence / scrollCardIntoView）
    // ------------------------------------------------------------------

    /**
     * 读到哪一句，就把哪张卡滚进视野、把那一句标出来。
     * 用户在 2.5 秒内手动滑动过的话只高亮、不抢滚动，方便回看。
     */
    private fun followCard(card: Card, sentenceIndex: Int) {
        if (!UiPrefs.autoFollow(this)) return
        setActiveCard(card)
        highlightSentence(card, sentenceIndex)
        chatScroll.post { scrollCardIntoView(card) }
    }

    /**
     * 当前朗读的卡片描 2dp 紫边，其余恢复原样（只改描边，不动背景色）。
     *
     * 幂等：beginCard 会先把 `activeCard` 指过去（finishConversation 等要用），
     * 所以这里不能靠「activeCard 是否相同」提前返回，改用「描边已经是 2dp」判断。
     */
    private fun setActiveCard(card: Card?) {
        val target = card?.root as? com.google.android.material.card.MaterialCardView
        if (target != null && target.strokeWidth == dp(2)) return
        activeCard?.let { previous ->
            (previous.root as? com.google.android.material.card.MaterialCardView)
                ?.strokeWidth = 0
        }
        target?.apply {
            strokeWidth = dp(2)
            // 走主题的 colorPrimary：动态取色下描边跟着系统色，不再是固定绿
            strokeColor = themeColor(androidx.appcompat.R.attr.colorPrimary)
        }
    }

    /** 播放结束/停止后把描边和句底色都收掉；传 null 表示连当前卡一起收。 */
    private fun clearFollow(card: Card?) {
        if (card != null) {
            clearSentenceHighlight(card)
            if (activeCard === card) {
                (card.root as? com.google.android.material.card.MaterialCardView)?.strokeWidth = 0
                activeCard = null
            }
            return
        }
        activeCard?.let { clearSentenceHighlight(it) }
        activeCard?.let { (it.root as? com.google.android.material.card.MaterialCardView)?.strokeWidth = 0 }
    }

    /** 一张卡有多句时，把正在读的那句加一层淡黄底色（整卡其实只有一个播放文件时不必高亮）。 */
    private fun highlightSentence(card: Card, sentenceIndex: Int) {
        clearSentenceHighlight(card)
        if (card.sentences.size <= 1) return
        val span = card.body.text as? android.text.Spannable ?: return
        val range = sentenceRange(card.text, card.sentences, sentenceIndex) ?: return
        val end = minOf(range[1], span.length)
        if (range[0] >= end) return
        val colorSpan = android.text.style.BackgroundColorSpan(0x66FFC107)
        span.setSpan(colorSpan, range[0], end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        card.sentenceSpan = colorSpan
    }

    private fun clearSentenceHighlight(card: Card) {
        val colorSpan = card.sentenceSpan ?: return
        (card.body.text as? android.text.Spannable)?.removeSpan(colorSpan)
        card.sentenceSpan = null
    }

    /**
     * 分句结果在原文里的区间。
     *
     * `SentenceSplitter` 会对每句 trim，所以不能简单累加长度，要按顺序 `indexOf` 往后找；
     * 找不到（文本被编辑过、断句结果过期）就返回 null，宁可不画高亮。
     */
    private fun sentenceRange(full: String, sentences: List<String>, index: Int): IntArray? {
        if (index < 0 || index >= sentences.size) return null
        var cursor = 0
        for (i in 0..index) {
            val sentence = sentences[i]
            if (sentence.isEmpty()) continue
            var found = full.indexOf(sentence, minOf(cursor, full.length))
            if (found < 0) found = full.indexOf(sentence)
            if (found < 0) return null
            if (i == index) return intArrayOf(found, found + sentence.length)
            cursor = found + sentence.length
        }
        return null
    }

    /** 卡片已完整可见就不动，否则平滑滚到它上方一点，留 12dp 呼吸。 */
    private fun scrollCardIntoView(card: Card) {
        val root = card.root
        if (root.parent == null) return
        if (System.currentTimeMillis() - lastUserScrollAt < 2500) return
        val margin = dp(12)
        val top = root.top
        val bottom = root.bottom
        val visibleTop = chatScroll.scrollY
        val visibleBottom = visibleTop + chatScroll.height
        if (top >= visibleTop + margin && bottom <= visibleBottom - margin) return
        chatScroll.smoothScrollTo(0, maxOf(0, top - margin))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun scrollToBottom() {
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun showStatus(message: String?) {
        if (message == null) {
            statusText.visibility = View.GONE
        } else {
            statusText.text = message
            statusText.visibility = View.VISIBLE
        }
    }

    override fun onDestroy() {
        ++generation
        releasePlayer()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_IMPORT_URI = "com.styisme.voicevoxport.extra.CHAT_IMPORT_URI"

        fun intentForProject(context: android.content.Context, uri: Uri): android.content.Intent =
            android.content.Intent(context, ChatActivity::class.java).putExtra(EXTRA_IMPORT_URI, uri)
    }
}
