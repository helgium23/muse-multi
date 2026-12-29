package id.musemulti.app.notifications

import android.Manifest
import android.app.Notification
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import id.musemulti.app.core.Lang
import id.musemulti.app.ui.MuseStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L2 smoke test for the notification surface: generic copy only, one notification per account,
 * rename refreshes the title in place, and the monitor text reflects the eligible count.
 * It never touches chat data, cookies, or tokens.
 */
@RunWith(AndroidJUnit4::class)
class NotifierSmokeTest {

    private fun activeFor(manager: NotificationManagerCompat, id: Int): Notification? =
        manager.activeNotifications.firstOrNull { it.id == id }?.notification

    private fun awaitNotification(manager: NotificationManagerCompat, id: Int, timeoutMs: Long = 3_000): Notification {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            activeFor(manager, id)?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("notification $id was not posted in time")
    }

    private fun awaitTitle(
        manager: NotificationManagerCompat,
        id: Int,
        title: String,
        timeoutMs: Long = 3_000,
    ): Notification {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val notification = activeFor(manager, id)
            if (notification != null &&
                notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title
            ) {
                return notification
            }
            Thread.sleep(50)
        }
        throw AssertionError("notification $id title did not become '$title' in time")
    }

    private fun awaitGone(manager: NotificationManagerCompat, id: Int, timeoutMs: Long = 3_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (activeFor(manager, id) == null) return
            Thread.sleep(50)
        }
        throw AssertionError("notification $id was not cancelled in time")
    }

    @Test
    fun messageNotificationUsesGenericCopyRefreshesTitleAndCancels() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 28) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        val notifier = MuseNotifier(context)
        val manager = NotificationManagerCompat.from(context)

        val accountId = "notifier-smoke-account"
        val id = MuseNotifier.messageNotificationId(accountId)
        assertTrue(MuseNotifier.isMessageNotificationId(id))
        assertTrue(id in 0x4D550000..0x4D55FFFF)
        assertEquals(MuseNotifier.MONITOR_NOTIFICATION_ID, 1001)
        assertTrue(!MuseNotifier.isMessageNotificationId(MuseNotifier.MONITOR_NOTIFICATION_ID))
        assertTrue(MuseNotifier.messageNotificationId("other") != id)

        notifier.cancelMessage(accountId)
        awaitGone(manager, id)
        try {
            val postedAt = 1_700_000_000_000L
            notifier.notifyMessage(accountId, "Akun Uji", Lang.ID, postedAt)
            val first = awaitNotification(manager, id)
            assertEquals(MuseNotifier.CHANNEL_MESSAGES, first.channelId)
            assertEquals("Akun Uji", first.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            assertEquals("Pesan baru masuk", first.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            assertEquals(postedAt, first.`when`)
            assertNotNull(first.contentIntent)
            assertTrue(first.flags and Notification.FLAG_AUTO_CANCEL != 0)
            // Chat content never appears anywhere in the notification extras.
            val allExtras = first.extras.keySet().joinToString("\n") { key ->
                first.extras.get(key)?.toString().orEmpty()
            }
            assertTrue(!allExtras.contains("hatch_sess"))

            // Rename while the notification is visible refreshes the title without changing its id.
            notifier.updateTitleIfActive(accountId, "Akun Baru", Lang.EN)
            val refreshed = awaitTitle(manager, id, "Akun Baru")
            assertEquals("Akun Baru", refreshed.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            assertEquals("New message", refreshed.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            assertEquals(postedAt, refreshed.`when`)

            notifier.cancelMessage(accountId)
            awaitGone(manager, id)
        } finally {
            notifier.cancelMessage(accountId)
        }
    }

    @Test
    fun monitorNotificationTextFollowsEligibleAccountCountAndLanguage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notifier = MuseNotifier(context)

        val idOne = notifier.buildMonitorNotification(MuseStrings(Lang.ID), 1)
        assertEquals(MuseNotifier.CHANNEL_MONITOR, idOne.channelId)
        assertEquals("Muse Multi", idOne.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Memantau 1 akun", idOne.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue(idOne.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(idOne.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)

        val enTwo = notifier.buildMonitorNotification(MuseStrings(Lang.EN), 2)
        assertEquals("Monitoring 2 accounts", enTwo.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        val none = notifier.buildMonitorNotification(MuseStrings(Lang.EN), 0)
        assertEquals("Waiting for an active account", none.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }
}
