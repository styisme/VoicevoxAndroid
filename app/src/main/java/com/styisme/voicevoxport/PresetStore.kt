package com.styisme.voicevoxport

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 参数预设（0.44.0）：一套命名的朗读参数，供卡片/单句页一键套用，也供官方 HTTP 接口读写。
 *
 * 为什么单独存一个文件：官方编辑器的预设是「全局资产」，不属于任何一条工程，
 * 换工程后仍要能用；放进 `.vvmproj` 会让预设跟着工程走，反而丢了。
 *
 * 形状按官方 `Preset` 字段来（`id` / `name` / `speaker_uuid` / `style_id` / 四个 scale /
 * `prePhonemeLength` / `postPhonemeLength`），这样 `/presets` 的返回可以直接被官方客户端吃。
 */
class PresetStore(private val file: File) {

    data class Preset(
        val id: Int,
        val name: String,
        val speakerUuid: String,
        val styleId: Int,
        val speedScale: Double,
        val pitchScale: Double,
        val intonationScale: Double,
        val volumeScale: Double,
        val prePhonemeLength: Double,
        val postPhonemeLength: Double,
    )

    private val items = mutableListOf<Preset>()

    val size: Int get() = items.size

    fun all(): List<Preset> = items.toList()

    fun find(id: Int): Preset? = items.firstOrNull { it.id == id }

    fun findByName(name: String): Preset? = items.firstOrNull { it.name == name }

    fun reload() {
        items.clear()
        if (!file.exists()) return
        runCatching {
            val array = JSONArray(file.readText())
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { items.add(parse(it)) }
            }
        }.onFailure { LogStore.error("preset", it) }
    }

    fun save() {
        val array = JSONArray()
        items.forEach { array.put(toJson(it)) }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(array.toString())
                tmp.delete()
            }
        }.onFailure { LogStore.error("preset", it) }
    }

    /** 新增或按 id 覆盖；id 重复时保留原 id，方便官方客户端先查 `/presets` 再更新。 */
    fun upsert(preset: Preset): Int {
        val index = items.indexOfFirst { it.id == preset.id }
        if (index >= 0) items[index] = preset else items.add(preset)
        save()
        return preset.id
    }

    fun remove(id: Int): Boolean {
        val removed = items.removeAll { it.id == id }
        if (removed) save()
        return removed
    }

    /** 自动分配一个没被占用的 id（官方用整数 id，从 1 开始）。 */
    fun nextId(): Int {
        var candidate = (items.maxOfOrNull { it.id } ?: 0) + 1
        while (find(candidate) != null) candidate++
        return candidate
    }

    fun toJson(preset: Preset): JSONObject = JSONObject()
        .put("id", preset.id)
        .put("name", preset.name)
        .put("speaker_uuid", preset.speakerUuid)
        .put("style_id", preset.styleId)
        .put("speedScale", preset.speedScale)
        .put("pitchScale", preset.pitchScale)
        .put("intonationScale", preset.intonationScale)
        .put("volumeScale", preset.volumeScale)
        .put("prePhonemeLength", preset.prePhonemeLength)
        .put("postPhonemeLength", preset.postPhonemeLength)

    private fun parse(o: JSONObject) = Preset(
        id = o.optInt("id", 0),
        name = o.optString("name", ""),
        speakerUuid = o.optString("speaker_uuid", ""),
        styleId = o.optInt("style_id", -1),
        speedScale = o.optDouble("speedScale", 1.0),
        pitchScale = o.optDouble("pitchScale", 0.0),
        intonationScale = o.optDouble("intonationScale", 1.0),
        volumeScale = o.optDouble("volumeScale", 1.0),
        prePhonemeLength = o.optDouble("prePhonemeLength", 0.1),
        postPhonemeLength = o.optDouble("postPhonemeLength", 0.1),
    )

    companion object {
        const val FILE_NAME = "presets.json"

        fun open(context: Context): PresetStore =
            PresetStore(File(context.filesDir, FILE_NAME)).also { it.reload() }
    }
}
