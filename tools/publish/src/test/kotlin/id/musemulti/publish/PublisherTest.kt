package id.musemulti.publish

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.Base64

/** T-PUB-01..08 — release tooling (`keygen`, `sign`, `verify`) core logic and CLI. */
class PublisherTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val apkUrl = "https://github.com/example/muse-multi/releases/download/v1.1.0/app-release.apk"

    private fun apk(name: String = "app-release.apk", bytes: ByteArray = "fake-apk-bytes-1.1.0".toByteArray()): File {
        val f = tmp.newFile(name)
        f.writeBytes(bytes)
        return f
    }

    private fun params(
        apkFile: File,
        versionCode: Int = 2,
        versionName: String = "1.1.0",
        apkUrl: String = this.apkUrl,
        minSupported: Int = 1,
        mandatory: Boolean = false,
        changelog: List<String> = listOf("Perbaikan login popup Meta", "Stabilisasi unduhan"),
        publishedAt: String? = "2026-12-29T10:00:00Z",
    ) = Publisher.SignParams(
        apkFile = apkFile,
        versionCode = versionCode,
        versionName = versionName,
        apkUrl = apkUrl,
        minSupportedVersionCode = minSupported,
        mandatory = mandatory,
        changelog = changelog,
        publishedAt = publishedAt,
    )

    private fun payloadOf(envelope: String): JsonObject {
        val env = Json.parseToJsonElement(envelope) as JsonObject
        val payloadBytes = Base64.getDecoder().decode(env["payload"]!!.jsonPrimitive.content)
        return Json.parseToJsonElement(String(payloadBytes, Charsets.UTF_8)) as JsonObject
    }

    // ------------------------------------------------------------------ T-PUB-01
    @Test
    fun `T-PUB-01 keygen produces matching pkcs8 and spki keys`() {
        val keys = Publisher.generateKeyPair()
        val priv = Base64.getDecoder().decode(keys.privateKeyPkcs8B64)
        val pub = Base64.getDecoder().decode(keys.publicKeySpkiB64)
        // PKCS#8 Ed25519 prefix 302e020100300506032b657004220420 + 32-byte seed.
        // BouncyCastle emits PKCS#8 v2 (OneAsymmetricKey): version 1 + Ed25519 OID + 32-byte seed + public key = 83 bytes.
        assertThat(priv.size).isAtLeast(48)
        assertThat(priv.copyOfRange(0, 16)).isEqualTo(hex("3051020101300506032b657004220420"))
        assertThat(priv.copyOfRange(16, 48)).hasLength(32)
        // SPKI Ed25519 prefix 302a300506032b6570032100 + 32-byte public key.
        assertThat(pub.size).isEqualTo(44)
        assertThat(pub.copyOfRange(0, 12)).isEqualTo(hex("302a300506032b6570032100"))
        val privateKey = Publisher.parsePrivateKey(keys.privateKeyPkcs8B64)
        val publicKey = Publisher.parsePublicKey(keys.publicKeySpkiB64)
        val msg = "muse-multi".toByteArray()
        val sig = Publisher.signBytes(privateKey, msg)
        assertThat(sig).hasLength(64)
        assertThat(Publisher.verifyBytes(publicKey, msg, sig)).isTrue()
        assertThat(Publisher.verifyBytes(publicKey, "muse-multi!".toByteArray(), sig)).isFalse()
        // A second keygen produces a different key pair.
        val other = Publisher.generateKeyPair()
        assertThat(other.privateKeyPkcs8B64).isNotEqualTo(keys.privateKeyPkcs8B64)
        assertThat(other.publicKeySpkiB64).isNotEqualTo(keys.publicKeySpkiB64)
    }

    @Test
    fun `T-PUB-01 keygen cli writes files and never prints the private key`() {
        val out = File(tmp.root, "keys/private.key")
        val pub = File(tmp.root, "keys/public.key")
        out.parentFile.mkdirs()
        val captured = captureStdout {
            main(arrayOf("keygen", "--out", out.path, "--pub", pub.path))
        }
        assertThat(out.isFile).isTrue()
        assertThat(pub.isFile).isTrue()
        val privB64 = out.readText().trim()
        val pubB64 = pub.readText().trim()
        assertThat(privB64).isNotEmpty()
        assertThat(pubB64).isNotEmpty()
        assertThat(captured).doesNotContain(privB64)
        // The printed public key equals the file contents so it can be pasted into BuildConfig.
        assertThat(captured).contains(pubB64)
        // Quiet mode: stdout only contains paths and public key, never "PRIVATE KEY" material markers.
        val sig = Publisher.signBytes(Publisher.parsePrivateKey(privB64), "x".toByteArray())
        assertThat(Publisher.verifyBytes(Publisher.parsePublicKey(pubB64), "x".toByteArray(), sig)).isTrue()
    }

    // ------------------------------------------------------------------ T-PUB-02
    @Test
    fun `T-PUB-02 sign produces verifiable envelope with real sha256 and size`() {
        val keys = Publisher.generateKeyPair()
        val file = apk(bytes = ByteArray(4097) { (it % 251).toByte() })
        val envelope = Publisher.signApk(params(file), keys.privateKeyPkcs8B64)
        val result = Publisher.verify(envelope, file, keys.publicKeySpkiB64)
        assertThat(result).isEqualTo(Publisher.VerifyResult.Ok(versionCode = 2, versionName = "1.1.0"))

        val payload = payloadOf(envelope)
        assertThat(payload["schema"]!!.jsonPrimitive.content).isEqualTo("1")
        assertThat(payload["versionCode"]!!.jsonPrimitive.content).isEqualTo("2")
        assertThat(payload["versionName"]!!.jsonPrimitive.content).isEqualTo("1.1.0")
        assertThat(payload["apkUrl"]!!.jsonPrimitive.content).isEqualTo(apkUrl)
        assertThat(payload["sha256"]!!.jsonPrimitive.content).isEqualTo(Publisher.sha256Hex(file))
        assertThat(payload["sizeBytes"]!!.jsonPrimitive.content).isEqualTo("4097")
        assertThat(payload["mandatory"]!!.jsonPrimitive.content).isEqualTo("false")
        assertThat(payload["minSupportedVersionCode"]!!.jsonPrimitive.content).isEqualTo("1")
        assertThat(payload["publishedAt"]!!.jsonPrimitive.content).isEqualTo("2026-12-29T10:00:00Z")
        val changelog = payload["changelog"] as kotlinx.serialization.json.JsonArray
        assertThat(changelog.map { it.jsonPrimitive.content })
            .containsExactly("Perbaikan login popup Meta", "Stabilisasi unduhan").inOrder()

        // Envelope structure: exactly schema/payload/signature with a 64-byte signature.
        val env = Json.parseToJsonElement(envelope) as JsonObject
        assertThat(env.keys).containsExactly("schema", "payload", "signature")
        assertThat(Base64.getDecoder().decode(env["signature"]!!.jsonPrimitive.content)).hasLength(64)

        // Mandatory flag is serialized as true.
        val mandatory = Publisher.signApk(params(file, mandatory = true, minSupported = 2), keys.privateKeyPkcs8B64)
        assertThat(payloadOf(mandatory)["mandatory"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat(payloadOf(mandatory)["minSupportedVersionCode"]!!.jsonPrimitive.content).isEqualTo("2")
    }

    // ------------------------------------------------------------------ T-PUB-03
    @Test
    fun `T-PUB-03 sign is deterministic for identical payload`() {
        val keys = Publisher.generateKeyPair()
        val file = apk()
        val p = params(file)
        val a = Publisher.signApk(p, keys.privateKeyPkcs8B64)
        val b = Publisher.signApk(p, keys.privateKeyPkcs8B64)
        assertThat(a).isEqualTo(b)
        val envA = Json.parseToJsonElement(a) as JsonObject
        val envB = Json.parseToJsonElement(b) as JsonObject
        assertThat(envA["signature"]!!.jsonPrimitive.content).isEqualTo(envB["signature"]!!.jsonPrimitive.content)
        // A different publishedAt changes the payload and thus the signature.
        val c = Publisher.signApk(params(file, publishedAt = "2026-12-30T10:00:00Z"), keys.privateKeyPkcs8B64)
        assertThat((Json.parseToJsonElement(c) as JsonObject)["signature"]!!.jsonPrimitive.content)
            .isNotEqualTo(envA["signature"]!!.jsonPrimitive.content)
    }

    // ------------------------------------------------------------------ T-PUB-04 / T-PUB-05
    private fun assertSignFails(params: Publisher.SignParams, privateKey: String = Publisher.generateKeyPair().privateKeyPkcs8B64): Throwable {
        val e = runCatching { Publisher.signApk(params, privateKey) }.exceptionOrNull()
        assertThat(e).isInstanceOf(PublishException::class.java)
        return e!!
    }

    @Test
    fun `T-PUB-04 invalid sign inputs fail with clear messages before any output`() {
        val file = apk()
        assertThat(assertSignFails(params(file, versionCode = 0)).message).contains("versionCode")
        assertThat(assertSignFails(params(file, versionCode = -2)).message).contains("versionCode")
        assertThat(assertSignFails(params(file, versionName = "")).message).contains("versionName")
        assertThat(assertSignFails(params(file, versionName = "   ")).message).contains("versionName")
        assertThat(assertSignFails(params(file, versionName = "1".repeat(25))).message).contains("versionName")
        assertThat(assertSignFails(params(file, versionName = " 1.0.0")).message).contains("versionName")
        assertThat(assertSignFails(params(file, versionName = "1.0.0 ")).message).contains("versionName")
        assertThat(assertSignFails(params(file, apkUrl = "http://github.com/x.apk")).message).contains("https")
        assertThat(assertSignFails(params(file, apkUrl = "https://user@github.com/x.apk")).message).contains("userinfo")
        assertThat(assertSignFails(params(file, apkUrl = "https://github.com:8443/x.apk")).message).contains("port")
        assertThat(assertSignFails(params(file, apkUrl = "not a url")).message).contains("apkUrl")
        assertThat(assertSignFails(params(file, changelog = List(21) { "item $it" })).message).contains("20")
        assertThat(assertSignFails(params(file, changelog = listOf("x".repeat(201)))).message).contains("200")
        assertThat(assertSignFails(params(file, minSupported = 3, versionCode = 2)).message).contains("minSupportedVersionCode")
        assertThat(assertSignFails(params(file, minSupported = 0)).message).contains("minSupportedVersionCode")
        assertThat(assertSignFails(params(file, publishedAt = "29-12-2026")).message).contains("publishedAt")

        // Boundaries that must be accepted.
        val keys = Publisher.generateKeyPair()
        val ok = Publisher.signApk(
            params(
                file,
                versionCode = 1,
                versionName = "1".repeat(24),
                minSupported = 1,
                changelog = List(20) { "x".repeat(200) },
            ),
            keys.privateKeyPkcs8B64,
        )
        assertThat(Publisher.verify(ok, file, keys.publicKeySpkiB64)).isInstanceOf(Publisher.VerifyResult.Ok::class.java)
    }

    @Test
    fun `T-PUB-04 sign cli with invalid input leaves no output file`() {
        val keys = Publisher.generateKeyPair()
        val keyFile = tmp.newFile("private.key").apply { writeText(keys.privateKeyPkcs8B64 + "\n") }
        val out = File(tmp.root, "out/update.json")
        // Drive the CLI arg validation through the same code path used by main(): run sign in a child JVM
        // so exitProcess(1) is observable without killing the test JVM.
        val apkFile = apk()
        val proc = runCli(
            "sign", "--apk", apkFile.path, "--version-code", "0", "--version-name", "1.0.0",
            "--apk-url", apkUrl, "--min-supported", "1", "--key", keyFile.path, "--out", out.path,
        )
        assertThat(proc.exitCode).isNotEqualTo(0)
        assertThat(proc.output).contains("versionCode")
        assertThat(out.exists()).isFalse()
        assertThat(out.parentFile.exists()).isFalse()
    }

    @Test
    fun `T-PUB-05 sign with missing apk or directory path fails without partial output`() {
        val file = apk()
        val missing = File(tmp.root, "missing.apk")
        assertThat(assertSignFails(params(missing)).message).contains("APK not found")
        val dir = tmp.newFolder("a-directory")
        assertThat(assertSignFails(params(dir)).message).contains("APK not found")
        val keys = Publisher.generateKeyPair()
        val keyFile = tmp.newFile("private.key").apply { writeText(keys.privateKeyPkcs8B64 + "\n") }
        val out = File(tmp.root, "out-missing/update.json")
        val proc = runCli(
            "sign", "--apk", missing.path, "--version-code", "2", "--version-name", "1.1.0",
            "--apk-url", apkUrl, "--min-supported", "1", "--key", keyFile.path, "--out", out.path,
        )
        assertThat(proc.exitCode).isNotEqualTo(0)
        assertThat(proc.output).contains("APK not found")
        assertThat(out.exists()).isFalse()
    }

    // ------------------------------------------------------------------ T-PUB-06
    @Test
    fun `T-PUB-06 verify rejects modified apk manifest and wrong key`() {
        val keys = Publisher.generateKeyPair()
        val file = apk()
        val envelope = Publisher.signApk(params(file), keys.privateKeyPkcs8B64)
        assertThat(Publisher.verify(envelope, file, keys.publicKeySpkiB64)).isInstanceOf(Publisher.VerifyResult.Ok::class.java)

        // Modified APK (same size, one byte flipped) → hash mismatch.
        val tamperedApk = apk("tampered.apk", file.readBytes().also { it[0] = (it[0].toInt() xor 1).toByte() })
        val r1 = Publisher.verify(envelope, tamperedApk, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed
        assertThat(r1.reason).contains("sha256 mismatch")

        // Truncated APK → size mismatch.
        val shortApk = apk("short.apk", file.readBytes().copyOf(file.readBytes().size - 1))
        val r2 = Publisher.verify(envelope, shortApk, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed
        assertThat(r2.reason).contains("size mismatch")

        // Modified manifest payload → signature verification fails.
        val env = Json.parseToJsonElement(envelope) as JsonObject
        val payload = Base64.getDecoder().decode(env["payload"]!!.jsonPrimitive.content)
        val modifiedPayload = String(payload, Charsets.UTF_8).replace("1.1.0", "1.1.1").toByteArray()
        val modifiedEnv = JsonObject(
            env + ("payload" to kotlinx.serialization.json.JsonPrimitive(Base64.getEncoder().encodeToString(modifiedPayload))),
        ).toString()
        val r3 = Publisher.verify(modifiedEnv, file, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed
        assertThat(r3.reason).contains("signature verification failed")

        // Wrong public key.
        val other = Publisher.generateKeyPair()
        val r4 = Publisher.verify(envelope, file, other.publicKeySpkiB64) as Publisher.VerifyResult.Failed
        assertThat(r4.reason).contains("signature verification failed")

        // Structural failures.
        val notJson = Publisher.verify("not json", file, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed
        assertThat(notJson.reason).contains("not valid JSON")
        val extraKey = JsonObject(env + ("extra" to kotlinx.serialization.json.JsonPrimitive(1))).toString()
        assertThat((Publisher.verify(extraKey, file, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed).reason)
            .contains("keys mismatch")
        val badSchema = JsonObject(env + ("schema" to kotlinx.serialization.json.JsonPrimitive(2))).toString()
        assertThat((Publisher.verify(badSchema, file, keys.publicKeySpkiB64) as Publisher.VerifyResult.Failed).reason)
            .contains("schema")
    }

    @Test
    fun `T-PUB-06 cli verify exit codes for valid and tampered files`() {
        val keys = Publisher.generateKeyPair()
        val keyFile = tmp.newFile("private.key").apply { writeText(keys.privateKeyPkcs8B64 + "\n") }
        val pubFile = tmp.newFile("public.key").apply { writeText(keys.publicKeySpkiB64 + "\n") }
        val apkFile = apk()
        val out = File(tmp.root, "release/update.json")
        val sign = runCli(
            "sign", "--apk", apkFile.path, "--version-code", "2", "--version-name", "1.1.0",
            "--apk-url", apkUrl, "--min-supported", "1", "--mandatory",
            "--changelog", "Perbaikan A", "--changelog", "Perbaikan B",
            "--published-at", "2026-12-29T10:00:00Z", "--key", keyFile.path, "--out", out.path,
        )
        assertThat(sign.exitCode).isEqualTo(0)
        assertThat(sign.output).contains("Wrote signed manifest")
        assertThat(out.isFile).isTrue()
        val payload = payloadOf(out.readText())
        assertThat(payload["mandatory"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat((payload["changelog"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("Perbaikan A", "Perbaikan B").inOrder()

        val ok = runCli("verify", "--manifest", out.path, "--apk", apkFile.path, "--pub", pubFile.path)
        assertThat(ok.exitCode).isEqualTo(0)
        assertThat(ok.output).contains("OK: manifest matches APK")

        // Tampered APK → exit 1 with a clear error.
        val tampered = apk("tampered.apk", apkFile.readBytes().also { it[0] = (it[0].toInt() xor 1).toByte() })
        val bad = runCli("verify", "--manifest", out.path, "--apk", tampered.path, "--pub", pubFile.path)
        assertThat(bad.exitCode).isNotEqualTo(0)
        assertThat(bad.output).contains("FAILED")

        // Unknown command → exit 2.
        val unknown = runCli("nonsense")
        assertThat(unknown.exitCode).isEqualTo(2)
    }

    // ------------------------------------------------------------------ T-PUB-08
    @Test
    fun `T-PUB-08 signing with a public key or corrupt key is rejected before output`() {
        val keys = Publisher.generateKeyPair()
        val file = apk()
        // Public key supplied as --key.
        val publicKey = Publisher.parsePublicKey(keys.publicKeySpkiB64)
        assertThat(publicKey.algorithm).isEqualTo("Ed25519")
        val e = runCatching { Publisher.signApk(params(file), keys.publicKeySpkiB64) }.exceptionOrNull()
        assertThat(e).isNotNull()
        assertThat(e).isNotInstanceOf(PublishException::class.java)
        // Corrupt base64 key.
        assertThat(runCatching { Publisher.signApk(params(file), "@@@not-a-key@@@") }.exceptionOrNull()).isNotNull()
        // Truncated PKCS#8 key.
        val truncated = Base64.getEncoder().encodeToString(Base64.getDecoder().decode(keys.privateKeyPkcs8B64).copyOf(20))
        assertThat(runCatching { Publisher.signApk(params(file), truncated) }.exceptionOrNull()).isNotNull()

        // CLI: public key as --key exits 1 and writes nothing.
        val pubFile = tmp.newFile("public.key").apply { writeText(keys.publicKeySpkiB64 + "\n") }
        val out = File(tmp.root, "should-not-exist/update.json")
        val proc = runCli(
            "sign", "--apk", file.path, "--version-code", "2", "--version-name", "1.1.0",
            "--apk-url", apkUrl, "--min-supported", "1", "--key", pubFile.path, "--out", out.path,
        )
        assertThat(proc.exitCode).isNotEqualTo(0)
        assertThat(out.exists()).isFalse()
    }

    // ------------------------------------------------------------------ T-PUB-07
    @Test
    fun `T-PUB-07 cross implementation fixture is byte reproducible and verifies with the publish tool`() {
        // Fixture under src/test/resources/roundtrip was produced by this CLI (see README.txt there).
        // The app module has copies of public.key / sample.apk / update.json and verifies the same envelope
        // with its own BouncyCastle/RFC 8032 verifier (CrossImplManifestFixtureTest, T-PUB-07).
        val priv = String(resource("/roundtrip/fixture_private_key.pk8"), Charsets.UTF_8)
        val pub = String(resource("/roundtrip/public.key"), Charsets.UTF_8).trim()
        val apkBytes = resource("/roundtrip/sample.apk")
        val manifest = String(resource("/roundtrip/update.json"), Charsets.UTF_8)
        val fixtureApk = tmp.newFile("fixture-sample.apk").apply { writeBytes(apkBytes) }
        val fixtureManifest = tmp.newFile("fixture-update.json").apply { writeText(manifest) }
        val fixturePub = tmp.newFile("fixture-public.key").apply { writeText(pub + "\n") }

        // Sanity: the fixture APK is the documented synthetic 4096-byte file.
        assertThat(apkBytes).hasLength(4096)
        assertThat(apkBytes[0].toInt() and 0xFF).isEqualTo(7)
        assertThat(apkBytes[1].toInt() and 0xFF).isEqualTo(38)

        // 1. verify accepts the fixture.
        assertThat(Publisher.verify(manifest, fixtureApk, pub)).isEqualTo(Publisher.VerifyResult.Ok(versionCode = 2, versionName = "1.1.0"))

        // 2. Re-signing the same APK with the same test key and parameters reproduces the envelope byte-for-byte
        //    (Ed25519 signatures are deterministic, payload bytes are signed as-is).
        val regenerated = Publisher.signApk(
            Publisher.SignParams(
                apkFile = fixtureApk,
                versionCode = 2,
                versionName = "1.1.0",
                apkUrl = "https://github.com/example/muse-multi/releases/download/v1.1.0/app-release.apk",
                minSupportedVersionCode = 1,
                mandatory = false,
                changelog = listOf("Perbaikan login popup Meta", "Stabilisasi unduhan"),
                publishedAt = "2026-12-29T10:00:00Z",
            ),
            priv,
        )
        assertThat(regenerated).isEqualTo(manifest.trim())

        // 3. The CLI verify command exits cleanly on the fixture.
        val out = captureStdout {
            main(arrayOf("verify", "--manifest", fixtureManifest.path, "--apk", fixtureApk.path, "--pub", fixturePub.path))
        }
        assertThat(out).contains("OK: manifest matches APK (versionCode=2, versionName=1.1.0)")

        // 4. Tampering with the fixture fails verification as expected.
        val tampered = tmp.newFile("fixture-tampered.apk").apply { writeBytes(apkBytes.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }) }
        val failed = Publisher.verify(manifest, tampered, pub)
        assertThat(failed).isInstanceOf(Publisher.VerifyResult.Failed::class.java)
    }

    private fun resource(path: String): ByteArray =
        javaClass.getResourceAsStream(path)?.use { it.readBytes() } ?: error("missing test resource $path")

    // ------------------------------------------------------------------ helpers
    private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun <T> captureStdout(block: () -> T): String {
        val old = System.out
        val buf = ByteArrayOutputStream()
        System.setOut(PrintStream(buf, true, "UTF-8"))
        try {
            block()
        } finally {
            System.setOut(old)
        }
        return buf.toString("UTF-8")
    }

    private data class CliResult(val exitCode: Int, val output: String)

    /** Runs the real CLI entry point in a child JVM using the test runtime classpath. */
    private fun runCli(vararg args: String): CliResult {
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        val cp = System.getProperty("java.class.path")
        val cmd = listOf(javaBin, "-cp", cp, "id.musemulti.publish.MainKt") + args
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
        val code = proc.waitFor()
        return CliResult(code, output)
    }
}
