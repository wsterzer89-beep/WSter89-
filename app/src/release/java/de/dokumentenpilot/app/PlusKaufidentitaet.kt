package de.dokumentenpilot.app

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import org.json.JSONObject
import java.util.Base64

internal class PlusKaufidentitaet(private val activity: Activity) {
    private val oauth = activity.getString(R.string.plus_google_client)
    private val projekt = activity.getString(R.string.plus_integrity_project).toLongOrNull() ?: 0L
    val verfuegbar get() = oauth.endsWith(".apps.googleusercontent.com") && projekt > 0L

    fun konto(interaktiv: Boolean, danach: (PlusKaufbindung.Konto?) -> Unit) {
        if (!verfuegbar || !interaktiv || activity.isFinishing || activity.isDestroyed) {
            danach(null)
            return
        }
        val nonce = runCatching { FamilienGeraeteIdentitaet.laden().fingerprint }.getOrNull()
        if (nonce == null) {
            danach(null)
            return
        }
        val option = GetGoogleIdOption.Builder().setServerClientId(oauth)
            .setFilterByAuthorizedAccounts(false).setNonce(nonce).build()
        CredentialManager.create(activity).getCredentialAsync(activity,
            GetCredentialRequest.Builder().addCredentialOption(option).build(), null, androidx.core.content.ContextCompat.getMainExecutor(activity),
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) {
                    val konto = runCatching {
                        val credential = result.credential as CustomCredential
                        require(credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                        // The server independently validates Google's signature, audience and subject.
                        val payload = Base64.getUrlDecoder().decode(token.split('.')[1])
                        val subjekt = JSONObject(payload.toString(Charsets.UTF_8)).getString("sub")
                        require(subjekt.matches(Regex("[0-9]{1,255}")))
                        PlusKaufbindung.Konto(subjekt, token)
                    }.getOrNull()
                    danach(konto)
                }

                override fun onError(e: GetCredentialException) = danach(null)
            })
    }

    fun integritaet(hash: String, danach: (String?) -> Unit) {
        val manager = IntegrityManagerFactory.createStandard(activity.applicationContext)
        manager.prepareIntegrityToken(StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
            .setCloudProjectNumber(projekt).build()).addOnSuccessListener { provider ->
            provider.request(StandardIntegrityManager.StandardIntegrityTokenRequest.builder()
                .setRequestHash(hash).build())
                .addOnSuccessListener { danach(it.token()) }
                .addOnFailureListener { danach(null) }
        }.addOnFailureListener { danach(null) }
    }
}
