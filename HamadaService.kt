package com.hamada.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

/** خدمة بتفضل شغالة في الخلفية بإشعار ثابت: دوسة واحدة وحمادة يسمعك. */
class HamadaService : Service() {

    companion object {
        private const val CHANNEL = "hamada_bg"
        private const val NOTIF_ID = 7

        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, HamadaService::class.java))
            } catch (e: Exception) {
                // أندرويد ممكن يمنع التشغيل من الخلفية؛ هيشتغل أول ما التطبيق يتفتح
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, HamadaService::class.java))
        }

        fun listenIntent(c: Context): PendingIntent {
            val i = Intent(c, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_LISTEN, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                c, 101, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "حمادة شغال", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "إشعار ثابت عشان تكلم حمادة بسرعة"
                    setShowBadge(false)
                }
            )
        }
        val pi = listenIntent(this)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("حمادة جاهز")
            .setContentText("دوس هنا وكلمني")
            .setColor(0xFF7B5CFF.toInt())
            .setContentIntent(pi)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_mic), "اتكلم", pi).build())
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }
}
