package de.dokumentenpilot.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal object ArchivSchluessel {
    fun datenVorhanden(context: Context): Boolean =
        listOf("dokumente", "ocr_index", "ocr_zwischenstand", "email_originale").any { name ->
            val ordner = File(context.filesDir, name)
            ordner.exists() && ordner.listFiles()?.any { it.isFile } != false
        } || listOf("dokumentnamen.gcm", "unterlagen_mappen.gcm").any { name ->
            val datei = File(context.filesDir, name)
            datei.exists() || File(datei.path + ".bak").exists() || File(datei.path + ".new").exists()
        } || ArchivEinstellungen.verschluesselteWerteVorhanden(context)

    @Synchronized
    fun holen(context: Context, erzeugen: Boolean = false): SecretKey {
        val alias = FamilienArchivDaten.SCHLUESSEL
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(erzeugen && !datenVorhanden(context)) { "Archivschlüssel fehlt" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }
}
