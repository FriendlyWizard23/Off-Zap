package io.github.friendlywizard23.offzap.work

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import io.github.friendlywizard23.offzap.R
import io.github.friendlywizard23.offzap.appGraph
import io.github.friendlywizard23.offzap.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the process alive while [ForegroundWork] has tasks. It does no
 * work itself; it only shows their progress.
 *
 * Off-Zap does not request the notification permission, so on Android 13 and later the
 * notification may only be visible in the list of running apps; the service works either way.
 */
class ArchiveWorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val work = appGraph.work
        // Must come first: a service started with startForegroundService() has to call
        // startForeground() promptly, even if there is nothing left to show.
        if (!promote(work.tasks.value)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!observing) {
            observing = true
            scope.launch {
                work.tasks.conflate().collect { tasks ->
                    if (tasks.isEmpty()) {
                        ServiceCompat.stopForeground(this@ArchiveWorkService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf(lastStartId)
                    } else {
                        promote(tasks)
                        delay(UPDATE_INTERVAL_MS)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+ limits how long data-sync services may run; the operations themselves continue. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun promote(tasks: List<ForegroundWork.Task>): Boolean = try {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(tasks),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        true
    } catch (e: RuntimeException) {
        false
    }

    private fun notification(tasks: List<ForegroundWork.Task>): Notification {
        val manager = NotificationManagerCompat.from(this)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.work_channel_name))
                .setDescription(getString(R.string.work_channel_description))
                .setShowBadge(false)
                .build(),
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val first = tasks.firstOrNull()
        val title = when {
            first == null -> getString(R.string.app_name)
            tasks.size == 1 -> first.title
            else -> "${first.title} (+${tasks.size - 1})"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(first?.text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val fraction = first?.fraction
        if (first != null) {
            if (fraction == null) {
                builder.setProgress(0, 0, true)
            } else {
                builder.setProgress(PROGRESS_MAX, (fraction * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX), false)
            }
        }
        return builder.build()
    }

    private companion object {
        const val CHANNEL_ID = "work"
        const val NOTIFICATION_ID = 1
        const val PROGRESS_MAX = 1000
        const val UPDATE_INTERVAL_MS = 1000L
    }
}
