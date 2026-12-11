package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 用户词典（0.43.0）：把「写法」映射到「片假名读法」，合成前先替换文本。
 *
 * 为什么需要它：VOICEVOX 的读音来自 OpenJTalk 的词典，人名、专有名词、外来语常常读错，
 * 官方编辑器的「単語登録」就是给用户一个补词典的口子。本移植版以前完全不维护词典
 * （`/import_user_dict` 直接 501），遇到生词只能改写法绕过——那是把问题丢给用户。
 *
 * 实现边界（不要当成官方同款）：
 * - 官方把词条写进 CORE 的词典文件，由 OpenJTalk 在**分析阶段**使用，能连带影响音调核；
 *   本移植版在**文本层**做最长匹配替换，替换后的假名再交给引擎分析。
 *   所以 `accent_type` 会按官方字段照实保存与回传，但**不参与重音计算**——这点在
 *   `/user_dict` 的文档里写清楚，不假装支持。
 * - 替换是**非递归**的：命中后直接跳过被替换的原文，替换出来的假名不会再被别的词条命中，
 *   避免 `A→B`、`B→C` 这种链式改写在一次合成里放大。
 * - 同一位置多个词条命中时：先比长度（长的赢），再比优先级（大的赢），最后比插入顺序。
 *
 * 存盘放在应用私有目录的 `user_dict.json`，形状与官方 `GET /user_dict` 一致（uuid → 词条），
 * 这样从官方编辑器导出的词典可以直接导入。
 */
class UserDict(private val file: File) {

    data class Entry(
        val id: String,
        val surface: String,
        val pronunciation: String,
        val accentType: Int,
        val wordType: String,
        val priority: Int,
    )

    /** 词条按插入顺序保存：同样的优先级下先登记的先用。 */
    private val items = mutableListOf<Entry>()

    val size: Int get() = items.size

    fun all(): List<Entry> = items.toList()

    fun find(id: String): Entry? = items.firstOrNull { it.id == id }

    fun reload() {
        items.clear()
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            root.keys().forEach { id ->
                val o = root.optJSONObject(id) ?: return@forEach
                parse(id, o)?.let { items.add(it) }
            }
        }.onFailure { LogStore.error("dict", it) }
    }

    fun save() {
        val root = JSONObject()
        items.forEach { e ->
            root.put(e.id, JSONObject()
                .put("word", e.surface)
                .put("pronunciation", e.pronunciation)
                .put("accent_type", e.accentType)
                .put("word_type", e.wordType)
                .put("priority", e.priority))
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }.onFailure { LogStore.error("dict", it) }
    }

    fun add(surface: String, pronunciation: String, accentType: Int, wordType: String, priority: Int): Entry {
        val entry = Entry(UUID.randomUUID().toString(), surface.trim(), pronunciation.trim(), accentType, wordType, priority)
        items.add(entry)
        save()
        return entry
    }

    fun update(id: String, surface: String?, pronunciation: String?, accentType: Int?, wordType: String?, priority: Int?): Boolean {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return false
        val old = items[index]
        items[index] = old.copy(
            surface = surface?.trim() ?: old.surface,
            pronunciation = pronunciation?.trim() ?: old.pronunciation,
            accentType = accentType ?: old.accentType,
            wordType = wordType ?: old.wordType,
            priority = priority ?: old.priority,
        )
        save()
        return true
    }

    fun remove(id: String): Boolean {
        val removed = items.removeAll { it.id == id }
        if (removed) save()
        return removed
    }

    fun clear() {
        items.clear()
        save()
    }

    /** 词条指纹，只进合成缓存键：任何一条改动都会让句子缓存失效。 */
    fun material(): String = items.joinToString(";") { "${it.surface}=${it.pronunciation}" }

    /** 导入官方形状的词典；`override=false` 时同名写法不覆盖已有词条。返回实际导入条数。 */
    fun importFrom(root: JSONObject, override: Boolean): Int {
        var count = 0
        root.keys().forEach { id ->
            val o = root.optJSONObject(id) ?: return@forEach
            val entry = parse(id, o) ?: return@forEach
            val exist = items.indexOfFirst { it.surface == entry.surface }
            when {
                exist < 0 -> {
                    items.add(entry)
                    count++
                }
                override -> {
                    items[exist] = entry
                    count++
                }
                else -> Unit
            }
        }
        if (count > 0) save()
        return count
    }

    fun export(): JSONObject {
        val root = JSONObject()
        items.forEach { e ->
            root.put(e.id, JSONObject()
                .put("word", e.surface)
                .put("pronunciation", e.pronunciation)
                .put("accent_type", e.accentType)
                .put("word_type", e.wordType)
                .put("priority", e.priority))
        }
        return root
    }

    /**
     * 文本替换：返回替换后的文本。
     *
     * 单遍扫描而不是反复 `String.replace`：后者会把已替换出来的假名再命中一次，
     * 也会让「长的词条被短的词条抢先」，两者都会读错。
     */
    fun apply(text: String): String {
        if (items.isEmpty() || text.isEmpty()) return text
        val sorted = items.sortedWith(compareByDescending<Entry> { it.surface.length }
            .thenByDescending { it.priority })
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            var hit: Entry? = null
            for (e in sorted) {
                // 空表记或空读音的词条一律跳过：前者永远匹配不到有意义的位置，
                // 后者会把命中的原文直接删掉（读出来是「少了几个字」）
                if (e.surface.isEmpty() || e.pronunciation.isEmpty()) continue
                if (i + e.surface.length > text.length) continue
                if (text.regionMatches(i, e.surface, 0, e.surface.length)) {
                    hit = e
                    break // 已经按长度/优先级排好序，第一个命中就是最优
                }
            }
            if (hit != null) {
                out.append(hit.pronunciation)
                i += hit.surface.length
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }

    private fun parse(id: String, o: JSONObject): Entry? {
        // 官方新版用 `word`，older 用 `surface`；两种都吃，免得导出的词典互不兼容
        val surface = o.optString("word").ifBlank { o.optString("surface") }.trim()
        val pronunciation = o.optString("pronunciation").trim()
        if (surface.isEmpty() || pronunciation.isEmpty()) return null
        return Entry(
            id = id,
            surface = surface,
            pronunciation = pronunciation,
            accentType = o.optInt("accent_type", 0),
            wordType = o.optString("word_type", WORD_TYPE_DEFAULT),
            priority = o.optInt("priority", PRIORITY_DEFAULT).coerceIn(PRIORITY_MIN, PRIORITY_MAX),
        )
    }

    companion object {
        const val FILE_NAME = "user_dict.json"
        const val WORD_TYPE_DEFAULT = "COMMON_NOUN"
        const val PRIORITY_DEFAULT = 5
        const val PRIORITY_MIN = 0
        const val PRIORITY_MAX = 10

        /** 官方允许的品词；给 `/user_dict` 校验用。 */
        val WORD_TYPES = listOf("PROPER_NOUN", "COMMON_NOUN", "VERB", "ADJECTIVE", "SUFFIX")

        fun fileOf(context: Context) = File(context.filesDir, FILE_NAME)

        fun open(context: Context): UserDict = UserDict(fileOf(context)).also { it.reload() }

        /** 片假名校验：官方的 `pronunciation` 必须是片假名，混入汉字/平假名会被拒。 */
        fun isKatakana(text: String): Boolean {
            if (text.isEmpty()) return false
            return text.all { c ->
                c in '\u30A1'..'\u30FA' || c == '\u30FC' || c == '\u30FD' || c == '\u30FE' || c == '\u30FB'
            }
        }
    }
}
