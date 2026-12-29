package id.musemulti.app.domain.usecase

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.testutil.FakeProfileEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

/** L0 - ClearCacheUseCase file deletion rules, error handling, single-flight and threading (T-CACHE-01..08). */
class ClearCacheUseCaseTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun bytes(n: Int, seed: Int = 0) = ByteArray(n) { ((it + seed) % 251).toByte() }

    private fun useCase(
        cacheDir: File,
        engine: FakeProfileEngine = FakeProfileEngine(),
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    ) = ClearCacheUseCase(cacheDir, engine, dispatcher)

    // ------------------------------------------------------------------ T-CACHE-01
    @Test
    fun `T-CACHE-01 deletes files and subfolders counts all bytes and keeps cacheDir`(): Unit = runBlocking {
        val cache = tmp.newFolder("cache")
        val f1 = File(cache, "a.bin").apply { writeBytes(bytes(100, 1)) }
        val f2 = File(cache, "b.bin").apply { writeBytes(bytes(250, 2)) }
        val sub = File(cache, "code_cache").apply { mkdirs() }
        val f3 = File(sub, "c.bin").apply { writeBytes(bytes(400, 3)) }
        val nested = File(sub, "nested").apply { mkdirs() }
        val f4 = File(nested, "d.txt").apply { writeText("12345") }
        val expected = 100L + 250L + 400L + 5L

        val res = useCase(cache).invoke()
        assertThat(res).isEqualTo(CacheClearResult(freedBytes = expected, webViewCacheCleared = true))
        assertThat(f1.exists()).isFalse()
        assertThat(f2.exists()).isFalse()
        assertThat(sub.exists()).isFalse()
        assertThat(nested.exists()).isFalse()
        assertThat(f4.exists()).isFalse()
        assertThat(cache.exists()).isTrue()
        assertThat(cache.listFiles()!!).isEmpty()
    }

    // ------------------------------------------------------------------ T-CACHE-02
    @Test
    fun `T-CACHE-02 updates directory is never touched or counted`(): Unit = runBlocking {
        val cache = tmp.newFolder("cache")
        val stray = File(cache, "stray.tmp").apply { writeBytes(bytes(10)) }
        val updates = File(cache, "updates").apply { mkdirs() }
        val partBytes = bytes(1_000, 5)
        val apkBytes = bytes(1_500, 9)
        val part = File(updates, "muse-multi-2.apk.part").apply { writeBytes(partBytes) }
        val apk = File(updates, "muse-multi-2.apk").apply { writeBytes(apkBytes) }
        val old = File(updates, "muse-multi-1.apk").apply { writeBytes(bytes(300, 3)) }

        val res = useCase(cache).invoke()
        assertThat(res.freedBytes).isEqualTo(10L)
        assertThat(res.webViewCacheCleared).isTrue()
        assertThat(stray.exists()).isFalse()
        // Everything under updates/ is intact, byte-for-byte.
        assertThat(updates.exists()).isTrue()
        assertThat(part.readBytes()).isEqualTo(partBytes)
        assertThat(apk.readBytes()).isEqualTo(apkBytes)
        assertThat(old.readBytes()).isEqualTo(bytes(300, 3))

        // Calling again: only updates/ remains, so nothing is freed and nothing errors.
        val second = useCase(cache).invoke()
        assertThat(second.freedBytes).isEqualTo(0L)
        assertThat(apk.readBytes()).isEqualTo(apkBytes)
        assertThat(part.exists()).isTrue()
    }

    // ------------------------------------------------------------------ T-CACHE-03
    @Test
    fun `T-CACHE-03 engine clearHttpCache false or throwing reports false while files are still deleted`(): Unit = runBlocking {
        // (a) engine returns false
        val cacheA = tmp.newFolder("cacheA")
        val a = File(cacheA, "x.bin").apply { writeBytes(bytes(70)) }
        val engineA = FakeProfileEngine().apply { clearHttpCacheResult = false }
        val resA = useCase(cacheA, engineA).invoke()
        assertThat(resA).isEqualTo(CacheClearResult(freedBytes = 70L, webViewCacheCleared = false))
        assertThat(a.exists()).isFalse()
        assertThat(engineA.clearHttpCacheCalls).isEqualTo(1)

        // (b) engine throws
        val cacheB = tmp.newFolder("cacheB")
        val b = File(cacheB, "y.bin").apply { writeBytes(bytes(80)) }
        val engineB = FakeProfileEngine().apply { clearHttpCacheThrows = RuntimeException("webview gone") }
        val resB = useCase(cacheB, engineB).invoke()
        assertThat(resB).isEqualTo(CacheClearResult(freedBytes = 80L, webViewCacheCleared = false))
        assertThat(b.exists()).isFalse()

        // (c) custom clear lambda throws
        val cacheC = tmp.newFolder("cacheC")
        val c = File(cacheC, "z.bin").apply { writeBytes(bytes(90)) }
        val resC = ClearCacheUseCase(cacheC, FakeProfileEngine(), Dispatchers.IO, webViewCacheClear = { throw IllegalStateException("boom") }).invoke()
        assertThat(resC).isEqualTo(CacheClearResult(freedBytes = 90L, webViewCacheCleared = false))
        assertThat(c.exists()).isFalse()
    }

    // ------------------------------------------------------------------ T-CACHE-04
    @Test
    fun `T-CACHE-04 never calls wipeSessionData`(): Unit = runBlocking {
        val cache = tmp.newFolder("cache")
        File(cache, "a.bin").writeBytes(bytes(5))
        val engine = FakeProfileEngine()
        useCase(cache, engine).invoke()
        assertThat(engine.wipeCalls).isEmpty()
        assertThat(engine.ensureCalls).isEmpty()
        assertThat(engine.purgeCalls).isEmpty()
        assertThat(engine.clearHttpCacheCalls).isEqualTo(1)
    }

    // ------------------------------------------------------------------ T-CACHE-05
    @Test
    fun `T-CACHE-05 empty or missing cache is a successful idempotent no-op`(): Unit = runBlocking {
        val cache = tmp.newFolder("cache")
        val use = useCase(cache)
        assertThat(use.invoke()).isEqualTo(CacheClearResult(0L, true))
        assertThat(use.invoke()).isEqualTo(CacheClearResult(0L, true))
        assertThat(cache.exists()).isTrue()

        val missing = File(tmp.root, "does-not-exist")
        val res = useCase(missing).invoke()
        assertThat(res).isEqualTo(CacheClearResult(0L, true))
        assertThat(missing.exists()).isFalse()
    }

    // ------------------------------------------------------------------ T-CACHE-06
    @Test
    fun `T-CACHE-06 a file that fails to delete is skipped while others are removed and counted`(): Unit = runBlocking {
        val realDir = tmp.newFolder("cache")
        val ok = File(realDir, "ok.bin").apply { writeBytes(bytes(64)) }
        val bad = File(realDir, "locked.bin").apply { writeBytes(bytes(32, 7)) }
        val sub = File(realDir, "sub").apply { mkdirs() }
        val nested = File(sub, "n.bin").apply { writeBytes(bytes(16, 3)) }

        // A File subclass whose delete() always fails simulates an OS-level delete error deterministically.
        val failing = object : File(bad.path) {
            override fun delete(): Boolean = false
        }
        val root = object : File(realDir.path) {
            override fun listFiles(): Array<File> = arrayOf(ok, failing, sub)
        }

        val res = ClearCacheUseCase(root, FakeProfileEngine(), Dispatchers.IO, webViewCacheClear = { true }).invoke()
        // Only the successfully deleted files are counted: ok (64) + nested (16); the locked 32 bytes are not.
        assertThat(res).isEqualTo(CacheClearResult(freedBytes = 80L, webViewCacheCleared = true))
        assertThat(ok.exists()).isFalse()
        assertThat(nested.exists()).isFalse()
        assertThat(sub.exists()).isFalse()
        assertThat(bad.exists()).isTrue()
        assertThat(bad.length()).isEqualTo(32L)
    }

    // ------------------------------------------------------------------ T-CACHE-07
    @Test
    fun `T-CACHE-07 concurrent double tap runs a single deletion and both calls get the same result`(): Unit = runBlocking {
        val cache = tmp.newFolder("cache")
        val f = File(cache, "x.bin").apply { writeBytes(bytes(123)) }
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var clears = 0
        val use = ClearCacheUseCase(
            cacheDir = cache,
            engine = FakeProfileEngine(),
            ioDispatcher = Dispatchers.IO,
            webViewCacheClear = {
                clears++
                started.complete(Unit)
                gate.await()
                true
            },
        )

        val first = async { use.invoke() }
        started.await()
        val second = async { use.invoke() }
        delay(50) // let the second caller reach the in-flight wait
        assertThat(second.isCompleted).isFalse()
        assertThat(clears).isEqualTo(1)
        gate.complete(Unit)

        val r1 = first.await()
        val r2 = second.await()
        assertThat(r1).isEqualTo(CacheClearResult(freedBytes = 123L, webViewCacheCleared = true))
        assertThat(r2).isEqualTo(r1) // same result, no double counting
        assertThat(clears).isEqualTo(1) // one real execution
        assertThat(f.exists()).isFalse()

        // A later call is a new execution (nothing left to delete) and works normally.
        val third = use.invoke()
        assertThat(third).isEqualTo(CacheClearResult(freedBytes = 0L, webViewCacheCleared = true))
        assertThat(clears).isEqualTo(2)
    }

    // ------------------------------------------------------------------ T-CACHE-08
    @Test
    fun `T-CACHE-08 file deletion runs on the injected IO dispatcher not the caller thread`(): Unit = runBlocking {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "cache-io-test").also { it.isDaemon = true } }
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val cache = tmp.newFolder("cache")
            val file = File(cache, "a.bin").apply { writeBytes(bytes(10)) }
            var listThread: String? = null
            val root = object : File(cache.path) {
                override fun listFiles(): Array<File>? {
                    listThread = Thread.currentThread().name
                    return super.listFiles()
                }
            }
            val callerThread = Thread.currentThread().name
            val res = ClearCacheUseCase(root, FakeProfileEngine(), dispatcher, webViewCacheClear = { true }).invoke()
            assertThat(res).isEqualTo(CacheClearResult(freedBytes = 10L, webViewCacheCleared = true))
            // Coroutine debug mode may append " @coroutine#N" to the thread name.
            assertThat(listThread).startsWith("cache-io-test")
            assertThat(listThread).isNotEqualTo(callerThread)
            assertThat(file.exists()).isFalse()
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }
}
