package org.maeneko.senawg.vpn

import org.maeneko.senawg.core.sen.SenCrypto
import org.maeneko.senawg.core.sen.WgKeyPair
import org.maeneko.senawg.mobile.Mobile

/** Ed25519 and X25519 from Go's standard library, through the engine: Android has neither before API 33. */
object EngineCrypto : SenCrypto {
    override fun ed25519Seed(): ByteArray = Mobile.ed25519Seed()
    override fun ed25519Public(seed: ByteArray): ByteArray = Mobile.ed25519Public(seed)
    override fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray = Mobile.ed25519Sign(seed, message)
    override fun ed25519Verify(pub: ByteArray, message: ByteArray, sig: ByteArray): Boolean = Mobile.ed25519Verify(pub, message, sig)

    override fun wgKeyPair(): WgKeyPair {
        val private = Mobile.wgPrivateKey()
        return WgKeyPair(private, Mobile.wgPublicKey(private))
    }
}
