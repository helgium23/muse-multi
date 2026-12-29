package id.musemulti.app.update

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

fun defaultManifestClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

fun defaultDownloadClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

interface ManifestFetcher {
    suspend fun fetch(url: String): AppResult<ByteArray>
}

/** Fetches the signed manifest with manual redirect handling and a hard 24 KB limit. */
class OkHttpManifestFetcher(
    client: OkHttpClient = defaultManifestClient(),
    private val allowedHosts: Set<String> = GitHubHosts.DEFAULT,
    private val allowInsecureTestHosts: Boolean = false,
    private val maxBytes: Int = ManifestVerifier.MAX_ENVELOPE_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ManifestFetcher {
    private val client: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun fetch(url: String): AppResult<ByteArray> = withContext(ioDispatcher) {
        if (!isAllowedUrl(url)) {
            return@withContext fail(AppError.UpdateRejected(UpdateErrorCode.URL_NOT_ALLOWED, retryable = false))
        }
        var current = url
        var redirects = 0
        try {
            while (true) {
                var redirectTo: String? = null
                val outcome: AppResult<ByteArray>? = client.newCall(
                    Request.Builder()
                        .url(current)
                        .header("Cache-Control", "no-cache")
                        .header("Accept", "application/json")
                        .get()
                        .build(),
                ).execute().use { resp ->
                    val code = resp.code
                    when {
                        code == 301 || code == 302 || code == 303 || code == 307 || code == 308 -> {
                            val location = resp.header("Location")
                                ?: return@use fail(AppError.UpdateRejected(UpdateErrorCode.REDIRECT, false))
                            if (redirects >= 3) {
                                return@use fail(AppError.UpdateRejected(UpdateErrorCode.REDIRECT, false))
                            }
                            val next = resp.request.url.resolve(location)?.toString()
                            if (next == null || !isAllowedUrl(next)) {
                                return@use fail(AppError.UpdateRejected(UpdateErrorCode.REDIRECT, false))
                            }
                            redirectTo = next
                            null
                        }
                        code == 200 -> {
                            val body = resp.body
                            if (body == null) {
                                fail(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
                            } else {
                                val declared = body.contentLength()
                                if (declared > maxBytes) {
                                    fail(AppError.UpdateRejected(UpdateErrorCode.TOO_LARGE, retryable = false))
                                } else {
                                    readLimited(body.byteStream(), maxBytes)
                                }
                            }
                        }
                        code == 404 -> fail(AppError.UpdateRejected(UpdateErrorCode.HTTP, retryable = false, detail = "404"))
                        else -> fail(AppError.UpdateRejected(UpdateErrorCode.HTTP, retryable = true, detail = code.toString()))
                    }
                }
                if (outcome != null) return@withContext outcome
                redirects++
                current = redirectTo ?: return@withContext fail(AppError.UpdateRejected(UpdateErrorCode.REDIRECT, false))
            }
            @Suppress("UNREACHABLE_CODE")
            fail(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
        } catch (e: IOException) {
            fail(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
        } catch (e: IllegalArgumentException) {
            fail(AppError.UpdateRejected(UpdateErrorCode.URL_NOT_ALLOWED, retryable = false))
        }
    }

    private fun readLimited(input: java.io.InputStream, max: Int): AppResult<ByteArray> {
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val r = stream.read(buf)
                if (r < 0) break
                total += r
                if (total > max) return fail(AppError.UpdateRejected(UpdateErrorCode.TOO_LARGE, retryable = false))
                out.write(buf, 0, r)
            }
            return AppResult.Success(out.toByteArray())
        }
    }

    private fun isAllowedUrl(url: String): Boolean {
        if (url.isBlank() || url.any { it.isWhitespace() } || url.contains('\\')) return false
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        val authority = uri.rawAuthority ?: return false
        if (authority.contains('@')) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (allowInsecureTestHosts && host in TEST_HOSTS) {
            return (scheme == "http" || scheme == "https") && !host.endsWith(".")
        }
        if (scheme != "https") return false
        if (uri.port != -1 && uri.port != 443) return false
        if (host.endsWith(".") || host.contains('%') || !host.all { it.code < 128 }) return false
        return allowedHosts.any { raw ->
            val d = raw.trim().lowercase(Locale.ROOT)
            d.isNotEmpty() && (host == d || host.endsWith(".$d"))
        }
    }

    companion object {
        private val TEST_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")
    }
}

interface ApkDownloader {
    suspend fun download(
        url: String,
        destPart: File,
        expectedSize: Long,
        onProgress: (bytesRead: Long, total: Long) -> Unit,
    ): AppResult<Unit>
}

/** Streams the APK to a `.part` file; never resumes. Deletes the partial file on any failure/cancel. */
class OkHttpApkDownloader(
    client: OkHttpClient = defaultDownloadClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ApkDownloader {
    private val client: OkHttpClient = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    override suspend fun download(
        url: String,
        destPart: File,
        expectedSize: Long,
        onProgress: (bytesRead: Long, total: Long) -> Unit,
    ): AppResult<Unit> = withContext(ioDispatcher) {
        try {
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { resp ->
                if (resp.code != 200) {
                    destPart.delete()
                    return@withContext fail(AppError.UpdateRejected(UpdateErrorCode.HTTP, retryable = true, detail = resp.code.toString()))
                }
                val body = resp.body ?: return@withContext fail(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
                if (body.contentLength() > expectedSize) {
                    destPart.delete()
                    return@withContext fail(AppError.UpdateRejected(UpdateErrorCode.SIZE_MISMATCH, retryable = true))
                }
                destPart.parentFile?.mkdirs()
                destPart.delete()
                body.byteStream().use { input ->
                    destPart.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        var lastEmit = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buf)
                            if (read < 0) break
                            total += read
                            if (total > expectedSize) {
                                throw SizeExceeded()
                            }
                            output.write(buf, 0, read)
                            if (total - lastEmit >= 32 * 1024 || total == expectedSize) {
                                lastEmit = total
                                onProgress(total, expectedSize)
                            }
                        }
                        output.flush()
                        onProgress(total, expectedSize)
                    }
                }
            }
            AppResult.Success(Unit)
        } catch (e: CancellationException) {
            destPart.delete()
            throw e
        } catch (e: SizeExceeded) {
            destPart.delete()
            fail(AppError.UpdateRejected(UpdateErrorCode.SIZE_MISMATCH, retryable = true))
        } catch (e: IOException) {
            destPart.delete()
            val msg = (e.message ?: "").lowercase(Locale.ROOT)
            val code = when {
                msg.contains("enospc") || msg.contains("no space") -> UpdateErrorCode.STORAGE_FULL
                msg.contains("timeout") || msg.contains("socket") || msg.contains("connect") -> UpdateErrorCode.NETWORK
                else -> UpdateErrorCode.IO
            }
            fail(AppError.UpdateRejected(code, retryable = true))
        } catch (e: Exception) {
            destPart.delete()
            fail(AppError.UpdateRejected(UpdateErrorCode.IO, retryable = true))
        }
    }

    private class SizeExceeded : RuntimeException()
}
