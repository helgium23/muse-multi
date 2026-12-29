package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.testutil.TestCrypto
import id.musemulti.app.testutil.TestCrypto.Payload
import id.musemulti.app.testutil.TestCrypto.mutate
import id.musemulti.app.testutil.TestCrypto.remove
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test
import java.util.Base64

/** L0 — signed manifest envelope & payload validation (T-UPD-MAN-01..14). */
class ManifestVerifierTest {
    private val key = TestCrypto.generateKey()
    private val otherKey = TestCrypto.generateKey()
    private val now = 1_800_000_000_000L

    private fun envelope(payloadBytes: ByteArray, signature: ByteArray, schema: Int = 1): ByteArray {
        val enc = Base64.getEncoder()
        return buildJsonObject {
            put("schema", schema)
            put("payload", enc.encodeToString(payloadBytes))
            put("signature", enc.encodeToString(signature))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun signed(p: Payload = Payload(), mutate: (JsonObject) -> JsonObject = { it }): ByteArray =
        TestCrypto.signedEnvelope(key, p, mutate = mutate)

    private fun verify(
        bytes: ByteArray,
        publicKey: String = key.publicSpkiB64,
        allowedHosts: Set<String> = GitHubHosts.DEFAULT,
    ): AppResult<UpdateManifest> = ManifestVerifier.verify(bytes, publicKey, allowedHosts, now)

    private fun rejects(bytes: ByteArray, code: UpdateErrorCode, detail: String? = null, publicKey: String = key.publicSpkiB64) {
        val r = verify(bytes, publicKey)
        assertThat(r).isInstanceOf(AppResult.Failure::class.java)
        val err = (r as AppResult.Failure).error
        assertThat(err).isInstanceOf(AppError.UpdateRejected::class.java)
        val rej = err as AppError.UpdateRejected
        assertThat(rej.code).isEqualTo(code)
        if (detail != null) assertThat(rej.detail).isEqualTo(detail)
        assertThat(rej.retryable).isFalse()
    }

    @Test
    fun `T-UPD-MAN-01 valid signed envelope parses all fields`() {
        val r = verify(signed())
        assertThat(r).isInstanceOf(AppResult.Success::class.java)
        val m = (r as AppResult.Success).value
        assertThat(m.schema).isEqualTo(1)
        assertThat(m.versionCode).isEqualTo(2)
        assertThat(m.versionName).isEqualTo("1.1.0")
        assertThat(m.apkUrl).isEqualTo(Payload().apkUrl)
        assertThat(m.sha256).isEqualTo("a".repeat(64))
        assertThat(m.sizeBytes).isEqualTo(1024L)
        assertThat(m.mandatory).isFalse()
        assertThat(m.minSupportedVersionCode).isEqualTo(1)
        assertThat(m.publishedAt).isEqualTo("2026-12-29T10:00:00Z")
        assertThat(m.changelog).containsExactly("Perbaikan login popup Meta")
    }

    @Test
    fun `T-UPD-MAN-02 modified payload byte fails signature`() {
        val payloadBytes = TestCrypto.payloadJson().toByteArray(Charsets.UTF_8)
        val sig = TestCrypto.sign(key.privatePkcs8B64, payloadBytes)
        // Flip one character inside a string value (same length, different content).
        val tampered = String(payloadBytes, Charsets.UTF_8).replace("1.1.0", "1.1.1").toByteArray(Charsets.UTF_8)
        assertThat(tampered).isNotEqualTo(payloadBytes)
        rejects(envelope(tampered, sig), UpdateErrorCode.SIGNATURE, "signature")
    }

    @Test
    fun `T-UPD-MAN-03 modified or wrong size signature fails`() {
        val payloadBytes = TestCrypto.payloadJson().toByteArray(Charsets.UTF_8)
        val sig = TestCrypto.sign(key.privatePkcs8B64, payloadBytes)
        val flipped = sig.copyOf().also { it[10] = (it[10].toInt() xor 0x01).toByte() }
        rejects(envelope(payloadBytes, flipped), UpdateErrorCode.SIGNATURE, "signature")
        rejects(envelope(payloadBytes, sig.copyOf(63)), UpdateErrorCode.SIGNATURE, "signature_size")
        rejects(envelope(payloadBytes, sig + byteArrayOf(0)), UpdateErrorCode.SIGNATURE, "signature_size")
        rejects(envelope(payloadBytes, ByteArray(0)), UpdateErrorCode.SIGNATURE, "signature_size")
    }

    @Test
    fun `T-UPD-MAN-04 envelope signed by another key fails`() {
        val bytes = TestCrypto.signedEnvelope(otherKey, Payload())
        rejects(bytes, UpdateErrorCode.SIGNATURE, "signature")
        // Verifying with a malformed or empty public key also fails as SIGNATURE.
        rejects(signed(), UpdateErrorCode.SIGNATURE, "public_key_invalid", publicKey = "!!!not-base64!!!")
        rejects(signed(), UpdateErrorCode.SIGNATURE, "public_key_empty", publicKey = "")
    }

    @Test
    fun `T-UPD-MAN-05 malformed envelopes are rejected structurally`() {
        rejects("not json".toByteArray(), UpdateErrorCode.VALIDATION, "envelope_json")
        rejects("[]".toByteArray(), UpdateErrorCode.VALIDATION, "envelope_not_object")
        rejects(ByteArray(0), UpdateErrorCode.VALIDATION, "envelope_size")

        val good = signed()
        val obj = Json.parseToJsonElement(String(good, Charsets.UTF_8)) as JsonObject

        // Extra envelope field
        val extra = JsonObject(obj + ("extra" to JsonPrimitive(1))).toString().toByteArray()
        rejects(extra, UpdateErrorCode.VALIDATION, "envelope_keys")
        // Missing field
        val missing = JsonObject(obj - "signature").toString().toByteArray()
        rejects(missing, UpdateErrorCode.VALIDATION, "envelope_keys")
        // schema != 1
        val schema2 = JsonObject(obj + ("schema" to JsonPrimitive(2))).toString().toByteArray()
        rejects(schema2, UpdateErrorCode.VALIDATION, "envelope_schema")
        val schemaStr = JsonObject(obj + ("schema" to JsonPrimitive("1"))).toString().toByteArray()
        rejects(schemaStr, UpdateErrorCode.VALIDATION, "envelope_schema")
        // wrong types
        val payloadInt = JsonObject(obj + ("payload" to JsonPrimitive(123))).toString().toByteArray()
        rejects(payloadInt, UpdateErrorCode.VALIDATION, "payload_type")
        val sigBool = JsonObject(obj + ("signature" to JsonPrimitive(true))).toString().toByteArray()
        rejects(sigBool, UpdateErrorCode.VALIDATION, "signature_type")
    }

    @Test
    fun `T-UPD-MAN-06 invalid base64 in envelope is rejected`() {
        val obj = buildJsonObject {
            put("schema", 1)
            put("payload", "!!!not-base64!!!")
            put("signature", "AAAA")
        }
        rejects(obj.toString().toByteArray(), UpdateErrorCode.VALIDATION, "payload_base64")

        val enc = Base64.getEncoder()
        val obj2 = buildJsonObject {
            put("schema", 1)
            put("payload", enc.encodeToString(TestCrypto.payloadJson().toByteArray()))
            put("signature", "@@@@")
        }
        rejects(obj2.toString().toByteArray(), UpdateErrorCode.VALIDATION, "signature_base64")
    }

    @Test
    fun `T-UPD-MAN-07 oversized payload and envelope are rejected before parsing`() {
        // Payload > 16 KB but envelope still < 24 KB.
        val bigPayload = ("{\"pad\":\"" + "x".repeat(17 * 1024) + "\"}").toByteArray()
        val bigEnvelope = envelope(bigPayload, TestCrypto.sign(key.privatePkcs8B64, bigPayload))
        assertThat(bigEnvelope.size).isLessThan(ManifestVerifier.MAX_ENVELOPE_BYTES)
        rejects(bigEnvelope, UpdateErrorCode.VALIDATION, "payload_too_large")

        // Envelope > 24 KB.
        val huge = ByteArray(ManifestVerifier.MAX_ENVELOPE_BYTES + 1) { ' '.code.toByte() }
        rejects(huge, UpdateErrorCode.VALIDATION, "envelope_size")
        // Exactly at the limit is not rejected for size (it is rejected later as JSON/keys).
        val atLimit = ByteArray(ManifestVerifier.MAX_ENVELOPE_BYTES) { ' '.code.toByte() }
        rejects(atLimit, UpdateErrorCode.VALIDATION, "envelope_json")
    }

    @Test
    fun `T-UPD-MAN-10 minSupportedVersionCode bounds`() {
        // > versionCode → invalid manifest
        rejects(signed(Payload(versionCode = 5, minSupportedVersionCode = 6)), UpdateErrorCode.VALIDATION, "minSupportedVersionCode")
        // 0 → invalid
        rejects(signed(Payload(minSupportedVersionCode = 0)), UpdateErrorCode.VALIDATION, "minSupportedVersionCode")
        // negative → invalid
        rejects(signed(Payload(minSupportedVersionCode = -1)), UpdateErrorCode.VALIDATION, "minSupportedVersionCode")
        // == versionCode → valid manifest; mandatory once current < versionCode
        val r = verify(signed(Payload(versionCode = 6, minSupportedVersionCode = 6)))
        assertThat(r).isInstanceOf(AppResult.Success::class.java)
        val d = VersionPolicy.evaluate((r as AppResult.Success).value, currentVersionCode = 5)
        assertThat(d).isEqualTo(VersionDecision.Available(r.value, effectiveMandatory = true))
    }

    @Test
    fun `T-UPD-MAN-11 minSupported equal to versionCode equal to current plus one is mandatory`() {
        val r = verify(signed(Payload(versionCode = 2, minSupportedVersionCode = 2)))
        val m = (r as AppResult.Success).value
        val d = VersionPolicy.evaluate(m, currentVersionCode = 1) as VersionDecision.Available
        assertThat(d.effectiveMandatory).isTrue()
        // Still not mandatory when the user already has that version.
        assertThat(VersionPolicy.evaluate(m, currentVersionCode = 2)).isEqualTo(VersionDecision.UpToDate)
    }

    @Test
    fun `T-UPD-MAN-12 invalid payload fields are all rejected`() {
        // versionName
        rejects(signed(Payload(versionName = "")), UpdateErrorCode.VALIDATION, "versionName")
        rejects(signed(Payload(versionName = "1".repeat(25))), UpdateErrorCode.VALIDATION, "versionName")
        rejects(signed(Payload(versionName = " 1.0.0")), UpdateErrorCode.VALIDATION, "versionName")
        rejects(signed(Payload(versionName = "1.0.0 ")), UpdateErrorCode.VALIDATION, "versionName")
        assertThat(verify(signed(Payload(versionName = "1".repeat(24))))).isInstanceOf(AppResult.Success::class.java)

        // sha256
        rejects(signed(Payload(sha256 = "A".repeat(64))), UpdateErrorCode.VALIDATION, "sha256")
        rejects(signed(Payload(sha256 = "a".repeat(63))), UpdateErrorCode.VALIDATION, "sha256")
        rejects(signed(Payload(sha256 = "g".repeat(64))), UpdateErrorCode.VALIDATION, "sha256")
        rejects(signed(Payload(sha256 = "")), UpdateErrorCode.VALIDATION, "sha256")

        // sizeBytes
        rejects(signed(Payload(sizeBytes = 0)), UpdateErrorCode.VALIDATION, "sizeBytes")
        rejects(signed(Payload(sizeBytes = -5)), UpdateErrorCode.VALIDATION, "sizeBytes")
        rejects(signed(Payload(sizeBytes = 300L * 1024 * 1024 + 1)), UpdateErrorCode.VALIDATION, "sizeBytes")
        assertThat(verify(signed(Payload(sizeBytes = 300L * 1024 * 1024)))).isInstanceOf(AppResult.Success::class.java)

        // apkUrl
        listOf(
            "http://github.com/x.apk",
            "https://user@github.com/x.apk",
            "https://user:pass@github.com/x.apk",
            "https://evil.com/x.apk",
            "https://github.com.evil.com/x.apk",
            "https://evil-github.com/x.apk",
            "https://github.com:8443/x.apk",
            "https://github.com./x.apk",
            "https://127.0.0.1/x.apk",
            "https://github.com/x y.apk",
            "https://github.com\\@evil.com/x.apk",
            "ftp://github.com/x.apk",
            "not a url",
        ).forEach { url ->
            rejects(signed(Payload(apkUrl = url)), UpdateErrorCode.VALIDATION, "apkUrl")
        }
        // Allowlisted hosts and subdomains pass.
        listOf(
            "https://github.com/org/repo/releases/download/v1/app.apk",
            "https://objects.githubusercontent.com/x.apk",
            "https://release-assets.githubusercontent.com/x.apk",
            "https://raw.githubusercontent.com/org/repo/main/app.apk",
            "https://github.com:443/x.apk",
        ).forEach { url ->
            assertThat(verify(signed(Payload(apkUrl = url)))).isInstanceOf(AppResult.Success::class.java)
        }
        // Custom allowlist is honoured.
        val custom = verify(signed(Payload(apkUrl = "https://downloads.example.org/app.apk")), allowedHosts = setOf("example.org"))
        assertThat(custom).isInstanceOf(AppResult.Success::class.java)
        rejects(signed(Payload(apkUrl = "https://downloads.example.org/app.apk")), UpdateErrorCode.VALIDATION, "apkUrl")

        // changelog
        rejects(signed(Payload(changelog = List(21) { "item $it" })), UpdateErrorCode.VALIDATION, "changelog")
        rejects(signed(Payload(changelog = listOf("x".repeat(201)))), UpdateErrorCode.VALIDATION, "changelog_item")
        assertThat(verify(signed(Payload(changelog = List(20) { "x".repeat(200) })))).isInstanceOf(AppResult.Success::class.java)
        assertThat(verify(signed(Payload(changelog = emptyList())))).isInstanceOf(AppResult.Success::class.java)

        // publishedAt
        rejects(signed(Payload(publishedAt = "29-12-2026")), UpdateErrorCode.VALIDATION, "publishedAt")
        rejects(signed(Payload(publishedAt = "")), UpdateErrorCode.VALIDATION, "publishedAt")

        // versionCode
        rejects(signed(Payload(versionCode = 0)), UpdateErrorCode.VALIDATION, "versionCode")
        rejects(signed(Payload(versionCode = -3)), UpdateErrorCode.VALIDATION, "versionCode")
        rejects(signed(mutate = { mutate(it, "versionCode", JsonPrimitive("2")) }), UpdateErrorCode.VALIDATION, "versionCode")
        rejects(signed(mutate = { mutate(it, "sizeBytes", JsonPrimitive("1024")) }), UpdateErrorCode.VALIDATION, "sizeBytes")
        rejects(signed(mutate = { mutate(it, "mandatory", JsonPrimitive("false")) }), UpdateErrorCode.VALIDATION, "mandatory")
        rejects(signed(mutate = { mutate(it, "changelog", JsonPrimitive("text")) }), UpdateErrorCode.VALIDATION, "changelog")
        rejects(signed(mutate = { mutate(it, "changelog", buildJsonArray { add(JsonPrimitive(5)) }) }), UpdateErrorCode.VALIDATION, "changelog_item")
        rejects(signed(mutate = { mutate(it, "publishedAt", JsonPrimitive(123)) }), UpdateErrorCode.VALIDATION, "publishedAt")
    }

    @Test
    fun `T-UPD-MAN-13 unknown payload fields and non object payload are rejected`() {
        rejects(signed(mutate = { mutate(it, "extra", JsonPrimitive("field")) }), UpdateErrorCode.VALIDATION, "payload_keys")
        rejects(signed(mutate = { remove(it, "changelog") }), UpdateErrorCode.VALIDATION, "payload_keys")
        rejects(signed(mutate = { mutate(it, "schema", JsonPrimitive(2)) }), UpdateErrorCode.VALIDATION, "schema")

        val arrayPayload = "[1,2,3]".toByteArray()
        rejects(envelope(arrayPayload, TestCrypto.sign(key.privatePkcs8B64, arrayPayload)), UpdateErrorCode.VALIDATION, "payload_not_object")
        val invalidJson = "{oops".toByteArray()
        rejects(envelope(invalidJson, TestCrypto.sign(key.privatePkcs8B64, invalidJson)), UpdateErrorCode.VALIDATION, "payload_json")
    }

    @Test
    fun `T-UPD-MAN-14 signature covers payload bytes as is`() {
        val payload = TestCrypto.payloadJson()
        val reordered = JsonObject(Json.parseToJsonElement(payload) as JsonObject).let { obj ->
            // Whitespace and key order are changed, then re-signed.
            "{\n  " + obj.entries.reversed().joinToString(",\n  ") { (k, v) -> "\"$k\": $v" } + "\n}"
        }.toByteArray(Charsets.UTF_8)
        val resign = envelope(reordered, TestCrypto.sign(key.privatePkcs8B64, reordered))
        assertThat(verify(resign)).isInstanceOf(AppResult.Success::class.java)

        // The same changed bytes with the original signature fail.
        val originalSig = TestCrypto.sign(key.privatePkcs8B64, payload.toByteArray(Charsets.UTF_8))
        rejects(envelope(reordered, originalSig), UpdateErrorCode.SIGNATURE, "signature")
    }
}
