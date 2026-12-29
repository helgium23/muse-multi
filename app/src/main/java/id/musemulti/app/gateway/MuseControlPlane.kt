package id.musemulti.app.gateway

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

internal class GatewayProbeException(val safeCode: String) : Exception(safeCode)

/** Holds credentials in memory only; deliberately never exposes them through toString(). */
internal class GatewayCredentials(
    val vmId: String,
    val vmName: String,
    val gatewayUrl: String,
    val authToken: String,
    val notaryToken: String?,
    val authCheckStatus: Int?,
    val accessTokenPresent: Boolean,
)

internal class HttpJsonResult(val status: Int, val body: ByteArray)

/**
 * muse.ai HTTPS control plane for one WebView profile cookie header.
 * Cookie/token values stay in memory and are never logged or included in exceptions.
 */
internal class MuseControlPlane(
    private val client: OkHttpClient,
    private val userAgent: String,
) {
    fun fetchCredentials(cookieHeader: String): GatewayCredentials {
        if (cookieHeader.isBlank()) throw GatewayProbeException("control_plane:no_cookie")

        var vmId: String? = null
        var vmName: String? = null
        var gatewayUrl: String? = null

        val session = try {
            request("GET", "/api/session", cookieHeader)
        } catch (_: Exception) {
            throw GatewayProbeException("control_plane:session_network")
        }
        if (session.status == 401 || session.status == 403) {
            throw GatewayProbeException("control_plane:session_signed_out_${session.status}")
        }
        parseObject(session.body)?.let { obj ->
            val id = obj.string("vm_id")
            if (!id.isNullOrBlank()) {
                vmId = id
                vmName = id
                gatewayUrl = "wss://$id.metaaivm.com/"
            }
        }

        if (vmId == null) {
            val lease = tryLease(cookieHeader)
            if (lease != null) {
                vmId = lease.first
                vmName = lease.second
                gatewayUrl = lease.third
            }
        }
        val resolvedVmId = vmId ?: throw GatewayProbeException(
            if (session.status == 200) "control_plane:vm_unavailable" else "control_plane:session_http_${session.status}"
        )
        val resolvedGatewayUrl = gatewayUrl ?: "wss://$resolvedVmId.metaaivm.com/"
        val resolvedVmName = vmName ?: resolvedVmId

        // Best-effort wake so a sleeping personal VM can accept the gateway connection.
        runCatching {
            request(
                method = "POST",
                path = "/api/hatch/vm/wake",
                cookieHeader = cookieHeader,
                jsonBody = buildJsonObject {
                    put("vm_id", resolvedVmId)
                    put("retry_count", 0)
                }.toString(),
            )
        }

        val authCheck = try {
            request(
                method = "POST",
                path = "/api/auth/check",
                cookieHeader = cookieHeader,
                jsonBody = "{}",
            )
        } catch (_: Exception) {
            throw GatewayProbeException("control_plane:auth_check_network")
        }
        if (authCheck.status == 401 || authCheck.status == 403) {
            throw GatewayProbeException("control_plane:auth_check_signed_out_${authCheck.status}")
        }
        val accessToken = parseObject(authCheck.body)?.string("access_token")?.takeIf { it.isNotBlank() }

        val tokenBody = buildJsonObject {
            put("vmAddress", resolvedGatewayUrl)
            put("vmName", resolvedVmName)
        }.toString()
        var tokenResp = try {
            request(
                method = "POST",
                path = "/api/hatch/token",
                cookieHeader = cookieHeader,
                jsonBody = tokenBody,
                bearer = accessToken,
            )
        } catch (_: Exception) {
            throw GatewayProbeException("control_plane:hatch_token_network")
        }
        if (accessToken != null && (tokenResp.status == 400 || tokenResp.status == 401 || tokenResp.status == 403)) {
            // Some control-plane revisions accept the profile cookie without the optional bearer token.
            tokenResp = try {
                request(
                    method = "POST",
                    path = "/api/hatch/token",
                    cookieHeader = cookieHeader,
                    jsonBody = tokenBody,
                    bearer = null,
                )
            } catch (_: Exception) {
                throw GatewayProbeException("control_plane:hatch_token_network")
            }
        }
        if (tokenResp.status == 401 || tokenResp.status == 403) {
            throw GatewayProbeException("control_plane:hatch_token_signed_out_${tokenResp.status}")
        }
        if (tokenResp.status != 200) {
            throw GatewayProbeException("control_plane:hatch_token_http_${tokenResp.status}")
        }
        val tokenObj = parseObject(tokenResp.body)
            ?: throw GatewayProbeException("control_plane:hatch_token_bad_json")
        val authToken = tokenObj.string("token")?.takeIf { it.isNotBlank() }
            ?: throw GatewayProbeException("control_plane:hatch_token_missing")
        var notary = (tokenObj.string("notary_token") ?: tokenObj.string("notaryToken"))
            ?.takeIf { it.isNotBlank() && !it.startsWith("delegation.") }
        if (notary == null) {
            runCatching {
                request(
                    method = "POST",
                    path = "/api/hatch/noise-notary-token",
                    cookieHeader = cookieHeader,
                    jsonBody = buildJsonObject { put("vmName", resolvedVmName) }.toString(),
                )
            }.getOrNull()?.takeIf { it.status == 200 }?.let { notaryResp ->
                val obj = parseObject(notaryResp.body)
                notary = (obj?.string("notaryToken") ?: obj?.string("notary_token"))
                    ?.takeIf { it.isNotBlank() && !it.startsWith("delegation.") }
            }
        }

        return GatewayCredentials(
            vmId = resolvedVmId,
            vmName = resolvedVmName,
            gatewayUrl = resolvedGatewayUrl,
            authToken = authToken,
            notaryToken = notary,
            authCheckStatus = authCheck.status,
            accessTokenPresent = accessToken != null,
        )
    }

    private fun tryLease(cookieHeader: String): Triple<String, String, String>? {
        for (vmType in listOf("standard", "hatch_vm")) {
            val body = buildJsonObject { put("vmType", vmType) }.toString()
            val resp = try {
                request("POST", "/api/hatch/lease-vm", cookieHeader, jsonBody = body)
            } catch (_: Exception) {
                continue
            }
            if (resp.status == 401 || resp.status == 403) {
                throw GatewayProbeException("control_plane:lease_signed_out_${resp.status}")
            }
            if (resp.status != 200) continue
            val obj = parseObject(resp.body) ?: continue
            if (obj.string("status") != "assigned") continue
            val url = obj.string("gatewayUrl")?.takeIf { it.isNotBlank() } ?: continue
            val name = obj.string("vmName")?.takeIf { it.isNotBlank() }
                ?: obj.string("vmId")?.takeIf { it.isNotBlank() }
                ?: continue
            val id = obj.string("vmId")?.takeIf { it.isNotBlank() }
                ?: vmIdFromGatewayUrl(url)
                ?: name
            return Triple(id, name, url)
        }
        return null
    }

    private fun request(
        method: String,
        path: String,
        cookieHeader: String,
        jsonBody: String? = null,
        bearer: String? = null,
    ): HttpJsonResult {
        val builder = Request.Builder()
            .url("https://muse.ai$path")
            .header("User-Agent", userAgent)
            .header("Referer", "https://muse.ai/")
            .header("Origin", "https://muse.ai")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Sec-Fetch-Mode", "cors")
            .header("Sec-Fetch-Dest", "empty")
            .header("Accept", "application/json")
            .header("Cookie", cookieHeader)
        if (bearer != null) builder.header("Authorization", "Bearer $bearer")
        if (method == "POST") {
            val payload = jsonBody ?: ""
            builder.post(payload.toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { resp ->
            return HttpJsonResult(resp.code, resp.body?.bytes() ?: ByteArray(0))
        }
    }

    private fun parseObject(body: ByteArray): JsonObject? {
        if (body.isEmpty()) return null
        return try {
            Json.parseToJsonElement(body.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun vmIdFromGatewayUrl(url: String): String? =
        Regex("^wss://([a-z0-9-]{8,64})\\.metaaivm\\.com/?$", RegexOption.IGNORE_CASE)
            .find(url.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?.lowercase()

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
