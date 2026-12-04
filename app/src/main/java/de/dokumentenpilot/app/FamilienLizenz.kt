package de.dokumentenpilot.app

import android.content.Context

/** Single gate for the current family pilot. Production requires verified device-bound Play entitlements. */
internal object FamilienLizenz {
    const val PLUS_PRODUKT = "dokumentenpilot_plus_lifetime"

    fun erlaubt(context: Context): Boolean =
        FamilienLizenzBuild.geraetetestErlaubt(context) || PlusPruefdienst(context).nachweis() != null

    fun fuerVerbindung(context: Context): ((java.io.DataInputStream, java.io.DataOutputStream, String) -> (() -> Boolean)?)? {
        if (FamilienLizenzBuild.geraetetestErlaubt(context)) return null
        val dienst = PlusPruefdienst(context)
        return { input, output, peer ->
            output.writeUTF(dienst.nachweis().orEmpty())
            output.flush()
            val nachweis = input.readUTF()
            val gueltig = { dienst.nachweis() != null && dienst.gegenstelleGueltig(nachweis, peer) }
            gueltig.takeIf { it() }
        }
    }
}
