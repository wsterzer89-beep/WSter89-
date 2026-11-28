package de.dokumentenpilot.app

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSperreTest {
    @Test fun bisherigeInstallationOhneEinstellungBehaeltAndroidAlsStandard() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("app_entsperrung", Context.MODE_PRIVATE)
        val vorher = prefs.getString("methode", null)
        try {
            assertTrue(prefs.edit().remove("methode").commit())
            assertEquals(AppSperre.Methode.STANDARD, AppSperre.methode(context))
            assertTrue(AppSperre.speichern(context, AppSperre.Methode.GERAET))
            assertEquals(AppSperre.Methode.GERAET, AppSperre.methode(context))
        } finally {
            prefs.edit().putString("methode", vorher).commit()
        }
    }

    @Test fun ohneBildschirmsperreGibtEsNurEinrichtungUndDasFensterIstGeschuetzt() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeFalse(AppSperre.geraetGeschuetzt(context))
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            instrumentation.runOnMainSync {
                val ansichten = inhalt(activity.window.decorView).toList()
                val texte = ansichten.filterIsInstance<TextView>().map { it.text.toString() }
                val aktionen = ansichten.filterIsInstance<Button>().map { it.text.toString() }
                assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                assertTrue(activity.getString(R.string.lock_protected_title) in texte)
                assertTrue(activity.getString(R.string.lock_no_device_security) in texte)
                assertEquals(listOf(activity.getString(R.string.lock_configure_device)), aktionen)
                assertFalse(texte.any { "Synthetischer Update-Nachweis" in it })
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun inhalt(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) {
            for (position in 0 until root.childCount) yieldAll(inhalt(root.getChildAt(position)))
        }
    }
}
