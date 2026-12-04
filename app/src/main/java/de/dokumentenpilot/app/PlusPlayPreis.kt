package de.dokumentenpilot.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.QueryProductDetailsParams

/** Read-only Play catalogue query. There is deliberately no purchase launch in this build. */
internal class PlusPlayPreis(context: Context) : AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener { _, _ -> }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()
    private var geschlossen = false

    fun laden(danach: (String?) -> Unit) {
        fun fertig(preis: String?) {
            handler.post {
                if (!geschlossen) {
                    close()
                    danach(preis)
                }
            }
        }
        handler.postDelayed({ fertig(null) }, 8_000L)
        runCatching {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingServiceDisconnected() = fertig(null)

                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                        fertig(null)
                        return
                    }
                    val produkt = QueryProductDetailsParams.Product.newBuilder().setProductId(FamilienLizenz.PLUS_PRODUKT)
                        .setProductType(BillingClient.ProductType.INAPP).build()
                    client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(produkt)).build()) {
                            antwort, daten ->
                        val preis = if (antwort.responseCode == BillingClient.BillingResponseCode.OK) {
                            daten.productDetailsList.singleOrNull { it.productId == FamilienLizenz.PLUS_PRODUKT }
                                ?.oneTimePurchaseOfferDetailsList?.singleOrNull()?.formattedPrice
                        } else null
                        fertig(preis)
                    }
                }
            })
        }.onFailure { fertig(null) }
    }

    override fun close() {
        if (geschlossen) return
        geschlossen = true
        handler.removeCallbacksAndMessages(null)
        client.endConnection()
    }
}
