package de.dokumentenpilot.app

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.*
import java.util.concurrent.Executors

internal class PlusPlayPreis(private val activity: Activity, private val status: (Zustand) -> Unit) : AutoCloseable {
    enum class Zustand { PRUEFT, FREI, AKTIV, AUSSTEHEND, ABGEBROCHEN, WIDERRUFEN, NICHT_VERFUEGBAR }

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val dienst = PlusPruefdienst(activity)
    private val identitaet = PlusKaufidentitaet(activity)
    val konfiguriert get() = dienst.konfiguriert && identitaet.verfuegbar
    private var checkoutKonto: PlusKaufbindung.Konto? = null
    private var geschlossen = false
    private var arbeitet = false
    private var verbindet = false
    private val wartend = mutableListOf<() -> Unit>()
    private var produkt: ProductDetails? = null
    private var angebot: ProductDetails.OneTimePurchaseOfferDetails? = null
    private val client = BillingClient.newBuilder(activity.applicationContext)
        .setListener { result, _ -> handler.post {
            if (!geschlossen) {
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK, BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                        // Billing callbacks describe the transaction, not the account's complete inventory.
                        arbeitet = false
                        wiederherstellen(interaktiv = true)
                    }
                    BillingClient.BillingResponseCode.USER_CANCELED -> melden(Zustand.ABGEBROCHEN)
                    else -> melden(Zustand.NICHT_VERFUEGBAR)
                }
            }
        } }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    fun laden(bestandPruefen: Boolean = true, danach: (String?) -> Unit) = verbinden {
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
        if (bestandPruefen && konfiguriert) wiederherstellen()
    }

    private fun verbinden(aktion: () -> Unit) {
        if (geschlossen) return
        if (client.isReady) {
            aktion()
            return
        }
        wartend.add(aktion)
        if (verbindet) return
        verbindet = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingServiceDisconnected() {
                handler.post { if (verbindet) verbindungFertig(false) else melden(Zustand.NICHT_VERFUEGBAR) }
            }
            override fun onBillingSetupFinished(result: BillingResult) {
                handler.post { verbindungFertig(result.responseCode == BillingClient.BillingResponseCode.OK) }
            }
        })
    }

    private fun verbindungFertig(bereit: Boolean) {
        if (geschlossen || !verbindet) return
        verbindet = false
        val auftraege = wartend.toList()
        wartend.clear()
        if (bereit) auftraege.forEach { if (!geschlossen) it() }
        else melden(Zustand.NICHT_VERFUEGBAR)
    }

    fun testWerbungPruefen() {
        if (arbeitet || !activity.resources.getBoolean(R.bool.dp_testanzeigen)) return
        arbeitet = true
        status(Zustand.PRUEFT)
        verbinden {
            abfragen { bestand ->
                val frei = dienst.nachweis() == null && bestand.none { FamilienLizenz.PLUS_PRODUKT in it.products }
                melden(if (frei) Zustand.FREI else Zustand.NICHT_VERFUEGBAR)
            }
        }
    }

    fun wiederherstellen(interaktiv: Boolean = false) {
        if (!konfiguriert || arbeitet) return
        arbeitet = true
        status(Zustand.PRUEFT)
        verbinden { abfragen { bestandAuswerten(it, interaktiv) } }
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
                if (bestand.any { FamilienLizenz.PLUS_PRODUKT in it.products }) bestandAuswerten(bestand, true)
                else identitaet.konto(interaktiv = true) { konto ->
                    if (geschlossen) return@konto
                    if (konto == null) {
                        melden(Zustand.ABGEBROCHEN)
                        return@konto
                    }
                    checkoutKonto = konto
                    val parameter = BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(checkNotNull(produkt))
                        .setOfferToken(checkNotNull(checkNotNull(angebot).offerToken))
                        .build()
                    val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
                        .setObfuscatedAccountId(konto.kaufkennung)
                        .setProductDetailsParamsList(listOf(parameter)).build())
                    if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                        arbeitet = false
                        wiederherstellen(interaktiv = true)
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

    private fun bestandAuswerten(bestand: List<Purchase>, interaktiv: Boolean) {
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
        val konto = checkoutKonto
        checkoutKonto = null
        if (konto != null) pruefen(kauf.purchaseToken, konto)
        else identitaet.konto(interaktiv) { ausgewaehlt ->
            if (!geschlossen) {
                if (ausgewaehlt == null) melden(
                    if (dienst.nachweis() != null) Zustand.AKTIV else Zustand.NICHT_VERFUEGBAR
                ) else pruefen(kauf.purchaseToken, ausgewaehlt)
            }
        }
    }

    private fun pruefen(token: String, konto: PlusKaufbindung.Konto) {
        val anfrage = runCatching { dienst.vorbereiten(token, konto) }.getOrNull()
        if (anfrage == null) {
            melden(Zustand.NICHT_VERFUEGBAR)
            return
        }
        identitaet.integritaet(anfrage.hash) { integrity ->
            if (geschlossen) return@integritaet
            if (integrity == null) {
                melden(if (dienst.nachweis() != null) Zustand.AKTIV else Zustand.NICHT_VERFUEGBAR)
                return@integritaet
            }
            worker.execute {
                val ergebnis = dienst.pruefen(token, konto, anfrage, integrity)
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
    }

    private fun melden(zustand: Zustand) {
        checkoutKonto = null
        arbeitet = false
        if (!geschlossen) status(zustand)
    }

    override fun close() {
        if (geschlossen) return
        geschlossen = true
        checkoutKonto = null
        wartend.clear()
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        client.endConnection()
    }
}
