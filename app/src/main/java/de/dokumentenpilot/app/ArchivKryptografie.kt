package de.dokumentenpilot.app

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Existing archive wire format: one IV length byte, 12-byte IV, ciphertext and 16-byte tag. */
internal object ArchivKryptografie {
    const val DATEI_OVERHEAD = 29

    fun verschluesseln(daten: ByteArray, key: SecretKey): ByteArray = verschluesseln(daten, key, null)

    fun verschluesseln(daten: ByteArray, key: SecretKey, aad: ByteArray?): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        aad?.let(cipher::updateAAD)
        require(cipher.iv.size == 12)
        return byteArrayOf(12) + cipher.iv + cipher.doFinal(daten)
    }

    fun entschluesseln(daten: ByteArray, key: SecretKey): ByteArray = entschluesseln(daten, key, null)

    fun entschluesseln(daten: ByteArray, key: SecretKey, aad: ByteArray?): ByteArray {
        require(daten.size >= DATEI_OVERHEAD && daten[0].toInt() == 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, daten.copyOfRange(1, 13)))
        aad?.let(cipher::updateAAD)
        return cipher.doFinal(daten, 13, daten.size - 13)
    }
}
