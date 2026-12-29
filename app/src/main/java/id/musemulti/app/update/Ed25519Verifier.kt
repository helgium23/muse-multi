package id.musemulti.app.update

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Verifies Ed25519 signatures over raw message bytes using an SPKI-encoded public key. */
fun interface Ed25519Verifier {
    fun verify(publicKeySpki: ByteArray, message: ByteArray, signature: ByteArray): Boolean
}

/**
 * BouncyCastle-backed verifier (works on API 26+; platform Signature("Ed25519") is only consistent on API 33+).
 * R8 keeps the provider via proguard-rules.pro.
 */
class BouncyCastleEd25519Verifier : Ed25519Verifier {
    private val provider = BouncyCastleProvider()

    override fun verify(publicKeySpki: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (signature.size != 64 || publicKeySpki.isEmpty()) return false
        return try {
            val key = KeyFactory.getInstance("Ed25519", provider).generatePublic(X509EncodedKeySpec(publicKeySpki))
            val verifier = Signature.getInstance("Ed25519", provider)
            verifier.initVerify(key)
            verifier.update(message)
            verifier.verify(signature)
        } catch (e: Exception) {
            false
        }
    }
}

object DefaultEd25519Verifier {
    val instance: Ed25519Verifier by lazy { BouncyCastleEd25519Verifier() }
}
