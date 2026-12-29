package id.musemulti.app.gateway

import android.os.Bundle
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import id.musemulti.app.MuseMultiApp
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.session.ProfileNames
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Live read-only verification of the Muse hatch gateway probe against the real account stored
 * in one WebView profile on the emulator.
 *
 * Privacy rules honoured here:
 * - reads the profile cookie header only into memory on the main thread; never logs or stores it;
 * - logs only [ProbeSummary] (booleans, HTTP statuses, counts, structural event names);
 * - performs only read-style gateway calls (unread count, session list, history, subscribe).
 */
@RunWith(AndroidJUnit4::class)
class GatewayProbeLiveTest {

    @Test
    fun probeStoredAccountReadOnly() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as MuseMultiApp

        val accounts = runBlocking { app.container.db.accountDao().getAll() }
        val candidates = accounts.filter { ProfileNames.isValid(it.profileName) }
        val account = candidates.firstOrNull { it.sessionState == SessionStates.ACTIVE }
            ?: candidates.firstOrNull()
        if (account == null) {
            fail("no stored account with a valid WebView profile (accounts=${accounts.size})")
            return
        }

        val cookieHolder = arrayOfNulls<String>(1)
        val profileFound = arrayOf(false)
        instrumentation.runOnMainSync {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return@runOnMainSync
            val profile = ProfileStore.getInstance().getProfile(account.profileName)
            profileFound[0] = profile != null
            cookieHolder[0] = profile?.cookieManager?.getCookie("https://muse.ai")
        }
        assertTrue("multi-profile unsupported or profile missing", profileFound[0])

        val cookie = cookieHolder[0]
        assertNotNull("profile has no muse.ai cookie (not logged in?)", cookie)
        val hasHatchSess = cookie!!.split(';').any { raw ->
            val part = raw.trim()
            part.startsWith("hatch_sess=") && part.substringAfter('=').isNotBlank()
        }
        assertTrue("profile cookie has no hatch_sess", hasHatchSess)

        val summary = MuseGatewayProbe.probe(cookie, subscribeMillis = 6_000L)
        val safe = summary.toString()
        Log.i(TAG, "PROBE_SUMMARY $safe")
        instrumentation.sendStatus(
            2,
            Bundle().apply { putString("probe_summary", safe) },
        )

        assertEquals("probe error (probe=$safe)", null, summary.error)
        assertTrue("auth failed (probe=$safe)", summary.authOk)
        assertTrue("websocket not open (probe=$safe)", summary.wsOpen)
        assertTrue("noise handshake failed (probe=$safe)", summary.handshakeOk)
        assertStatus("chat.unread_count", summary.unreadStatus, 200, safe)
        assertNotNull("unread count missing (probe=$safe)", summary.unreadCount)
        assertStatus("sessions.list", summary.sessionsStatus, 200, safe)
        assertNotNull("sessions count missing (probe=$safe)", summary.sessionsCount)
        assertStatus("chat.history main", summary.historyStatus, 200, safe)
        assertNotNull("main history events missing (probe=$safe)", summary.historyEvents)
        if (summary.sideHistoryStatus != null) {
            assertStatus("chat.history side", summary.sideHistoryStatus, 200, safe)
        }
        assertStatus("chat.subscribe", summary.subscribeStatus, 200, safe)
        assertTrue(
            "chat.subscribe produced no records (probe=$safe)",
            (summary.subscribeRecords ?: 0) >= 1,
        )
    }

    private fun assertStatus(label: String, actual: Int?, expected: Int, safe: String) {
        assertEquals("$label status (probe=$safe)", expected, actual ?: -1)
    }

    private companion object {
        const val TAG = "GatewayProbeLive"
    }
}
