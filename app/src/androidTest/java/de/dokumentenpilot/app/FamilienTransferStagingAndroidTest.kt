package de.dokumentenpilot.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.file.Files
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FamilienTransferStagingAndroidTest {
    @Test fun schreibtMitAndroidKeyStoreUndUeberschreibtBeiKonfliktNicht() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val ordner = Files.createTempDirectory(app.cacheDir.toPath(), "familie-staging-test-").toFile()
        val alias = "familien-transfer-test-" + UUID.randomUUID()
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            val key = generator.generateKey()
            val pdf = "%PDF-1.4\nsynthetisch".toByteArray()
            val digest = MessageDigest.getInstance("SHA-256").digest(pdf)
            FamilienTransferStaging.empfangen(ordner, pdf.inputStream(), pdf.size, digest, {}, {}).use { stage ->
                val ziel = ordner.resolve("test.dp")
                stage.archivdatei(ziel, key, {}, {})
                assertArrayEquals(pdf, ArchivKryptografie.entschluesseln(ziel.readBytes(), key))
                assertThrows(java.nio.file.FileAlreadyExistsException::class.java) {
                    stage.archivdatei(ziel, key, {}, {})
                }
                assertArrayEquals(pdf, ArchivKryptografie.entschluesseln(ziel.readBytes(), key))
            }
            assertEquals(listOf("test.dp"), ordner.listFiles()!!.map { it.name })
        } finally {
            keyStore.deleteEntry(alias)
            ordner.deleteRecursively()
        }
    }
}
