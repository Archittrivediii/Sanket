package org.sanket.app.relay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.sanket.app.R
import org.sanket.app.SanketApp
import org.sanket.mesh.BleTransport
import org.sanket.mesh.RadioStatus

private const val CHANNEL = "relay"
private const val NOTIFICATION_ID = 1

/** Keeps the relay running while the screen is off or another app is open. */
class RelayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private lateinit var wakeLock: PowerManager.WakeLock
    private var job: Job? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notify_channel), NotificationManager.IMPORTANCE_LOW),
        )
        // The repeat timers stop when the processor sleeps.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sanket:relay")
        // Keeps the saved position fresh from fixes other apps take, so that it is ready for an SOS.
        (application as SanketApp).position.refresh()
    }

    @SuppressLint("WakelockTimeout") // held for as long as the visible notification is
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val node = (application as SanketApp).node
        try {
            startForeground(
                NOTIFICATION_ID, notification(node.status.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: RuntimeException) { // permission removed, or Android refused a background start
            Log.e("Sanket", "Could not start relaying", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (job == null) {
            wakeLock.acquire()
            job = scope.launch {
                launch { node.status.collect { notifications.notify(NOTIFICATION_ID, notification(it)) } }
                node.run()
            }
        }
        return START_STICKY
    }

    private fun notification(status: RadioStatus): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val text = getString(
            when (status) {
                RadioStatus.LISTENING, RadioStatus.STOPPED -> R.string.notify_listening
                RadioStatus.BLUETOOTH_OFF -> R.string.notify_bluetooth_off
                RadioStatus.NEEDS_PERMISSION -> R.string.notify_permission
                RadioStatus.SCAN_FAILED -> R.string.radio_failed
                RadioStatus.UNSUPPORTED -> R.string.notify_unsupported
            },
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_relay)
            .setContentTitle("Sanket")
            .setContentText(text)
            .setContentIntent(open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /** Call from a visible screen. Does nothing until the Bluetooth permissions are granted. */
        fun start(context: Context) {
            if (BleTransport.isAllowed(context)) context.startForegroundService(Intent(context, RelayService::class.java))
        }
    }
}
