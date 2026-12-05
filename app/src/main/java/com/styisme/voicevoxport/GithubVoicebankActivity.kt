package com.styisme.voicevoxport

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import java.io.File
import java.util.concurrent.Executors

/**
 * 从 GitHub 官方仓库（`VOICEVOX/voicevox_vvm`）选版本、下载、安装声库（0.13.0）。
 *
 * 与「声库」页的区别：那边是编译期写死的 0.17.1 目录（体积小、离线可列全）；
 * 这边是运行时读官方发布物，能装新版本、能装目录表里没有的包。
 * 下载走 `VoicebankStore.downloadAsset()`（断点续传 + sha256 + 热加载）。
 */
class GithubVoicebankActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var tagInput: MaterialAutoCompleteTextView
    private lateinit var status: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var container: LinearLayout

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "gh-vb") }
    private val ui = Handler(Looper.getMainLooper())

    private var releases: List<VoicebankSource.Release> = emptyList()
    private var assets: List<VoicebankSource.Asset> = emptyList()
    private var currentTag: String = ""
    /** 正在下载的资产名，避免同一文件并发下两次。 */
    private val busy = HashSet<String>()
    private val rows = HashMap<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_github_voicebank)

        toolbar = findViewById(R.id.toolbar)
        tagInput = findViewById(R.id.tagInput)
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        container = findViewById(R.id.container)

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        tagInput.setOnItemClickListener { _, _, position, _ ->
            val release = releases.getOrNull(position) ?: return@setOnItemClickListener
            if (release.tag != currentTag) loadAssets(release.tag, force = false)
        }

        loadReleases(force = false)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_REFRESH, 0, R.string.gh_refresh)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_REFRESH) {
            loadReleases(force = true)
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    // ------------------------------------------------------------------
    // 版本 / 资产
    // ------------------------------------------------------------------

    private fun loadReleases(force: Boolean) {
        progress.visibility = View.VISIBLE
        status.setText(R.string.gh_loading)
        worker.execute {
            val result = runCatching { VoicebankSource.releases(this, force) }
            ui.post {
                progress.visibility = View.GONE
                result.onSuccess { list ->
                    releases = list
                    if (list.isEmpty()) {
                        status.setText(R.string.gh_empty)
                        return@onSuccess
                    }
                    tagInput.setAdapter(
                        ArrayAdapter(this, android.R.layout.simple_list_item_1, list.map { labelOf(it) })
                    )
                    // 默认选第一个（最新）版本
                    val first = list.first()
                    tagInput.setText(labelOf(first), false)
                    if (currentTag != first.tag) loadAssets(first.tag, force)
                }.onFailure { error ->
                    LogStore.error("gh", error)
                    status.text = getString(R.string.gh_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun labelOf(release: VoicebankSource.Release): String {
        val date = VoicebankSource.prettyDate(release.publishedAt)
        return if (date.isBlank()) release.tag else "${release.tag} · $date"
    }

    private fun loadAssets(tag: String, force: Boolean) {
        currentTag = tag
        progress.visibility = View.VISIBLE
        status.text = getString(R.string.gh_loading_tag, tag)
        container.removeAllViews()
        rows.clear()
        worker.execute {
            val result = runCatching { VoicebankSource.assets(this, tag, force) }
            ui.post {
                progress.visibility = View.GONE
                result.onSuccess { list ->
                    assets = list
                    buildRows()
                    status.text = getString(R.string.gh_asset_count, tag, list.size)
                }.onFailure { error ->
                    LogStore.error("gh", error)
                    status.text = getString(R.string.gh_failed, error.message ?: "?")
                }
            }
        }
    }

    private fun buildRows() {
        container.removeAllViews()
        rows.clear()
        if (assets.isEmpty()) {
            val hint = TextView(this).apply {
                setText(R.string.gh_no_asset)
                textSize = 14f
                setPadding(0, dp(8), 0, 0)
            }
            container.addView(hint)
            return
        }
        assets.forEach { asset ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_voicebank, container, false)
            bindRow(row, asset)
            container.addView(row)
            rows[asset.name] = row
        }
    }

    private fun bindRow(row: View, asset: VoicebankSource.Asset) {
        val title = row.findViewById<TextView>(R.id.rowTitle)
        val info = row.findViewById<TextView>(R.id.rowInfo)
        val action = row.findViewById<MaterialButton>(R.id.rowAction)

        val known = VoiceCatalog.packs.firstOrNull { it.file == asset.name }
        title.text = if (known != null) {
            known.characters.joinToString("、") { VoiceCatalog.character(it.name, lang()) }
        } else {
            asset.name
        }
        val installed = File(VoicebankStore.modelsDir(this), asset.name).isFile
        info.text = getString(
            R.string.gh_asset_info,
            formatSize(asset.size),
            when {
                asset.isSing -> getString(R.string.gh_sing)
                asset.sha256 != null -> getString(R.string.gh_sha)
                else -> getString(R.string.gh_sha_unknown)
            },
            if (installed) getString(R.string.vb_installed) else getString(R.string.vb_not_installed),
        )

        // 随包内置的 0.vvm 不允许重复下载/删除（删了引擎首启就没模型）
        val bundled = asset.name == BUNDLED_PACK && installed
        action.isEnabled = !bundled
        action.text = when {
            bundled -> getString(R.string.vb_bundled)
            installed -> getString(R.string.gh_reinstall)
            else -> getString(R.string.vb_download)
        }
        if (!bundled) {
            action.setOnClickListener {
                if (fileOf(asset).isFile) confirmReinstall(asset) else download(asset)
            }
        }
    }

    private fun fileOf(asset: VoicebankSource.Asset) = File(VoicebankStore.modelsDir(this), asset.name)

    private fun refreshRow(asset: VoicebankSource.Asset) {
        rows[asset.name]?.let { bindRow(it, asset) }
    }

    private fun download(asset: VoicebankSource.Asset) {
        if (!busy.add(asset.name)) return
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = false
        progress.progress = 0
        setRowBusy(asset, getString(R.string.vb_downloading, 0))
        worker.execute {
            var failure: String? = null
            try {
                VoicebankStore.downloadAsset(this, asset) { pct ->
                    ui.post {
                        progress.progress = pct
                        setRowBusy(asset, getString(R.string.vb_downloading, pct))
                    }
                }
            } catch (error: Throwable) {
                failure = error.message ?: error.toString()
                LogStore.error("gh", error)
            }
            busy.remove(asset.name)
            ui.post {
                progress.visibility = View.GONE
                progress.isIndeterminate = true
                setRowBusy(asset, null)
                refreshRow(asset)
                if (failure != null) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.vb_failed)
                        .setMessage(failure)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                } else {
                    status.text = getString(R.string.gh_installed, asset.name)
                }
            }
        }
    }

    private fun setRowBusy(asset: VoicebankSource.Asset, label: String?) {
        val action = rows[asset.name]?.findViewById<MaterialButton>(R.id.rowAction) ?: return
        if (label == null) {
            action.isEnabled = true
            action.text = if (fileOf(asset).isFile) getString(R.string.gh_reinstall)
            else getString(R.string.vb_download)
        } else {
            action.isEnabled = false
            action.text = label
        }
    }

    private fun confirmReinstall(asset: VoicebankSource.Asset) {
        AlertDialog.Builder(this)
            .setTitle(R.string.gh_reinstall)
            .setMessage(getString(R.string.gh_reinstall_confirm, asset.name))
            .setPositiveButton(R.string.gh_reinstall) { _, _ -> download(asset) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun lang(): String = LocaleUtil.displayLanguage()

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000L) String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9)
        else String.format(java.util.Locale.US, "%.1f MB", bytes / 1e6)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val MENU_REFRESH = 9001
        private const val BUNDLED_PACK = "0.vvm"
    }
}
