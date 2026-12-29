package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.UpdateStage
import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.testutil.FakeApkDownloader
import id.musemulti.app.testutil.FakeClock
import id.musemulti.app.testutil.FakeInstaller
import id.musemulti.app.testutil.FakeManifestFetcher
import id.musemulti.app.testutil.FakeNetworkMonitor
import id.musemulti.app.testutil.TestCrypto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/**
 * L0 - UpdateManager state machine (T-UPD-SM-01..21).
 * Uses real file-backed DataStore, fake fetcher/downloader/installer/clock, virtual-time delays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateManagerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val key = TestCrypto.generateKey()
    private val manifestUrl = "https://github.com/example/muse-multi/releases/download/update/update.json"
    private val apkBytes = ByteArray(150_000) { (it % 253).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

    private fun payload(
        vc: Int = 2,
        sha: String = apkSha,
        size: Long = apkBytes.size.toLong(),
        mandatory: Boolean = false,
        minSupported: Int = 1,
    ) = TestCrypto.Payload(
        versionCode = vc,
        versionName = "1.$vc.0",
        sha256 = sha,
        sizeBytes = size,
        mandatory = mandatory,
        minSupportedVersionCode = minSupported,
    )

    private fun envelope(p: TestCrypto.Payload = payload()): ByteArray = TestCrypto.signedEnvelope(key, p)

    private fun AppResult<*>.err(): AppError {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        return (this as AppResult.Failure).error
    }

    private fun AppResult<*>.ok() {
        assertThat(this).isInstanceOf(AppResult.Success::class.java)
    }

    private inner class Env(val test: TestScope) {
        val prefsFile: File = File(tmp.newFolder(), "prefs.preferences_pb")
        val updatesDir: File = File(tmp.newFolder(), "updates")
        val clock = FakeClock()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = PreferencesRepository.createForFile(prefsFile, prefsScope)
        val fetcher = FakeManifestFetcher()
        val downloader = FakeApkDownloader(payload = apkBytes)
        val installer = FakeInstaller()
        val network = FakeNetworkMonitor()
        var currentVc = 1

        fun manager(
            ioDispatcher: CoroutineDispatcher = StandardTestDispatcher(test.testScheduler),
            scope: CoroutineScope = test.backgroundScope,
            url: String = manifestUrl,
            publicKey: String = key.publicSpkiB64,
        ): UpdateManager = UpdateManager(
            scope = scope,
            clock = clock,
            prefs = prefs,
            fetcher = fetcher,
            downloader = downloader,
            installer = installer,
            network = network,
            manifestUrl = url,
            publicKeyBase64 = publicKey,
            allowedHosts = GitHubHosts.DEFAULT,
            currentVersionCode = { currentVc },
            updatesDir = updatesDir,
            ioDispatcher = ioDispatcher,
        )

        fun collectStates(m: UpdateManager): MutableList<UpdateState> {
            val states = mutableListOf<UpdateState>()
            test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) { m.state.toList(states) }
            return states
        }

        fun collectFeedback(m: UpdateManager): MutableList<UpdateFeedback> {
            val feedback = mutableListOf<UpdateFeedback>()
            test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) { m.feedback.toList(feedback) }
            return feedback
        }

        fun close() {
            prefsScope.cancel()
        }
    }

    private fun TestScope.env(): Env = Env(this)

    private fun apkFile(env: Env, vc: Int = 2) = File(env.updatesDir, "muse-multi-$vc.apk")
    private fun partFile(env: Env, vc: Int = 2) = File(env.updatesDir, "muse-multi-$vc.apk.part")

    /** Polls real IO (DataStore) while running only tasks scheduled at current virtual time. */
    private suspend fun TestScope.awaitState(m: UpdateManager, expected: UpdateState, timeoutMs: Long = 5_000) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (m.state.value != expected) {
            testScheduler.runCurrent()
            if (m.state.value == expected) break
            if (System.nanoTime() > deadline) throw AssertionError("Timed out waiting for $expected; state=${m.state.value}")
            Thread.sleep(1)
        }
    }

    // =================================================================== checks
    @Test
    fun `T-UPD-SM-01 auto check runs when last check is at least 24h old online and enabled`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            env.prefs.setLastUpdateCheckAt(env.clock.now - UpdateManager.AUTO_INTERVAL_MS) // exactly 24h => stale
            m.check(manual = false).ok()
            assertThat(env.fetcher.urls).containsExactly(manifestUrl)
            val st = m.state.value as UpdateState.Available
            assertThat(st.info.versionCode).isEqualTo(2)
            assertThat(st.hidden).isFalse()
            assertThat(st.mandatory).isFalse()
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(env.clock.now)

            // Up to date result via auto check: state flips to UpToDate, then Idle after the visible window.
            env.clock.advance(25 * 60 * 60 * 1000L)
            env.currentVc = 2
            val m2 = env.manager()
            val states = env.collectStates(m2)
            val t0 = testScheduler.currentTime
            m2.check(manual = false).ok()
            assertThat(env.fetcher.urls).hasSize(2)
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(env.clock.now)
            val tail = states.takeLast(3)
            assertThat(tail[0]).isEqualTo(UpdateState.Checking)
            assertThat(tail[1]).isEqualTo(UpdateState.UpToDate)
            assertThat(tail[2]).isEqualTo(UpdateState.Idle)
            assertThat(testScheduler.currentTime - t0).isEqualTo(UpdateManager.UP_TO_DATE_VISIBLE_MS)
            assertThat(m2.state.value).isEqualTo(UpdateState.Idle)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-02 auto check skips when fresh disabled or offline without touching lastUpdateCheckAt`() = runTest {
        val env = env()
        try {
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))

            // (a) less than 24h since last check
            val recent = env.clock.now - (UpdateManager.AUTO_INTERVAL_MS - 1)
            env.prefs.setLastUpdateCheckAt(recent)
            val m1 = env.manager()
            m1.check(manual = false).ok()
            assertThat(env.fetcher.urls).isEmpty()
            assertThat(m1.state.value).isEqualTo(UpdateState.Idle)
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(recent)

            // (b) autoCheckUpdate = false
            env.prefs.setAutoCheckUpdate(false)
            env.prefs.setLastUpdateCheckAt(0L)
            val m2 = env.manager()
            m2.check(manual = false).ok()
            assertThat(env.fetcher.urls).isEmpty()
            assertThat(m2.state.value).isEqualTo(UpdateState.Idle)
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(0L)

            // (c) offline
            env.prefs.setAutoCheckUpdate(true)
            env.network.online = false
            val m3 = env.manager()
            m3.check(manual = false).ok()
            assertThat(env.fetcher.urls).isEmpty()
            assertThat(m3.state.value).isEqualTo(UpdateState.Idle)
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(0L)

            // (d) online again with stale timestamp: the (fresh) manager now runs the check.
            env.network.online = true
            val m4 = env.manager()
            m4.check(manual = false).ok()
            assertThat(env.fetcher.urls).hasSize(1)
            assertThat(m4.state.value).isInstanceOf(UpdateState.Available::class.java)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-03 onColdStart auto check happens only once per process`() = runTest {
        val env = env()
        try {
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m = env.manager()
            m.onColdStart()
            assertThat(env.fetcher.urls).hasSize(1)
            assertThat(m.state.value).isInstanceOf(UpdateState.Available::class.java)
            // Second onColdStart in the same process: no second automatic check.
            m.onColdStart()
            assertThat(env.fetcher.urls).hasSize(1)
            m.check(manual = false).ok()
            assertThat(env.fetcher.urls).hasSize(1)
            // Manual check still works.
            m.check(manual = true).ok()
            assertThat(env.fetcher.urls).hasSize(2)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-04 manual check ignores throttle and dismissal and UpToDate lasts exactly 2s then Idle`() = runTest {
        val env = env()
        try {
            // Available case: fresh timestamp + dismissed version + auto-check disabled.
            env.prefs.setLastUpdateCheckAt(env.clock.now)
            env.prefs.setDismissedUpdateVersionCode(2)
            env.prefs.setAutoCheckUpdate(false)
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m1 = env.manager()
            val fb1 = env.collectFeedback(m1)
            m1.check(manual = true).ok()
            val st = m1.state.value as UpdateState.Available
            assertThat(st.info.versionCode).isEqualTo(2)
            assertThat(st.hidden).isFalse() // manual check shows it again in this process
            assertThat(fb1).containsExactly(UpdateFeedback.AvailableManual(st.info))
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(env.clock.now)

            // UpToDate case with virtual-time stepping (2s window).
            env.clock.advance(123L)
            env.currentVc = 2
            val m2 = env.manager()
            val fb2 = env.collectFeedback(m2)
            val states = env.collectStates(m2)
            val t0 = testScheduler.currentTime
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val job = backgroundScope.launch { m2.check(manual = true) }
            awaitState(m2, UpdateState.UpToDate)
            assertThat(testScheduler.currentTime - t0).isEqualTo(0L)
            assertThat(fb2).containsExactly(UpdateFeedback.UpToDateManual)
            // Note: no real-IO suspension (e.g. prefs.current()) while the 2s virtual timer is armed:
            // runTest auto-advances virtual time while the test body waits on real dispatchers, which
            // would fire the UpToDate -> Idle timer early. The pref assertion is done after the window.
            testScheduler.advanceTimeBy(1_999)
            testScheduler.runCurrent()
            assertThat(m2.state.value).isEqualTo(UpdateState.UpToDate)
            assertThat(testScheduler.currentTime - t0).isEqualTo(1_999L)
            testScheduler.advanceTimeBy(1)
            testScheduler.runCurrent()
            assertThat(m2.state.value).isEqualTo(UpdateState.Idle)
            assertThat(testScheduler.currentTime - t0).isEqualTo(2_000L)
            job.join()
            assertThat(states.takeLast(3)).containsExactly(UpdateState.Checking, UpdateState.UpToDate, UpdateState.Idle).inOrder()
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(env.clock.now)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-05 manual check failure sets Failed CHECK keeps lastUpdateCheckAt and emits feedback`() = runTest {
        val env = env()
        try {
            env.prefs.setLastUpdateCheckAt(123L)
            val m = env.manager()
            val fb = env.collectFeedback(m)
            env.fetcher.result = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            val res = m.check(manual = true)
            assertThat(res.err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.CHECK, UpdateErrorCode.NETWORK, retryable = true))
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(123L)
            assertThat(fb).containsExactly(UpdateFeedback.Error(UpdateStage.CHECK, UpdateErrorCode.NETWORK))

            // Invalid signature manifest: non-retryable failure.
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)).also { it[it.lastIndex - 5] = (it[it.lastIndex - 5] + 1).toByte() })
            val res2 = m.check(manual = true)
            assertThat(res2.err()).isInstanceOf(AppError.UpdateRejected::class.java)
            val st2 = m.state.value as UpdateState.Failed
            assertThat(st2.stage).isEqualTo(UpdateStage.CHECK)
            assertThat(st2.retryable).isFalse()
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(123L)
            assertThat(fb).hasSize(2)

            // Fetcher throws: mapped to retryable network failure.
            env.fetcher.onFetch = { throw java.io.IOException("boom") }
            val res3 = m.check(manual = true)
            assertThat(res3.err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.CHECK, UpdateErrorCode.NETWORK, retryable = true))
            assertThat(env.prefs.current().lastUpdateCheckAt).isEqualTo(123L)

            // Non-manual check with network error does not emit feedback.
            env.fetcher.onFetch = null
            val fb4 = env.collectFeedback(m)
            val m2 = env.manager() // fresh autoChecked
            env.prefs.setLastUpdateCheckAt(0L)
            val res4 = m2.check(manual = false)
            assertThat(res4.err()).isInstanceOf(AppError.UpdateRejected::class.java)
            assertThat(fb4).isEmpty()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-05 manual check with blank manifest URL or public key fails as URL_NOT_ALLOWED non-retryable`() = runTest {
        val env = env()
        try {
            val m = env.manager(url = " ")
            assertThat(m.check(manual = true).err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.URL_NOT_ALLOWED, retryable = false))
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.CHECK, UpdateErrorCode.URL_NOT_ALLOWED, retryable = false))
            val m2 = env.manager(publicKey = "")
            assertThat(m2.check(manual = true).err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.URL_NOT_ALLOWED, retryable = false))
            // Automatic check with missing configuration silently stays Idle.
            val m3 = env.manager(url = "")
            m3.check(manual = false).ok()
            assertThat(m3.state.value).isEqualTo(UpdateState.Idle)
            assertThat(env.fetcher.urls).isEmpty()
        } finally {
            env.close()
        }
    }

    // =================================================================== dismiss
    @Test
    fun `T-UPD-SM-06 dismiss hides available version persistently and manual check ignores dismissal`() = runTest {
        val env = env()
        try {
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m1 = env.manager()
            m1.check(manual = false).ok()
            val available = m1.state.value as UpdateState.Available
            assertThat(available.hidden).isFalse()
            assertThat(m1.dismiss()).isEqualTo(AppResult.Success(Unit))
            assertThat(m1.state.value).isEqualTo(available.copy(hidden = true))
            assertThat(env.prefs.current().dismissedUpdateVersionCode).isEqualTo(2)

            // Restart: new manager, stale timestamp -> auto check finds the same version but hidden.
            env.clock.advance(25 * 60 * 60 * 1000L)
            val m2 = env.manager()
            m2.check(manual = false).ok()
            val afterRestart = m2.state.value as UpdateState.Available
            assertThat(afterRestart.info.versionCode).isEqualTo(2)
            assertThat(afterRestart.hidden).isTrue()

            // Manual check in that process shows it again.
            m2.check(manual = true).ok()
            assertThat((m2.state.value as UpdateState.Available).hidden).isFalse()
            // Preferences still remember the dismissal for the next process.
            assertThat(env.prefs.current().dismissedUpdateVersionCode).isEqualTo(2)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-07 a newer version than the dismissed one is shown again`() = runTest {
        val env = env()
        try {
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m1 = env.manager()
            m1.check(manual = false).ok()
            m1.dismiss().ok()
            assertThat(env.prefs.current().dismissedUpdateVersionCode).isEqualTo(2)

            env.clock.advance(25 * 60 * 60 * 1000L)
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 3, size = apkBytes.size.toLong())))
            val m2 = env.manager()
            m2.check(manual = false).ok()
            val st = m2.state.value as UpdateState.Available
            assertThat(st.info.versionCode).isEqualTo(3)
            assertThat(st.hidden).isFalse()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-08 dismiss mandatory version fails and keeps state`() = runTest {
        val env = env()
        try {
            // Explicit mandatory flag.
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2, mandatory = true)))
            val m1 = env.manager()
            m1.check(manual = false).ok()
            val st1 = m1.state.value as UpdateState.Available
            assertThat(st1.mandatory).isTrue()
            assertThat(m1.dismiss().err()).isEqualTo(AppError.CannotDismissMandatory)
            assertThat(m1.state.value).isEqualTo(st1)
            assertThat(env.prefs.current().dismissedUpdateVersionCode).isEqualTo(0)

            // Forced mandatory via minSupportedVersionCode > current (mandatory=false).
            env.clock.advance(25 * 60 * 60 * 1000L)
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2, mandatory = false, minSupported = 2)))
            val m2 = env.manager()
            m2.check(manual = false).ok()
            val st2 = m2.state.value as UpdateState.Available
            assertThat(st2.mandatory).isTrue()
            assertThat(st2.info.mandatory).isFalse()
            assertThat(m2.dismiss().err()).isEqualTo(AppError.CannotDismissMandatory)
            assertThat(m2.state.value).isEqualTo(st2)
            assertThat(env.prefs.current().dismissedUpdateVersionCode).isEqualTo(0)

            // Dismiss in any other state is an invalid-state failure.
            val m3 = env.manager()
            assertThat(m3.dismiss().err()).isEqualTo(AppError.Unexpected("invalid_state"))
        } finally {
            env.close()
        }
    }

    // =================================================================== check while busy
    @Test
    fun `T-UPD-SM-09 check during Checking or Downloading is ignored and keeps a single job`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            // --- Checking ---
            val checkGate = CompletableDeferred<Unit>()
            var fetchCalls = 0
            env.fetcher.onFetch = {
                fetchCalls++
                checkGate.await()
                AppResult.Success(envelope(payload(vc = 2)))
            }
            val first = backgroundScope.launch { m.check(manual = true) }
            awaitState(m, UpdateState.Checking)
            assertThat(m.check(manual = true)).isEqualTo(AppResult.Success(Unit))
            assertThat(m.check(manual = false)).isEqualTo(AppResult.Success(Unit))
            assertThat(fetchCalls).isEqualTo(1)
            checkGate.complete(Unit)
            first.join()
            assertThat(m.state.value).isInstanceOf(UpdateState.Available::class.java)
            assertThat(env.fetcher.urls).hasSize(1)

            // --- Downloading ---
            env.downloader.gate = CompletableDeferred()
            val dl = backgroundScope.launch { m.download() }
            awaitState(m, UpdateState.Downloading(0, 0, apkBytes.size.toLong()))
            assertThat(m.check(manual = true)).isEqualTo(AppResult.Success(Unit))
            assertThat(m.check(manual = false)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.fetcher.urls).hasSize(1)
            assertThat(env.downloader.calls).hasSize(1)
            env.downloader.gate!!.complete(Unit)
            dl.join()
            assertThat(m.state.value).isInstanceOf(UpdateState.ReadyToInstall::class.java)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-09 check during Verifying is ignored using a manually driven IO dispatcher`() = runTest {
        val env = env()
        try {
            val manualIo = ManualDispatcher()
            val m = env.manager(ioDispatcher = manualIo)
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()
            assertThat(m.state.value).isInstanceOf(UpdateState.Available::class.java)

            val dl = backgroundScope.launch { m.download() }
            testScheduler.runCurrent()
            assertThat(m.state.value).isEqualTo(UpdateState.Downloading(0, 0, apkBytes.size.toLong()))
            manualIo.runAll() // part cleanup on IO
            testScheduler.runCurrent() // downloader runs (writes file) -> Verifying -> hash scheduled on IO
            assertThat(m.state.value).isEqualTo(UpdateState.Verifying)

            assertThat(m.check(manual = true)).isEqualTo(AppResult.Success(Unit))
            assertThat(m.check(manual = false)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.fetcher.urls).hasSize(1)
            assertThat(env.downloader.calls).hasSize(1)
            assertThat(apkFile(env).exists()).isFalse() // not yet moved into place

            // Hash matches -> rename on IO -> ReadyToInstall.
            manualIo.runAll()
            testScheduler.runCurrent()
            manualIo.runAll()
            testScheduler.runCurrent()
            dl.join()
            assertThat(m.state.value).isInstanceOf(UpdateState.ReadyToInstall::class.java)
            assertThat(apkFile(env).exists()).isTrue()
            assertThat(apkFile(env).readBytes()).isEqualTo(apkBytes)
        } finally {
            env.close()
        }
    }

    // =================================================================== download
    @Test
    fun `T-UPD-SM-10 download success reports monotonic progress and produces ReadyToInstall`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            val states = env.collectStates(m)
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()
            val info = (m.state.value as UpdateState.Available).info

            val res = m.download()
            assertThat(res).isEqualTo(AppResult.Success(Unit))
            assertThat(m.state.value).isEqualTo(UpdateState.ReadyToInstall(info, needsPermission = false))
            assertThat(apkFile(env, 2).exists()).isTrue()
            assertThat(apkFile(env, 2).readBytes()).isEqualTo(apkBytes)
            assertThat(partFile(env, 2).exists()).isFalse()
            assertThat(env.downloader.calls).hasSize(1)
            assertThat(env.downloader.calls[0].first).isEqualTo(info.apkUrl)
            assertThat(env.downloader.calls[0].third).isEqualTo(info.sizeBytes)
            assertThat(env.installer.installed).isEmpty()

            val downloading = states.filterIsInstance<UpdateState.Downloading>()
            assertThat(downloading.first()).isEqualTo(UpdateState.Downloading(0, 0, apkBytes.size.toLong()))
            assertThat(downloading.last()).isEqualTo(UpdateState.Downloading(100, apkBytes.size.toLong(), apkBytes.size.toLong()))
            var lastPct = -1
            var lastBytes = -1L
            for (s in downloading) {
                assertThat(s.percent).isAtLeast(0)
                assertThat(s.percent).isAtMost(100)
                assertThat(s.percent).isAtLeast(lastPct)
                assertThat(s.bytesRead).isAtLeast(lastBytes)
                assertThat(s.bytesRead).isAtMost(s.totalBytes)
                assertThat(s.totalBytes).isEqualTo(apkBytes.size.toLong())
                lastPct = s.percent
                lastBytes = s.bytesRead
            }
            assertThat(downloading.any { it.percent == 100 }).isTrue()
            // Verifying is reported before ReadyToInstall.
            val verifyingIdx = states.indexOf(UpdateState.Verifying)
            val readyIdx = states.indexOfFirst { it is UpdateState.ReadyToInstall }
            assertThat(verifyingIdx).isAtLeast(0)
            assertThat(readyIdx).isGreaterThan(verifyingIdx)

            // needsPermission reflects installer.canRequestPackageInstalls() at download completion.
            val env2 = env()
            try {
                val m2 = env2.manager()
                env2.installer.canInstall = false
                env2.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
                m2.check(manual = true).ok()
                assertThat(m2.download()).isEqualTo(AppResult.Success(Unit))
                val ready = m2.state.value as UpdateState.ReadyToInstall
                assertThat(ready.needsPermission).isTrue()
                assertThat(ready.info.versionCode).isEqualTo(2)
            } finally {
                env2.close()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-11 downloaded hash mismatch fails at VERIFY retryable and deletes the file`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2, sha = "b".repeat(64))))
            m.check(manual = true).ok()
            val res = m.download()
            assertThat(res.err()).isInstanceOf(AppError.UpdateRejected::class.java)
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.VERIFY, UpdateErrorCode.HASH_MISMATCH, retryable = true))
            assertThat(apkFile(env, 2).exists()).isFalse()
            assertThat(partFile(env, 2).exists()).isFalse()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-12 size mismatch shorter or longer fails and deletes files`() = runTest {
        val env = env()
        try {
            // Shorter: manifest expects more bytes than the downloader wrote.
            val m = env.manager()
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2, size = apkBytes.size.toLong() + 10)))
            m.check(manual = true).ok()
            val res = m.download()
            assertThat(res.err()).isInstanceOf(AppError.UpdateRejected::class.java)
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.VERIFY, UpdateErrorCode.SIZE_MISMATCH, retryable = true))
            assertThat(apkFile(env, 2).exists()).isFalse()
            assertThat(partFile(env, 2).exists()).isFalse()

            // Longer: downloader writes more bytes than the manifest declared.
            val env2 = env()
            try {
                val m2 = env2.manager()
                env2.fetcher.result = AppResult.Success(envelope(payload(vc = 2, size = apkBytes.size.toLong() - 100)))
                m2.check(manual = true).ok()
                val res2 = m2.download()
                assertThat(res2.err()).isInstanceOf(AppError.UpdateRejected::class.java)
                assertThat(m2.state.value).isEqualTo(UpdateState.Failed(UpdateStage.VERIFY, UpdateErrorCode.SIZE_MISMATCH, retryable = true))
                assertThat(apkFile(env2, 2).exists()).isFalse()
                assertThat(partFile(env2, 2).exists()).isFalse()
            } finally {
                env2.close()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-13 downloader HTTP failure fails at DOWNLOAD retryable and deletes part`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()
            for (code in listOf("404", "500")) {
                env.downloader.result = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.HTTP, retryable = true, detail = code))
                env.downloader.onDownload = { _, part, _, _ ->
                    part.parentFile?.mkdirs()
                    part.writeBytes(ByteArray(1024))
                    AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.HTTP, retryable = true, detail = code))
                }
                val res = m.download()
                assertThat(res.err()).isInstanceOf(AppError.UpdateRejected::class.java)
                assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.DOWNLOAD, UpdateErrorCode.HTTP, retryable = true))
                assertThat(partFile(env, 2).exists()).isFalse()
                assertThat(apkFile(env, 2).exists()).isFalse()
                // Back to Available via a fresh check before the next iteration.
                env.downloader.onDownload = null
                m.check(manual = true).ok()
                assertThat(m.state.value).isInstanceOf(UpdateState.Available::class.java)
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-14 dropped connection mid-download deletes part and retry starts from zero`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()
            env.downloader.onDownload = { _, part, _, onProgress ->
                part.parentFile?.mkdirs()
                part.writeBytes(apkBytes.copyOfRange(0, 40_000))
                onProgress(40_000, apkBytes.size.toLong())
                AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            }
            val res = m.download()
            assertThat(res.err()).isInstanceOf(AppError.UpdateRejected::class.java)
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.DOWNLOAD, UpdateErrorCode.NETWORK, retryable = true))
            assertThat(partFile(env, 2).exists()).isFalse()
            assertThat(apkFile(env, 2).exists()).isFalse()

            // Retry: re-downloads from scratch (no resume); second call is a fresh full download.
            env.downloader.onDownload = null
            val retried = m.retry()
            assertThat(retried).isEqualTo(AppResult.Success(Unit))
            assertThat(env.downloader.calls).hasSize(2)
            assertThat(m.state.value).isInstanceOf(UpdateState.ReadyToInstall::class.java)
            assertThat(apkFile(env, 2).readBytes()).isEqualTo(apkBytes)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-15 cancelDownload while downloading resets to Idle and deletes part and other states are ignored`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            assertThat(m.cancelDownload()).isFalse() // Idle
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()
            assertThat(m.cancelDownload()).isFalse() // Available

            env.downloader.gate = CompletableDeferred()
            env.downloader.onDownload = { _, part, _, onProgress ->
                part.parentFile?.mkdirs()
                part.writeBytes(apkBytes.copyOfRange(0, 32_000))
                onProgress(32_000, apkBytes.size.toLong())
                env.downloader.gate!!.await()
                AppResult.Success(Unit)
            }
            val dl = backgroundScope.launch { m.download() }
            awaitState(m, UpdateState.Downloading(21, 32_000, apkBytes.size.toLong()))
            assertThat(partFile(env, 2).exists()).isTrue()
            assertThat(m.cancelDownload()).isTrue()
            assertThat(m.state.value).isEqualTo(UpdateState.Idle)
            assertThat(m.cancelDownload()).isFalse() // already Idle
            dl.join()
            assertThat(partFile(env, 2).exists()).isFalse()
            assertThat(apkFile(env, 2).exists()).isFalse()
            assertThat(m.state.value).isEqualTo(UpdateState.Idle)

            // A new download after cancellation works normally (downloadJob was released).
            env.downloader.onDownload = null
            env.downloader.gate = null
            m.check(manual = true).ok()
            assertThat(m.download()).isEqualTo(AppResult.Success(Unit))
            assertThat(m.state.value).isInstanceOf(UpdateState.ReadyToInstall::class.java)
            assertThat(m.cancelDownload()).isFalse() // ReadyToInstall
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-16 download before Available fails and double download keeps a single job`() = runTest {
        val env = env()
        try {
            val m = env.manager()
            assertThat(m.download().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            m.check(manual = true).ok()

            env.downloader.gate = CompletableDeferred()
            val first = backgroundScope.launch { m.download() }
            awaitState(m, UpdateState.Downloading(0, 0, apkBytes.size.toLong()))
            // While a download is running the state is Downloading, so a second tap is rejected as invalid state.
            val second = m.download()
            assertThat(second.err()).isEqualTo(AppError.Unexpected("invalid_state"))
            assertThat(env.downloader.calls).hasSize(1)
            env.downloader.gate!!.complete(Unit)
            first.join()
            assertThat(m.state.value).isInstanceOf(UpdateState.ReadyToInstall::class.java)
            assertThat(env.downloader.calls).hasSize(1)
            // ReadyToInstall is not Available: download is rejected as invalid state.
            assertThat(m.download().err()).isEqualTo(AppError.Unexpected("invalid_state"))
        } finally {
            env.close()
        }
    }

    // =================================================================== install
    @Test
    fun `T-UPD-SM-17 install with permission launches installer with cached apk and enters Installing`() = runTest {
        val env = env()
        try {
            env.installer.canInstall = true
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m = env.manager()
            // Outside ReadyToInstall install() is rejected.
            assertThat(m.install().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            m.check(manual = true).ok()
            assertThat(m.install().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            m.download().ok()

            val info = (m.state.value as UpdateState.ReadyToInstall).info
            assertThat((m.state.value as UpdateState.ReadyToInstall).needsPermission).isFalse()
            val res = m.install()
            assertThat(res).isEqualTo(AppResult.Success(Unit))
            assertThat(env.installer.installed).containsExactly(apkFile(env, 2))
            assertThat(env.installer.installed.single().name).isEqualTo("muse-multi-2.apk")
            assertThat(env.installer.installed.single().parentFile).isEqualTo(env.updatesDir)
            assertThat(m.state.value).isEqualTo(UpdateState.Installing(info))
            assertThat(env.installer.openSettingsCalls).isEqualTo(0)
            // install() again while Installing is invalid.
            assertThat(m.install().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            assertThat(env.installer.installed).hasSize(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-18 install without permission opens settings then onInstallPermissionResult retries`() = runTest {
        val env = env()
        try {
            env.installer.canInstall = false
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m = env.manager()
            // Reopening the system permission screen is only valid while awaiting the grant.
            assertThat(m.openInstallPermissionSettings().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            assertThat(env.installer.openSettingsCalls).isEqualTo(0)
            m.check(manual = true).ok()
            m.download().ok()
            assertThat(m.openInstallPermissionSettings().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            val ready = m.state.value as UpdateState.ReadyToInstall
            assertThat(ready.needsPermission).isTrue()

            assertThat(m.install()).isEqualTo(AppResult.Success(Unit))
            assertThat(env.installer.openSettingsCalls).isEqualTo(1)
            assertThat(env.installer.installed).isEmpty()
            assertThat(m.state.value).isEqualTo(UpdateState.AwaitingInstallPermission(ready.info))

            // "Buka Izin" from AwaitingInstallPermission reopens system settings and keeps state.
            assertThat(m.openInstallPermissionSettings()).isEqualTo(AppResult.Success(Unit))
            assertThat(env.installer.openSettingsCalls).isEqualTo(2)
            assertThat(m.state.value).isEqualTo(UpdateState.AwaitingInstallPermission(ready.info))
            assertThat(env.installer.installed).isEmpty()

            // Still not granted: stays in AwaitingInstallPermission, no installer launch.
            assertThat(m.onInstallPermissionResult()).isEqualTo(AppResult.Success(Unit))
            assertThat(m.state.value).isEqualTo(UpdateState.AwaitingInstallPermission(ready.info))
            assertThat(env.installer.installed).isEmpty()

            // Permission granted: launches install.
            env.installer.canInstall = true
            assertThat(m.onInstallPermissionResult()).isEqualTo(AppResult.Success(Unit))
            assertThat(m.state.value).isEqualTo(UpdateState.Installing(ready.info))
            assertThat(env.installer.installed).containsExactly(apkFile(env, 2))

            // Calling again outside AwaitingInstallPermission is a harmless no-op.
            assertThat(m.onInstallPermissionResult()).isEqualTo(AppResult.Success(Unit))
            assertThat(env.installer.installed).hasSize(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-19 installer launch failure or missing apk fails at INSTALL non-retryable`() = runTest {
        val env = env()
        try {
            // (a) resolveActivity null -> NO_ACTIVITY
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            val m = env.manager()
            m.check(manual = true).ok()
            m.download().ok()
            env.installer.launchResult = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NO_ACTIVITY, retryable = false))
            val res = m.install()
            assertThat(res.err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.NO_ACTIVITY, retryable = false))
            assertThat(m.state.value).isEqualTo(UpdateState.Failed(UpdateStage.INSTALL, UpdateErrorCode.NO_ACTIVITY, retryable = false))
            // retry() is only valid for CHECK/DOWNLOAD/VERIFY failures.
            assertThat(m.retry().err()).isEqualTo(AppError.Unexpected("invalid_state"))
            // resetError clears the failed state.
            m.resetError()
            assertThat(m.state.value).isEqualTo(UpdateState.Idle)

            // (b) APK file vanished before install -> IO failure, installer not called.
            val env2 = env()
            try {
                env2.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
                val m2 = env2.manager()
                m2.check(manual = true).ok()
                m2.download().ok()
                apkFile(env2, 2).delete()
                val res2 = m2.install()
                assertThat(res2.err()).isEqualTo(AppError.UpdateRejected(UpdateErrorCode.IO, retryable = false))
                assertThat(m2.state.value).isEqualTo(UpdateState.Failed(UpdateStage.INSTALL, UpdateErrorCode.IO, retryable = false))
                assertThat(env2.installer.installed).isEmpty()
            } finally {
                env2.close()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-20 onAppStartup after Installing handles installed and not yet installed cases`() = runTest {
        val env = env()
        try {
            env.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
            // (a) not yet installed: version code unchanged -> back to ReadyToInstall, file kept.
            val m1 = env.manager()
            assertThat(m1.onAppStartup()).isFalse() // not Installing yet
            m1.check(manual = true).ok()
            m1.download().ok()
            m1.install().ok()
            assertThat(m1.state.value).isInstanceOf(UpdateState.Installing::class.java)
            env.installer.canInstall = false
            assertThat(m1.onAppStartup()).isFalse()
            val ready = m1.state.value as UpdateState.ReadyToInstall
            assertThat(ready.info.versionCode).isEqualTo(2)
            assertThat(ready.needsPermission).isTrue()
            assertThat(apkFile(env, 2).exists()).isTrue()

            // (b) installed: currentVersionCode >= target -> cleanup + Idle + UpdateInstalled feedback.
            val env2 = env()
            try {
                env2.fetcher.result = AppResult.Success(envelope(payload(vc = 2)))
                val m2 = env2.manager()
                val fb = env2.collectFeedback(m2)
                m2.check(manual = true).ok()
                m2.download().ok()
                m2.install().ok()
                assertThat(apkFile(env2, 2).exists()).isTrue()
                env2.currentVc = 2 // app restarted on the new version
                assertThat(m2.onAppStartup()).isTrue()
                assertThat(m2.state.value).isEqualTo(UpdateState.Idle)
                assertThat(apkFile(env2, 2).exists()).isFalse()
                // Feedback order: manual check found the update, then startup reported the completed install.
                assertThat(fb).hasSize(2)
                assertThat(fb.first()).isInstanceOf(UpdateFeedback.AvailableManual::class.java)
                assertThat(fb.last()).isEqualTo(UpdateFeedback.UpdateInstalled)
                // A second startup call is a no-op and emits nothing new.
                assertThat(m2.onAppStartup()).isFalse()
                assertThat(fb).hasSize(2)
            } finally {
                env2.close()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-UPD-SM-21 cleanupFiles removes part files and apks not newer than current and keeps newer apks`() = runTest {
        val env = env()
        try {
            env.updatesDir.mkdirs()
            val part = partFile(env, 2).apply { writeText("partial") }
            val v1 = apkFile(env, 1).apply { writeText("old") }
            val v2 = apkFile(env, 2).apply { writeText("newer") }
            val v0 = apkFile(env, 0).apply { writeText("zero") }
            val junk = File(env.updatesDir, "notes.txt").apply { writeText("keep") }
            val odd = File(env.updatesDir, "muse-multi-x.apk").apply { writeText("keep") }
            val sub = File(env.updatesDir, "subdir").apply { mkdirs() }
            val subFile = File(sub, "muse-multi-1.apk").apply { writeText("nested") }
            env.currentVc = 1
            env.prefs.setAutoCheckUpdate(false)

            val m = env.manager()
            m.onColdStart() // cleanup + auto check skipped (disabled)
            assertThat(m.state.value).isEqualTo(UpdateState.Idle)
            assertThat(env.fetcher.urls).isEmpty()
            assertThat(part.exists()).isFalse()
            assertThat(v1.exists()).isFalse()
            assertThat(v0.exists()).isFalse()
            assertThat(v2.exists()).isTrue()
            assertThat(v2.readText()).isEqualTo("newer")
            assertThat(junk.exists()).isTrue()
            assertThat(odd.exists()).isTrue()
            assertThat(subFile.exists()).isTrue() // nested files are not scanned
            assertThat(env.updatesDir.exists()).isTrue()

            // cleanupFiles is idempotent.
            m.cleanupFiles()
            assertThat(v2.exists()).isTrue()
            assertThat(env.updatesDir.listFiles()!!.map { it.name }.toSet())
                .containsExactly("muse-multi-2.apk", "notes.txt", "muse-multi-x.apk", "subdir")
        } finally {
            env.close()
        }
    }
}

/**
 * Minimal single-threaded dispatcher driven explicitly by the test. It is not a TestDispatcher, so it can be used
 * next to the runTest scheduler (coroutines-test rejects two different TestCoroutineSchedulers in one test).
 */
private class ManualDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
        queue.addLast(block)
    }

    fun runAll() {
        while (true) {
            val next = queue.removeFirstOrNull() ?: break
            next.run()
        }
    }
}
