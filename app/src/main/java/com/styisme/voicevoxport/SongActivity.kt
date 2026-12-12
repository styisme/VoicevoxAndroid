package com.styisme.voicevoxport

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import android.provider.OpenableColumns
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.styisme.voicevoxport.databinding.ActivitySongBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 唱歌页（0.14.0 起，0.16.0 扩成多轨）。
 *
 * 功能对标 OpenUtau 手机端：每轨一个钢琴卷帘、可加音频轨、每轨独立音量/声道/静音/独奏，
 * 支持 `.ustx` / `.ust` / `.vvproj` 导入、`.ustx` / `.vvproj` 导出，可导出立体声 WAV。
 *
 * 声库用随包内置的 `s0.vvm`：解析乐谱要一个 `sing` 样式（波音リツ 6000），出声用各角色自己的
 * `frame_decode` 样式。
 */
class SongActivity : AppCompatActivity(), PianoRollView.Listener, TrackLanesView.Listener {

    private lateinit var binding: ActivitySongBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "song-worker") }
    private val ui = Handler(Looper.getMainLooper())

    private var engine: VoicevoxEngine? = null
    private var singers: List<VoicevoxEngine.VoiceStyle> = emptyList()

    /** 整个工程；`score` 只是当前轨的别名。 */
    private var project = SongProject()
    private val score: SongScore get() = project.active?.score ?: emptyScore

    private var player: MediaPlayer? = null
    private var playheadTicker: Runnable? = null
    private var lastLyric: String = "ら"

    // 边渲染边播：渲染线程按时间窗产出文件，UI 线程按序播放
    private val readySegments = mutableMapOf<Int, SongRenderer.Segment>()
    private var totalSegments = 0
    private var playingIndex = -1
    /** 每次播放/停止都自增；渲染线程用它的旧值判断是否已被取消。 */
    private var renderToken = 0

    private lateinit var roll: PianoRollView
    private lateinit var lanes: TrackLanesView
    private lateinit var singerInput: MaterialAutoCompleteTextView
    private lateinit var tempoInput: TextInputEditText
    private lateinit var status: android.widget.TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var btnPlay: MaterialButton
    private lateinit var btnStop: MaterialButton
    private lateinit var btnPitch: MaterialButton
    private lateinit var btnVolume: MaterialButton
    private lateinit var btnLoop: MaterialButton
    private lateinit var btnSnap: MaterialButton
    private lateinit var btnUndo: MaterialButton
    private lateinit var btnRedo: MaterialButton
    private lateinit var btnToolSelect: MaterialButton
    private lateinit var btnToolBox: MaterialButton
    private lateinit var btnToolPen: MaterialButton
    private lateinit var btnToolErase: MaterialButton
    private lateinit var trackBar: LinearLayout

    // ------------------------------------------------------------------
    // 撤销 / 重做（0.26.0）
    // ------------------------------------------------------------------

    /**
     * 一次撤销步对应「一整个手势」：按下音符时拍快照，抬手（onScoreChanged）才真正入栈。
     * 这样拖动、画曲线都只算一步，不会出现「撤销一次只退一个像素」。
     */
    private data class TrackSnapshot(
        val notes: List<SongNote>,
        val pitch: List<PitchPoint>,
        val volume: List<VolumePoint>,
    )

    private val undoStack = ArrayDeque<List<TrackSnapshot>>()
    private val redoStack = ArrayDeque<List<TrackSnapshot>>()
    private var pendingSnapshot: List<TrackSnapshot>? = null

    /** 剪贴板：相对第一个音符起点的副本，粘贴时整体平移到目标位置。 */
    private var clipboard: List<SongNote> = emptyList()

    /** 循环区间（tick，左闭右开）；-1 表示没有。 */
    private var loopStart = -1
    private var loopEnd = -1
    private var loopEnabled = false

    /** 当前轨是音频轨时卷帘要的占位谱（只有速度/分辨率有用）。 */
    private val emptyScore = SongScore()

    private val audioDir: File by lazy { File(cacheDir, "song").apply { mkdirs() } }

    /** 导出进行中：禁止播放（会抢引擎），也用来决定菜单里要不要出现「取消导出」。 */
    private var exporting = false

    /** 每次导出 +1；取消导出就再 +1，导出线程发现 token 变了就停。 */
    private var exportToken = 0

    /** 从说话页跳过来时带着的工程（URI 要在歌手列表就绪后再导，否则整轨没歌手）。 */
    private var pendingImport: Uri? = null

    /** 自动保存草稿：改动后 1.5s 落盘一次，退到后台立刻落盘。 */
    private val autosaveTask = Runnable { autosaveNow() }

    /**
     * 改动后延迟落盘。连点/拖音符时会不断重置计时，只写最后一次状态。
     * 落盘放到 worker 上，避免在主线程写 JSON。
     */
    private fun scheduleAutosave() {
        ui.removeCallbacks(autosaveTask)
        ui.postDelayed(autosaveTask, 1500)
    }

    private fun autosaveNow() {
        ui.removeCallbacks(autosaveTask)
        val snapshot = project
        worker.execute { SongDraft.save(this, snapshot) }
    }

    override fun onPause() {
        super.onPause()
        // 切后台/被系统回收前先保一份，别等 1.5s 的延迟
        autosaveNow()
    }

    /** 分段合成缓存：同一段（音色/音符/调音都没变）第二次直接读盘，不再跑模型。 */
    private val renderCache: RenderCache by lazy { RenderCache.default(this) }
    private val audioCacheDir: File by lazy { File(filesDir, "songaudio").apply { mkdirs() } }

    // ------------------------------------------------------------------
    // SAF
    // ------------------------------------------------------------------

    private val openUstx = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { readText(it) { raw -> importUstx(raw) } }
    }

    /**
     * `.ust` 支持多选（0.23.0）：UST 一个文件只有一条轨，用户挑几个就按文件名合成几条轨。
     * 这正是「把 ミク／雨衣／AI 三个 UST 合成一首」的用法，不必先去电脑上转。
     */
    private val openUst = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) importUst(uris)
    }

    private val openVvproj = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { readText(it) { raw -> importVvproj(raw) } }
    }

    private val openAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importAudio(it) }
    }

    private val saveUstx = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let {
            warnLostExpression("USTX")
            writeText(it, UstxFile.build(project), "ustx", linkKey = "ustx")
        }
    }

    private val saveVvproj = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            warnLostExpression("VVPROJ")
            writeText(it, VvProjSong.buildProject(project), "vvproj", linkKey = "vvproj")
        }
    }

    private val saveWav = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        uri?.let { exportSong(it, SongExporter.Format.WAV) }
    }

    private val saveMp3 = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { uri ->
        uri?.let { exportSong(it, SongExporter.Format.MP3) }
    }

    /**
     * 一个入口开所有格式：`ProjectBinder` 先看内容判类型，再分派给对应的导入函数。
     * 用户不必先知道自己手里是 `.ustx`、`.vvproj` 还是 `.vvmproj`。
     */
    private val openAny = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { readText(it) { raw -> dispatchAny(it, raw) } }
    }

    /** `.vvmproj`（本项目自创的完整工程格式）：颤音、力度曲线、调音、多轨、音频轨都在里面。 */
    private val openProject = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { readText(it) { raw -> importProject(raw) } }
    }

    private val saveProject = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            writeText(it, ProjectFile.build(project, "VOICEVOX Mobile " + versionText()), ProjectFile.EXTENSION)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 从说话页「这个文件是唱歌工程」跳过来时，URI 先存着，等歌手列表就绪再导
        @Suppress("DEPRECATION")
        pendingImport = intent?.getParcelableExtra(EXTRA_IMPORT_URI) as? Uri
        binding = ActivitySongBinding.inflate(layoutInflater)
        setContentView(binding.root)
        GuideTour.startIfRequested(this)

        roll = binding.roll
        roll.followPlayhead = UiPrefs.rollFollow(this)
        lanes = binding.lanes
        binding.lanes.visibility = if (UiPrefs.lanesVisible(this)) View.VISIBLE else View.GONE
        singerInput = binding.singerInput
        tempoInput = binding.tempoInput
        status = binding.songStatus
        progress = binding.progress
        btnPlay = binding.btnPlay
        btnStop = binding.btnStop
        btnPitch = binding.btnPitch
        btnVolume = binding.btnVolume
        btnLoop = binding.btnLoop
        btnSnap = binding.btnSnap
        btnUndo = binding.btnUndo
        btnRedo = binding.btnRedo
        btnToolSelect = binding.btnToolSelect
        btnToolBox = binding.btnToolBox
        btnToolPen = binding.btnToolPen
        btnToolErase = binding.btnToolErase
        trackBar = binding.trackBar

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        roll.listener = this
        lanes.listener = this
        // 泳道和卷帘共用横向视口：卷帘滚动/缩放 → 泳道跟随；泳道拖动 → 卷帘平移（0.46.0）
        roll.onViewportChanged = { offset, beatWidth -> lanes.setViewport(offset, beatWidth) }
        lanes.setViewport(roll.viewportOffsetX(), roll.viewportBeatWidth())

        // 有草稿就恢复草稿（上次没正常退出：切后台被回收、原生 abort、保存途中被重建），
        // 没有才给默认工程。见 SongDraft 里的说明。
        val draft = SongDraft.load(this)
        if (draft != null && draft.project.tracks.isNotEmpty()) {
            project = draft.project
            refreshAll()
            updateStatus()
            status.text = getString(R.string.song_draft_restored, draft.savedAt)
            LogStore.add(
                "song",
                "draft restored savedAt=${draft.savedAt} tracks=${project.tracks.size} skippedAudio=${draft.skippedAudio}",
            )
        } else {
            // 默认工程：一条歌唱轨 + 一段示例旋律
            project = SongProject(title = "DO-RE-MI", tempo = 120.0, tpq = 480)
            project.addTrack(SongTrack(name = "Track 1", score = demoScore()))
            refreshAll()
        }

        btnPlay.setOnClickListener { playSong() }
        btnStop.setOnClickListener { stopPlayback() }
        roll.snapDiv = UiPrefs.rollSnap(this)
        btnToolSelect.setOnClickListener { setTool(PianoRollView.Tool.SELECT) }
        btnToolBox.setOnClickListener { setTool(PianoRollView.Tool.BOX) }
        btnToolPen.setOnClickListener { setTool(PianoRollView.Tool.PEN) }
        btnToolErase.setOnClickListener { setTool(PianoRollView.Tool.ERASE) }
        btnPitch.setOnClickListener { setTool(PianoRollView.Tool.PITCH) }
        btnVolume.setOnClickListener { setTool(PianoRollView.Tool.VOLUME) }
        btnSnap.setOnClickListener { cycleSnap() }
        btnUndo.setOnClickListener { undo() }
        btnRedo.setOnClickListener { redo() }
        btnLoop.setOnClickListener {
            loopEnabled = !loopEnabled
            btnLoop.isChecked = loopEnabled
            if (loopEnabled) {
                val range = selectionRange() ?: wholeRange()
                if (range == null) {
                    loopEnabled = false
                    btnLoop.isChecked = false
                    Toast.makeText(this, R.string.song_empty, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                loopStart = range.first
                loopEnd = range.second
                status.text = getString(
                    R.string.song_loop_hint,
                    timeLabel(loopStart),
                    timeLabel(loopEnd),
                )
            } else {
                status.setText(R.string.song_loop_off)
            }
        }
        syncToolButtons()
        syncSnapLabel()
        binding.btnZoomIn.setOnClickListener { roll.zoom(1.25f) }
        binding.btnZoomOut.setOnClickListener { roll.zoom(0.8f) }
        binding.btnAddTrack.setOnClickListener { addSongTrack() }
        binding.btnAddAudio.setOnClickListener { openAudio.launch(arrayOf("audio/*")) }

        tempoInput.setOnFocusChangeListener { _, focused ->
            if (!focused) applyTempo()
        }

        worker.execute {
            try {
                val loaded = VoicevoxRuntime.get(applicationContext)
                ensureSingingModel(loaded)
                val list = loaded.localizedSingingStyles(LocaleUtil.displayLanguage())
                ui.post {
                    engine = loaded
                    singers = list
                    if (list.isEmpty()) {
                        status.setText(R.string.song_no_singer)
                        btnPlay.isEnabled = false
                    } else {
                        fillSingers(list)
                        refreshTrackBar()
                    }
                }
            } catch (error: Throwable) {
                LogStore.error("song", error)
                ui.post { status.text = getString(R.string.song_engine_failed, error.message ?: "?") }
            }
        }
    }

    /** 说话模型没有唱歌样式；模型目录里有 s0.vvm 就热加载进来。 */
    private fun ensureSingingModel(engine: VoicevoxEngine) {
        if (engine.singingStyles.isNotEmpty()) return
        val file = File(VoicebankStore.modelsDir(this), SING_MODEL)
        if (!file.isFile) {
            LogStore.add("song", "singing model missing: ${file.absolutePath}")
            return
        }
        val started = System.currentTimeMillis()
        val count = engine.loadModel(file)
        LogStore.add("song", "loaded $SING_MODEL in ${System.currentTimeMillis() - started}ms ($count characters)")
    }

    /**
     * 新音轨默认由谁唱。
     *
     * 0.35.0 起优先用初次设置里选的那位（`UiPrefs.singStyleId`）：装了多个声库的设备上，
     * 原来的「第一个不是教师的角色」等于随机，用户每次都要手动改一遍。
     * 没选过、或者那位已经被删了声库，退回原来的启发式。
     */
    private fun preferredSinger(list: List<VoicevoxEngine.VoiceStyle>): VoicevoxEngine.VoiceStyle? {
        val saved = UiPrefs.singStyleId(this)
        return list.firstOrNull { it.styleId == saved }
            ?: list.firstOrNull { it.styleId != engine?.singingTeacherStyleId() }
            ?: list.firstOrNull()
    }

    private fun fillSingers(list: List<VoicevoxEngine.VoiceStyle>) {
        singerInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { it.label }))
        singerInput.setOnItemClickListener { _, _, position, _ ->
            singers.getOrNull(position)?.let { style ->
                project.active?.singerStyleId = style.styleId
                scheduleAutosave()
            }
        }
        // 每条新歌唱轨默认挑一个「frame_decode」的角色唱，而不是教师本身
        val preferred = preferredSinger(list) ?: list.first()
        project.tracks.filter { !it.isAudio && it.singerStyleId <= 0 }.forEach { it.singerStyleId = preferred.styleId }
        singerStyleIdOfActive()?.let { id ->
            singers.firstOrNull { it.styleId == id }?.let { singerInput.setText(it.label, false) }
        }
        // 歌手就绪后再处理「从说话页带过来的工程」，否则整轨没有歌手
        consumePendingImport()
    }

    private fun singerStyleIdOfActive(): Int? =
        project.active?.takeIf { !it.isAudio }?.singerStyleId?.takeIf { it > 0 }

    // ------------------------------------------------------------------
    // 轨道条
    // ------------------------------------------------------------------

    private fun refreshAll() {
        project.syncTempo()
        tempoInput.setText(fmtTempo(project.tempo))
        refreshTrackBar()
        refreshRoll()
        refreshLanes()
    }

    /** 轨道按钮：`1 name M S`；点=切换当前轨，长按=打开这条轨的设置。 */
    private fun refreshTrackBar() {
        trackBar.removeAllViews()
        project.tracks.forEachIndexed { index, track ->
            val label = buildString {
                append(index + 1).append(' ')
                append(if (track.isAudio) "♪ " else "")
                append(track.name.ifEmpty { "Track" })
                if (track.mute) append(" M")
                if (track.solo) append(" S")
            }
            val button = MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                text = label
                textSize = 12f
                minWidth = 0
                setPadding(dp(10), 0, dp(10), 0)
                isAllCaps = false
                setOnClickListener {
                    project.activeIndex = index
                    refreshTrackBar()
                    refreshRoll()
                }
                setOnLongClickListener {
                    project.activeIndex = index
                    refreshTrackBar()
                    refreshRoll()
                    showTrackSettings(index)
                    true
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(4) }
            trackBar.addView(button, params)
        }
    }

    /** 切换当前轨：歌唱轨给卷帘音符，音频轨给卷帘波形块。 */
    private fun refreshRoll() {
        val track = project.active
        roll.selectNotes(emptyList())
        roll.renderWaves = emptyList()
        if (track == null) {
            roll.score = emptyScore
            return
        }
        if (track.isAudio) {
            val placeholder = SongScore(tempo = project.tempo, tpq = project.tpq)
            roll.score = placeholder
            btnPitch.isEnabled = false
            btnVolume.isEnabled = false
            if (roll.tool != PianoRollView.Tool.SELECT) {
                roll.tool = PianoRollView.Tool.SELECT
                syncToolButtons()
            }
            singerInput.setText(getString(R.string.song_audio_track), false)
            singerInput.isEnabled = false
        } else {
            roll.score = track.score
            btnPitch.isEnabled = true
            btnVolume.isEnabled = true
            singerInput.isEnabled = true
            singers.firstOrNull { it.styleId == track.singerStyleId }?.let {
                singerInput.setText(it.label, false)
            }
        }
        roll.scrollToTick(0)
        roll.invalidate()
        refreshLanes()
        updateStatus()
    }

    /** 把工程里的轨道摊到泳道视图上（0.46.0）：切轨、加轨、改名字/静音都要重画。 */
    private fun refreshLanes() {
        lanes.tracks = project.tracks
        lanes.activeIndex = project.activeIndex
        lanes.tempo = project.tempo
        lanes.tpq = project.tpq
        lanes.playheadTick = roll.tickOfPlayhead()
        lanes.setViewport(roll.viewportOffsetX(), roll.viewportBeatWidth())
    }

    /** 显示/隐藏轨道泳道（0.47.0）：关掉后卷帘自己占满，选择会记住。 */
    private fun toggleLanes() {
        val next = lanes.visibility != View.VISIBLE
        lanes.visibility = if (next) View.VISIBLE else View.GONE
        UiPrefs.setLanesVisible(this, next)
        if (next) {
            lanes.setViewport(roll.viewportOffsetX(), roll.viewportBeatWidth())
            refreshLanes()
        }
        invalidateOptionsMenu()
    }

    private fun setPlayhead(tick: Int) {
        roll.playheadTick = tick
        lanes.playheadTick = tick
    }

    private fun addSongTrack() {
        val name = getString(R.string.song_track_default, project.tracks.size + 1)
        val singer = preferredSinger(singers) ?: singers.firstOrNull()
        project.addTrack(
            SongTrack(
                name = name,
                score = SongScore(tempo = project.tempo, tpq = project.tpq),
                singerStyleId = singer?.styleId ?: 0,
            )
        )
        refreshTrackBar()
        refreshRoll()
        scheduleAutosave()
    }

    /** 音频轨：解码成 24k 单声道缓存，同时算好波形峰值。 */
    private fun importAudio(uri: Uri) {
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        status.setText(R.string.song_audio_importing)
        val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"
        worker.execute {
            val result = runCatching {
                val file = File(audioCacheDir, "audio-${System.currentTimeMillis()}.wav")
                val decoded = AudioImporter.decode(this, uri, file)
                file to decoded
            }
            ui.post {
                progress.visibility = View.GONE
                result.onSuccess { (file, decoded) ->
                    project.addTrack(
                        SongTrack(
                            name = displayName.substringBeforeLast('.'),
                            audioPath = file.absolutePath,
                            audioSeconds = decoded.seconds,
                            peaks = decoded.peaks,
                        )
                    )
                    refreshTrackBar()
                    refreshRoll()
                    scheduleAutosave()
                    status.text = getString(R.string.song_audio_imported, decoded.seconds)
                }.onFailure { error ->
                    LogStore.error("song", error)
                    status.text = getString(R.string.song_failed, error.message ?: "?")
                }
            }
        }
    }

    /** 轨道设置：名字、音量（dB）、声道（-100..100）、静音、独奏、歌手、删除。 */
    private fun showTrackSettings(index: Int) {
        val track = project.tracks.getOrNull(index) ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val name = EditText(this).apply { setText(track.name); hint = getString(R.string.song_track_name) }
        val gain = EditText(this).apply {
            setText(String.format(Locale.US, "%.1f", track.gainDb))
            hint = getString(R.string.song_track_gain)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val pan = EditText(this).apply {
            setText(track.pan.toInt().toString())
            hint = getString(R.string.song_track_pan)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val mute = CheckBox(this).apply { text = getString(R.string.song_track_mute); isChecked = track.mute }
        val solo = CheckBox(this).apply { text = getString(R.string.song_track_solo); isChecked = track.solo }
        val singerButton = MaterialButton(this).apply {
            text = getString(
                R.string.song_track_singer,
                singers.firstOrNull { it.styleId == track.singerStyleId }?.label ?: "—",
            )
            isEnabled = !track.isAudio
            setOnClickListener {
                val labels = singers.map { it.label }
                AlertDialog.Builder(this@SongActivity)
                    .setTitle(R.string.song_singer)
                    .setItems(labels.toTypedArray()) { _, which ->
                        singers.getOrNull(which)?.let {
                            track.singerStyleId = it.styleId
                            text = getString(R.string.song_track_singer, it.label)
                        }
                    }
                    .show()
            }
        }
        container.addView(name)
        container.addView(gain)
        container.addView(pan)
        container.addView(mute)
        container.addView(solo)
        container.addView(singerButton)

        AlertDialog.Builder(this)
            .setTitle(track.name)
            .setView(container)
            .setPositiveButton(R.string.song_save) { _, _ ->
                track.name = name.text.toString().trim().ifEmpty { track.name }
                gain.text.toString().toDoubleOrNull()?.let { track.gainDb = it.coerceIn(-60.0, 12.0) }
                pan.text.toString().toDoubleOrNull()?.let { track.pan = it.coerceIn(-100.0, 100.0) }
                track.mute = mute.isChecked
                track.solo = solo.isChecked
                refreshTrackBar()
                refreshRoll()
                scheduleAutosave()
            }
            .setNeutralButton(R.string.song_track_delete) { _, _ ->
                project.removeTrack(index)
                refreshTrackBar()
                refreshRoll()
                scheduleAutosave()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------
    // 工具 / 吸附 / 撤销
    // ------------------------------------------------------------------

    private fun setTool(tool: PianoRollView.Tool) {
        if (project.active?.isAudio == true) {
            Toast.makeText(this, R.string.song_audio_track, Toast.LENGTH_SHORT).show()
            return
        }
        roll.tool = tool
        syncToolButtons()
        when (tool) {
            PianoRollView.Tool.PITCH -> status.setText(R.string.song_pitch_hint)
            PianoRollView.Tool.VOLUME -> status.setText(R.string.song_volume_hint)
            PianoRollView.Tool.SELECT -> status.setText(R.string.song_tool_hint)
            else -> updateStatus()
        }
    }

    private fun syncToolButtons() {
        val tool = roll.tool
        btnToolSelect.isChecked = tool == PianoRollView.Tool.SELECT
        btnToolBox.isChecked = tool == PianoRollView.Tool.BOX
        btnToolPen.isChecked = tool == PianoRollView.Tool.PEN
        btnToolErase.isChecked = tool == PianoRollView.Tool.ERASE
        btnPitch.isChecked = tool == PianoRollView.Tool.PITCH
        btnVolume.isChecked = tool == PianoRollView.Tool.VOLUME
    }

    /** 吸附网格循环：1/8 → 1/16 → 1/4 → 关。 */
    private fun cycleSnap() {
        val next = when (roll.snapDiv) {
            8 -> 16
            16 -> 4
            4 -> 0
            else -> 8
        }
        roll.snapDiv = next
        UiPrefs.setRollSnap(this, next)
        syncSnapLabel()
    }

    private fun syncSnapLabel() {
        val value = roll.snapDiv
        btnSnap.text = if (value <= 0) {
            getString(R.string.song_snap, getString(R.string.song_snap_off))
        } else {
            getString(R.string.song_snap, "1/$value")
        }
    }

    private fun snapshotTracks(): List<TrackSnapshot> = project.tracks.map { track ->
        TrackSnapshot(
            notes = track.score.notes.map { it.copy() },
            pitch = track.score.pitchEdit.map { it.copy() },
            volume = track.score.volumeEdit.map { it.copy() },
        )
    }

    private fun restoreTracks(snapshot: List<TrackSnapshot>) {
        project.tracks.forEachIndexed { index, track ->
            val snap = snapshot.getOrNull(index) ?: return@forEachIndexed
            track.score.notes.clear()
            track.score.notes.addAll(snap.notes.map { it.copy() })
            track.score.pitchEdit.clear()
            track.score.pitchEdit.addAll(snap.pitch.map { it.copy() })
            track.score.volumeEdit.clear()
            track.score.volumeEdit.addAll(snap.volume.map { it.copy() })
        }
        roll.selectNotes(emptyList())
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
    }

    /** 立刻记一步（对话框类改动没有「手势」，直接入栈）。 */
    private fun pushUndo() {
        undoStack.addLast(snapshotTracks())
        if (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
        redoStack.clear()
    }

    /** 手势结束：把按下时拍的快照真正入栈。 */
    private fun commitPendingEdit() {
        val snapshot = pendingSnapshot ?: return
        pendingSnapshot = null
        undoStack.addLast(snapshot)
        if (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun undo() {
        if (undoStack.isEmpty()) {
            Toast.makeText(this, R.string.song_undo_none, Toast.LENGTH_SHORT).show()
            return
        }
        pendingSnapshot = null
        redoStack.addLast(snapshotTracks())
        restoreTracks(undoStack.removeLast())
        status.setText(R.string.song_undo)
    }

    private fun redo() {
        if (redoStack.isEmpty()) {
            Toast.makeText(this, R.string.song_redo_none, Toast.LENGTH_SHORT).show()
            return
        }
        pendingSnapshot = null
        undoStack.addLast(snapshotTracks())
        restoreTracks(redoStack.removeLast())
        status.setText(R.string.song_redo)
    }

    // ------------------------------------------------------------------
    // 多选批量操作
    // ------------------------------------------------------------------

    private fun selectedNotes(): List<SongNote> =
        roll.selectedNoteIndices().mapNotNull { score.notes.getOrNull(it) }

    /** 选中音符的 [起点, 终点) ；没选返回 null。 */
    private fun selectionRange(): Pair<Int, Int>? {
        val notes = selectedNotes()
        if (notes.isEmpty()) return null
        return notes.minOf { it.position } to notes.maxOf { it.position + it.duration }
    }

    private fun wholeRange(): Pair<Int, Int>? {
        if (score.notes.isEmpty()) return null
        return score.notes.minOf { it.position } to score.endTick
    }

    private fun copySelection() {
        val picked = selectedNotes()
        if (picked.isEmpty()) {
            Toast.makeText(this, R.string.song_need_selection, Toast.LENGTH_SHORT).show()
            return
        }
        val sorted = picked.sortedBy { it.position }
        val base = sorted.first().position
        clipboard = sorted.map { it.copy(position = it.position - base) }
        Toast.makeText(this, getString(R.string.song_copied, clipboard.size), Toast.LENGTH_SHORT).show()
    }

    private fun pasteClipboard() {
        if (project.active?.isAudio == true) return
        if (clipboard.isEmpty()) {
            Toast.makeText(this, R.string.song_clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }
        // 粘贴到播放头；没有播放头就贴到视口左侧，再按网格对齐
        val anchor = when {
            roll.tickOfPlayhead() >= 0 -> roll.tickOfPlayhead()
            else -> roll.tickAtLeftEdge()
        }
        val snapped = roll.snapTick(anchor)
        pushUndo()
        val pasted = clipboard.map { it.copy(position = it.position + snapped) }
        score.notes.addAll(pasted)
        // 延音只能贴在「它的」前一个音后面；粘到别处就该变成可唱的音，不能继续当延音
        val orphans = pasted.filter { it.isContinuation }
        if (orphans.isNotEmpty()) {
            orphans.forEach { note ->
                val index = score.notes.indexOfFirst { it === note }
                if (index <= 0) note.lyric = "ー"
            }
            score.normalizeContinuations()
        }
        score.notes.sortBy { it.position }
        val indices = score.notes.indices.filter { i -> pasted.any { it === score.notes[i] } }
        roll.selectNotes(indices)
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
        Toast.makeText(this, getString(R.string.song_pasted, pasted.size), Toast.LENGTH_SHORT).show()
    }

    private fun deleteSelection() {
        val indices = roll.selectedNoteIndices().sortedDescending()
        if (indices.isEmpty()) {
            Toast.makeText(this, R.string.song_need_selection, Toast.LENGTH_SHORT).show()
            return
        }
        pushUndo()
        indices.forEach { score.notes.removeAt(it) }
        roll.selectNotes(emptyList())
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
    }

    private fun transposeSelection() {
        if (project.active?.isAudio == true) return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val input = EditText(this).apply {
            hint = getString(R.string.song_transpose_hint)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText("1")
        }
        container.addView(input)
        AlertDialog.Builder(this)
            .setTitle(R.string.song_transpose)
            .setView(container)
            .setPositiveButton(R.string.song_save) { _, _ ->
                val shift = input.text.toString().toIntOrNull() ?: 0
                val targets = selectedNotes().ifEmpty { score.notes }
                if (shift == 0 || targets.isEmpty()) return@setPositiveButton
                pushUndo()
                targets.forEach { it.tone = (it.tone + shift).coerceIn(24, 108) }
                roll.invalidate()
                updateStatus()
                scheduleAutosave()
                Toast.makeText(
                    this,
                    getString(R.string.song_transposed, targets.size, shift),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * 逐音素长度（0.45.0）：给选中音符（没选就整轨）设辅音/元音倍率。
     *
     * 用倍率而不是毫秒：同一条轨里音的时长差异很大（长音 2 秒、短音 0.2 秒），
     * 给绝对毫秒会把这个音直接撑爆；倍率是「本来多长，再乘多少」，官方编辑器拖竖条也是这个语义。
     */
    private fun applyPhonemeLength() {
        if (project.active?.isAudio == true) return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val sample = selectedNotes().firstOrNull() ?: score.notes.firstOrNull()
        val consonant = EditText(this).apply {
            hint = getString(R.string.song_phoneme_consonant)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", sample?.consonantScale ?: 1.0))
        }
        val vowel = EditText(this).apply {
            hint = getString(R.string.song_phoneme_vowel)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", sample?.vowelScale ?: 1.0))
        }
        container.addView(consonant)
        container.addView(vowel)
        AlertDialog.Builder(this)
            .setTitle(R.string.song_phoneme)
            .setMessage(R.string.song_phoneme_hint)
            .setView(container)
            .setPositiveButton(R.string.song_save) { _, _ ->
                val targets = selectedNotes().ifEmpty { score.notes }
                if (targets.isEmpty()) return@setPositiveButton
                val c = consonant.text.toString().toDoubleOrNull()?.coerceIn(0.2, 4.0) ?: 1.0
                val v = vowel.text.toString().toDoubleOrNull()?.coerceIn(0.2, 4.0) ?: 1.0
                pushUndo()
                targets.forEach {
                    it.consonantScale = c
                    it.vowelScale = v
                }
                roll.invalidate()
                scheduleAutosave()
                Toast.makeText(
                    this,
                    getString(R.string.song_phoneme_applied, targets.size),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNeutralButton(R.string.song_phoneme_clear) { _, _ ->
                val targets = selectedNotes().ifEmpty { score.notes }
                if (targets.isEmpty()) return@setNeutralButton
                pushUndo()
                targets.forEach {
                    it.consonantScale = 1.0
                    it.vowelScale = 1.0
                }
                roll.invalidate()
                scheduleAutosave()
                Toast.makeText(this, getString(R.string.song_phoneme_cleared, targets.size), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 颤音：给选中音符（没选就整轨）加统一的深度/速率/延迟；深度 0 = 清除。 */
    private fun applyVibrato() {
        if (project.active?.isAudio == true) return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val sample = selectedNotes().firstOrNull() ?: score.notes.firstOrNull()
        val depth = EditText(this).apply {
            hint = getString(R.string.song_vibrato_depth)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", sample?.vibratoDepth ?: 0.35))
        }
        val rate = EditText(this).apply {
            hint = getString(R.string.song_vibrato_rate)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.1f", sample?.vibratoRate ?: 5.5))
        }
        val delay = EditText(this).apply {
            hint = getString(R.string.song_vibrato_delay)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", sample?.vibratoDelay ?: 0.2))
        }
        container.addView(depth)
        container.addView(rate)
        container.addView(delay)
        AlertDialog.Builder(this)
            .setTitle(R.string.song_vibrato)
            .setView(container)
            .setPositiveButton(R.string.song_save) { _, _ ->
                val targets = selectedNotes().ifEmpty { score.notes }
                if (targets.isEmpty()) return@setPositiveButton
                val d = depth.text.toString().toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: 0.35
                val r = rate.text.toString().toDoubleOrNull()?.coerceIn(1.0, 12.0) ?: 5.5
                val w = delay.text.toString().toDoubleOrNull()?.coerceIn(0.0, 0.9) ?: 0.2
                pushUndo()
                targets.forEach {
                    it.vibratoDepth = d
                    it.vibratoRate = r
                    it.vibratoDelay = w
                }
                roll.invalidate()
                scheduleAutosave()
                Toast.makeText(
                    this,
                    getString(R.string.song_vibrato_applied, targets.size),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNeutralButton(R.string.song_vibrato_clear) { _, _ ->
                val targets = selectedNotes().ifEmpty { score.notes }
                if (targets.isEmpty()) return@setNeutralButton
                pushUndo()
                targets.forEach { it.vibratoDepth = 0.0 }
                roll.invalidate()
                scheduleAutosave()
                Toast.makeText(
                    this,
                    getString(R.string.song_vibrato_cleared, targets.size),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * 「+」延音（OpenUtau 同款）。
     *
     * 延音音符自己不发音，只把前一个音拉长——UST/USTX 里就写 `+`，OpenUtau 的钢琴帘也是浅色块加一个 `+`。
     * 设成延音时顺手把它贴到前一个音的末尾、音高改成前一个音的：延音的音高不参与合成，留着不同的
     * 音高只会在钢琴帘上骗人。
     *
     * 反向操作（选中里已经有延音）不是变回原来的字——那个字已经没了——而是改写成可唱的「ー」，
     * 听感上还是同一个元音拖长，用户再改词即可。
     */
    private fun toggleContinuation() {
        val active = project.active
        if (active == null || active.isAudio) {
            Toast.makeText(this, R.string.song_lyric_bad, Toast.LENGTH_SHORT).show()
            return
        }
        val picked = selectedNotes()
        if (picked.isEmpty()) {
            Toast.makeText(this, R.string.song_hold_pick, Toast.LENGTH_SHORT).show()
            return
        }
        pushUndo()
        if (picked.any { !it.isContinuation }) {
            val notes = active.score.notes
            var marked = 0
            picked.sortedBy { it.position }.forEach { note ->
                if (note.isContinuation) return@forEach
                // 整轨的第一个音没有前音可延，跳过（normalizeContinuations 会把它退回「ー」）
                if (notes.indexOfFirst { it === note } <= 0) return@forEach
                note.lyric = "+"
                // 延音自己不再起颤：颤音是按音符起点算的，套在延音上会从接缝处重新起颤
                note.vibratoDepth = 0.0
                marked++
            }
            // 贴合到前音末尾 + 音高跟随前音（延音的 tone 不参与合成，但钢琴帘按它画行）
            active.score.normalizeContinuations()
            onScoreChanged()
            status.text = getString(R.string.song_hold_set, marked)
        } else {
            picked.forEach { it.lyric = "ー" }
            roll.invalidate()
            status.text = getString(R.string.song_hold_cleared, picked.size)
            scheduleAutosave()
        }
    }

    // ------------------------------------------------------------------
    // 泳道回调（0.46.0）
    // ------------------------------------------------------------------

    override fun onSelectTrack(index: Int) {
        if (index !in project.tracks.indices) return
        if (index == project.activeIndex) return
        project.activeIndex = index
        refreshTrackBar()
        refreshRoll()
        if (project.tracks[index].isAudio && lanes.visibility != View.VISIBLE) {
            Toast.makeText(this, R.string.song_lanes_audio_hidden, Toast.LENGTH_SHORT).show()
        }
        scheduleAutosave()
    }

    override fun onTrackLongPress(index: Int) {
        showTrackSettings(index)
    }

    override fun onPanBy(dx: Float) {
        roll.panByContent(dx)
    }

    override fun onAudioOffsetBegin(index: Int) {
        if (index in project.tracks.indices) pushUndo()
    }

    override fun onAudioOffsetChanged(index: Int) {
        refreshLanes()
        refreshTrackBar()
        scheduleAutosave()
        updateStatus()
    }

    // ------------------------------------------------------------------
    // 卷帘回调
    // ------------------------------------------------------------------

    override fun onEmptyTap(tick: Int, tone: Int) {
        if (project.active?.isAudio == true) return
        pushUndo()
        val duration = roll.defaultDuration().coerceAtLeast(1)
        val note = SongNote(tick, duration, tone, lastLyric)
        score.notes.add(note)
        score.notes.sortBy { it.position }
        roll.score = score
        // 按对象身份找下标：同位置同音高的音符可能不止一个
        roll.selectNotes(listOfNotNull(score.notes.indexOfFirst { it === note }.takeIf { it >= 0 }))
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
    }

    override fun onEditBegin() {
        // 每次都重新拍：上一次只是点选没拖动时留下的快照不能带到下一次手势里
        pendingSnapshot = snapshotTracks()
    }

    override fun onNoteDoubleTap(index: Int) {
        val note = score.notes.getOrNull(index) ?: return
        editNote(index, note)
    }

    override fun onNotesErased(indices: List<Int>) {
        if (project.active?.isAudio == true) return
        pendingSnapshot?.let { snapshot ->
            // 一次按下-划过-抬手的连续擦除合并成一步
            undoStack.addLast(snapshot)
            if (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
            redoStack.clear()
            pendingSnapshot = null
        }
        indices.sortedDescending().forEach { if (it in score.notes.indices) score.notes.removeAt(it) }
        roll.selectNotes(emptyList())
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
    }

    override fun onSelectionChanged(count: Int) {
        updateStatus()
    }

    override fun onVolumeEdited(tick: Int, gain: Double) {
        if (project.active?.isAudio == true) return
        val step = (score.tpq / 16).coerceAtLeast(1)
        val bucket = (tick / step) * step
        score.volumeEdit.removeAll { it.position == bucket }
        score.volumeEdit.add(VolumePoint(bucket, gain))
        if (score.volumeEdit.size > 20000) {
            score.volumeEdit.sortBy { it.position }
            score.volumeEdit.removeAt(0)
        }
        score.volumeEdit.sortBy { it.position }
        roll.invalidate()
        scheduleAutosave()
    }

    override fun onNoteLongPress(index: Int) {
        val note = score.notes.getOrNull(index) ?: return
        editNote(index, note)
    }

    override fun onNoteSelected(index: Int) {
        val note = score.notes.getOrNull(index) ?: return
        if (note.lyric.isNotEmpty() && !note.isContinuation) lastLyric = note.lyric
        updateStatus()
    }

    /** 调音铅笔：同一格覆盖，最多 20000 个点。 */
    override fun onPitchEdited(tick: Int, semitone: Double) {
        if (project.active?.isAudio == true) return
        val step = (score.tpq / 16).coerceAtLeast(1)
        val bucket = (tick / step) * step
        score.pitchEdit.removeAll { it.position == bucket }
        score.pitchEdit.add(PitchPoint(bucket, semitone))
        if (score.pitchEdit.size > 20000) {
            score.pitchEdit.sortBy { it.position }
            score.pitchEdit.removeAt(0)
        }
        score.pitchEdit.sortBy { it.position }
        roll.invalidate()
        scheduleAutosave()
    }

    override fun onScoreChanged() {
        if (project.active?.isAudio == true) return
        commitPendingEdit()
        // 排序会打乱下标，先按对象身份记住选中了哪些，再按新下标选回去
        val picked = roll.selectedNoteIndices().mapNotNull { score.notes.getOrNull(it) }
        score.notes.sortBy { it.position }
        val indices = picked.mapNotNull { note ->
            score.notes.indexOfFirst { it === note }.takeIf { it >= 0 }
        }
        roll.selectNotes(indices)
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
    }

    /**
     * 自动拆音：选了音符就只拆它，没选就整轨扫一遍。
     * 倒序遍历，替换后后面的索引不会错位。
     */
    private fun autoSplit() {
        val active = project.active ?: return
        if (active.isAudio) {
            Toast.makeText(this, R.string.song_lyric_bad, Toast.LENGTH_SHORT).show()
            return
        }
        val notes = active.score.notes
        val selected = roll.selectedIndex.takeIf { it in notes.indices }
        val targets = if (selected != null) listOf(selected) else notes.indices.toList()
        if (targets.isNotEmpty()) pushUndo()
        var added = 0
        targets.sortedDescending().forEach { index ->
            val pieces = LyricSplit.explode(notes[index])
            if (pieces.size > 1) {
                notes.removeAt(index)
                notes.addAll(index, pieces)
                added += pieces.size - 1
            }
        }
        roll.selectedIndex = -1
        roll.invalidate()
        updateStatus()
        scheduleAutosave()
        Toast.makeText(
            this,
            if (added == 0) {
                getString(R.string.song_split_none)
            } else {
                getString(R.string.song_split_added, added)
            },
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun editNote(index: Int, note: SongNote) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val lyric = EditText(this).apply {
            setText(note.lyric)
            hint = getString(R.string.song_lyric_hint)
        }
        val tone = EditText(this).apply {
            setText(note.tone.toString())
            hint = getString(R.string.song_tone)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        container.addView(lyric)
        container.addView(tone)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.song_note_edit, note.tone))
            .setView(container)
            .setPositiveButton(R.string.song_save) { _, _ ->
                val text = lyric.text.toString().trim()
                // 一个音符可以写多音节（空格分隔，或整串假名按拍拆），逐音节校验
                val parts = LyricSplit.tokens(text)
                // 纯汉字歌词会被 ZH→JA 转成假名，所以也算可唱
                if (parts.any { !ZhJa.singablePart(it) }) {
                    Toast.makeText(this, R.string.song_lyric_bad, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val newTone = tone.text.toString().toIntOrNull()?.coerceIn(24, 108) ?: note.tone
                val pieces = LyricSplit.explode(note.copy(lyric = text, tone = newTone))
                if (parts.size > 1 && pieces.size <= 1) {
                    // 音符太短，n 个音节每个不足 1 tick：拆出来是 0 长度音符，引擎会拒唱
                    Toast.makeText(
                        this,
                        getString(R.string.song_split_too_short, parts.size),
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setPositiveButton
                }
                if (pieces.size <= 1) {
                    pushUndo()
                    score.notes[index] = pieces[0]
                    roll.selectedIndex = index
                } else {
                    pushUndo()
                    // 往后长出来的音占掉后面的位置，所以整段替换而不是只改一个
                    score.notes.removeAt(index)
                    score.notes.addAll(index, pieces)
                    roll.selectedIndex = index
                    Toast.makeText(
                        this,
                        getString(R.string.song_split_added, pieces.size - 1),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                if (text.isNotEmpty() && !pieces.last().isContinuation) lastLyric = pieces.last().lyric
                // 手打「+」也是延音：贴到前音末尾、音高跟随前音
                score.normalizeContinuations()
                roll.invalidate()
                updateStatus()
                scheduleAutosave()
            }
            .setNeutralButton(R.string.song_delete) { _, _ ->
                pushUndo()
                score.notes.removeAt(index)
                roll.selectedIndex = -1
                roll.invalidate()
                updateStatus()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------
    // 播放 / 导出
    // ------------------------------------------------------------------

    /**
     * 播放。[fromStart] 为 false 时**从钢琴帘当前的左侧开始**（0.23.1）——
     * 滚到哪就从哪唱，改一个尾音不用每次把前半首重新合成、重新等。
     */
    private fun playSong(fromStart: Boolean = false) {
        if (engine == null) return
        // 导出时不要开播：两拨合成同时压原生内存，正是上一版导出闪退的温床
        if (exporting) {
            Toast.makeText(this, R.string.song_exporting, Toast.LENGTH_SHORT).show()
            return
        }
        val hasSongTrack = project.tracks.any { !it.isAudio && it.score.notes.isNotEmpty() }
        if (!hasSongTrack) {
            Toast.makeText(this, R.string.song_empty, Toast.LENGTH_SHORT).show()
            return
        }
        applyTempo()
        val teacher = engine?.singingTeacherStyleId()
        if (teacher == null) {
            Toast.makeText(this, R.string.song_no_teacher, Toast.LENGTH_LONG).show()
            return
        }
        if (singers.isNotEmpty()) {
            val preferred = preferredSinger(singers) ?: singers.first()
            project.tracks.filter { !it.isAudio && it.singerStyleId <= 0 }
                .forEach { it.singerStyleId = preferred.styleId }
        }
        stopPlayback()
        roll.renderWaves = emptyList()
        // 循环开启时以「选中音符的区间」为准（没选就整首），起播点仍然是区间里的音头
        val loopRange = if (loopEnabled) selectionRange() ?: wholeRange() else null
        if (loopRange != null) {
            loopStart = loopRange.first
            loopEnd = loopRange.second
        }
        val startTick = when {
            loopRange != null -> project.playbackStartAt(loopStart)
            fromStart -> 0
            // 落在音符中间就退回音头：窗口切片只留完整音符，从音符中间切会把第一个字丢掉
            else -> project.playbackStartAt(roll.tickAtLeftEdge())
        }
        val endTick = if (loopRange != null) loopEnd else -1
        renderCache.resetStats()
        val token = ++renderToken
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        btnPlay.isEnabled = false
        btnPitch.isEnabled = false
        setPlayhead(startTick)
        status.text = if (startTick > 0) {
            getString(R.string.song_playing_from, timeLabel(startTick))
        } else {
            getString(R.string.song_synthesizing)
        }
        val snapshot = project
        val outDir = File(audioDir, "segments-${System.currentTimeMillis()}").apply { mkdirs() }

        worker.execute {
            val result = runCatching {
                SongRenderer.renderSegments(
                    engine = engine!!,
                    project = snapshot,
                    teacherStyleId = teacher,
                    windowFrames = SongRenderer.DEFAULT_MAX_FRAMES,
                    outDir = outDir,
                    isCancelled = { token != renderToken },
                    onPitch = { query, chunk ->
                        // 0.26.0：音高曲线 + 颤音 + 力度曲线一起作用到这一帧
                        SongRenderer.applyPitch(query, chunk.score.toEngineScore(), chunk)
                        SongRenderer.applyVolume(query, chunk.score.toEngineScore(), chunk)
                    },
                    cache = renderCache,
                    startTick = startTick,
                    endTick = endTick,
                    onSegment = { segment ->
                        // 峰值在渲染线程算好再回 UI，边播边把波形贴到卷帘底部
                        val peaks = SongRenderer.peaks(segment.file)
                        ui.post {
                            if (token == renderToken) {
                                roll.renderWaves = roll.renderWaves + PianoRollView.WaveChunk(
                                    segment.startTick,
                                    segment.endTick,
                                    peaks,
                                )
                                onSegmentReady(segment)
                            }
                        }
                    },
                )
            }
            ui.post {
                if (token != renderToken) return@post
                btnPlay.isEnabled = true
                btnPitch.isEnabled = project.active?.isAudio != true
                result.onSuccess { samples ->
                    LogStore.add("song", "segments rendered: $samples samples, cache hits=${renderCache.hits}")
                    if (renderCache.hits > 0 && player == null) {
                        status.text = getString(R.string.song_cache_hit, renderCache.hits)
                    }
                }.onFailure { error ->
                    LogStore.error("song", error)
                    status.text = getString(R.string.song_failed, error.message ?: "?")
                }
            }
        }
    }

    /** 一窗渲染完：登记；播放器空闲且正好轮到它就开播，否则等。 */
    private fun onSegmentReady(segment: SongRenderer.Segment) {
        readySegments[segment.index] = segment
        totalSegments = segment.total
        if (player == null && segment.index == playingIndex + 1) {
            playSegment(segment)
        } else {
            status.text = getString(R.string.song_segment_ready, readySegments.size, totalSegments)
        }
    }

    private fun playSegment(segment: SongRenderer.Segment) {
        progress.isIndeterminate = false
        progress.max = segment.total
        progress.progress = segment.index + 1
        runCatching {
            val mp = MediaPlayer()
            mp.setDataSource(segment.file.absolutePath)
            mp.prepare()
            mp.start()
            player = mp
            playingIndex = segment.index
            status.text = getString(R.string.song_playing_segment, segment.index + 1, segment.total)
            startPlayheadTicker(segment.startTick)
            mp.setOnCompletionListener {
                mp.release()
                player = null
                setPlayhead(segment.endTick)
                val next = segment.index + 1
                val ready = readySegments[next]
                if (ready != null) {
                    playSegment(ready)
                } else if (next >= totalSegments) {
                    // 循环：段文件都还在缓存里，直接从第一段重播，不再合成一遍
                    if (loopEnabled && readySegments[0] != null) {
                        replayLoop()
                    } else {
                        finishPlayback()
                    }
                } else {
                    status.setText(R.string.song_waiting_segment)
                }
            }
        }.onFailure { error ->
            LogStore.error("song", error)
            status.text = getString(R.string.song_failed, error.message ?: "?")
            finishPlayback()
        }
    }

    /** 循环重播：所有段都已渲染好，直接把播放头拉回第一段再来一遍。 */
    private fun replayLoop() {
        val first = readySegments[0] ?: return finishPlayback()
        player = null
        playingIndex = -1
        setPlayhead(first.startTick)
        playSegment(first)
    }

    private fun startPlayheadTicker(baseTick: Int) {
        playheadTicker?.let { ui.removeCallbacks(it) }
        val tickMs = (60.0 / project.tempo / project.tpq) * 1000.0
        val started = System.currentTimeMillis()
        val ticker = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - started
                setPlayhead(baseTick + (elapsed / tickMs).toInt())
                ui.postDelayed(this, 40)
            }
        }
        playheadTicker = ticker
        ui.post(ticker)
    }

    /**
     * 导出整首（0.27.0 重写）。
     *
     * 关键点：**不是**把每条轨整轨渲染完再混，而是按播放同一条窗口流水线
     * （`windows()` → 每窗渲染 → 每窗混音 → 直接进编码器）。这样：
     * - 单次原生合成的帧数被窗口卡住（512 帧），不会再出现「谱面很长的一段把注意力撑爆」；
     * - 内存只有一块 PCM，磁盘只有最终产物；
     * - 哪一窗失败只丢那一窗，导出不会整体失败。
     */
    private fun exportSong(uri: Uri, format: SongExporter.Format) {
        if (exporting) return
        val teacher = engine?.singingTeacherStyleId() ?: return
        val snapshot = project
        if (snapshot.audibleTracks().none { !it.isAudio }) {
            Toast.makeText(this, R.string.song_empty, Toast.LENGTH_SHORT).show()
            return
        }
        // 播放和导出共用引擎：同时跑会有两拨合成在抢原生内存
        if (player != null) stopPlayback()
        exporting = true
        val token = ++exportToken
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        progress.progress = 0
        btnPlay.isEnabled = false
        btnPitch.isEnabled = false
        status.setText(R.string.song_exporting)
        invalidateOptionsMenu()

        val stamp = System.currentTimeMillis()
        val target = File(audioDir, "export-$stamp.${format.extension}")
        val work = File(audioDir, "exportwork-$stamp")
        CrashLog.trace(
            this,
            "==== export ${format.name} begin tracks=${snapshot.tracks.size} " +
                "notes=${snapshot.tracks.sumOf { it.score.notes.size }}",
        )

        worker.execute {
            val result = runCatching {
                val report = SongExporter.export(
                    engine = engine!!,
                    project = snapshot,
                    teacherStyleId = teacher,
                    target = target,
                    format = format,
                    workDir = work,
                    cache = renderCache,
                    onPitch = { query, chunk ->
                        val engineScore = chunk.score.toEngineScore()
                        SongRenderer.applyPitch(query, engineScore, chunk)
                        SongRenderer.applyVolume(query, engineScore, chunk)
                    },
                    onProgress = { done, total -> reportProgress(done, total) },
                    isCancelled = { token != exportToken },
                    trace = { line -> CrashLog.trace(this@SongActivity, line) },
                )
                if (token != exportToken) throw SongExporter.CancelledException()
                contentResolver.openOutputStream(uri)?.use { out ->
                    target.inputStream().use { it.copyTo(out, 256 * 1024) }
                } ?: throw IllegalStateException("cannot open $uri")
                report
            }
            target.delete()
            work.deleteRecursively()
            LogStore.add("song", "export ${format.name} result=${result.isSuccess}")
            ui.post {
                if (token != exportToken && result.exceptionOrNull() is SongExporter.CancelledException) {
                    finishExport()
                    status.setText(R.string.song_export_cancelled)
                    return@post
                }
                finishExport()
                result.onSuccess { report ->
                    status.text = if (report.failedWindows > 0) {
                        getString(
                            R.string.song_exported_partial,
                            format.extension.uppercase(),
                            report.bytes / 1024,
                            report.failedWindows,
                        )
                    } else {
                        getString(R.string.song_exported_media, format.extension.uppercase(), report.bytes / 1024)
                    }
                }.onFailure { error ->
                    LogStore.error("song", error)
                    status.text = getString(R.string.song_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun finishExport() {
        exporting = false
        endProgress()
        btnPlay.isEnabled = true
        btnPitch.isEnabled = project.active?.isAudio != true
        invalidateOptionsMenu()
    }

    private fun cancelExport() {
        if (!exporting) return
        exportToken++
        status.setText(R.string.song_export_cancelling)
    }

    private fun reportProgress(done: Int, total: Int) {
        ui.post {
            progress.isIndeterminate = false
            progress.max = total
            progress.progress = done
            status.text = getString(R.string.song_export_progress, done, total)
        }
    }

    private fun endProgress() {
        progress.visibility = View.GONE
        progress.isIndeterminate = true
    }

    private fun finishPlayback() {
        playheadTicker?.let { ui.removeCallbacks(it) }
        playheadTicker = null
        player?.runCatching { stop(); release() }
        player = null
        playingIndex = -1
        setPlayhead(-1)
        progress.visibility = View.GONE
        progress.isIndeterminate = true
        btnPlay.isEnabled = true
        btnPitch.isEnabled = project.active?.isAudio != true
    }

    private fun stopPlayback() {
        renderToken++
        readySegments.clear()
        totalSegments = 0
        playingIndex = -1
        playheadTicker?.let { ui.removeCallbacks(it) }
        playheadTicker = null
        player?.runCatching { stop(); release() }
        player = null
        setPlayhead(-1)
        progress.visibility = View.GONE
        progress.isIndeterminate = true
        btnPlay.isEnabled = true
    }

    // ------------------------------------------------------------------
    // 导入 / 导出
    // ------------------------------------------------------------------

    private fun readText(uri: Uri, consume: (String) -> Unit) {
        progress.visibility = View.VISIBLE
        status.setText(R.string.song_reading)
        worker.execute {
            val result = runCatching {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw IllegalStateException("cannot open $uri")
            }
            ui.post {
                progress.visibility = View.GONE
                result.onSuccess(consume).onFailure { error ->
                    status.text = getString(R.string.song_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun importUst(uris: List<Uri>) {
        progress.visibility = View.VISIBLE
        status.setText(R.string.song_reading)
        worker.execute {
            val loaded = mutableListOf<Pair<String, UstFile.Result>>()
            val errors = mutableListOf<String>()
            var rests = 0
            uris.forEach { uri ->
                runCatching {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("cannot open $uri")
                    val label = displayName(uri).substringBeforeLast('.').ifBlank { "Track" }
                    label to UstFile.parse(UstFile.decode(bytes))
                }.onFailure { error ->
                    LogStore.error("song", error)
                    errors.add(error.message ?: "?")
                }.onSuccess { pair ->
                    loaded.add(pair)
                    rests += pair.second.skipped
                }
            }
            ui.post {
                progress.visibility = View.GONE
                if (loaded.isEmpty()) {
                    status.text = getString(R.string.song_failed, errors.firstOrNull() ?: "?")
                    return@post
                }
                // UST 的 Length 就是 480/拍的绝对 tick，所以 tpq 固定 480 直接搬位置
                val tempo = loaded.first().second.tempo
                val merged = SongProject(title = loaded.first().first, tempo = tempo, tpq = UST_TPQ)
                loaded.forEach { (label, result) ->
                    merged.addTrack(
                        SongTrack(
                            name = label,
                            score = SongScore(
                                tempo = tempo,
                                tpq = UST_TPQ,
                                notes = result.notes.toMutableList(),
                            ),
                        ),
                    )
                }
                replaceProject(merged)
                // UST 里也没有歌手信息：补默认演唱者，否则整首静音
                if (singers.isNotEmpty()) fillSingers(singers)
                status.text = getString(R.string.song_imported_ust, merged.tracks.size, rests)
            }
        }
    }

    /**
     * 统一入口的分派。[ProjectBinder] 已经按内容判过类型，这里只管交给对应实现。
     *
     * 说话工程不进唱歌页：`.vvproj` 的 `talk` 段是逐句文本，落到钢琴帘上就是一堆没有音高的音符。
     * 直接把它送去说话页，并把 URI 一起带过去（同一个 App，读权限还在）。
     */
    private fun dispatchAny(uri: Uri, raw: String) {
        val name = displayName(uri)
        val detected = ProjectBinder.detect(name, raw)
        LogStore.add("song", "open $name -> ${detected.kind} (${detected.detail})")
        when (detected.kind) {
            ProjectBinder.Kind.VVM -> importProject(raw)
            ProjectBinder.Kind.USTX -> importUstx(raw)
            ProjectBinder.Kind.UST -> importUst(listOf(uri))
            ProjectBinder.Kind.VVPROJ_SONG -> {
                if (detected.detail.contains("两种都有")) {
                    Toast.makeText(this, detected.detail, Toast.LENGTH_LONG).show()
                }
                importVvproj(raw)
            }
            ProjectBinder.Kind.VVPROJ_TALK -> {
                Toast.makeText(this, getString(R.string.song_talk_forward, name), Toast.LENGTH_LONG).show()
                startActivity(ChatActivity.intentForProject(this, uri))
            }
            ProjectBinder.Kind.UNKNOWN -> {
                Toast.makeText(this, getString(R.string.song_unrecognized, name), Toast.LENGTH_LONG).show()
                status.text = getString(R.string.song_unrecognized, name)
            }
        }
    }

    /** 记下「这份工程绑到了哪个文件」，并尽量拿到长期写权限，之后同步就不用再弹选择器。 */
    private fun bindLink(key: String, uri: Uri) {
        val name = displayName(uri)
        project.links[key] = ProjectLink(name, uri.toString())
        runCatching {
            contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.onFailure { LogStore.add("song", "no persistable grant for $key: ${it.message}") }
        scheduleAutosave()
        invalidateOptionsMenu()
    }

    /**
     * 一键写回绑定的文件。文件被删、或权限被系统收回时不要装作成功：
     * 清掉绑定并提示重新选路径，用户至少知道下一步该做什么。
     */
    private fun syncLink(key: String) {
        val link = project.links[key] ?: return
        val content = when (key) {
            "ustx" -> {
                warnLostExpression("USTX")
                UstxFile.build(project)
            }
            "vvproj" -> {
                warnLostExpression("VVPROJ")
                VvProjSong.buildProject(project)
            }
            else -> return
        }
        val uri = Uri.parse(link.uri)
        val writable = runCatching { contentResolver.openOutputStream(uri)?.close(); true }.getOrDefault(false)
        if (!writable) {
            project.links.remove(key)
            scheduleAutosave()
            invalidateOptionsMenu()
            Toast.makeText(this, getString(R.string.song_sync_lost, link.name), Toast.LENGTH_LONG).show()
            return
        }
        writeText(uri, content, key, linkKey = key)
    }

    /** 歌手列表就绪后再处理从别的页面带过来的工程，否则整整一轨没有歌手（导出就是静音）。 */
    private fun consumePendingImport() {
        val uri = pendingImport ?: return
        pendingImport = null
        readText(uri) { raw -> dispatchAny(uri, raw) }
    }

    /**
     * 载入 `.vvmproj`：本 App 的完整工程，**颤音与力度曲线都在这**，这也是自创这个格式的唯一理由
     * （`.ustx` / `.vvproj` 装不下它们，导出就只剩直音）。
     */
    private fun importProject(raw: String) {
        val result = runCatching { ProjectFile.parse(raw) }
        result.onSuccess { loaded ->
            if (loaded.project.tracks.isEmpty()) {
                status.setText(R.string.song_project_empty)
                return@onSuccess
            }
            replaceProject(loaded.project)
            // 工程里存了歌手：fillSingers 只会补「还没有歌手」的轨，不会把存好的换掉
            if (singers.isNotEmpty()) fillSingers(singers)
            status.text = getString(
                R.string.song_imported_project,
                loaded.project.tracks.size,
                loaded.notes,
                loaded.vibratoNotes,
                loaded.volumePoints,
            )
            if (loaded.skippedAudio > 0) {
                Toast.makeText(
                    this,
                    getString(R.string.song_project_audio_missing, loaded.skippedAudio),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }.onFailure { error ->
            LogStore.error("song", error)
            Toast.makeText(this, R.string.song_project_bad, Toast.LENGTH_LONG).show()
            status.text = getString(R.string.song_failed, error.message ?: "?")
        }
    }

    private fun versionText(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    /**
     * 导出 `.ustx` / `.vvproj` 前的提醒：这两种格式都没有「颤音 / 力度曲线」的容身之处，
     * 有表情的工程导出去会变回直音。要么一起存一份 `.vvmproj`，要么用户自己认了这个损失。
     */
    private fun warnLostExpression(kind: String) {
        val expression = project.tracks.any { !it.isAudio && (it.score.volumeEdit.isNotEmpty() || it.score.notes.any { n -> n.vibratoDepth != 0.0 }) }
        if (!expression) return
        Toast.makeText(this, getString(R.string.song_expression_not_saved, kind), Toast.LENGTH_LONG).show()
    }

    private fun displayName(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Track"

    private fun importUstx(raw: String) {
        val result = runCatching { UstxFile.parse(raw) }
        result.onSuccess {
            replaceProject(it.project)
            // .ustx 里没有歌手信息：导入后补一个默认演唱者，否则渲染时找不到歌手、整首静音
            if (singers.isNotEmpty()) fillSingers(singers)
            status.text = getString(R.string.song_imported_ustx, project.tracks.size, it.skipped)
        }.onFailure { error ->
            LogStore.error("song", error)
            status.text = getString(R.string.song_failed, error.message ?: "?")
        }
    }

    private fun importVvproj(raw: String) {
        val result = runCatching { VvProjSong.parse(raw) }
        result.onSuccess {
            replaceProject(it.project)
            if (singers.isNotEmpty()) fillSingers(singers)
            status.text = getString(R.string.song_imported_vvproj, project.tracks.size)
        }.onFailure { error ->
            LogStore.error("song", error)
            status.text = getString(R.string.vvproj_import_failed, error.message ?: "?")
        }
    }

    private fun replaceProject(next: SongProject) {
        stopPlayback()
        project = next
        if (project.tracks.isEmpty()) {
            project.addTrack(SongTrack(name = "Track 1", score = SongScore(tempo = project.tempo, tpq = project.tpq)))
        }
        project.activeIndex = project.activeIndex.coerceIn(0, project.tracks.size - 1)
        // 导入的 UST/USTX 里「+」是独立音符：贴到前音末尾、音高跟随前音，钢琴帘才不会错行
        project.tracks.forEach { it.score.normalizeContinuations() }
        refreshAll()
        scheduleAutosave()
    }

    /**
     * 写文本到 SAF。[linkKey] 非空时写成功就把「工程绑到这个文件」记下来（`.vvmproj` 里持久化），
     * 下次菜单直接给一项「同步到 xxx」，不用再挑一次路径。
     */
    private fun writeText(uri: Uri, content: String, kind: String, linkKey: String? = null) {
        progress.visibility = View.VISIBLE
        LogStore.add("song", "save $kind begin chars=${content.length} uri=$uri")
        worker.execute {
            val result = runCatching {
                contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("cannot open $uri")
            }
            LogStore.add("song", "save $kind end ok=${result.isSuccess}")
            ui.post {
                progress.visibility = View.GONE
                result.onSuccess {
                    status.text = getString(R.string.song_exported, project.tracks.size, kind)
                    if (linkKey != null) bindLink(linkKey, uri)
                }.onFailure { error ->
                    LogStore.error("song", error)
                    status.text = getString(R.string.song_failed, error.message ?: "?")
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 菜单
    // ------------------------------------------------------------------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, M_OPEN_ANY, 0, R.string.song_open_any)
        menu.add(0, M_IMPORT_USTX, 0, R.string.song_import_ustx)
        menu.add(0, M_IMPORT_PROJECT, 1, R.string.song_import_project)
        menu.add(0, M_IMPORT_UST, 2, R.string.song_import_ust)
        menu.add(0, M_IMPORT_VVPROJ, 2, R.string.song_import_vvproj)
        menu.add(0, M_EXPORT_USTX, 2, R.string.song_export_ustx)
        menu.add(0, M_EXPORT_VVPROJ, 3, R.string.song_export_vvproj)
        project.links["ustx"]?.let { menu.add(0, M_SYNC_USTX, 3, getString(R.string.song_sync_to, it.name)) }
        project.links["vvproj"]?.let { menu.add(0, M_SYNC_VVPROJ, 4, getString(R.string.song_sync_to, it.name)) }
        menu.add(0, M_EXPORT_PROJECT, 4, R.string.song_export_project)
        menu.add(0, M_EXPORT_WAV, 5, R.string.song_export_wav)
        menu.add(0, M_ADD_AUDIO, 5, R.string.song_add_audio)
        menu.add(0, M_DEMO, 6, R.string.song_demo)
        menu.add(0, M_CLEAR_PITCH, 7, R.string.song_pitch_clear)
        menu.add(0, M_CLEAR, 8, R.string.song_clear)
        menu.add(0, M_ZOOM_Y_IN, 9, R.string.song_zoom_y_in)
        menu.add(0, M_ZOOM_Y_OUT, 10, R.string.song_zoom_y_out)
        menu.add(0, M_ZOOM_Y_FIT, 11, R.string.song_zoom_y_fit)
        menu.add(0, M_CLEAR_CACHE, 12, R.string.song_cache_clear)
        menu.add(
            0,
            M_FOLLOW,
            13,
            if (roll.followPlayhead) R.string.song_follow_on else R.string.song_follow_off,
        )
        menu.add(0, M_PLAY_START, 14, R.string.song_play_from_start)
        menu.add(0, M_AUTO_SPLIT, 15, R.string.song_auto_split)
        menu.add(
            0,
            M_LANES,
            15,
            if (lanes.visibility == View.VISIBLE) R.string.song_lanes_hide else R.string.song_lanes_show,
        )
        menu.add(0, M_COPY, 16, R.string.song_copy)
        menu.add(0, M_PASTE, 17, R.string.song_paste)
        menu.add(0, M_DELETE_SELECTION, 18, R.string.song_delete_selection)
        menu.add(0, M_TRANSPOSE, 19, R.string.song_transpose)
        menu.add(0, M_VIBRATO, 20, R.string.song_vibrato)
        menu.add(0, M_PHONEME, 25, R.string.song_phoneme)
        menu.add(0, M_CLEAR_VOLUME, 21, R.string.song_volume_clear)
        menu.add(0, M_HOLD, 22, R.string.song_hold)
        menu.add(0, M_EXPORT_MP3, 23, R.string.song_export_mp3)
        menu.add(0, M_CANCEL_EXPORT, 24, R.string.song_cancel_export)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(M_CANCEL_EXPORT)?.isVisible = exporting
        menu.findItem(M_EXPORT_MP3)?.isEnabled = !exporting
        menu.findItem(M_EXPORT_WAV)?.isEnabled = !exporting
        // 选中的里头已经有延音时，这一项变成「取消延音」——同一个按钮双向用
        menu.findItem(M_HOLD)?.title = getString(
            if (selectedNotes().any { it.isContinuation }) R.string.song_hold_off else R.string.song_hold,
        )
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        M_OPEN_ANY -> { openAny.launch(ANY_MIME); true }
        M_SYNC_USTX -> { syncLink("ustx"); true }
        M_SYNC_VVPROJ -> { syncLink("vvproj"); true }
        M_IMPORT_PROJECT -> { openProject.launch(arrayOf("application/json", "application/octet-stream", "*/*")); true }
        M_EXPORT_PROJECT -> { saveProject.launch("song-" + stamp() + "." + ProjectFile.EXTENSION); true }
        M_IMPORT_USTX -> { openUstx.launch(arrayOf("*/*")); true }
        M_IMPORT_UST -> { openUst.launch(arrayOf("*/*")); true }
        M_IMPORT_VVPROJ -> { openVvproj.launch(arrayOf("application/json", "*/*")); true }
        M_EXPORT_USTX -> { saveUstx.launch("song-" + stamp() + ".ustx"); true }
        M_EXPORT_VVPROJ -> { saveVvproj.launch("song-" + stamp() + ".vvproj"); true }
        M_EXPORT_WAV -> { saveWav.launch("song-" + stamp() + ".wav"); true }
        M_EXPORT_MP3 -> { saveMp3.launch("song-" + stamp() + ".mp3"); true }
        M_CANCEL_EXPORT -> { cancelExport(); true }
        M_ADD_AUDIO -> { openAudio.launch(arrayOf("audio/*")); true }
        M_LANES -> { toggleLanes(); true }
        M_DEMO -> {
            replaceProject(SongProject.single(demoScore()))
            status.setText(R.string.song_demo_loaded)
            true
        }
        M_ZOOM_Y_IN -> {
            roll.zoomVertical(1.25f)
            true
        }
        M_ZOOM_Y_OUT -> {
            roll.zoomVertical(0.8f)
            true
        }
        M_ZOOM_Y_FIT -> {
            roll.fitNotesVertically()
            true
        }
        M_PLAY_START -> {
            playSong(fromStart = true)
            true
        }
        M_AUTO_SPLIT -> {
            autoSplit()
            true
        }
        M_COPY -> {
            copySelection()
            true
        }
        M_PASTE -> {
            pasteClipboard()
            true
        }
        M_DELETE_SELECTION -> {
            deleteSelection()
            true
        }
        M_TRANSPOSE -> {
            transposeSelection()
            true
        }
        M_VIBRATO -> {
            applyVibrato()
            true
        }
        M_PHONEME -> {
            applyPhonemeLength()
            true
        }
        M_HOLD -> {
            toggleContinuation()
            true
        }
        M_CLEAR_VOLUME -> {
            pushUndo()
            project.tracks.forEach { it.score.volumeEdit.clear() }
            roll.invalidate()
            status.setText(R.string.song_volume_cleared)
            scheduleAutosave()
            true
        }
        M_FOLLOW -> {
            val next = !roll.followPlayhead
            roll.followPlayhead = next
            UiPrefs.setRollFollow(this, next)
            invalidateOptionsMenu()
            status.setText(if (next) R.string.song_follow_on else R.string.song_follow_off)
            true
        }
        M_CLEAR_CACHE -> {
            renderCache.clear()
            status.text = getString(R.string.song_cache_cleared)
            true
        }
        M_CLEAR_PITCH -> {
            pushUndo()
            project.tracks.forEach { it.score.pitchEdit.clear() }
            roll.invalidate()
            status.setText(R.string.song_pitch_cleared)
            scheduleAutosave()
            true
        }
        M_CLEAR -> {
            replaceProject(SongProject(title = "Song", tempo = project.tempo, tpq = project.tpq).apply {
                addTrack(SongTrack(name = "Track 1", score = SongScore(tempo = this.tempo, tpq = this.tpq)))
            })
            roll.tool = PianoRollView.Tool.SELECT
            syncToolButtons()
            loopEnabled = false
            btnLoop.isChecked = false
            undoStack.clear()
            redoStack.clear()
            pendingSnapshot = null
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ------------------------------------------------------------------
    // 杂项
    // ------------------------------------------------------------------

    private fun applyTempo() {
        val value = tempoInput.text?.toString()?.toDoubleOrNull() ?: return
        if (value in 20.0..400.0) {
            project.tempo = value
            project.syncTempo()
            scheduleAutosave()
        }
    }

    private fun updateStatus() {
        val track = project.active
        if (track == null) {
            status.text = getString(R.string.song_state, 0, "0:00.0")
            return
        }
        if (track.isAudio) {
            status.text = getString(R.string.song_audio_state, track.audioSeconds)
        } else if (roll.selectedCount > 0) {
            status.text = getString(R.string.song_selected_state, score.notes.size, roll.selectedCount)
        } else {
            status.text = getString(
                R.string.song_state,
                score.notes.size,
                fmtTick(score.endTick, track),
            )
        }
    }

    private fun fmtTick(tick: Int, track: SongTrack): String {
        val total = track.score.secondsOf(tick)
        return String.format(Locale.US, "%d:%04.1f", (total / 60).toInt(), total % 60)
    }

    private fun demoScore(): SongScore {
        val quarter = 480
        val score = SongScore(tempo = project.tempo, tpq = quarter, title = "DO-RE-MI")
        val tones = listOf(60 to "ど", 62 to "れ", 64 to "み", 65 to "ふぁ", 67 to "そ", 69 to "ら")
        tones.forEachIndexed { index, (tone, lyric) ->
            score.notes.add(SongNote(index * quarter, quarter, tone, lyric))
        }
        return score
    }

    /** tick → "1:23.4"，「从 X 开始播放」用。 */
    private fun timeLabel(tick: Int): String {
        val seconds = tick * 60.0 / project.tempo.coerceAtLeast(1.0) / project.tpq.coerceAtLeast(1)
        val minutes = (seconds / 60).toInt()
        return String.format(Locale.US, "%d:%04.1f", minutes, seconds - minutes * 60)
    }

    private fun fmtTempo(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.2f", value)

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        stopPlayback()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        /** 内置的歌唱模型文件名（assets/models 里那份，也是官方 s0.vvm）。 */
        private const val SING_MODEL = "s0.vvm"

        /** 别的页面（说话页）把工程 URI 交过来时用的 key。 */
        const val EXTRA_IMPORT_URI = "com.styisme.voicevoxport.extra.SONG_IMPORT_URI"

        fun intentForProject(context: android.content.Context, uri: Uri): android.content.Intent =
            android.content.Intent(context, SongActivity::class.java).putExtra(EXTRA_IMPORT_URI, uri)

        private val ANY_MIME = arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")
        private const val M_OPEN_ANY = 9329
        private const val M_SYNC_USTX = 9330
        private const val M_SYNC_VVPROJ = 9331
        private const val M_IMPORT_PROJECT = 9327
        private const val M_EXPORT_PROJECT = 9328
        private const val M_IMPORT_USTX = 9301
        private const val M_IMPORT_UST = 9314
        private const val M_IMPORT_VVPROJ = 9302
        private const val M_EXPORT_USTX = 9303
        private const val M_EXPORT_VVPROJ = 9304
        private const val M_EXPORT_WAV = 9305
        private const val M_EXPORT_MP3 = 9324
        private const val M_CANCEL_EXPORT = 9325
        private const val M_DEMO = 9306
        private const val M_CLEAR = 9307
        private const val M_CLEAR_PITCH = 9308
        private const val M_ADD_AUDIO = 9309
        private const val M_LANES = 9328
        private const val M_ZOOM_Y_IN = 9310
        private const val M_ZOOM_Y_OUT = 9311
        private const val M_ZOOM_Y_FIT = 9312
        private const val M_CLEAR_CACHE = 9313
        private const val M_FOLLOW = 9315
        private const val M_PLAY_START = 9316
        private const val M_AUTO_SPLIT = 9317
        private const val M_COPY = 9318
        private const val M_PASTE = 9319
        private const val M_DELETE_SELECTION = 9320
        private const val M_TRANSPOSE = 9321
        private const val M_VIBRATO = 9322
        private const val M_PHONEME = 9327
        private const val M_CLEAR_VOLUME = 9323
        private const val M_HOLD = 9326

        /** 撤销栈上限：一首 900 音符的轨，一份快照约 60KB，60 步 ≈ 4MB，可控。 */
        private const val UNDO_LIMIT = 60

        /** UST 的 Length 是 480/拍，导入时固定用这个分辨率，音符位置才能原样搬。 */
        private const val UST_TPQ = 480

        fun intent(context: android.content.Context) = Intent(context, SongActivity::class.java)
    }
}
