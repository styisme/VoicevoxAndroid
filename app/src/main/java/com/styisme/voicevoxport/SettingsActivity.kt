package com.styisme.voicevoxport

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.styisme.voicevoxport.databinding.ActivitySettingsBinding
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 设置页（0.10.0 从原「合成设置」页拆出来）。
 *
 * 拆的原因：原页面把「单句合成」和「本地 API / 声库 / 语言」挤在一张长列表里，
 * 两件事的更新时机完全不同——合成页只关心引擎是否就绪，设置页才关心端口、令牌、连接数。
 * 拆开后：合成页（`MainActivity`）只有文本框和按钮，这里只有配置项和日志。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "settings-worker") }
    private val ui = Handler(Looper.getMainLooper())

    private var logObserver: (() -> Unit)? = null
    private var apiTicker: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        GuideTour.startIfRequested(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        // 「管理声库」「界面语言」「单句合成」三个入口：本页只负责跳转，不内嵌它们的界面
        binding.btnVoicebanks.setOnClickListener {
            startActivity(Intent(this, VoicebankActivity::class.java))
        }
        binding.btnSong.setOnClickListener {
            startActivity(Intent(this, SongActivity::class.java))
        }
        binding.btnLanguage.setOnClickListener { showLanguageMenu() }
        binding.btnTts.setOnClickListener {
            startActivity(Intent(this, TtsSettingsActivity::class.java))
        }
        binding.btnLicense.setOnClickListener {
            startActivity(Intent(this, LicenseActivity::class.java))
        }
        binding.btnSynth.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        binding.btnUserDict.setOnClickListener {
            startActivity(Intent(this, UserDictActivity::class.java))
        }
        // 0.41.0：唯一的常驻导览入口。不再跳文字目录，直接铺遮罩在真实页面上一步步点
        binding.btnGuide.setOnClickListener { GuideTour.startTour(this) }

        // 0.35.0：重新运行初次设置。只回退「初次设置做没做完」，声库选择与工程都不动
        binding.btnOobeReset.setOnClickListener { confirmResetOobe() }

        logObserver = LogStore.observe { ui.post { binding.log.text = LogStore.snapshot() } }
        binding.log.text = LogStore.snapshot()
        // 闪退排查入口：崩溃日志（如果有）+ 本次会话日志，一起以文本分享出去
        binding.btnDiag.setOnClickListener { shareDiagnostics() }
        binding.btnDiagCopy.setOnClickListener {
            val report = runCatching { CrashLog.report(this) }.getOrElse { error ->
                LogStore.error("app", error)
                return@setOnClickListener
            }
            copyDiagnostics(report, getString(R.string.diag_copied))
        }

        setupApi()
        setupAppearance()
        setupZhToJa()
        setupUpdate()
        setupAcceleration()
        setupCache()
        setupTransfer()
    }

    override fun onResume() {
        super.onResume()
        refreshApiStatus()
        refreshAccelStatus()
        refreshCacheStatus()
        // 声库数量会随着下载变化，语言也可能刚被改过，刷新一下入口文案
        binding.btnLanguage.text = getString(
            R.string.settings_language_value,
            languageName(LocaleUtil.current()),
        )
    }

    /**
     * 「重新运行初次设置」要确认一次。
     *
     * 它不是「恢复出厂」——语言、加速方式、API 端口、已下载的声库全都不动，
     * 只是把「初次设置做完了」这条标记抹掉，让那五页重新出现。
     * 之所以还要确认，是因为点下去会立刻离开本页、走到欢迎页去。
     */
    private fun confirmResetOobe() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_oobe_title)
            .setMessage(R.string.settings_oobe_confirm)
            .setPositiveButton(R.string.settings_oobe_yes) { _, _ ->
                UiPrefs.resetOobe(this)
                startActivity(
                    Intent(this, OobeActivity::class.java).putExtra(Oobe.EXTRA_STEP, 0)
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------
    // 导入 / 导出设置（0.40.0）
    // ------------------------------------------------------------------

    private val importSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: android.net.Uri? -> if (uri != null) readSettings(uri) }

    private val exportSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: android.net.Uri? -> if (uri != null) writeSettings(uri) }

    /**
     * 四个按钮对应两种介质 × 两个方向。错误一律落在卡里的状态行，不弹对话框——
     * 导入失败多半是选错了文件，换一个再试就行，不该逼用户先点掉一个窗。
     */
    private fun setupTransfer() {
        binding.btnTransferImportFile.setOnClickListener {
            launchPicker { importSettingsLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
        }
        binding.btnTransferImportClip.setOnClickListener {
            val text = SettingsTransferFiles.clipboardText(this)
            if (text.isNullOrBlank()) {
                transferStatus(getString(R.string.transfer_empty_clip))
            } else {
                applyImported(text)
            }
        }
        binding.btnTransferExportFile.setOnClickListener {
            launchPicker { exportSettingsLauncher.launch(SettingsTransfer.FILE_NAME) }
        }
        binding.btnTransferExportClip.setOnClickListener {
            val text = SettingsTransfer.encode(SettingsTransfer.capture(this), UpdateService.currentVersion(this))
            SettingsTransferFiles.copyToClipboard(this, text)
            transferStatus(getString(R.string.transfer_exported_clip))
        }
    }

    private fun launchPicker(block: () -> Unit) {
        runCatching(block).onFailure {
            LogStore.error("settings-transfer", it)
            transferStatus(getString(R.string.transfer_no_picker))
        }
    }

    private fun transferStatus(text: String) {
        binding.transferStatus.visibility = View.VISIBLE
        binding.transferStatus.text = text
    }

    private fun readSettings(uri: android.net.Uri) {
        val text = SettingsTransferFiles.readText(this, uri)
        if (text.isNullOrBlank()) {
            transferStatus(getString(R.string.transfer_bad_file))
            return
        }
        applyImported(text)
    }

    private fun writeSettings(uri: android.net.Uri) {
        val text = SettingsTransfer.encode(SettingsTransfer.capture(this), UpdateService.currentVersion(this))
        val ok = SettingsTransferFiles.writeText(this, uri, text)
        transferStatus(
            if (ok) getString(R.string.transfer_exported_file, uri.lastPathSegment ?: SettingsTransfer.FILE_NAME)
            else getString(R.string.transfer_bad_write),
        )
    }

    /**
     * 导入成功后重建一次本页：语言、深浅色、加速档、各开关全部要按新值显示。
     *
     * 不逐项手动刷新是有理由的：这几项里有两项会引发 Activity 重建（语言、夜间模式），
     * 与其分别判断「哪一个变了」，不如统一重建一次，页面状态一定是对的。
     */
    private fun applyImported(text: String) {
        when (val decoded = SettingsTransfer.decode(text)) {
            is SettingsTransfer.Decoded.Ok -> {
                SettingsTransfer.apply(this, decoded.snapshot)
                LogStore.add("settings", "import settings (settings page): ${text.length} chars")
                Toast.makeText(this, getString(R.string.transfer_imported), Toast.LENGTH_SHORT).show()
                AppearancePrefs.applyTheme(this)
                recreate()
            }
            is SettingsTransfer.Decoded.Failed -> transferStatus(
                getString(
                    R.string.transfer_failed,
                    getString(SettingsTransfer.messageOf(decoded.code)),
                )
            )
        }
    }

    // ------------------------------------------------------------------
    // 合成加速（0.22.0）
    // ------------------------------------------------------------------

    /** 切换回调里改勾选会再次触发监听，用这个标志挡掉，避免「回退 CPU」时又去重建一遍。 */
    private var suppressAccelCallback = false
    private var accelBusy = false

    private fun setupAcceleration() {
        // 引擎可能在上次会话里已经把 GPU 试崩并回退了：此时偏好仍是 GPU，进页面就顺手纠正，
        // 不然勾选显示 GPU、状态写着 CPU，用户会以为开关坏了。
        val requested = EnginePrefs.acceleration(this)
        val engine = VoicevoxRuntime.peek()
        val effective = if (
            engine != null &&
            requested == Acceleration.GPU &&
            engine.activeAcceleration == Acceleration.CPU &&
            engine.gpuFallbackReason != null
        ) {
            EnginePrefs.setAcceleration(this, Acceleration.CPU)
            Acceleration.CPU
        } else {
            requested
        }

        suppressAccelCallback = true
        if (effective == Acceleration.GPU) {
            binding.accelGpu.isChecked = true
        } else {
            binding.accelCpu.isChecked = true
        }
        suppressAccelCallback = false
        refreshAccelStatus()

        binding.accelGroup.setOnCheckedChangeListener { _, checkedId ->
            if (suppressAccelCallback) return@setOnCheckedChangeListener
            val mode = if (checkedId == R.id.accelGpu) Acceleration.GPU else Acceleration.CPU
            switchAcceleration(mode)
        }
    }

    /**
     * 状态文案要如实反映**实际**后端：请求 GPU 但 native 层不支持时，
     * 引擎已经回退到 CPU，这里必须显示 CPU 和回退原因，而不是继续显示用户选的那个。
     */
    private fun refreshAccelStatus() {
        val engine = VoicevoxRuntime.peek()
        val actual = engine?.activeAcceleration
        binding.accelStatus.text = when {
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
        binding.accelCpu.isEnabled = false
        binding.accelGpu.isEnabled = false
        binding.accelStatus.text = getString(R.string.accel_switching)

        // 重建会话 + 重新装所有 .vvm 是重活，必须离开主线程
        worker.execute {
            val started = System.currentTimeMillis()
            val result = runCatching { VoicevoxRuntime.switchAcceleration(applicationContext, mode) }
            val actual = result.getOrNull()
            val error = result.exceptionOrNull()
            LogStore.add(
                "engine",
                "accel switch -> ${actual?.label ?: "failed"} (${System.currentTimeMillis() - started}ms)" +
                    (error?.let { " ${it.javaClass.simpleName}: ${it.message}" } ?: ""),
            )
            ui.post {
                accelBusy = false
                binding.accelCpu.isEnabled = true
                binding.accelGpu.isEnabled = true
                if (actual == null) {
                    // 连 CPU 都建不起来：把偏好退回 CPU，让下一次启动走已知可用的路径
                    EnginePrefs.setAcceleration(this, Acceleration.CPU)
                    suppressAccelCallback = true
                    binding.accelCpu.isChecked = true
                    suppressAccelCallback = false
                    LogStore.error("engine", error ?: IllegalStateException("acceleration switch failed"))
                } else if (actual != mode) {
                    // 要 GPU 但设备没有：偏好落回 CPU，勾选同步，界面与实际一致
                    EnginePrefs.setAcceleration(this, Acceleration.CPU)
                    suppressAccelCallback = true
                    binding.accelCpu.isChecked = true
                    suppressAccelCallback = false
                }
                refreshAccelStatus()
                refreshCacheStatus()
            }
        }
    }

    // ------------------------------------------------------------------
    // 句子缓存（0.22.0）
    // ------------------------------------------------------------------

    private fun setupCache() {
        refreshCacheStatus()
        binding.btnCacheClear.setOnClickListener {
            binding.btnCacheClear.isEnabled = false
            worker.execute {
                val cache = RenderCache.sentences(applicationContext)
                val freed = runCatching { cache.sizeBytes() }.getOrDefault(0L)
                runCatching { cache.clear() }
                ui.post {
                    binding.btnCacheClear.isEnabled = true
                    refreshCacheStatus()
                    Toast.makeText(
                        this,
                        getString(R.string.cache_cleared, formatSize(freed)),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun refreshCacheStatus() {
        val size = runCatching { RenderCache.sentences(this).sizeBytes() }.getOrDefault(0L)
        binding.cacheStatus.text = getString(R.string.cache_status, formatSize(size))
    }

    /** 手写而不是用 Formatter：同一个页面里缓存体积跨 KB/MB，统一的十进制小数更直观。 */
    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    // ------------------------------------------------------------------
    // 外观与语言（0.38.0）
    // ------------------------------------------------------------------

    /**
     * 深浅色默认跟随系统，动态取色默认关（见 [AppearancePrefs]）。
     *
     * 两处都「改了就重建」：夜间模式由 AppCompat 重建，动态取色要自己 `recreate()`——
     * 主题覆盖只在该 Activity 创建时套一次，不重建就只能等下次冷启动才看见。
     * 重建后 onCreate 会重新读偏好，勾选状态因此总是对的。
     */
    private fun setupAppearance() {
        binding.themeGroup.check(
            when (AppearancePrefs.themeMode(this)) {
                AppearancePrefs.MODE_LIGHT -> R.id.themeLight
                AppearancePrefs.MODE_DARK -> R.id.themeDark
                else -> R.id.themeAuto
            }
        )
        binding.themeGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.themeLight -> AppearancePrefs.MODE_LIGHT
                R.id.themeDark -> AppearancePrefs.MODE_DARK
                else -> AppearancePrefs.MODE_AUTO
            }
            if (mode != AppearancePrefs.themeMode(this)) {
                AppearancePrefs.setThemeMode(this, mode)
                LogStore.add("ui", "theme_mode=$mode")
                AppearancePrefs.applyTheme(this)
            }
        }

        val supported = AppearancePrefs.dynamicSupported()
        binding.swDynamic.isChecked = AppearancePrefs.dynamicColor(this)
        binding.swDynamic.isEnabled = supported
        if (!supported) {
            // 灰开关 + 一句说明。低版本上点它不会有任何变化，那比置灰更让人困惑
            binding.dynamicHint.text = getString(R.string.settings_dynamic_unsupported)
        }
        binding.swDynamic.setOnCheckedChangeListener { _, checked ->
            if (checked == AppearancePrefs.dynamicColor(this)) return@setOnCheckedChangeListener
            AppearancePrefs.setDynamicColor(this, checked)
            LogStore.add("ui", "dynamic_color=$checked")
            binding.root.post { recreate() }
        }
    }

    // ------------------------------------------------------------------
    // 本地 API
    // ------------------------------------------------------------------

    /**
     * 0.36.0：中文按普通话近似读（ZH→JA）。
     *
     * 开关即时生效，不用重启：下一次合成时才读词表，正在播的音频不受影响。
     */
    private fun setupZhToJa() {
        binding.swZhToJa.isChecked = UiPrefs.zhToJa(this)
        binding.swZhToJa.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setZhToJa(this, checked)
            LogStore.add("settings", "zh_to_ja=$checked")
            bindZhToneEnabled()
        }
        setupZhTone()
    }

    /**
     * 0.42.0：中文语调。开关和强度都即时写偏好，下一次合成按新参数走（缓存键里带了强度，
     * 不会读到旧音频）。总开关关着时整组置灰——没有 ZH→JA 就没有声调可言。
     */
    private fun setupZhTone() {
        binding.sliderZhTone.value = UiPrefs.zhToneStrength(this).toFloat()
        binding.sliderZhTone.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                UiPrefs.setZhToneStrength(this, value.toDouble())
                LogStore.add("settings", "zh_tone_strength=$value")
                showZhToneValue()
            }
        }
        binding.swZhTone.isChecked = UiPrefs.zhTone(this)
        binding.swZhTone.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setZhTone(this, checked)
            LogStore.add("settings", "zh_tone=$checked")
            bindZhToneEnabled()
        }
        showZhToneValue()
        bindZhToneEnabled()
    }

    private fun showZhToneValue() {
        val value = UiPrefs.zhToneStrength(this)
        binding.zhToneValue.text = getString(
            R.string.settings_zh_tone_value,
            String.format(java.util.Locale.US, "%.2f", value),
        )
    }

    private fun bindZhToneEnabled() {
        val enabled = UiPrefs.zhToJa(this)
        binding.swZhTone.isEnabled = enabled
        binding.sliderZhTone.isEnabled = enabled && UiPrefs.zhTone(this)
        binding.zhToneValue.alpha = if (binding.sliderZhTone.isEnabled) 1f else 0.5f
    }

    /**
     * 0.37.0：应用更新。自动检查只写偏好；「立即检查」在后台线程打两个接口，
     * 有新版本就弹出来让用户选下载源。
     */
    private fun setupUpdate() {
        binding.updateCurrentVersion.text =
            getString(R.string.update_current, UpdateService.currentVersion(this))
        binding.swAutoUpdate.isChecked = UiPrefs.autoUpdateCheck(this)
        binding.swAutoUpdate.setOnCheckedChangeListener { _, checked ->
            UiPrefs.setAutoUpdateCheck(this, checked)
        }
        binding.btnCheckUpdate.setOnClickListener {
            binding.btnCheckUpdate.isEnabled = false
            binding.updateStatus.visibility = android.view.View.VISIBLE
            UpdateFlow.checkManually(
                this,
                onStatus = { text ->
                    binding.updateStatus.text = text
                    binding.updateStatus.visibility =
                        if (text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                },
                onDone = { binding.btnCheckUpdate.isEnabled = true },
            )
        }
    }

    private fun setupApi() {
        binding.swApi.isChecked = ApiPrefs.enabled(this)
        binding.apiPort.setText(ApiPrefs.port(this).toString())
        binding.apiToken.setText(ApiPrefs.token(this))

        binding.swApi.setOnCheckedChangeListener { _, checked ->
            val port = binding.apiPort.text?.toString()?.toIntOrNull() ?: LocalApiServer.DEFAULT_PORT
            val token = binding.apiToken.text?.toString().orEmpty().trim()
            ApiPrefs.save(this, checked, port, token)
            if (checked) {
                requestNotificationPermissionIfNeeded()
                EngineApiService.start(this, port, token)
            } else {
                EngineApiService.stop(this)
            }
            // 服务是异步启动的，等一拍再读状态
            ui.postDelayed({ refreshApiStatus() }, 400)
        }

        binding.btnApiCopy.setOnClickListener {
            val address = "127.0.0.1:${binding.apiPort.text?.toString()?.toIntOrNull() ?: LocalApiServer.DEFAULT_PORT}"
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("VOICEVOX API", address))
            Toast.makeText(this, getString(R.string.api_copied, address), Toast.LENGTH_SHORT).show()
        }
        binding.btnOpenUtau.setOnClickListener { openUtauTts() }
        binding.btnApiSelfTest.setOnClickListener { runSelfTest() }

        // 每秒刷一次状态：请求数、连接数、端口、是否在跑
        val ticker = object : Runnable {
            override fun run() {
                refreshApiStatus()
                ui.postDelayed(this, 1000)
            }
        }
        apiTicker = ticker
        ui.post(ticker)

        if (ApiPrefs.enabled(this)) EngineApiService.start(this, ApiPrefs.port(this), ApiPrefs.token(this))
    }

    /**
     * 本地 API 自检：以普通 HTTP 客户端的身份连一次自己的端口。
     *
     * 意义：当 UtauTTS 那边显示「0 个声库」时，先分清是
     *   ①我们的服务没起来 / 端口不对 / 回环不通 → 自检会失败；
     *   ②我们的服务好、但对端根本没连过来（连接数一直是 0）→ 自检通过而连接数不动，
     *     问题就落在对端（明文策略、baseUrl、缓存记录等）。
     */
    private fun runSelfTest() {
        val port = LocalApiServer.boundPort.takeIf { it > 0 }
            ?: (binding.apiPort.text?.toString()?.toIntOrNull() ?: LocalApiServer.DEFAULT_PORT)
        val token = ApiPrefs.token(this)
        binding.apiSelfTest.visibility = View.VISIBLE
        binding.apiSelfTest.text = getString(R.string.api_self_testing)
        worker.execute {
            val started = System.currentTimeMillis()
            val report = try {
                val health = httpGet("http://127.0.0.1:$port/v1/health", token)
                val banks = httpGet("http://127.0.0.1:$port/v1/voicebanks", token)
                val count = org.json.JSONObject(banks.second)
                    .optJSONObject("result")
                    ?.optJSONArray("voicebanks")
                    ?.length() ?: -1
                val elapsed = (System.currentTimeMillis() - started).toInt()
                if (health.first != 200) {
                    getString(R.string.api_self_test_failed, "health HTTP ${health.first}")
                } else if (count <= 0) {
                    getString(R.string.api_self_test_empty)
                } else {
                    getString(R.string.api_self_test_ok, health.first, count, elapsed)
                }
            } catch (error: Throwable) {
                LogStore.error("api", error)
                getString(R.string.api_self_test_failed, error.message ?: error.javaClass.simpleName)
            }
            LogStore.add("api", "self test: $report")
            ui.post {
                binding.apiSelfTest.visibility = View.VISIBLE
                binding.apiSelfTest.text = report
            }
        }
    }

    /** 极简 GET，只为自检：读状态码与响应体文本。 */
    private fun httpGet(url: String, token: String): Pair<Int, String> {
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection)
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 5000
            connection.readTimeout = 20000
            connection.setRequestProperty("Accept", "application/json")
            if (token.isNotEmpty()) connection.setRequestProperty("X-UtauTTS-Token", token)
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            code to text
        } finally {
            connection.disconnect()
        }
    }

    private fun refreshApiStatus() {
        binding.apiStatus.text = when {
            LocalApiServer.running -> getString(
                R.string.api_status_on,
                "127.0.0.1:${LocalApiServer.boundPort}",
                VoicevoxRuntime.peek()?.styles?.size ?: 0,
                LocalApiServer.requestCount.toInt(),
                LocalApiServer.connectionCount.toInt(),
            )
            binding.swApi.isChecked && LocalApiServer.lastError.isNotEmpty() ->
                getString(R.string.api_status_error, LocalApiServer.lastError)
            else -> getString(R.string.api_status_off)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun openUtauTts() {
        val intent = packageManager.getLaunchIntentForPackage(UTAUTTS_PACKAGE)
        if (intent == null) {
            Toast.makeText(this, R.string.utautts_not_installed, Toast.LENGTH_LONG).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.onFailure { LogStore.error("ui", it) }
    }

    // ------------------------------------------------------------------
    // 界面语言
    // ------------------------------------------------------------------

    private fun languageName(tag: String): String = when (tag) {
        LocaleUtil.JA -> getString(R.string.lang_ja)
        LocaleUtil.ZH -> getString(R.string.lang_zh)
        LocaleUtil.ZH_TW -> getString(R.string.lang_zh_tw)
        LocaleUtil.KO -> getString(R.string.lang_ko)
        LocaleUtil.EN -> getString(R.string.lang_en)
        else -> getString(R.string.lang_system)
    }

    private fun showLanguageMenu() {
        val menu = PopupMenu(this, binding.btnLanguage)
        val items = listOf(
            LocaleUtil.AUTO to getString(R.string.lang_system),
            LocaleUtil.JA to getString(R.string.lang_ja),
            LocaleUtil.ZH to getString(R.string.lang_zh),
            LocaleUtil.EN to getString(R.string.lang_en),
        )
        val current = LocaleUtil.current()
        items.forEachIndexed { index, (tag, label) ->
            menu.menu.add(0, index, index, if (tag == current) "✓ $label" else label)
        }
        menu.setOnMenuItemClickListener { item ->
            val tag = items[item.itemId].first
            if (tag != LocaleUtil.current()) {
                LogStore.add("locale", "switch to '${tag.ifEmpty { "auto" }}'")
                LocaleUtil.apply(tag)
            }
            true
        }
        menu.show()
    }

    override fun onDestroy() {
        apiTicker?.let { ui.removeCallbacks(it) }
        apiTicker = null
        logObserver?.invoke()
        logObserver = null
        worker.shutdownNow()
        super.onDestroy()
    }

    private companion object {
        const val UTAUTTS_PACKAGE = "org.utautts.mobile"
        const val REQUEST_NOTIFICATIONS = 41
    }

    /**
     * 把「上一次崩溃的落盘日志 + 本次会话日志 + 机型信息」打成一段文本分享。
     * 用 ACTION_SEND 而不是写文件：用户不需要找路径，直接发到任意聊天窗口即可。
     */
    private fun shareDiagnostics() {
        val report = runCatching { CrashLog.report(this) }
            .getOrElse { error ->
                LogStore.error("app", error)
                return
            }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.settings_diag_share))
            putExtra(Intent.EXTRA_TEXT, report)
        }
        // 模拟器 / 精简系统里可能一个能收 text/plain 的 App 都没有，
        // 那样只会弹「没有应用可执行此操作」，日志就永远传不出去。退化到剪贴板。
        val launched = runCatching {
            startActivity(Intent.createChooser(intent, getString(R.string.settings_diag_share)))
        }.isSuccess
        if (!launched) copyDiagnostics(report, getString(R.string.diag_share_unavailable))
    }

    /** 复制到剪贴板：模拟器 / 无分享目标时唯一能把日志带出来的办法。 */
    private fun copyDiagnostics(report: String, toast: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            Toast.makeText(this, R.string.diag_share_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.settings_diag_copy), report))
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()
    }

}