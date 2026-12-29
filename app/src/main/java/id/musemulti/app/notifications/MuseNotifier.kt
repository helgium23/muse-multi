package id.musemulti.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import id.musemulti.app.MainActivity
import id.musemulti.app.R
import id.musemulti.app.core.Lang
import id.musemulti.app.ui.MuseStrings

/** Runtime notification permission helper (Android 13+ POST_NOTIFICATIONS). */
object NotificationPermission {
    fun isGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun requiresRuntimeRequest(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
}

/**
 * Builds and posts the app's notifications. Every notification carries only public, generic
 * information: the account's app display name (title) and a localized generic message body.
 * Chat text, previews, session ids, cookies and tokens are never placed in notifications.
 */
class MuseNotifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannels(strings: MuseStrings) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val monitor = NotificationChannel(
            CHANNEL_MONITOR,
            strings.notifChannelMonitor,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = strings.notifChannelMonitorDesc
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val messages = NotificationChannel(
            CHANNEL_MESSAGES,
            strings.notifChannelMessages,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = strings.notifChannelMessagesDesc
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(monitor)
        nm.createNotificationChannel(messages)
    }

    fun buildMonitorNotification(strings: MuseStrings, eligibleAccounts: Int): Notification {
        ensureChannels(strings)
        val launch = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            MONITOR_NOTIFICATION_ID,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle("Muse Multi")
            .setContentText(strings.notifMonitorText(eligibleAccounts))
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun postMonitor(strings: MuseStrings, eligibleAccounts: Int): Result<Unit> {
        ensureChannels(strings)
        return runCatching { manager.notify(MONITOR_NOTIFICATION_ID, buildMonitorNotification(strings, eligibleAccounts)) }
    }

    /** Posts or refreshes the single notification for [accountId], titled with the account name. */
    fun notifyMessage(accountId: String, accountName: String, lang: Lang, nowMs: Long) {
        val strings = MuseStrings(lang)
        ensureChannels(strings)
        val notification = buildMessageNotification(accountId, accountName, strings, nowMs, silentUpdate = false)
        runCatching { manager.notify(messageNotificationId(accountId), notification) }
    }

    fun cancelMessage(accountId: String) {
        runCatching { manager.cancel(messageNotificationId(accountId)) }
    }

    fun cancelAllMessages() {
        runCatching {
            for (active in manager.activeNotifications) {
                if (isMessageNotificationId(active.id)) manager.cancel(active.id)
            }
        }
    }

    /** If a notification for [accountId] is still showing, refresh its title after a rename. */
    fun updateTitleIfActive(accountId: String, newName: String, lang: Lang) {
        val id = messageNotificationId(accountId)
        val active = runCatching { manager.activeNotifications.firstOrNull { it.id == id } }.getOrNull() ?: return
        val now = active.notification.`when`.takeIf { it > 0 }
            ?: active.postTime.takeIf { it > 0 }
            ?: System.currentTimeMillis()
        val notification = buildMessageNotification(accountId, newName, MuseStrings(lang), now, silentUpdate = true)
        runCatching { manager.notify(id, notification) }
    }

    private fun buildMessageNotification(
        accountId: String,
        accountName: String,
        strings: MuseStrings,
        whenMs: Long,
        silentUpdate: Boolean,
    ): Notification {
        val id = messageNotificationId(accountId)
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_ACCOUNT_ID, accountId)
        }
        val pi = PendingIntent.getActivity(
            context,
            id,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_muse)
            .setContentTitle(accountName)
            .setContentText(strings.notifNewMessage)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setWhen(whenMs)
            .setShowWhen(true)
            .setOnlyAlertOnce(silentUpdate)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setColor(ContextCompat.getColor(context, android.R.color.black))
            .build()
    }

    companion object {
        const val CHANNEL_MONITOR = "muse_monitor"
        const val CHANNEL_MESSAGES = "muse_messages"
        const val MONITOR_NOTIFICATION_ID = 1001
        private const val MESSAGE_ID_BASE = 0x4D550000
        private const val MESSAGE_ID_RANGE = 0x10000

        fun messageNotificationId(accountId: String): Int =
            MESSAGE_ID_BASE + Math.floorMod(accountId.hashCode(), MESSAGE_ID_RANGE)

        fun isMessageNotificationId(id: Int): Boolean =
            id in MESSAGE_ID_BASE until (MESSAGE_ID_BASE + MESSAGE_ID_RANGE)
    }
}
