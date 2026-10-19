package org.maeneko.senawg.core.sen

import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/** The engine's primitives on the JVM, for the tests (BouncyCastle's Ed25519 is RFC 8032, as Go's). */
object JvmSenCrypto : SenCrypto {
    private val random = SecureRandom()

    override fun ed25519Seed() = ByteArray(32).also(random::nextBytes)

    override fun ed25519Public(seed: ByteArray): ByteArray = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded

    override fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray =
        Ed25519Signer().apply { init(true, Ed25519PrivateKeyParameters(seed, 0)); update(message, 0, message.size) }.generateSignature()

    override fun ed25519Verify(pub: ByteArray, message: ByteArray, sig: ByteArray): Boolean {
        if (pub.size != 32 || sig.size != 64) return false
        return Ed25519Signer().apply { init(false, Ed25519PublicKeyParameters(pub, 0)); update(message, 0, message.size) }.verifySignature(sig)
    }

    override fun wgKeyPair(): WgKeyPair {
        val k = X25519PrivateKeyParameters(random)
        val b64 = Base64.getEncoder()
        return WgKeyPair(b64.encodeToString(k.encoded), b64.encodeToString(k.generatePublicKey().encoded))
    }
}
