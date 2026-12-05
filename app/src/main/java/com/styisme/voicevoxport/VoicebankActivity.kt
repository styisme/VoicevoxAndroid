package com.styisme.voicevoxport

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.util.concurrent.Executors

/**
 * 声库管理页：VOICEVOX 全部 talk 声库（voicevox_vvm 0.17.1，27 个包 / 53 个角色）。
 *
 * 界面按「包」列，而不是按角色列：一个 `.vvm` 就是一个下载单元，一个包里可能有好几个角色
 * （例如 0.vvm 里是 四国めたん / ずんだもん / 春日部つむぎ / 雨晴はう）。角色名按界面语言显示：
 * 日语原文，中文/英文给译名（见 `VoiceCatalog`）。
 */
class VoicebankActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private lateinit var summary: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var container: android.widget.LinearLayout

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "vb-worker") }
    private val ui = Handler(Looper.getMainLooper())
    private val rows = HashMap<String, View>()

    companion object {
        /** 随 APK 一起打包的兜底声库（assets/models 里那一份）。 */
        private const val BUNDLED_PACK = "0.vvm"
        private const val MENU_GITHUB = 9101
    }

    /** 正在下载的包，避免同一包并发下两次。 */
    private val busy = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voicebank)
        toolbar = findViewById(R.id.toolbar)
        summary = findViewById(R.id.summary)
        progress = findViewById(R.id.progress)
        container = findViewById(R.id.container)

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        buildRows()
        updateSummary()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_GITHUB, 0, R.string.vb_from_github)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == MENU_GITHUB) {
            startActivity(android.content.Intent(this, GithubVoicebankActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun lang(): String = LocaleUtil.displayLanguage()

    private fun buildRows() {
        container.removeAllViews()
        rows.clear()
        VoiceCatalog.packs.forEach { pack ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_voicebank, container, false)
            bindRow(row, pack)
            container.addView(row)
            rows[pack.file] = row
        }
        // 0.13.0：从 GitHub 页装进来的包可能不在编译期目录里（新版本/新角色），
        // 这里补一段「其他已安装」，否则装完在列表里看不见、也删不掉。
        extraFiles().forEach { file ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_voicebank, container, false)
            bindExtraRow(row, file)
            container.addView(row)
        }
    }

    /** models 目录里不属于 `VoiceCatalog.packs` 的 .vvm（含用户从 Safari/文件管理器塞进来的）。 */
    private fun extraFiles(): List<File> {
        val known = VoiceCatalog.packs.map { it.file }.toSet()
        return VoicebankStore.modelsDir(this).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".vvm") && it.name !in known }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    private fun bindExtraRow(row: View, file: File) {
        row.findViewById<TextView>(R.id.rowTitle).text = file.name
        row.findViewById<TextView>(R.id.rowInfo).text = getString(
            R.string.vb_extra_info,
            formatSize(file.length()),
            getString(R.string.vb_installed),
        )
        row.findViewById<MaterialButton>(R.id.rowAction).apply {
            text = getString(R.string.vb_delete)
            setOnClickListener {
                AlertDialog.Builder(this@VoicebankActivity)
                    .setTitle(R.string.vb_delete)
                    .setMessage(getString(R.string.vb_delete_confirm, file.name))
                    .setPositiveButton(R.string.vb_delete) { _, _ ->
                        worker.execute {
                            val removed = file.delete()
                            LogStore.add("vb", "delete ${file.name}: $removed")
                            ui.post {
                                buildRows()
                                updateSummary()
                            }
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun bindRow(row: View, pack: VoiceCatalog.Pack) {
        val title = row.findViewById<TextView>(R.id.rowTitle)
        val info = row.findViewById<TextView>(R.id.rowInfo)
        val action = row.findViewById<MaterialButton>(R.id.rowAction)

        val names = pack.characters.joinToString("、") {
            VoiceCatalog.character(it.name, lang())
        }
        title.text = names
        val installed = VoicebankStore.isInstalled(this, pack)
        info.text = getString(
            R.string.vb_pack_info,
            pack.styleCount,
            formatSize(pack.bytes),
            if (installed) getString(R.string.vb_installed) else getString(R.string.vb_not_installed),
        )
        // 0.vvm 是随 APK 内置的兜底声库（首次启动没有它引擎就起不来），因此只读不可删
        val bundled = pack.file == BUNDLED_PACK
        action.isEnabled = !bundled
        action.text = when {
            bundled -> getString(R.string.vb_bundled)
            installed -> getString(R.string.vb_delete)
            else -> getString(R.string.vb_download)
        }
        if (!bundled) {
            action.setOnClickListener {
                if (VoicebankStore.isInstalled(this, pack)) confirmDelete(pack) else download(pack)
            }
        }
    }

    private fun refreshRow(pack: VoiceCatalog.Pack) {
        rows[pack.file]?.let { bindRow(it, pack) }
    }

    private fun download(pack: VoiceCatalog.Pack) {
        if (!busy.add(pack.file)) return
        progress.visibility = View.VISIBLE
        progress.progress = 0
        setRowBusy(pack, getString(R.string.vb_downloading, 0))
        worker.execute {
            var failure: String? = null
            try {
                VoicebankStore.download(this, pack) { pct ->
                    ui.post {
                        progress.progress = pct
                        setRowBusy(pack, getString(R.string.vb_downloading, pct))
                    }
                }
            } catch (error: Throwable) {
                failure = error.message ?: error.toString()
                LogStore.error("vb", error)
            }
            busy.remove(pack.file)
            ui.post {
                progress.visibility = View.GONE
                setRowBusy(pack, null)
                refreshRow(pack)
                updateSummary()
                if (failure != null) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.vb_failed)
                        .setMessage(failure)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }
    }

    /** 下载中把按钮文字改成百分比并禁用，结束后传 null 复原。 */
    private fun setRowBusy(pack: VoiceCatalog.Pack, label: String?) {
        val row = rows[pack.file] ?: return
        val action = row.findViewById<MaterialButton>(R.id.rowAction)
        if (label == null) {
            action.isEnabled = true
            action.text = if (VoicebankStore.isInstalled(this, pack)) {
                getString(R.string.vb_delete)
            } else {
                getString(R.string.vb_download)
            }
        } else {
            action.isEnabled = false
            action.text = label
        }
    }

    private fun confirmDelete(pack: VoiceCatalog.Pack) {
        AlertDialog.Builder(this)
            .setTitle(R.string.vb_delete)
            .setMessage(getString(R.string.vb_delete_confirm, fileLabel(pack)))
            .setPositiveButton(R.string.vb_delete) { _, _ ->
                worker.execute {
                    VoicebankStore.delete(this, pack)
                    ui.post {
                        refreshRow(pack)
                        updateSummary()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun fileLabel(pack: VoiceCatalog.Pack): String =
        pack.characters.joinToString("、") { VoiceCatalog.character(it.name, lang()) }

    private fun updateSummary() {
        val installed = VoicebankStore.installedPacks(this)
        val characters = VoiceCatalog.packs
            .filter { VoicebankStore.isInstalled(this, it) }
            .sumOf { p -> p.characters.size }
        val styles = installed.sumOf { it.styleCount }
        summary.text = getString(
            R.string.vb_summary,
            installed.size,
            VoiceCatalog.packs.size,
            characters,
            styles,
            // 统计里也把「其他已安装」（GitHub 页装进来的、不在目录表里的包）算上，数字才不虚
            formatSize(VoicebankStore.totalInstalledBytes(this) + extraFiles().sumOf { it.length() }),
        )
    }

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000L) String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9)
        else String.format(java.util.Locale.US, "%.1f MB", bytes / 1e6)

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}