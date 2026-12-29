package id.musemulti.app.update

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.Texts
import id.musemulti.app.core.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.net.URI
import java.time.Instant
import java.util.Base64
import java.util.Locale

/**
 * Verifies a signed update manifest envelope (§5.1):
 * { "schema": 1, "payload": base64(payload JSON bytes), "signature": base64(Ed25519 over payload bytes) }
 */
object ManifestVerifier {
    const val ENVELOPE_SCHEMA = 1
    const val MAX_ENVELOPE_BYTES = 24 * 1024
    const val MAX_PAYLOAD_BYTES = 16 * 1024
    const val MAX_APK_BYTES = 300L * 1024L * 1024L
    const val MAX_CHANGELOG_ITEMS = 20
    const val MAX_CHANGELOG_ITEM = 200

    private val ENVELOPE_KEYS = setOf("schema", "payload", "signature")
    private val PAYLOAD_KEYS = setOf(
        "schema", "versionCode", "versionName", "apkUrl", "sha256", "sizeBytes",
        "mandatory", "minSupportedVersionCode", "publishedAt", "changelog",
    )
    private val SHA256_RE = Regex("^[0-9a-f]{64}$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private fun reject(detail: String, code: UpdateErrorCode = UpdateErrorCode.VALIDATION): AppResult<UpdateManifest> =
        fail(AppError.UpdateRejected(code, retryable = false, detail = detail))

    fun verify(
        envelopeBytes: ByteArray,
        publicKeySpkiBase64: String,
        allowedHosts: Set<String> = GitHubHosts.DEFAULT,
        now: Long = 0L,
        verifier: Ed25519Verifier = DefaultEd25519Verifier.instance,
    ): AppResult<UpdateManifest> {
        if (envelopeBytes.isEmpty() || envelopeBytes.size > MAX_ENVELOPE_BYTES) return reject("envelope_size")
        val envelope: JsonObject = try {
            Json.parseToJsonElement(String(envelopeBytes, Charsets.UTF_8)) as? JsonObject
                ?: return reject("envelope_not_object")
        } catch (e: Exception) {
            return reject("envelope_json")
        }
        if (envelope.keys != ENVELOPE_KEYS) return reject("envelope_keys")
        if (strictInt(envelope["schema"]) != ENVELOPE_SCHEMA) return reject("envelope_schema")

        val payloadB64 = strictString(envelope["payload"]) ?: return reject("payload_type")
        val signatureB64 = strictString(envelope["signature"]) ?: return reject("signature_type")
        val payloadBytes: ByteArray = try {
            Base64.getDecoder().decode(payloadB64)
        } catch (e: Exception) {
            return reject("payload_base64")
        }
        val signature: ByteArray = try {
            Base64.getDecoder().decode(signatureB64)
        } catch (e: Exception) {
            return reject("signature_base64")
        }
        if (payloadBytes.size > MAX_PAYLOAD_BYTES) return reject("payload_too_large")
        if (signature.size != 64) return reject("signature_size", UpdateErrorCode.SIGNATURE)

        val publicKey: ByteArray = try {
            Base64.getDecoder().decode(publicKeySpkiBase64)
        } catch (e: Exception) {
            return reject("public_key_invalid", UpdateErrorCode.SIGNATURE)
        }
        if (publicKey.isEmpty()) return reject("public_key_empty", UpdateErrorCode.SIGNATURE)
        val verified = try {
            verifier.verify(publicKey, payloadBytes, signature)
        } catch (e: Exception) {
            false
        }
        if (!verified) return reject("signature", UpdateErrorCode.SIGNATURE)

        return parsePayload(payloadBytes, allowedHosts)
    }

    private fun parsePayload(payloadBytes: ByteArray, allowedHosts: Set<String>): AppResult<UpdateManifest> {
        val obj: JsonObject = try {
            Json.parseToJsonElement(String(payloadBytes, Charsets.UTF_8)) as? JsonObject ?: return reject("payload_not_object")
        } catch (e: Exception) {
            return reject("payload_json")
        }
        if (obj.keys != PAYLOAD_KEYS) return reject("payload_keys")
        if (strictInt(obj["schema"]) != 1) return reject("schema")

        val versionCode = strictInt(obj["versionCode"]) ?: return reject("versionCode")
        if (versionCode <= 0) return reject("versionCode")

        val versionName = strictString(obj["versionName"]) ?: return reject("versionName")
        if (versionName.isBlank() || versionName.length != versionName.trim().length || Texts.codePointLength(versionName) > 24) {
            return reject("versionName")
        }

        val apkUrl = strictString(obj["apkUrl"]) ?: return reject("apkUrl")
        if (!isValidApkUrl(apkUrl, allowedHosts)) return reject("apkUrl")

        val sha256 = strictString(obj["sha256"]) ?: return reject("sha256")
        if (!SHA256_RE.matches(sha256)) return reject("sha256")

        val sizeBytes = strictLong(obj["sizeBytes"]) ?: return reject("sizeBytes")
        if (sizeBytes < 1L || sizeBytes > MAX_APK_BYTES) return reject("sizeBytes")

        val mandatory = strictBoolean(obj["mandatory"]) ?: return reject("mandatory")

        val minSupported = strictInt(obj["minSupportedVersionCode"]) ?: return reject("minSupportedVersionCode")
        if (minSupported < 1 || minSupported > versionCode) return reject("minSupportedVersionCode")

        val publishedAt = strictString(obj["publishedAt"]) ?: return reject("publishedAt")
        try {
            Instant.parse(publishedAt)
        } catch (e: Exception) {
            return reject("publishedAt")
        }

        val changelogEl = obj["changelog"] as? JsonArray ?: return reject("changelog")
        if (changelogEl.size > MAX_CHANGELOG_ITEMS) return reject("changelog")
        val changelog = mutableListOf<String>()
        for (item in changelogEl) {
            val text = strictString(item) ?: return reject("changelog_item")
            if (Texts.codePointLength(text) > MAX_CHANGELOG_ITEM) return reject("changelog_item")
            changelog += text
        }

        return AppResult.Success(
            UpdateManifest(
                schema = 1,
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                mandatory = mandatory,
                minSupportedVersionCode = minSupported,
                publishedAt = publishedAt,
                changelog = changelog,
            ),
        )
    }

    private fun isValidApkUrl(url: String, allowedHosts: Set<String>): Boolean {
        if (url.any { it.isWhitespace() } || url.contains('\\')) return false
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val authority = uri.rawAuthority ?: return false
        if (authority.contains('@')) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host.endsWith(".") || host.contains('%') || !host.all { it.code < 128 }) return false
        if (IPV4.matches(host) || host.contains(':')) return false
        return allowedHosts.any { raw ->
            val d = raw.trim().lowercase(Locale.ROOT)
            d.isNotEmpty() && (host == d || host.endsWith(".$d"))
        }
    }

    private fun strictString(el: JsonElement?): String? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull || !p.isString) return null
        return p.content
    }

    private fun strictLong(el: JsonElement?): Long? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        if (!Regex("^-?\\d+$").matches(p.content)) return null
        return p.content.toLongOrNull()
    }

    private fun strictInt(el: JsonElement?): Int? {
        val l = strictLong(el) ?: return null
        return l.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    }

    private fun strictBoolean(el: JsonElement?): Boolean? {
        val p = el as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        return p.booleanOrNull
    }
}
