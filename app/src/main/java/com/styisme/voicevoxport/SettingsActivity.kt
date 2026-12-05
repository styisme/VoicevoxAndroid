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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.styisme.voicevoxport.databinding.ActivitySettingsBinding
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
    }

    override fun onResume() {
        super.onResume()
        refreshApiStatus()
        // 声库数量会随着下载变化，语言也可能刚被改过，刷新一下入口文案
        binding.btnLanguage.text = getString(
            R.string.settings_language_value,
            languageName(LocaleUtil.current()),
        )
    }

    // ------------------------------------------------------------------
    // 本地 API
    // ------------------------------------------------------------------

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