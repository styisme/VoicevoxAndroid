package com.styisme.voicevoxport

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃与诊断日志的落盘点。
 *
 * 为什么要落盘：`LogStore` 是**进程内**环形缓冲，进程被原生层 abort（voicevox_core 的
 * `Score::validate()` 失败、ORT 申请内存失败都会直接 abort）时它随进程一起消失，
 * 用户只能看到「闪退」，我们这边拿不到任何线索。
 * 所以这里装一个 `UncaughtExceptionHandler`，把「当时的 LogStore 快照 + 完整堆栈」写进
 * `filesDir/diag/last-crash.txt`；下次启动时如果这个文件存在，就说明上一次是硬崩。
 *
 * 注意：只能捕获 Java/Kotlin 未捕获异常。原生 SIGSEGV/SIGABRT 捕获不到，那种情况靠
 * 「崩溃前最后一行日志」定位——这也是先写 LogStore 快照再写堆栈的原因。
 */
object CrashLog {

    private const val DIR = "diag"
    private const val CRASH = "last-crash.txt"
    private const val RUNNING = "last-run.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            // 交回系统默认处理（弹「应用已停止」/写 tombstone），不要吞掉
            previous?.uncaughtException(thread, error)
        }
    }

    /** 每次进程启动写一条，用来判断「闪退前到底跑到哪一步」。 */
    fun markRun(context: Context) {
        runCatching {
            val file = file(context, RUNNING)
            file.writeText(
                buildString {
                    appendLine("started=${now()}")
                    appendLine("version=${context.packageManager.getPackageInfo(context.packageName, 0).versionName}")
                },
            )
        }
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val text = buildString {
            appendLine("time=${now()}")
            appendLine("version=${context.packageManager.getPackageInfo(context.packageName, 0).versionName}")
            appendLine("thread=${thread.name}")
            appendLine("---- log (last 400 lines) ----")
            appendLine(LogStore.snapshot())
            appendLine("---- stack ----")
            appendLine(error.stackTraceToString())
        }
        file(context, CRASH).writeText(text)
    }

    fun readCrash(context: Context): String? =
        file(context, CRASH).takeIf { it.isFile }?.readText()

    fun hasCrash(context: Context): Boolean = file(context, CRASH).isFile

    fun clear(context: Context) {
        runCatching { file(context, CRASH).delete() }
    }

    /** 打包给「分享」用：崩溃日志 + 当前内存中的日志，一起发出去。 */
    fun report(context: Context): String = buildString {
        appendLine("VoicevoxAndroid diagnostic report")
        appendLine("time=${now()}")
        appendLine("android=${android.os.Build.VERSION.RELEASE} (api ${android.os.Build.VERSION.SDK_INT})")
        appendLine("abi=${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("model=${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        val crash = readCrash(context)
        if (crash != null) {
            appendLine()
            appendLine("==== last crash ====")
            appendLine(crash)
        }
        appendLine()
        appendLine("==== current session log ====")
        appendLine(LogStore.snapshot())
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }
    private fun file(context: Context, name: String) = File(dir(context), name)

    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
