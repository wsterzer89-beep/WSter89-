package de.dokumentenpilot.app

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.*
import java.util.concurrent.Executors

internal class PlusPlayPreis(context: Context, private val status: (Zustand) -> Unit) : AutoCloseable {
    enum class Zustand { PRUEFT, FREI, AKTIV, AUSSTEHEND, ABGEBROCHEN, WIDERRUFEN, NICHT_VERFUEGBAR }

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val dienst = PlusPruefdienst(context)
    val konfiguriert get() = dienst.konfiguriert
    private var geschlossen = false
    private var arbeitet = false
    private var produkt: ProductDetails? = null
    private var angebot: ProductDetails.OneTimePurchaseOfferDetails? = null
    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, _ -> handler.post {
            if (!geschlossen) {
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK, BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                        // Billing callbacks describe the transaction, not the account's complete inventory.
                        arbeitet = false
                        wiederherstellen()
                    }
                    BillingClient.BillingResponseCode.USER_CANCELED -> melden(Zustand.ABGEBROCHEN)
                    else -> melden(Zustand.NICHT_VERFUEGBAR)
                }
            }
        } }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    fun laden(danach: (String?) -> Unit) = verbinden {
        val artikel = QueryProductDetailsParams.Product.newBuilder().setProductId(FamilienLizenz.PLUS_PRODUKT)
            .setProductType(BillingClient.ProductType.INAPP).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(artikel)).build()) {
                antwort, daten ->
            handler.post {
                if (!geschlossen) {
                    produkt = daten.productDetailsList.singleOrNull { it.productId == FamilienLizenz.PLUS_PRODUKT }
                        .takeIf { antwort.responseCode == BillingClient.BillingResponseCode.OK }
                    angebot = produkt?.oneTimePurchaseOfferDetailsList?.singleOrNull()
                    danach(angebot?.formattedPrice)
                }
            }
        }
        if (konfiguriert) wiederherstellen()
    }

    private fun verbinden(aktion: () -> Unit) {
        if (geschlossen) return
        if (client.isReady) {
            aktion()
            return
        }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingServiceDisconnected() { handler.post { melden(Zustand.NICHT_VERFUEGBAR) } }
            override fun onBillingSetupFinished(result: BillingResult) {
                handler.post {
                    if (!geschlossen && result.responseCode == BillingClient.BillingResponseCode.OK) aktion()
                    else melden(Zustand.NICHT_VERFUEGBAR)
                }
            }
        })
    }

    fun wiederherstellen() {
        if (!konfiguriert || arbeitet) return
        arbeitet = true
        status(Zustand.PRUEFT)
        verbinden { abfragen { bestandAuswerten(it) } }
    }

    fun kaufen(activity: Activity) {
        if (!konfiguriert || arbeitet || produkt == null || angebot == null) return
        if (dienst.nachweis() != null) {
            melden(Zustand.AKTIV)
            return
        }
        arbeitet = true
        status(Zustand.PRUEFT)
        verbinden {
            abfragen { bestand ->
                if (bestand.any { FamilienLizenz.PLUS_PRODUKT in it.products }) bestandAuswerten(bestand)
                else {
                    val parameter = BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(checkNotNull(produkt))
                        .setOfferToken(checkNotNull(checkNotNull(angebot).offerToken))
                        .build()
                    val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
                        .setProductDetailsParamsList(listOf(parameter)).build())
                    if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                        arbeitet = false
                        wiederherstellen()
                    }
                    else if (result.responseCode != BillingClient.BillingResponseCode.OK) melden(Zustand.NICHT_VERFUEGBAR)
                }
            }
        }
    }

    private fun abfragen(danach: (List<Purchase>) -> Unit) {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) {
                antwort, bestand ->
            handler.post {
                if (!geschlossen && antwort.responseCode == BillingClient.BillingResponseCode.OK) danach(bestand)
                else melden(Zustand.NICHT_VERFUEGBAR)
            }
        }
    }

    private fun bestandAuswerten(bestand: List<Purchase>) {
        val passende = bestand.filter { FamilienLizenz.PLUS_PRODUKT in it.products }
        val kauf = passende.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (kauf == null) {
            val vorher = dienst.nachweis() != null
            val entfernt = !vorher || dienst.widerrufen()
            melden(when {
                !entfernt -> Zustand.NICHT_VERFUEGBAR
                passende.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> Zustand.AUSSTEHEND
                vorher -> Zustand.WIDERRUFEN
                else -> Zustand.FREI
            })
            return
        }
        arbeitet = true
        worker.execute {
            val ergebnis = dienst.pruefen(kauf.purchaseToken)
            handler.post {
                if (!geschlossen) when (ergebnis) {
                    PlusPruefdienst.Ergebnis.PLUS -> melden(Zustand.AKTIV)
                    PlusPruefdienst.Ergebnis.WIDERRUFEN -> melden(Zustand.WIDERRUFEN)
                    PlusPruefdienst.Ergebnis.NICHT_VERFUEGBAR ->
                        melden(if (dienst.nachweis() != null) Zustand.AKTIV else Zustand.NICHT_VERFUEGBAR)
                }
            }
        }
    }

    private fun melden(zustand: Zustand) {
        arbeitet = false
        if (!geschlossen) status(zustand)
    }

    override fun close() {
        if (geschlossen) return
        geschlossen = true
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        client.endConnection()
    }
}
