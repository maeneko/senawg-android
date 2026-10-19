package org.maeneko.senawg.core.sen

class WgKeyPair(val privateKey: String, val publicKey: String)

/**
 * The primitives of the /sub/v1 protocol. Android has no Ed25519 or X25519 before API 33, so the app takes them from
 * the Go engine (EngineCrypto); the unit tests run these on the JVM with their own implementation.
 */
interface SenCrypto {
    /** A new random 32-byte Ed25519 seed. */
    fun ed25519Seed(): ByteArray
    fun ed25519Public(seed: ByteArray): ByteArray
    fun ed25519Sign(seed: ByteArray, message: ByteArray): ByteArray
    fun ed25519Verify(pub: ByteArray, message: ByteArray, sig: ByteArray): Boolean

    /** A new WireGuard (X25519) pair, both halves in base64 as in a .conf. */
    fun wgKeyPair(): WgKeyPair
}
