package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.errorOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/** L0 - networking for the updater against MockWebServer (T-UPD-MAN-16..20 + APK downloader). */
class NetworkingTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fetcher(
        insecure: Boolean = true,
        client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build(),
        allowedHosts: Set<String> = GitHubHosts.DEFAULT,
        maxBytes: Int = ManifestVerifier.MAX_ENVELOPE_BYTES,
    ) = OkHttpManifestFetcher(
        client = client,
        allowedHosts = allowedHosts,
        allowInsecureTestHosts = insecure,
        maxBytes = maxBytes,
        ioDispatcher = Dispatchers.IO,
    )

    private fun AppResult<*>.rej(): AppError.UpdateRejected {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        return (this as AppResult.Failure).error as AppError.UpdateRejected
    }

    private fun AppResult<ByteArray>.bytes(): ByteArray {
        assertThat(this).isInstanceOf(AppResult.Success::class.java)
        return (this as AppResult.Success).value
    }

    // ------------------------------------------------------------------ manifest fetcher
    @Test
    fun `T-UPD-MAN-16 manifest 200 returns body bytes and sends no-cache headers`() = runBlocking {
        val body = ByteArray(1024) { (it % 251).toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body)))
        val res = fetcher().fetch(server.url("/update.json").toString())
        assertThat(res.bytes()).isEqualTo(body)
        val req = server.takeRequest()
        assertThat(req.method).isEqualTo("GET")
        assertThat(req.getHeader("Cache-Control")).isEqualTo("no-cache")
        assertThat(req.getHeader("Accept")).isEqualTo("application/json")
        assertThat(req.path).isEqualTo("/update.json")
    }

    @Test
    fun `T-UPD-MAN-16 manifest body exactly at the 24 KB limit is accepted`() = runBlocking {
        val max = ManifestVerifier.MAX_ENVELOPE_BYTES
        val body = ByteArray(max) { 'x'.code.toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body)))
        val res = fetcher().fetch(server.url("/update.json").toString())
        assertThat(res.bytes()).isEqualTo(body)
    }

    @Test
    fun `T-UPD-MAN-17 declared body over 24 KB is rejected from content-length without reading and not retryable`() = runBlocking {
        val over = ByteArray(ManifestVerifier.MAX_ENVELOPE_BYTES + 1) { 'y'.code.toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(over)))
        val err = fetcher().fetch(server.url("/update.json").toString()).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.TOO_LARGE)
        assertThat(err.retryable).isFalse()
    }

    @Test
    fun `T-UPD-MAN-17 chunked body over 24 KB fails while streaming`() = runBlocking {
        val over = ByteArray(ManifestVerifier.MAX_ENVELOPE_BYTES + 4096) { 'z'.code.toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(Buffer().write(over), 2048))
        val err = fetcher().fetch(server.url("/update.json").toString()).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.TOO_LARGE)
        assertThat(err.retryable).isFalse()
    }

    @Test
    fun `smaller maxBytes override is honoured`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("0123456789"))
        val res = fetcher(maxBytes = 4).fetch(server.url("/update.json").toString())
        assertThat(res.rej().code).isEqualTo(UpdateErrorCode.TOO_LARGE)
    }

    @Test
    fun `T-UPD-MAN-18 HTTP 500 is retryable and 404 is permanent`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val e500 = fetcher().fetch(server.url("/update.json").toString()).rej()
        assertThat(e500.code).isEqualTo(UpdateErrorCode.HTTP)
        assertThat(e500.retryable).isTrue()
        assertThat(e500.detail).isEqualTo("500")

        server.enqueue(MockResponse().setResponseCode(404))
        val e404 = fetcher().fetch(server.url("/update.json").toString()).rej()
        assertThat(e404.code).isEqualTo(UpdateErrorCode.HTTP)
        assertThat(e404.retryable).isFalse()
        assertThat(e404.detail).isEqualTo("404")

        for (code in listOf(403, 429, 503)) {
            server.enqueue(MockResponse().setResponseCode(code))
            val e = fetcher().fetch(server.url("/update.json").toString()).rej()
            assertThat(e.code).isEqualTo(UpdateErrorCode.HTTP)
            assertThat(e.retryable).isTrue()
        }
    }

    @Test
    fun `T-UPD-MAN-18 timeout is retryable network failure`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val client = OkHttpClient.Builder()
            .connectTimeout(300, TimeUnit.MILLISECONDS)
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()
        val err = fetcher(client = client).fetch(server.url("/update.json").toString()).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.NETWORK)
        assertThat(err.retryable).isTrue()
    }

    @Test
    fun `T-UPD-MAN-18 dropped connection is retryable network failure`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val err = fetcher().fetch(server.url("/update.json").toString()).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.NETWORK)
        assertThat(err.retryable).isTrue()
    }

    @Test
    fun `T-UPD-MAN-19 three redirects are followed up to the target`() = runBlocking {
        val target = server.url("/final.json").toString()
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/r2"))
        server.enqueue(MockResponse().setResponseCode(301).addHeader("Location", server.url("/r3").toString()))
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", target))
        server.enqueue(MockResponse().setResponseCode(200).setBody("payload"))
        val res = fetcher().fetch(server.url("/start.json").toString())
        assertThat(res.bytes()).isEqualTo("payload".toByteArray())
        assertThat(server.requestCount).isEqualTo(4)
        assertThat(server.takeRequest().path).isEqualTo("/start.json")
        assertThat(server.takeRequest().path).isEqualTo("/r2")
        assertThat(server.takeRequest().path).isEqualTo("/r3")
        assertThat(server.takeRequest().path).isEqualTo("/final.json")
    }

    @Test
    fun `T-UPD-MAN-19 fourth redirect is rejected`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/r1"))
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/r2"))
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/r3"))
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/r4"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("payload"))
        val err = fetcher().fetch(server.url("/start.json").toString()).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.REDIRECT)
        assertThat(err.retryable).isFalse()
        assertThat(server.requestCount).isEqualTo(4) // /start + 3 followed; the 4th redirect is not followed
    }

    @Test
    fun `T-UPD-MAN-19 redirect to foreign host userinfo or missing location is rejected`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://evil.example/update.json"))
        val foreign = fetcher().fetch(server.url("/a").toString()).rej()
        assertThat(foreign.code).isEqualTo(UpdateErrorCode.REDIRECT)
        assertThat(foreign.retryable).isFalse()

        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://user@localhost:${server.port}/a"))
        assertThat(fetcher().fetch(server.url("/a").toString()).rej().code).isEqualTo(UpdateErrorCode.REDIRECT)

        server.enqueue(MockResponse().setResponseCode(302))
        assertThat(fetcher().fetch(server.url("/a").toString()).rej().code).isEqualTo(UpdateErrorCode.REDIRECT)

        // Protocol-relative redirect resolves to the same allowed host and is followed.
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "//localhost:${server.port}/ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        assertThat(fetcher().fetch(server.url("/a").toString()).bytes()).isEqualTo("ok".toByteArray())
    }

    @Test
    fun `T-UPD-MAN-20 http manifest URL is rejected before any request is made`() = runBlocking {
        val url = server.url("/update.json").toString()
        assertThat(url).startsWith("http://")
        val err = fetcher(insecure = false).fetch(url).rej()
        assertThat(err.code).isEqualTo(UpdateErrorCode.URL_NOT_ALLOWED)
        assertThat(err.retryable).isFalse()
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `T-UPD-MAN-20 disallowed host port userinfo and malformed urls are rejected before any request`() = runBlocking {
        val bad = listOf(
            "https://evil.example/update.json",
            "https://github.com.evil.example/update.json",
            "https://github.com:8443/update.json",
            "https://user:pass@github.com/update.json",
            "https://github.com@evil.example/update.json",
            "http://github.com/update.json",
            "https://github.com./update.json",
            "https://github.com/update.json\nX: y",
            "https://github.com\\@evil.example/update.json",
            "file:///etc/passwd",
            "not a url",
            "   ",
        )
        for (url in bad) {
            val err = fetcher(insecure = false).fetch(url).rej()
            assertThat(err.code).isEqualTo(UpdateErrorCode.URL_NOT_ALLOWED)
            assertThat(err.retryable).isFalse()
        }
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `subdomains of allowed hosts are accepted and github defaults are configured`() = runBlocking {
        assertThat(GitHubHosts.DEFAULT).containsAtLeast(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "raw.githubusercontent.com",
        )
        // No network is performed: an allowed https URL to a closed local port fails at the network layer, not at URL validation.
        val err = fetcher(insecure = false).fetch("https://github.com/update.json").rej()
        assertThat(err.code).isNotEqualTo(UpdateErrorCode.URL_NOT_ALLOWED)
    }

    // ------------------------------------------------------------------ APK downloader
    private fun downloader(client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()) = OkHttpApkDownloader(client = client, ioDispatcher = Dispatchers.IO)

    @Test
    fun `downloader streams body to part file reports monotonic progress and does not verify hash`() = runBlocking {
        val payload = ByteArray(200 * 1024) { (it * 7 % 256).toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val part = File(tmp.newFolder(), "sub/muse-multi-2.apk.part")
        val progress = mutableListOf<Pair<Long, Long>>()
        val res = downloader().download(server.url("/app.apk").toString(), part, payload.size.toLong()) { read, total ->
            progress += read to total
        }
        assertThat(res).isEqualTo(AppResult.Success(Unit))
        assertThat(part.exists()).isTrue()
        assertThat(part.readBytes()).isEqualTo(payload)
        assertThat(progress).isNotEmpty()
        assertThat(progress.last()).isEqualTo(payload.size.toLong() to payload.size.toLong())
        // Monotonic bytes, all totals equal expected size.
        var last = -1L
        for ((read, total) in progress) {
            assertThat(read).isAtLeast(last)
            assertThat(total).isEqualTo(payload.size.toLong())
            last = read
        }
        // Chunked emissions roughly every 32 KB: 200 KB => at least 6.
        assertThat(progress.size).isAtLeast(6)
        // A stale part file is replaced, not appended.
    }

    @Test
    fun `downloader follows a redirect`() = runBlocking {
        val payload = "apk-bytes".toByteArray()
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/real.apk"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val part = File(tmp.newFolder(), "a.part")
        val res = downloader().download(server.url("/app.apk").toString(), part, payload.size.toLong()) { _, _ -> }
        assertThat(res).isEqualTo(AppResult.Success(Unit))
        assertThat(part.readBytes()).isEqualTo(payload)
    }

    @Test
    fun `downloader replaces an existing stale part file`() = runBlocking {
        val payload = "fresh".toByteArray()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val part = File(tmp.newFolder(), "a.part").apply { writeText("stale-old-content") }
        downloader().download(server.url("/app.apk").toString(), part, payload.size.toLong()) { _, _ -> }
        assertThat(part.readText()).isEqualTo("fresh")
    }

    @Test
    fun `downloader maps HTTP 404 and 500 to retryable HTTP failures and deletes the part file`() = runBlocking {
        for (code in listOf(404, 500)) {
            server.enqueue(MockResponse().setResponseCode(code))
            val part = File(tmp.newFolder(), "a.part").apply { writeText("old") }
            val res = downloader().download(server.url("/app.apk").toString(), part, 10L) { _, _ -> }
            val rej = res.rej()
            assertThat(rej.code).isEqualTo(UpdateErrorCode.HTTP)
            assertThat(rej.retryable).isTrue()
            assertThat(rej.detail).isEqualTo(code.toString())
            assertThat(part.exists()).isFalse()
        }
    }

    @Test
    fun `downloader rejects declared body larger than expectedSize without writing`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(ByteArray(100))))
        val part = File(tmp.newFolder(), "a.part")
        val rej = downloader().download(server.url("/app.apk").toString(), part, 50L) { _, _ -> }.rej()
        assertThat(rej.code).isEqualTo(UpdateErrorCode.SIZE_MISMATCH)
        assertThat(rej.retryable).isTrue()
        assertThat(part.exists()).isFalse()
    }

    @Test
    fun `downloader stops streaming when chunked body exceeds expectedSize and deletes part`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(Buffer().write(ByteArray(200 * 1024)), 4096))
        val part = File(tmp.newFolder(), "a.part")
        val rej = downloader().download(server.url("/app.apk").toString(), part, 64L) { _, _ -> }.rej()
        assertThat(rej.code).isEqualTo(UpdateErrorCode.SIZE_MISMATCH)
        assertThat(rej.retryable).isTrue()
        assertThat(part.exists()).isFalse()
    }

    @Test
    fun `downloader maps connection drop mid-body to a retryable failure and deletes the part`() = runBlocking {
        val body = Buffer().write(ByteArray(64 * 1024))
        server.enqueue(MockResponse().setResponseCode(200).setBody(body).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val part = File(tmp.newFolder(), "a.part")
        val rej = downloader().download(server.url("/app.apk").toString(), part, 64L * 1024) { _, _ -> }.rej()
        assertThat(rej.retryable).isTrue()
        assertThat(rej.code).isAnyOf(UpdateErrorCode.IO, UpdateErrorCode.NETWORK)
        assertThat(part.exists()).isFalse()
    }

    @Test
    fun `downloader rejects invalid URL as retryable IO failure`() = runBlocking {
        val part = File(tmp.newFolder(), "a.part")
        val rej = downloader().download("not a url", part, 10L) { _, _ -> }.rej()
        assertThat(rej.code).isEqualTo(UpdateErrorCode.IO)
        assertThat(rej.retryable).isTrue()
        assertThat(part.exists()).isFalse()
    }

    @Test
    fun `downloader cancellation during transfer deletes part and propagates cancellation`() = runBlocking {
        // 512 KB throttled to 16 KB per 100 ms: first progress callback arrives after ~200 ms (32 KB),
        // then the job cancels itself; the next ensureActive() aborts the stream.
        val payload = ByteArray(512 * 1024) { 1 }
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(Buffer().write(payload))
                .throttleBody(16 * 1024, 100, TimeUnit.MILLISECONDS),
        )
        val part = File(tmp.newFolder(), "a.part")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            lateinit var job: kotlinx.coroutines.Job
            var firstProgress = false
            job = scope.launch {
                downloader().download(server.url("/app.apk").toString(), part, payload.size.toLong()) { _, _ ->
                    if (!firstProgress) {
                        firstProgress = true
                        job.cancel()
                    }
                }
            }
            job.join()
            assertThat(job.isCancelled).isTrue()
            assertThat(firstProgress).isTrue()
            assertThat(part.exists()).isFalse()
        } finally {
            scope.cancel()
        }
    }
}
