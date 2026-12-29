package com.aqrabmasjid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** الباقيات الصالحات: while the mic is on, this keeps it counting with the screen off
 *  and shows the count in a notification (with a stop button). */
class BaqiyatService : Service() {
    companion object {
        private const val CH = "baqiyat_v1"
        private const val ID = 340
        private const val ACTION_STOP = "com.aqrabmasjid.app.BAQIYAT_STOP"
        @Volatile var onStop: (() -> Unit)? = null
        private var total = 0
        private var line = ""
        // 28 Dec 2026: Android closes the app if this service is stopped before it called startForeground.
        // So a stop that comes too early waits until the service is up. All calls are on the main thread.
        private var starting = 0
        private var stopSoon = false

        fun start(c: Context) {
            stopSoon = false
            try {
                val i = Intent(c, BaqiyatService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
                starting++
            } catch (_: Exception) {}
        }
        fun stop(c: Context) {
            if (starting > 0) { stopSoon = true; return }
            try { c.stopService(Intent(c, BaqiyatService::class.java)) } catch (_: Exception) {}
        }
        fun update(c: Context, t: Int, l: String) {
            total = t; line = l
            try { NotificationManagerCompat.from(c).notify(ID, note(c)) } catch (_: SecurityException) {}
        }

        private fun note(c: Context): Notification {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) {
                nm.createNotificationChannel(NotificationChannel(CH, L.t("عداد الباقيات الصالحات", "Baqiyat counter"),
                    NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null); enableVibration(false); setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                })
            }
            val open = PendingIntent.getActivity(c, 341, Intent(c, BaqiyatActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val stop = PendingIntent.getService(c, 342, Intent(c, BaqiyatService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat_mosque).setColor(0xFF0B3D2E.toInt())
                .setContentTitle(L.t("🎙 عداد الأذكار · المجموع $total", "🎙 Dhikr counter · total $total"))
                .setContentText(line.ifEmpty { L.t("المايك يعدّ أذكار الصفحة", "The mic is counting the adhkar on the page") })
                .setStyle(NotificationCompat.BigTextStyle().bigText(line.ifEmpty { L.t("المايك يعدّ أذكار الصفحة", "The mic is counting the adhkar on the page") }))
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
                .setContentIntent(open)
                .addAction(R.drawable.ic_stop, L.t("⏹ إيقاف المايك", "⏹ Stop mic"), stop)
                .build()
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        L.init(this)
        if (i?.action == ACTION_STOP) {
            onStop?.invoke()
            if (starting > 0) stopSoon = true else stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(ID, note(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID, note(this))
        } catch (_: Exception) { stopSoon = true }
        if (starting > 0) starting--
        if (starting == 0 && stopSoon) { stopSoon = false; stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        super.onDestroy()
    }
}
