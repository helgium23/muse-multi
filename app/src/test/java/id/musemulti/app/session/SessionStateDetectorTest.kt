package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.domain.SessionState
import org.junit.Test

/** L0 — login/session state machine (T-SESS-01..15). */
class SessionStateDetectorTest {

    private fun muse(
        url: String? = "https://muse.ai/",
        title: String? = "Muse",
        loginForm: Boolean = false,
        marker: Boolean = false,
        finished: Boolean = true,
        child: Boolean = false,
    ) = SessionSignals(
        url = url,
        title = title,
        hasLoginForm = loginForm,
        hasLoggedInMarker = marker,
        isMainFrameFinished = finished,
        isChildFrame = child,
    )

    @Test
    fun `T-SESS-01 meta auth hosts log out immediately without debounce`() {
        val d = SessionStateDetector(SessionState.ACTIVE)
        val r = d.evaluate(muse(url = "https://auth.meta.com/oauth/authorize?x=1", finished = false), 1L)
        assertThat(r.signal).isEqualTo(SessionSignal.LOGGED_OUT)
        assertThat(r.applied).isTrue()
        assertThat(r.transitionedToLoggedOut).isTrue()
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)

        val d2 = SessionStateDetector(SessionState.ACTIVE)
        val r2 = d2.evaluate(muse(url = "https://accountscenter.meta.com/settings"), 1L)
        assertThat(r2.transitionedToLoggedOut).isTrue()
        assertThat(d2.state).isEqualTo(SessionState.NEEDS_LOGIN)
    }

    @Test
    fun `T-SESS-02 muse login paths log out immediately`() {
        listOf(
            "https://muse.ai/login",
            "https://muse.ai/login/step2",
            "https://muse.ai/signin",
            "https://muse.ai/signin/email",
            "https://muse.ai/auth",
            "https://muse.ai/auth/callback",
        ).forEach { url ->
            val d = SessionStateDetector(SessionState.ACTIVE)
            val r = d.evaluate(muse(url = url, finished = false), 1L)
            assertThat(r.signal).isEqualTo(SessionSignal.LOGGED_OUT)
            assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)
        }
        assertThat(SessionStateDetector.isDirectLogoutUrl("https://muse.ai/login")).isTrue()
        assertThat(SessionStateDetector.isDirectLogoutUrl("https://muse.ai/library")).isFalse()
        assertThat(SessionStateDetector.isDirectLogoutUrl("https://evil.com/login")).isFalse()
        assertThat(SessionStateDetector.isDirectLogoutUrl("https://muse.ai.evil.com/login")).isFalse()
    }

    @Test
    fun `T-SESS-03 logged in marker requires two consecutive signals`() {
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        val first = d.evaluate(muse(marker = true), 1L)
        assertThat(first.signal).isEqualTo(SessionSignal.LOGGED_IN)
        assertThat(first.applied).isFalse()
        assertThat(d.state).isEqualTo(SessionState.PENDING_LOGIN)

        val second = d.evaluate(muse(marker = true), 2L)
        assertThat(second.applied).isTrue()
        assertThat(second.transitionedToActive).isTrue()
        assertThat(second.state).isEqualTo(SessionState.ACTIVE)
        assertThat(d.state).isEqualTo(SessionState.ACTIVE)
    }

    @Test
    fun `T-SESS-04 login form without marker logs out`() {
        val d = SessionStateDetector(SessionState.ACTIVE)
        d.evaluate(muse(loginForm = true), 1L)
        val r = d.evaluate(muse(loginForm = true), 2L)
        assertThat(r.signal).isEqualTo(SessionSignal.LOGGED_OUT)
        assertThat(r.transitionedToLoggedOut).isTrue()
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)
    }

    @Test
    fun `T-SESS-05 both markers is indeterminate`() {
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        val r = d.evaluate(muse(loginForm = true, marker = true), 1L)
        assertThat(r.signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(r.applied).isFalse()
        assertThat(d.state).isEqualTo(SessionState.PENDING_LOGIN)
        assertThat(d.pendingCount).isEqualTo(0)
    }

    @Test
    fun `T-SESS-06 non muse frames loading blank and child frames are indeterminate`() {
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        assertThat(d.evaluate(muse(url = "about:blank", finished = false), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(marker = true, finished = false), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(url = "https://evil.com/", marker = true), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(url = "https://muse.ai.evil.com/", marker = true), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(marker = true, child = true), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(url = null, marker = true), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.evaluate(muse(url = "not a url", marker = true), 1L).signal).isEqualTo(SessionSignal.INDETERMINATE)
        assertThat(d.state).isEqualTo(SessionState.PENDING_LOGIN)
    }

    @Test
    fun `T-SESS-07 debounce second consecutive signal applies`() {
        val d = SessionStateDetector(SessionState.NEEDS_LOGIN)
        d.evaluate(muse(marker = true), 1L)
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)
        assertThat(d.pendingCount).isEqualTo(1)
        d.evaluate(muse(marker = true), 2L)
        assertThat(d.state).isEqualTo(SessionState.ACTIVE)
        assertThat(d.pendingSignal).isNull()
    }

    @Test
    fun `T-SESS-08 indeterminate interrupts a streak`() {
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        d.evaluate(muse(marker = true), 1L)
        d.evaluate(muse(url = "about:blank", finished = false), 2L)
        val r = d.evaluate(muse(marker = true), 3L)
        assertThat(r.applied).isFalse()
        assertThat(d.state).isEqualTo(SessionState.PENDING_LOGIN)
    }

    @Test
    fun `T-SESS-09 forbidden transitions never produce PENDING_LOGIN`() {
        // ACTIVE + logout → NEEDS_LOGIN, never PENDING.
        val active = SessionStateDetector(SessionState.ACTIVE)
        active.evaluate(muse(url = "https://muse.ai/login"), 1L)
        assertThat(active.state).isEqualTo(SessionState.NEEDS_LOGIN)
        // NEEDS_LOGIN + logout signal stays NEEDS_LOGIN.
        val needs = SessionStateDetector(SessionState.NEEDS_LOGIN)
        val r = needs.evaluate(muse(url = "https://muse.ai/login"), 1L)
        assertThat(r.applied).isTrue()
        assertThat(r.transitionedToLoggedOut).isFalse()
        assertThat(needs.state).isEqualTo(SessionState.NEEDS_LOGIN)
        // PENDING + login form stays PENDING.
        val pending = SessionStateDetector(SessionState.PENDING_LOGIN)
        val rp = pending.evaluate(muse(loginForm = true), 1L)
        assertThat(rp.transitionedToLoggedOut).isFalse()
        assertThat(pending.state).isEqualTo(SessionState.PENDING_LOGIN)
    }

    @Test
    fun `T-SESS-10 logout from active needs two signals unless url is direct`() {
        val d = SessionStateDetector(SessionState.ACTIVE)
        val one = d.evaluate(muse(loginForm = true), 1L)
        assertThat(one.applied).isFalse()
        assertThat(d.state).isEqualTo(SessionState.ACTIVE)
        val two = d.evaluate(muse(loginForm = true), 2L)
        assertThat(two.applied).isTrue()
        assertThat(two.transitionedToLoggedOut).isTrue()
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)

        val d2 = SessionStateDetector(SessionState.ACTIVE)
        val direct = d2.evaluate(muse(url = "https://muse.ai/login"), 1L)
        assertThat(direct.transitionedToLoggedOut).isTrue()
        assertThat(d2.state).isEqualTo(SessionState.NEEDS_LOGIN)
    }

    @Test
    fun `T-SESS-11 login callback fires once per transition`() {
        var count = 0
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        d.addOnLoginDetected { count++ }
        d.evaluate(muse(marker = true), 1L)
        assertThat(count).isEqualTo(0)
        d.evaluate(muse(marker = true), 2L)
        assertThat(count).isEqualTo(1)
        // Repeated logged-in signals do not fire again.
        d.evaluate(muse(marker = true), 3L)
        d.evaluate(muse(marker = true), 4L)
        assertThat(count).isEqualTo(1)
        // Logout then login again fires again.
        d.evaluate(muse(url = "https://muse.ai/login"), 5L)
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)
        d.evaluate(muse(marker = true), 6L)
        d.evaluate(muse(marker = true), 7L)
        assertThat(d.state).isEqualTo(SessionState.ACTIVE)
        assertThat(count).isEqualTo(2)
    }

    @Test
    fun `T-SESS-12 forceActive manual fallback`() {
        var count = 0
        val pending = SessionStateDetector(SessionState.PENDING_LOGIN)
        pending.addOnLoginDetected { count++ }
        assertThat(pending.forceActive()).isTrue()
        assertThat(pending.state).isEqualTo(SessionState.ACTIVE)
        assertThat(count).isEqualTo(1)
        assertThat(pending.forceActive()).isFalse()
        assertThat(count).isEqualTo(1)

        val needs = SessionStateDetector(SessionState.NEEDS_LOGIN)
        needs.addOnLoginDetected { count++ }
        assertThat(needs.forceActive()).isTrue()
        assertThat(needs.state).isEqualTo(SessionState.ACTIVE)
        assertThat(count).isEqualTo(2)

        // A pending streak is cleared by forceActive.
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        d.evaluate(muse(loginForm = true), 1L)
        d.forceActive()
        assertThat(d.pendingSignal).isNull()
        assertThat(d.pendingCount).isEqualTo(0)
    }

    @Test
    fun `T-SESS-13 two detectors are independent`() {
        val a = SessionStateDetector(SessionState.PENDING_LOGIN)
        val b = SessionStateDetector(SessionState.ACTIVE)
        a.evaluate(muse(marker = true), 1L)
        a.evaluate(muse(marker = true), 2L)
        b.evaluate(muse(url = "https://muse.ai/login"), 1L)
        assertThat(a.state).isEqualTo(SessionState.ACTIVE)
        assertThat(b.state).isEqualTo(SessionState.NEEDS_LOGIN)
    }

    @Test
    fun `T-SESS-14 indeterminate scheduling stops after three retries`() {
        val d = SessionStateDetector(SessionState.PENDING_LOGIN)
        (1..3).forEach { i ->
            val r = d.evaluate(muse(url = "about:blank", finished = false), i.toLong())
            assertThat(r.retryScheduled).isTrue()
            assertThat(r.applied).isFalse()
        }
        val fourth = d.evaluate(muse(url = "about:blank", finished = false), 4L)
        assertThat(fourth.retryScheduled).isFalse()
        assertThat(d.indeterminateAttempts).isEqualTo(4)
        assertThat(d.state).isEqualTo(SessionState.PENDING_LOGIN)
        // A valid signal resets the attempts counter.
        d.evaluate(muse(marker = true), 5L)
        assertThat(d.indeterminateAttempts).isEqualTo(0)
    }

    @Test
    fun `T-SESS-15 multilingual titles and selector version are reported`() {
        listOf("Log in to Muse", "Masuk ke Muse", "Sign in – Muse", "LOGIN", "please sign in now", "masuk").forEach {
            assertThat(SessionStateDetector.titleMatchesLogin(it)).isTrue()
        }
        listOf("Muse — Your Personal AI Agent", "Muse AI", "Library", "", null).forEach {
            assertThat(SessionStateDetector.titleMatchesLogin(it)).isFalse()
        }
        // Title alone counts as a login-form signal.
        val d = SessionStateDetector(SessionState.ACTIVE)
        d.evaluate(muse(title = "Masuk ke Muse"), 1L)
        val r = d.evaluate(muse(title = "Masuk ke Muse"), 2L)
        assertThat(r.signal).isEqualTo(SessionSignal.LOGGED_OUT)
        assertThat(d.state).isEqualTo(SessionState.NEEDS_LOGIN)

        val custom = SessionStateDetector().evaluate(muse(marker = true).copy(selectorVersion = 7), 1L)
        assertThat(custom.selectorVersion).isEqualTo(7)
        assertThat(MuseSelectors.VERSION).isEqualTo(MuseScripts.VERSION)
        val probe = MuseScripts.probeScript()
        assertThat(probe).contains("selectorVersion: ${MuseSelectors.VERSION}")
    }
}
