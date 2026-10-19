package org.maeneko.senawg.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.sen.SenSecrets

/** Encrypts the secrets file. The key never leaves the Android Keystore. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
}

/** AES-256-GCM with a key in the Android Keystore; the blob is the 12-byte IV followed by the ciphertext. */
class KeystoreCipher(private val alias: String = "senawg-secrets") : SecretCipher {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12))) }
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

/**
 * Private and preshared keys of the tunnels (and, later, the Ed25519 seeds of master keys), by id. One encrypted
 * file; a file that cannot be decrypted (the Keystore key is gone) reads as empty, and the tunnels ask to be imported again.
 */
class SecretStore(private val file: File, private val cipher: SecretCipher) : SenSecrets {
    private val serializer = MapSerializer(String.serializer(), TunnelSecrets.serializer())
    private var cache: Map<String, TunnelSecrets>? = null

    @Synchronized
    private fun load(): Map<String, TunnelSecrets> = cache ?: run {
        val read = try {
            if (file.exists()) appJson.decodeFromString(serializer, cipher.decrypt(file.readBytes()).toString(Charsets.UTF_8)) else emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
        cache = read
        read
    }

    @Synchronized
    private fun save(map: Map<String, TunnelSecrets>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(cipher.encrypt(appJson.encodeToString(serializer, map).toByteArray(Charsets.UTF_8)))
        java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        cache = map
    }

    override fun get(id: String): TunnelSecrets? = load()[id]

    @Synchronized
    override fun put(id: String, secrets: TunnelSecrets) = save(load() + (id to secrets))

    @Synchronized
    override fun remove(id: String) {
        val current = load()
        if (id in current) save(current - id)
    }
}
