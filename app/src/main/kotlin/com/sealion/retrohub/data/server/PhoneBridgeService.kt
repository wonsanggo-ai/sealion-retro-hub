package com.sealion.retrohub.data.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.sealion.retrohub.PhoneControllerActivity
import com.sealion.retrohub.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground Service that keeps the smartphone <-> BYD Sealion 7 WebSocket bridge
 * and automatic reconnection alive in the background so the user can use other apps
 * or leave a spare phone in the car with the screen dimmed/off.
 */
class PhoneBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        PhoneBridgeManager.init(this)
        createNotificationChannel()
        acquirePartialWakeLock()

        startForeground(
            NOTIFICATION_ID,
            buildNotification("씨라이언 7 무선 패드 연결 유지 중..."),
        )

        PhoneBridgeManager.setBackgroundModeEnabled(true)
        PhoneBridgeManager.startAutoDiscoveryAndConnect()

        serviceScope.launch {
            PhoneBridgeManager.client.state.collectLatest { st ->
                val text = when {
                    st.isConnected -> "연결됨: ${st.targetAddress} (${st.playerPort + 1}P · ${st.pingMs ?: "-"}ms)"
                    st.isDiscovering -> "씨라이언 7 자동 검색 중..."
                    st.isConnecting -> "${st.targetAddress} 연결 중..."
                    else -> "차량 자동 재연결 대기 중..."
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            PhoneBridgeManager.stopSession()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        PhoneBridgeManager.setBackgroundModeEnabled(true)
        PhoneBridgeManager.ensureAutoReconnectLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        releasePartialWakeLock()
        PhoneBridgeManager.setBackgroundModeEnabled(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquirePartialWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SealionRetroHub:PhoneBridgeWakeLock",
            )?.apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L) // Up to 4 hours per session
            }
        }
    }

    private fun releasePartialWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "씨라이언 7 무선 패드 브릿지",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "스마트폰에 연결된 블루투스 게임패드를 백그라운드에서 씨라이언 7로 중계합니다."
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PhoneControllerActivity.createIntent(this).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, PhoneBridgeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("씨라이언 7 무선 패드 중계 중")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(0, "중계 종료", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sealion_phone_bridge_channel"
        private const val NOTIFICATION_ID = 4701
        private const val ACTION_STOP = "com.sealion.retrohub.ACTION_STOP_PHONE_BRIDGE"

        fun start(context: Context) {
            val intent = Intent(context, PhoneBridgeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, PhoneBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
