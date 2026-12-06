package com.styisme.voicevoxport

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 句子缓存（0.22.0）的纯 JVM 测试：不碰 native，只验证键与淘汰行为。
 * 引擎侧「命中就不合成」的逻辑要靠真机日志确认，这里覆盖的是缓存本身。
 */
class SentenceCacheTest {

    private val dir = File(System.getProperty("java.io.tmpdir"), "sentencecache-test-${System.nanoTime()}")

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun sameMaterialProducesSameKey() {
        val cache = RenderCache(dir, 1024)
        val material = "wav|CPU|3|1.00000|0.00000|1.00000|1.00000|こんにちは"
        assertEquals(cache.key(material), cache.key(material))
    }

    @Test
    fun differentBackendProducesDifferentKey() {
        val cache = RenderCache(dir, 1024)
        val cpu = cache.key("wav|CPU|3|1.00000|0.00000|1.00000|1.00000|こんにちは")
        val gpu = cache.key("wav|GPU|3|1.00000|0.00000|1.00000|1.00000|こんにちは")
        assertNotEquals(cpu, gpu)
    }

    @Test
    fun getReturnsWhatWasPut() {
        val cache = RenderCache(dir, 1024)
        val key = cache.key("edited|CPU|3|edit0,1,|text")
        val bytes = byteArrayOf(1, 2, 3, 4)
        cache.put(key, bytes)
        assertTrue(bytes.contentEquals(cache.get(key)!!))
        assertEquals(1, cache.hits)
    }

    @Test
    fun missingKeyCountsAsMiss() {
        val cache = RenderCache(dir, 1024)
        assertNull(cache.get(cache.key("nothing")))
        assertEquals(1, cache.misses)
    }

    /** 超限后要真的变小，而不是只在账面上记一笔。 */
    @Test
    fun trimDropsOldestUntilBelowLimit() {
        val limit = 64L * 1024
        val cache = RenderCache(dir, limit)
        val chunk = ByteArray(8 * 1024)
        repeat(20) { index ->
            cache.put(cache.key("sentence-$index"), chunk)
            // 保证 lastModified 递增，LRU 才有确定的顺序
            Thread.sleep(2)
        }
        assertTrue(cache.sizeBytes() <= limit)
        // 最新的那条一定还在
        assertTrue(cache.get(cache.key("sentence-19")) != null)
    }
}
