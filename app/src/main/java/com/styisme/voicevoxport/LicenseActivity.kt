package com.styisme.voicevoxport

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.styisme.voicevoxport.databinding.ActivityLicenseBinding
import java.util.concurrent.Executors

/**
 * 许可与署名页（0.19.0）。
 *
 * 为什么必须有这个页面：VOICEVOX 音声モデル利用規約 在允许「組み込んで再配布」的同时，
 * 要求做クレジット表記（署名）。把条款藏进仓库里的 Markdown 对最终用户是不可见的，
 * 所以这里把 APK 内实际随包的四套条款原文原样呈现，并给出可复制的署名串。
 *
 * 文本来源分两处，都是「构建时从仓库根目录复制进来的」，只此一份：
 *  - assets/licenses 下的 .txt     VOICEVOX Core / ONNX Runtime / 音源 条款原文
 *                                  （ZUNKO-VOICE-TERMS.txt 是 ずん子系音源本体条款，vvm 条款只链接过去）
 *  - assets/dict/COPYING            Open JTalk 词典（修改 BSD-3）
 *  - assets/legal/LICENSE-MIT.txt   本项目自研代码的 MIT
 *  - assets/legal/LICENSE-SCOPE.md  哪些文件受 MIT、哪些不受
 *  - assets/legal/THIRD-PARTY-NOTICES.md 逐组件清单
 */
class LicenseActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLicenseBinding
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "license-worker") }

    /** 页面按「先自研、后第三方」的顺序列条款，和 LICENSE-SCOPE.md 的叙述一致。 */
    private data class Doc(val titleRes: Int, val asset: String)

    private val docs = listOf(
        Doc(R.string.license_doc_mit, "legal/LICENSE-MIT.txt"),
        Doc(R.string.license_doc_scope, "legal/LICENSE-SCOPE.md"),
        Doc(R.string.license_doc_third_party, "legal/THIRD-PARTY-NOTICES.md"),
        Doc(R.string.license_doc_core, "licenses/voicevox_vvm_TERMS.txt"),
        Doc(R.string.license_doc_char, "licenses/ZUNKO-VOICE-TERMS.txt"),
        Doc(R.string.license_doc_ort, "licenses/voicevox_onnxruntime_TERMS.txt"),
        Doc(R.string.license_doc_dict, "dict/COPYING"),
        Doc(R.string.license_doc_lgpl, "legal/licenses/JUMP3R-LGPL-2.1.txt"),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLicenseBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.version.text = getString(R.string.license_version, versionText())
        binding.credit.text = getString(R.string.license_credit_hint)

        binding.btnCopyCredit.setOnClickListener { copyCredit() }

        // 读文件是 IO，放后台；条款文本总共不到 40 KB，一次性全拼进一个可选中 TextView。
        worker.execute {
            val sb = StringBuilder()
            docs.forEach { doc ->
                sb.append("──────── ").append(getString(doc.titleRes)).append(" ────────\n\n")
                sb.append(readAsset(doc.asset) ?: getString(R.string.license_missing, doc.asset))
                sb.append("\n\n")
            }
            val text = sb.toString()
            runOnUiThread { binding.body.text = text }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun readAsset(path: String): String? = try {
        assets.open(path).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        LogStore.add("license", "许可文件读取失败：$path（$e）")
        null
    }

    /** 版本号带 versionCode，方便用户报 bug 时说清是哪个包。 */
    private fun versionText(): String = try {
        val pm = packageManager
        val info = pm.getPackageInfo(packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    } catch (e: Exception) {
        "?"
    }

    /**
     * 复制推荐署名。规格来自音源条款：公开使用合成音频时标注 `VOICEVOX:角色名`；
     * 这里给的是不带角色名的最小可用模板，用户自己补角色。
     */
    private fun copyCredit() {
        val credit = getString(R.string.license_credit_value)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("credit", credit))
        Toast.makeText(this, R.string.license_copied, Toast.LENGTH_SHORT).show()
    }
}
