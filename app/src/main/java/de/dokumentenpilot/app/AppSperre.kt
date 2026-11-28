package de.dokumentenpilot.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

internal object AppSperre {
    const val PIN_ANFRAGE = 9001

    enum class Methode { STANDARD, GERAET, BIOMETRIE }

    private fun einstellungen(context: Context) = context.getSharedPreferences("app_entsperrung", Context.MODE_PRIVATE)

    fun methode(context: Context): Methode {
        val wert = einstellungen(context).getString("methode", null)
        return Methode.entries.firstOrNull { it.name == wert } ?: Methode.STANDARD
    }

    fun speichern(context: Context, methode: Methode): Boolean =
        einstellungen(context).edit().putString("methode", methode.name).commit()

    fun geraetGeschuetzt(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    fun biometrieBereit(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 30 && geraetGeschuetzt(context) &&
            context.getSystemService(BiometricManager::class.java)
                ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    @Suppress("DEPRECATION")
    fun geraeteDialog(activity: Activity): Boolean {
        val manager = activity.getSystemService(KeyguardManager::class.java) ?: return false
        if (!manager.isDeviceSecure) return false
        val intent = manager.createConfirmDeviceCredentialIntent(
            activity.getString(R.string.ui_text_071), activity.getString(R.string.ui_text_073)
        ) ?: return false
        activity.startActivityForResult(intent, PIN_ANFRAGE)
        return true
    }

    @androidx.annotation.RequiresApi(30)
    fun biometrischerDialog(
        activity: Activity, signal: CancellationSignal, mitGeraeteAlternative: Boolean,
        beiErfolg: () -> Unit, beiAbbruch: () -> Unit
    ) {
        val authentifikatoren = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            if (mitGeraeteAlternative) BiometricManager.Authenticators.DEVICE_CREDENTIAL else 0
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_071))
            .setSubtitle(activity.getString(R.string.ui_text_072))
            .setAllowedAuthenticators(authentifikatoren)
        if (!mitGeraeteAlternative) {
            builder.setNegativeButton(activity.getString(android.R.string.cancel), activity.mainExecutor) { _, _ -> beiAbbruch() }
        }
        builder.build().authenticate(signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = beiErfolg()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = beiAbbruch()
        })
    }
}
