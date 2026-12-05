package com.styisme.voicevoxport

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 本地 API 的前台服务。
 *
 * 为什么要前台：UtauTTS 是在另一个 App 里调用我们，用户切到 UtauTTS 之后我们就是后台进程，
 * 普通后台进程随时可能被系统回收，表现为 UtauTTS 那边突然「连不上引擎」。
 * 与 UtauTTS 自己的 `LocalApiService` 同样的处理：常驻通知 + 点通知回到主界面。
 */
class EngineApiService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            LocalApiServer.stop()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, ApiPrefs.port(this)) ?: ApiPrefs.port(this)
        val token = intent?.getStringExtra(EXTRA_TOKEN) ?: ApiPrefs.token(this)

        startForeground(NOTIFICATION_ID, buildNotification(port))

        // 预热引擎：UtauTTS 发第一个请求时不必等 160MB 资产落地 + ONNX 建会话
        Thread({
            runCatching { VoicevoxRuntime.get(this) }
                .onFailure { LogStore.error("api", it) }
        }, "voicevox-api-warmup").apply { isDaemon = true }.start()

        try {
            if (!LocalApiServer.running) LocalApiServer.start(this, port, token)
        } catch (t: Throwable) {
            LogStore.error("api", t)
            stopForeground(true)
            stopSelf()
        }
        // 被系统杀掉后自动重启：即便主界面不在，引擎服务也还在
        return START_STICKY
    }

    private fun buildNotification(port: Int): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.api_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.api_channel_desc) }
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, EngineApiService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_api)
            .setContentTitle(getString(R.string.api_notification_title))
            .setContentText(getString(R.string.api_notification_text, port))
            .setContentIntent(open)
            .addAction(0, getString(R.string.api_stop), stop)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val ACTION_START = "com.styisme.voicevoxport.API_START"
        const val ACTION_STOP = "com.styisme.voicevoxport.API_STOP"
        const val EXTRA_PORT = "port"
        const val EXTRA_TOKEN = "token"
        private const val CHANNEL_ID = "local_api"
        private const val NOTIFICATION_ID = 4701

        fun start(context: Context, port: Int, token: String) {
            val intent = Intent(context, EngineApiService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PORT, port)
                .putExtra(EXTRA_TOKEN, token)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, EngineApiService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}