package com.styisme.voicevoxport

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 进程内的日志环形缓冲。
 *
 * 参考 UtauTTS 移植版的经验：系统 TTS 出问题是「完全没声音」，调用方拿不到任何反馈，
 * 所以服务里每个失败点都必须留下痕迹，用户在界面上能直接看到，而不是只能靠 adb logcat。
 */
object LogStore {

    private const val CAPACITY = 400
    private val lines = ArrayDeque<String>(CAPACITY)
    private val listeners = mutableListOf<(String) -> Unit>()
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun add(tag: String, message: String) {
        // 0.47.10：SimpleDateFormat 不是线程安全的，TTS 线程与界面线程并发 add 会串时间戳
        val stamp = synchronized(time) { time.format(Date()) }
        val line = "$stamp [$tag] $message"
        synchronized(lines) {
            if (lines.size >= CAPACITY) lines.removeFirst()
            lines.addLast(line)
        }
        android.util.Log.i("VoicevoxPort", line)
        synchronized(listeners) { listeners.toList() }.forEach { runCatching { it(line) } }
    }

    fun error(tag: String, error: Throwable) {
        add(tag, "ERROR ${error.javaClass.simpleName}: ${error.message}")
        error.stackTrace.take(8).forEach { add(tag, "    at $it") }
    }

    fun snapshot(): String = synchronized(lines) { lines.joinToString("\n") }

    fun observe(listener: (String) -> Unit): () -> Unit {
        synchronized(listeners) { listeners.add(listener) }
        return { synchronized(listeners) { listeners.remove(listener) } }
    }
}