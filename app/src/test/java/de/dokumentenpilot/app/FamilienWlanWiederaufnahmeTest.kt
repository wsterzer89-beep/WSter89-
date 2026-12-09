package de.dokumentenpilot.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilienWlanWiederaufnahmeTest {
    @Test fun neuesAndroidNetzMussDenselbenGeschuetztenZugangspunktNachweisen() {
        val zuhause = FamilienTestWlan.Zugangspunkt("Zuhause", "01:23:45:67:89:ab", 2, 7)
        assertTrue(FamilienTestWlan.wiederaufnahme(false, zuhause, zuhause.copy()))
        assertFalse(FamilienTestWlan.wiederaufnahme(false, zuhause, zuhause.copy(bssid = "01:23:45:67:89:ac")))
        assertFalse(FamilienTestWlan.wiederaufnahme(false, zuhause, zuhause.copy(profil = 8)))
        assertFalse(FamilienTestWlan.wiederaufnahme(false, zuhause, zuhause.copy(sicherheit = 0)))
        assertFalse(FamilienTestWlan.wiederaufnahme(false, zuhause, null))
        assertFalse(FamilienTestWlan.wiederaufnahme(false, null, zuhause))
        assertTrue(FamilienTestWlan.wiederaufnahme(true, null, null))
    }
}
