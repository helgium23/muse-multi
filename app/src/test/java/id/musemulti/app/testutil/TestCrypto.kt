package id.musemulti.app.testutil

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Ed25519 helpers for updater tests (BouncyCastle, same provider as production verifier). */
object TestCrypto {
    private val provider = BouncyCastleProvider()

    class TestKey(val privatePkcs8B64: String, val publicSpkiB64: String) {
        val publicBytes: ByteArray get() = Base64.getDecoder().decode(publicSpkiB64)
    }

    fun generateKey(): TestKey {
        val gen = KeyPairGenerator.getInstance("Ed25519", provider)
        gen.initialize(256, java.security.SecureRandom())
        val kp = gen.generateKeyPair()
        val enc = Base64.getEncoder()
        return TestKey(enc.encodeToString(kp.private.encoded), enc.encodeToString(kp.public.encoded))
    }

    fun sign(privatePkcs8B64: String, message: ByteArray): ByteArray {
        val key = KeyFactory.getInstance("Ed25519", provider)
            .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privatePkcs8B64)))
        val sig = Signature.getInstance("Ed25519", provider)
        sig.initSign(key)
        sig.update(message)
        return sig.sign()
    }

    fun verify(publicSpkiB64: String, message: ByteArray, signature: ByteArray): Boolean {
        val key = KeyFactory.getInstance("Ed25519", provider)
            .generatePublic(java.security.spec.X509EncodedKeySpec(Base64.getDecoder().decode(publicSpkiB64)))
        val sig = Signature.getInstance("Ed25519", provider)
        sig.initVerify(key)
        sig.update(message)
        return sig.verify(signature)
    }

    /** Builds an envelope around arbitrary payload bytes. */
    fun envelope(payloadBytes: ByteArray, privatePkcs8B64: String, schema: Int = 1): String {
        val enc = Base64.getEncoder()
        val signature = sign(privatePkcs8B64, payloadBytes)
        return buildJsonObject {
            put("schema", schema)
            put("payload", enc.encodeToString(payloadBytes))
            put("signature", enc.encodeToString(signature))
        }.toString()
    }

    data class Payload(
        val schema: Int = 1,
        val versionCode: Int = 2,
        val versionName: String = "1.1.0",
        val apkUrl: String = "https://github.com/example/muse-multi/releases/download/v1.1.0/app-release.apk",
        val sha256: String = "a".repeat(64),
        val sizeBytes: Long = 1024L,
        val mandatory: Boolean = false,
        val minSupportedVersionCode: Int = 1,
        val publishedAt: String = "2026-12-29T10:00:00Z",
        val changelog: List<String> = listOf("Perbaikan login popup Meta"),
    )

    fun payloadJson(p: Payload = Payload()): String = buildJsonObject {
        put("schema", p.schema)
        put("versionCode", p.versionCode)
        put("versionName", p.versionName)
        put("apkUrl", p.apkUrl)
        put("sha256", p.sha256)
        put("sizeBytes", p.sizeBytes)
        put("mandatory", p.mandatory)
        put("minSupportedVersionCode", p.minSupportedVersionCode)
        put("publishedAt", p.publishedAt)
        put("changelog", buildJsonArray { p.changelog.forEach { add(JsonPrimitive(it)) } })
    }.toString()

    /** Builds a signed envelope for [p], with optional raw text overrides at the JSON level. */
    fun signedEnvelope(
        key: TestKey,
        p: Payload = Payload(),
        schema: Int = 1,
        mutate: (JsonObject) -> JsonObject = { it },
    ): ByteArray {
        val base = Json.parseToJsonElement(payloadJson(p)) as JsonObject
        val payloadBytes = mutate(base).toString().toByteArray(Charsets.UTF_8)
        return envelope(payloadBytes, key.privatePkcs8B64, schema).toByteArray(Charsets.UTF_8)
    }

    fun mutate(obj: JsonObject, key: String, value: kotlinx.serialization.json.JsonElement): JsonObject =
        JsonObject(obj + (key to value))

    fun remove(obj: JsonObject, key: String): JsonObject = JsonObject(obj - key)

    fun bool(el: kotlinx.serialization.json.JsonElement?): Boolean? =
        (el as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
}
