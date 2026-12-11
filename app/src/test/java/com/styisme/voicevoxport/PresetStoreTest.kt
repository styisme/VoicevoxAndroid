package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 参数预设（0.44.0）的纯逻辑测试：id 分配、覆盖、删除、落盘往返，以及 JSON 字段名。
 *
 * 字段名必须与官方 `Preset` 完全一致（`style_id`、`speedScale` 混排），
 * 所以这里逐字段断言，防止哪天顺手改成全下划线让外部客户端读不到。
 */
class PresetStoreTest {

    private fun store(): PresetStore =
        PresetStore(File.createTempFile("presets", ".json").also { it.delete() }).also { it.reload() }

    private fun preset(id: Int, name: String, speed: Double = 1.0) = PresetStore.Preset(
        id = id,
        name = name,
        speakerUuid = "uuid-$name",
        styleId = 3,
        speedScale = speed,
        pitchScale = 0.05,
        intonationScale = 1.2,
        volumeScale = 1.0,
        prePhonemeLength = 0.1,
        postPhonemeLength = 0.1,
    )

    @Test
    fun upsertAddsThenOverwritesInPlace() {
        val s = store()
        s.upsert(preset(1, "a", 1.0))
        s.upsert(preset(1, "a", 1.5))
        assertEquals(1, s.size)
        assertEquals(1.5, s.find(1)?.speedScale ?: 0.0, 0.0001)
    }

    @Test
    fun nextIdSkipsUsedIds() {
        val s = store()
        s.upsert(preset(2, "two"))
        assertEquals(3, s.nextId())
        val empty = store()
        assertEquals(1, empty.nextId())
    }

    @Test
    fun removeOnlyAffectsTarget() {
        val s = store()
        s.upsert(preset(1, "a"))
        s.upsert(preset(2, "b"))
        assertTrue(s.remove(2))
        assertNull(s.find(2))
        assertEquals(1, s.size)
    }

    @Test
    fun survivesReopenAndKeepsOfficialFieldNames() {
        val file = File.createTempFile("presets", ".json").also { it.delete() }
        val first = PresetStore(file)
        first.upsert(preset(1, "calm", 0.8))

        val second = PresetStore(file)
        second.reload()
        val json = second.toJson(second.find(1)!!)
        assertEquals(0.8, json.getDouble("speedScale"), 0.0001)
        assertEquals(3, json.getInt("style_id"))
        assertEquals("uuid-calm", json.getString("speaker_uuid"))
        assertEquals(0.05, json.getDouble("pitchScale"), 0.0001)
        file.delete()
    }

    @Test
    fun unknownFileDoesNotThrow() {
        val s = PresetStore(File("/nonexistent/dir/presets.json"))
        s.reload()
        assertEquals(0, s.size)
    }
}
