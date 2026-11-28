package de.dokumentenpilot.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.dokumentenpilot.app.FamilienBerechtigungen.Aktion
import de.dokumentenpilot.app.FamilienBerechtigungen.Bereich
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class FamilienArchivSchreibenTest {
    @Test fun archivOhneActivitySpeichertNurAktuelleAutorisierteAenderungen() {
        val basis = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "schreiben_${UUID.randomUUID()}_"
        val dateien = File(basis.cacheDir, prefix).apply { mkdirs() }
        val context = object : ContextWrapper(basis) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = dateien
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences(prefix + name, mode)
        }
        val pool = Executors.newFixedThreadPool(2)
        val owner = "a".repeat(64)
        val a = "b".repeat(64)
        val b = "c".repeat(64)
        val id = "aec322ad-3fdf-41f6-ab39-0cee989fb333.dp"
        val doc = FamilienBerechtigungen.Dokument(id, owner, "Quelle")
        val crypt = ArchivKryptografie.verschluesseln("%PDF-1.4\nSynthetisch".toByteArray(), SecretKeySpec(ByteArray(16), "AES"))
        val archiv = File(dateien, "dokumente").apply { mkdirs() }.resolve(id)
        try {
            archiv.writeBytes(crypt)
            FamilienArchivDaten.indexSpeichern(context, listOf(id to "Alt.pdf"))
            context.getSharedPreferences("dokument_kategorien", 0).edit().putString(id, "Quelle").commit()
            context.getSharedPreferences("eigene_kategorien", 0).edit().putString("liste", "Quelle\nZiel").commit()
            val trust = FamilienGeraeteVertrauen(context)
            assertTrue(trust.bestaetigen(a))
            assertTrue(trust.weiteresGeraetBestaetigen(b))
            val store = FamilienArchivFreigaben(context)
            for (peer in listOf(a, b)) {
                val regel = FamilienBerechtigungen.Freigabe(peer, Bereich.GESAMTES_ARCHIV, "",
                    setOf(Aktion.ANSEHEN, Aktion.UMBENENNEN, Aktion.VERSCHIEBEN),
                    setOf(id), archivEigentuemerId = owner)
                assertTrue(store.speichern(owner, peer, FamilienArchivFreigaben.Regeln(listOf(regel), emptySet()), listOf(doc)))
            }
            val schreiben = FamilienArchivSchreiben(context, owner) { true }
            val gleichzeitig = listOf(a, b).map { peer ->
                pool.submit<Boolean> { schreiben.umbenennen(peer, id, "Alt.pdf", "Neu-$peer") }
            }
            assertEquals(1, gleichzeitig.count { it.get(10, TimeUnit.SECONDS) })
            assertTrue(schreiben.verschieben(b, id, "Quelle", "Ziel"))
            assertFalse(schreiben.verschieben(a, id, "Quelle", "Ziel"))
            assertTrue(trust.geraetWiderrufen(b))
            val aktuell = FamilienArchivDaten.indexLesen(context).single().second
            assertFalse(schreiben.umbenennen(b, id, aktuell, "Unberechtigt"))
            assertArrayEquals(crypt, archiv.readBytes())
        } finally {
            pool.shutdownNow()
            dateien.deleteRecursively()
            listOf("dokument_kategorien", "eigene_kategorien", "familien_geraete_vertrauen_v1",
                "familien_archiv_regeln_v1", FamilienArchivDaten.AENDERUNGEN).forEach { basis.deleteSharedPreferences(prefix + it) }
        }
    }
}
