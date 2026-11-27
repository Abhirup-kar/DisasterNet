package org.disasternet.app.service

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.disasternet.app.DisasterNetApp
import org.disasternet.app.MainActivity
import org.disasternet.app.R

class MeshRelayService : Service() {

    companion object {
        const val CHANNEL_ID = "disasternet_relay_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START_RELAY = "org.disasternet.app.action.START_RELAY"
        const val ACTION_STOP_RELAY = "org.disasternet.app.action.STOP_RELAY"

        fun start(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, MeshRelayService::class.java).apply {
                action = ACTION_START_RELAY
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MeshRelayService::class.java).apply {
                action = ACTION_STOP_RELAY
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as DisasterNetApp).container
        if (intent?.action == ACTION_STOP_RELAY) {
            container.settingsStore.setRelayEnabled(false)
            container.transport.stopRadio()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildNotification(
            connectedCount = container.transport.connectedEndpoints.value.size,
            queuedCount = 0,
            modeLabel = container.settingsStore.settings.value.dutyCycleMode.name
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
        } catch (_: Exception) {
            container.settingsStore.setRelayEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val settings = container.settingsStore.settings.value
        container.transport.startRadio(settings.alias, settings.dutyCycleMode)
        observeStatusUpdates()
        return START_STICKY
    }

    private fun observeStatusUpdates() {
        statusJob?.cancel()
        val container = (application as DisasterNetApp).container
        val nm = getSystemService(NotificationManager::class.java)
        statusJob = serviceScope.launch {
            combine(
                container.transport.connectedEndpoints,
                container.persistence.messageDao.observeLocalPendingCount(),
                container.settingsStore.settings
            ) { connected, queued, settings ->
                Triple(connected.size, queued, settings.dutyCycleMode.name)
            }.collect { (connectedCount, queuedCount, modeLabel) ->
                nm.notify(
                    NOTIFICATION_ID,
                    buildNotification(connectedCount, queuedCount, modeLabel)
                )
            }
        }
    }

    private fun buildNotification(
        connectedCount: Int,
        queuedCount: Int,
        modeLabel: String
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MeshRelayService::class.java).apply {
                action = ACTION_STOP_RELAY
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_mesh)
            .setContentTitle(getString(R.string.notification_relay_title))
            .setContentText(
                getString(R.string.notification_relay_text, connectedCount, queuedCount, modeLabel)
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notification_stop_action), stopIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        statusJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
