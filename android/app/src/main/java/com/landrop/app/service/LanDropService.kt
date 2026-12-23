package com.landrop.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.landrop.app.MainActivity
import com.landrop.app.R
import com.landrop.app.core.LanDropCore
import com.landrop.app.core.TransferState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps the UDP listener and TCP server alive while the app is in the background.
 * The actual networking lives in [LanDropCore]; this service only owns the
 * foreground lifecycle and notification.
 */
class LanDropService : Service() {

    companion object {
        private const val CHANNEL_ID = "landrop_service"
        private const val NOTIFICATION_ID = 45889
        private const val ACTION_START = "com.landrop.app.action.START"
        private const val ACTION_STOP = "com.landrop.app.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, LanDropService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // Screen-off Wi-Fi power saving is a common reason for rejected
        // connections mid-transfer. Hold the radio only while a transfer is
        // actually active, then release it immediately.
        scope.launch {
            LanDropCore.transfers.collect { items ->
                if (items.any { it.state == TransferState.ACTIVE }) {
                    acquireTransferLocks()
                } else {
                    releaseTransferLocks()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            LanDropCore.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundWithType()
        LanDropCore.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        releaseTransferLocks()
        LanDropCore.stop()
        super.onDestroy()
    }

    private fun acquireTransferLocks() {
        runCatching {
            if (wifiLock == null) {
                val manager = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = manager.createWifiLock(mode, "LanDrop:transfer").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        runCatching {
            if (wakeLock == null) {
                val power = getSystemService(PowerManager::class.java)
                wakeLock = power
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LanDrop:transfer")
                    .apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }
        }
    }

    private fun releaseTransferLocks() {
        runCatching { wifiLock?.release() }
        wifiLock = null
        runCatching { wakeLock?.release() }
        wakeLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundWithType() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LanDropService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ip = LanDropCore.status.value.localIp
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_file)
            .setContentTitle("局域网快传")
            .setContentText(if (ip != null) "正在等待附近设备 · $ip" else "正在等待附近设备")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .addAction(0, "停止", stopIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }
}