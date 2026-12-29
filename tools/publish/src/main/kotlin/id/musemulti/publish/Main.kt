package id.musemulti.publish

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.net.URI
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import kotlin.system.exitProcess

const val MAX_APK_BYTES = 300L * 1024L * 1024L
const val MAX_CHANGELOG_ITEMS = 20
const val MAX_CHANGELOG_ITEM = 200
const val MAX_VERSION_NAME = 24

class PublishException(message: String) : Exception(message)

/** Core publishing logic (pure enough for unit tests; no Android dependencies). */
object Publisher {
    private val BC = BouncyCastleProvider()
    private val SHA256_RE = Regex("^[0-9a-f]{64}$")
    private val INT_RE = Regex("^-?\\d+$")
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    init {
        if (java.security.Security.getProvider("BC") == null) {
            java.security.Security.addProvider(BC)
        }
    }

    // ------------------------------------------------------------------ keys
    data class KeyMaterial(val privateKeyPkcs8B64: String, val publicKeySpkiB64: String)

    fun generateKeyPair(): KeyMaterial {
        val gen = KeyPairGenerator.getInstance("Ed25519", "BC")
        gen.initialize(256, SecureRandom())
        val kp = gen.generateKeyPair()
        return KeyMaterial(
            privateKeyPkcs8B64 = encoder.encodeToString(kp.private.encoded),
            publicKeySpkiB64 = encoder.encodeToString(kp.public.encoded),
        )
    }

    fun parsePrivateKey(b64: String): PrivateKey =
        KeyFactory.getInstance("Ed25519", "BC").generatePrivate(PKCS8EncodedKeySpec(decoder.decode(b64.trim())))

    fun parsePublicKey(b64: String): PublicKey =
        KeyFactory.getInstance("Ed25519", "BC").generatePublic(X509EncodedKeySpec(decoder.decode(b64.trim())))

    fun signBytes(privateKey: PrivateKey, message: ByteArray): ByteArray {
        val sig = Signature.getInstance("Ed25519", "BC")
        sig.initSign(privateKey)
        sig.update(message)
        return sig.sign()
    }

    fun verifyBytes(publicKey: PublicKey, message: ByteArray, signature: ByteArray): Boolean {
        if (signature.size != 64) return false
        val sig = Signature.getInstance("Ed25519", "BC")
        sig.initVerify(publicKey)
        sig.update(message)
        return sig.verify(signature)
    }

    // ------------------------------------------------------------------ manifest
    data class SignParams(
        val apkFile: File,
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val minSupportedVersionCode: Int,
        val mandatory: Boolean = false,
        val changelog: List<String> = emptyList(),
        val publishedAt: String? = null,
    )

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Builds the payload JSON, validates it strictly against §5.1, signs the exact bytes. */
    fun buildSignedEnvelope(params: SignParams, privateKey: PrivateKey): String {
        if (!params.apkFile.isFile) throw PublishException("APK not found: ${params.apkFile.path}")
        val size = params.apkFile.length()
        if (size < 1L || size > MAX_APK_BYTES) throw PublishException("sizeBytes out of range: $size")
        if (params.versionCode <= 0) throw PublishException("versionCode must be > 0")
        val nameCp = params.versionName.codePointCount(0, params.versionName.length)
        if (params.versionName.isBlank() || params.versionName != params.versionName.trim() || nameCp > MAX_VERSION_NAME) {
            throw PublishException("versionName invalid (must be 1..$MAX_VERSION_NAME trimmed code points)")
        }
        if (params.minSupportedVersionCode < 1 || params.minSupportedVersionCode > params.versionCode) {
            throw PublishException("minSupportedVersionCode must be in 1..versionCode")
        }
        validateApkUrl(params.apkUrl)
        if (params.changelog.size > MAX_CHANGELOG_ITEMS) throw PublishException("changelog has more than $MAX_CHANGELOG_ITEMS items")
        params.changelog.forEachIndexed { i, item ->
            if (item.codePointCount(0, item.length) > MAX_CHANGELOG_ITEM) throw PublishException("changelog[$i] exceeds $MAX_CHANGELOG_ITEM characters")
        }
        val publishedAt = params.publishedAt ?: Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        try {
            Instant.parse(publishedAt)
        } catch (e: Exception) {
            throw PublishException("publishedAt is not ISO-8601: $publishedAt")
        }
        val sha = sha256Hex(params.apkFile)

        val payload = buildJsonObject {
            put("schema", 1)
            put("versionCode", params.versionCode)
            put("versionName", params.versionName)
            put("apkUrl", params.apkUrl)
            put("sha256", sha)
            put("sizeBytes", size)
            put("mandatory", params.mandatory)
            put("minSupportedVersionCode", params.minSupportedVersionCode)
            put("publishedAt", publishedAt)
            put("changelog", buildJsonArray { params.changelog.forEach { add(JsonPrimitive(it)) } })
        }
        val payloadBytes = payload.toString().toByteArray(Charsets.UTF_8)
        val signature = signBytes(privateKey, payloadBytes)
        val envelope = buildJsonObject {
            put("schema", 1)
            put("payload", encoder.encodeToString(payloadBytes))
            put("signature", encoder.encodeToString(signature))
        }
        return envelope.toString()
    }

    /**
     * Signs the APK and returns (envelopeJson, payload). The envelope follows §5.1:
     * {"schema":1,"payload":base64(payload JSON bytes),"signature":base64(Ed25519 over payload bytes)}.
     */
    fun signApk(params: SignParams, privateKeyPkcs8B64: String): String =
        buildSignedEnvelope(params, parsePrivateKey(privateKeyPkcs8B64))

    fun validateApkUrl(url: String): URI {
        if (url.isEmpty() || url.any { it.isWhitespace() } || url.contains('\\')) throw PublishException("apkUrl invalid")
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw PublishException("apkUrl invalid URI")
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) throw PublishException("apkUrl must be https")
        val authority = uri.rawAuthority ?: throw PublishException("apkUrl missing host")
        if (authority.contains('@')) throw PublishException("apkUrl must not contain userinfo")
        if (uri.port != -1 && uri.port != 443) throw PublishException("apkUrl must use default https port")
        val host = uri.host ?: throw PublishException("apkUrl missing host")
        if (host.endsWith(".") || host.isBlank()) throw PublishException("apkUrl host invalid")
        return uri
    }

    // ------------------------------------------------------------------ verify
    sealed interface VerifyResult {
        data class Ok(val versionCode: Int, val versionName: String) : VerifyResult
        data class Failed(val reason: String) : VerifyResult
    }

    /** Cross-checks manifest envelope signature, payload fields and APK hash/size. */
    fun verify(manifestText: String, apkFile: File, publicKeySpkiB64: String): VerifyResult {
        if (manifestText.toByteArray(Charsets.UTF_8).size > 24 * 1024) return VerifyResult.Failed("envelope too large")
        val env = try {
            Json.parseToJsonElement(manifestText) as? JsonObject ?: return VerifyResult.Failed("envelope is not an object")
        } catch (e: Exception) {
            return VerifyResult.Failed("envelope is not valid JSON")
        }
        if (env.keys != setOf("schema", "payload", "signature")) return VerifyResult.Failed("envelope keys mismatch")
        val schema = (env["schema"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
        if (schema != 1) return VerifyResult.Failed("envelope schema must be 1")
        val payloadB64 = (env["payload"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return VerifyResult.Failed("payload must be a string")
        val sigB64 = (env["signature"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return VerifyResult.Failed("signature must be a string")
        val payloadBytes = try {
            decoder.decode(payloadB64)
        } catch (e: Exception) {
            return VerifyResult.Failed("payload is not valid base64")
        }
        if (payloadBytes.size > 16 * 1024) return VerifyResult.Failed("payload too large")
        val signature = try {
            decoder.decode(sigB64)
        } catch (e: Exception) {
            return VerifyResult.Failed("signature is not valid base64")
        }
        if (signature.size != 64) return VerifyResult.Failed("signature must be 64 bytes")
        val pubKey = try {
            parsePublicKey(publicKeySpkiB64)
        } catch (e: Exception) {
            return VerifyResult.Failed("public key invalid")
        }
        if (!verifyBytes(pubKey, payloadBytes, signature)) return VerifyResult.Failed("signature verification failed")

        val obj = try {
            Json.parseToJsonElement(String(payloadBytes, Charsets.UTF_8)) as? JsonObject ?: return VerifyResult.Failed("payload is not an object")
        } catch (e: Exception) {
            return VerifyResult.Failed("payload is not valid JSON")
        }
        val expected = setOf(
            "schema", "versionCode", "versionName", "apkUrl", "sha256", "sizeBytes",
            "mandatory", "minSupportedVersionCode", "publishedAt", "changelog",
        )
        if (obj.keys != expected) return VerifyResult.Failed("payload keys mismatch")
        if ((obj["schema"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull() != 1) return VerifyResult.Failed("payload schema must be 1")
        val versionCode = intOf(obj["versionCode"]) ?: return VerifyResult.Failed("versionCode invalid")
        if (versionCode <= 0) return VerifyResult.Failed("versionCode must be > 0")
        val versionName = stringOf(obj["versionName"]) ?: return VerifyResult.Failed("versionName invalid")
        if (versionName.isBlank() || versionName.codePointCount(0, versionName.length) > MAX_VERSION_NAME) return VerifyResult.Failed("versionName invalid")
        val apkUrl = stringOf(obj["apkUrl"]) ?: return VerifyResult.Failed("apkUrl invalid")
        try {
            validateApkUrl(apkUrl)
        } catch (e: PublishException) {
            return VerifyResult.Failed(e.message ?: "apkUrl invalid")
        }
        val sha = stringOf(obj["sha256"]) ?: return VerifyResult.Failed("sha256 invalid")
        if (!SHA256_RE.matches(sha)) return VerifyResult.Failed("sha256 format invalid")
        val sizeBytes = longOf(obj["sizeBytes"]) ?: return VerifyResult.Failed("sizeBytes invalid")
        if (sizeBytes < 1 || sizeBytes > MAX_APK_BYTES) return VerifyResult.Failed("sizeBytes out of range")
        if (boolOf(obj["mandatory"]) == null) return VerifyResult.Failed("mandatory must be boolean")
        val minSupported = intOf(obj["minSupportedVersionCode"]) ?: return VerifyResult.Failed("minSupportedVersionCode invalid")
        if (minSupported < 1 || minSupported > versionCode) return VerifyResult.Failed("minSupportedVersionCode must be in 1..versionCode")
        val publishedAt = stringOf(obj["publishedAt"]) ?: return VerifyResult.Failed("publishedAt invalid")
        try {
            Instant.parse(publishedAt)
        } catch (e: Exception) {
            return VerifyResult.Failed("publishedAt invalid")
        }
        val changelog = obj["changelog"] as? JsonArray ?: return VerifyResult.Failed("changelog must be an array")
        if (changelog.size > MAX_CHANGELOG_ITEMS) return VerifyResult.Failed("changelog too long")
        for (item in changelog) {
            val s = (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return VerifyResult.Failed("changelog item must be a string")
            if (s.codePointCount(0, s.length) > MAX_CHANGELOG_ITEM) return VerifyResult.Failed("changelog item too long")
        }
        if (!apkFile.isFile) return VerifyResult.Failed("APK not found")
        if (apkFile.length() != sizeBytes) return VerifyResult.Failed("APK size mismatch (expected $sizeBytes, got ${apkFile.length()})")
        if (sha256Hex(apkFile) != sha) return VerifyResult.Failed("APK sha256 mismatch")
        return VerifyResult.Ok(versionCode, versionName)
    }

    private fun intOf(el: Any?): Int? {
        val p = el as? JsonPrimitive ?: return null
        if (p.isString) return null
        if (!INT_RE.matches(p.content)) return null
        return p.content.toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    }

    private fun longOf(el: Any?): Long? {
        val p = el as? JsonPrimitive ?: return null
        if (p.isString) return null
        if (!INT_RE.matches(p.content)) return null
        return p.content.toLongOrNull()
    }

    private fun boolOf(el: Any?): Boolean? {
        val p = el as? JsonPrimitive ?: return null
        if (p.isString) return null
        return p.booleanOrNull
    }

    private fun stringOf(el: Any?): String? {
        val p = el as? JsonPrimitive ?: return null
        if (!p.isString) return null
        return p.content
    }
}

// ---------------------------------------------------------------------------
// CLI
// ---------------------------------------------------------------------------
private const val USAGE = """muse-publish — Muse Multi release tooling

Usage:
  keygen --out private.key --pub public.key
  sign   --apk app-release.apk --version-code N --version-name X --apk-url URL
         --min-supported M [--mandatory] [--changelog TEXT]... [--published-at ISO8601]
         --key private.key --out update.json
  verify --manifest update.json --apk app-release.apk --pub public.key
"""

private class Args(argv: Array<String>) {
    private val values = mutableMapOf<String, MutableList<String>>()
    private val flags = mutableSetOf<String>()

    init {
        var i = 0
        while (i < argv.size) {
            val a = argv[i]
            if (!a.startsWith("--")) throw PublishException("Unexpected argument: $a")
            val key = a.removePrefix("--")
            if (key == "mandatory") {
                flags += key
                i++
                continue
            }
            val value = argv.getOrNull(i + 1) ?: throw PublishException("Missing value for --$key")
            values.getOrPut(key) { mutableListOf() } += value
            i += 2
        }
    }

    fun one(name: String): String? = values[name]?.lastOrNull()
    fun require(name: String): String = one(name) ?: throw PublishException("Missing --$name")
    fun all(name: String): List<String> = values[name].orEmpty()
    fun flag(name: String): Boolean = name in flags
    fun requireOneOf(allowed: Set<String>) {
        val unknown = (values.keys + flags).filter { it !in allowed }
        if (unknown.isNotEmpty()) throw PublishException("Unknown option(s): ${unknown.joinToString { "--$it" }}")
    }
}

fun main(argv: Array<String>) {
    if (argv.isEmpty() || argv[0] in setOf("-h", "--help", "help")) {
        println(USAGE)
        return
    }
    val cmd = argv[0]
    val rest = argv.drop(1)
    try {
        when (cmd) {
            "keygen" -> {
                val args = Args(rest.toTypedArray())
                args.requireOneOf(setOf("out", "pub"))
                val out = File(args.require("out"))
                val pub = File(args.require("pub"))
                if (out.exists() || pub.exists()) throw PublishException("Refusing to overwrite existing key files")
                val keys = Publisher.generateKeyPair()
                out.writeText(keys.privateKeyPkcs8B64 + "\n")
                pub.writeText(keys.publicKeySpkiB64 + "\n")
                println("Wrote private key: ${out.path} (keep secret, never commit)")
                println("Wrote public key:  ${pub.path}")
                println("Public key (BuildConfig.UPDATE_PUBLIC_KEY): ${keys.publicKeySpkiB64}")
            }
            "sign" -> {
                val args = Args(rest.toTypedArray())
                args.requireOneOf(
                    setOf("apk", "version-code", "version-name", "apk-url", "min-supported", "changelog", "key", "out", "published-at", "mandatory"),
                )
                val versionCode = args.require("version-code").toIntOrNull() ?: throw PublishException("--version-code must be an integer")
                val minSupported = args.require("min-supported").toIntOrNull() ?: throw PublishException("--min-supported must be an integer")
                val keyFile = File(args.require("key"))
                if (!keyFile.isFile) throw PublishException("Key file not found: ${keyFile.path}")
                val params = Publisher.SignParams(
                    apkFile = File(args.require("apk")),
                    versionCode = versionCode,
                    versionName = args.require("version-name"),
                    apkUrl = args.require("apk-url"),
                    minSupportedVersionCode = minSupported,
                    mandatory = args.flag("mandatory"),
                    changelog = args.all("changelog"),
                    publishedAt = args.one("published-at"),
                )
                val envelope = Publisher.signApk(params, keyFile.readText())
                val out = File(args.require("out"))
                out.parentFile?.mkdirs()
                out.writeText(envelope + "\n")
                val self = Publisher.verify(envelope, params.apkFile, publicKeyFromPrivate(keyFile.readText()))
                if (self !is Publisher.VerifyResult.Ok) throw PublishException("Self verification failed: ${(self as Publisher.VerifyResult.Failed).reason}")
                println("Wrote signed manifest: ${out.path} (versionCode=${params.versionCode}, versionName=${params.versionName})")
            }
            "verify" -> {
                val args = Args(rest.toTypedArray())
                args.requireOneOf(setOf("manifest", "apk", "pub"))
                val manifest = File(args.require("manifest")).readText()
                val apk = File(args.require("apk"))
                val pub = File(args.require("pub")).readText()
                when (val r = Publisher.verify(manifest, apk, pub)) {
                    is Publisher.VerifyResult.Ok -> println("OK: manifest matches APK (versionCode=${r.versionCode}, versionName=${r.versionName})")
                    is Publisher.VerifyResult.Failed -> {
                        System.err.println("FAILED: ${r.reason}")
                        exitProcess(1)
                    }
                }
            }
            else -> {
                System.err.println("Unknown command: $cmd\n$USAGE")
                exitProcess(2)
            }
        }
    } catch (e: PublishException) {
        System.err.println("Error: ${e.message}")
        exitProcess(1)
    } catch (e: Exception) {
        System.err.println("Error: ${e.javaClass.simpleName}: ${e.message}")
        exitProcess(1)
    }
}

/** Self-check helper: derives the public key (SPKI) from a PKCS#8 private key using BC. */
private fun publicKeyFromPrivate(privateB64: String): String {
    val priv = Publisher.parsePrivateKey(privateB64)
    val bcPriv = priv as? org.bouncycastle.jcajce.provider.asymmetric.edec.BCEdDSAPrivateKey
        ?: throw PublishException("Unexpected private key type")
    return Base64.getEncoder().encodeToString(bcPriv.publicKey.getEncoded())
}
