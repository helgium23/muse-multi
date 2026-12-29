package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.testutil.TestCrypto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/**
 * T-PUB-07 (app side) - the envelope signed by the `:tools:publish` CLI (see
 * tools/publish/src/test/resources/roundtrip/README.txt) verifies with the app's own
 * BouncyCastle/RFC 8032 verifier. The fixture files under app/src/test/resources/roundtrip
 * are byte-identical copies of public.key, sample.apk and update.json produced by the CLI.
 */
class CrossImplManifestFixtureTest {
    private fun resource(name: String): ByteArray =
        javaClass.getResourceAsStream("/roundtrip/$name")?.use { it.readBytes() }
            ?: error("missing test resource /roundtrip/$name")

    private fun AppResult<*>.rejectedCode(): UpdateErrorCode {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        val error = (this as AppResult.Failure).error
        assertThat(error).isInstanceOf(AppError.UpdateRejected::class.java)
        return (error as AppError.UpdateRejected).code
    }

    @Test
    fun `T-PUB-07 app ManifestVerifier accepts the envelope produced by the publish CLI`() {
        val envelope = resource("update.json")
        val apk = resource("sample.apk")
        val publicKey = String(resource("public.key"), Charsets.UTF_8).trim()

        val result = ManifestVerifier.verify(envelope, publicKey)
        assertThat(result).isInstanceOf(AppResult.Success::class.java)
        val m = (result as AppResult.Success).value
        assertThat(m.schema).isEqualTo(1)
        assertThat(m.versionCode).isEqualTo(2)
        assertThat(m.versionName).isEqualTo("1.1.0")
        assertThat(m.apkUrl).isEqualTo("https://github.com/example/muse-multi/releases/download/v1.1.0/app-release.apk")
        assertThat(m.mandatory).isFalse()
        assertThat(m.minSupportedVersionCode).isEqualTo(1)
        assertThat(m.publishedAt).isEqualTo("2026-12-29T10:00:00Z")
        assertThat(m.changelog).containsExactly("Perbaikan login popup Meta", "Stabilisasi unduhan").inOrder()

        // The sha256/sizeBytes inside the signed payload describe the fixture APK generated alongside it.
        assertThat(apk).hasLength(4096)
        assertThat(m.sizeBytes).isEqualTo(apk.size.toLong())
        val computedSha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        assertThat(m.sha256).isEqualTo(computedSha)

        // The payload is Base64 JSON produced by the tool (schema 1, versionCode 2).
        val env = Json.parseToJsonElement(String(envelope, Charsets.UTF_8)) as JsonObject
        val payloadJson = String(Base64.getDecoder().decode(env["payload"]!!.jsonPrimitive.content), Charsets.UTF_8)
        assertThat(payloadJson).contains("\"versionCode\":2")
        assertThat(payloadJson).contains("\"versionName\":\"1.1.0\"")
    }

    @Test
    fun `T-PUB-07 app verifier rejects the publish fixture when tampered or checked with another key`() {
        val envelope = resource("update.json")
        val publicKey = String(resource("public.key"), Charsets.UTF_8).trim()
        val text = String(envelope, Charsets.UTF_8)
        val env = Json.parseToJsonElement(text) as JsonObject

        // (a) Flip one base64 character of the signature -> SIGNATURE.
        val sig = env["signature"]!!.jsonPrimitive.content
        val tamperedSig = (if (sig[0] == 'A') 'B' else 'A') + sig.substring(1)
        val tamperedEnvelope = text.replace(sig, tamperedSig).toByteArray(Charsets.UTF_8)
        assertThat(ManifestVerifier.verify(tamperedEnvelope, publicKey).rejectedCode()).isEqualTo(UpdateErrorCode.SIGNATURE)

        // (b) A structurally valid payload whose bytes were changed without re-signing -> SIGNATURE.
        val payloadBytes = Base64.getDecoder().decode(env["payload"]!!.jsonPrimitive.content)
        payloadBytes[0] = (payloadBytes[0].toInt() xor 0x20).toByte()
        val modified = JsonObject(
            env.toMutableMap().apply { put("payload", JsonPrimitive(Base64.getEncoder().encodeToString(payloadBytes))) },
        )
        assertThat(ManifestVerifier.verify(modified.toString().toByteArray(Charsets.UTF_8), publicKey).rejectedCode())
            .isEqualTo(UpdateErrorCode.SIGNATURE)

        // (c) A different (valid) Ed25519 key must not verify the CLI-signed fixture.
        val otherKey = TestCrypto.generateKey()
        assertThat(ManifestVerifier.verify(envelope, otherKey.publicSpkiB64).rejectedCode()).isEqualTo(UpdateErrorCode.SIGNATURE)

        // (d) A different allowed-hosts policy does not break signature verification but rejects the foreign apkUrl host.
        val restricted = ManifestVerifier.verify(envelope, publicKey, allowedHosts = setOf("downloads.example.org"))
        assertThat(restricted.rejectedCode()).isEqualTo(UpdateErrorCode.VALIDATION)
    }
}
