package ai.intentkey.billing

import ai.intentkey.BuildConfig
import ai.intentkey.net.TransformRepository
import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A subscription offer with prices exactly as Google Play localizes them. */
data class PlanOffer(
    val details: ProductDetails,
    val offerToken: String,
    val formattedPrice: String,
    /** ISO-8601 billing period, e.g. P1M. */
    val billingPeriod: String,
    val trialPeriod: String?,
)

sealed interface BillingState {
    data object Disabled : BillingState
    data object Connecting : BillingState
    data object Unavailable : BillingState
    data class Ready(val offers: List<PlanOffer>) : BillingState
    data object Pending : BillingState
    data class Active(val expiresAt: String?) : BillingState
    data object VerifyFailed : BillingState
    data object NothingToRestore : BillingState
}

/**
 * Google Play Billing for IntentKey Plus. Off unless ENABLE_SUBSCRIPTIONS is set. Purchases are
 * verified by the IntentKey server, which raises the daily allowance; consent to online processing
 * stays separate from any purchase.
 */
class BillingRepository(
    context: Context,
    private val transforms: TransformRepository,
    private val scope: CoroutineScope,
) : PurchasesUpdatedListener {

    private val _state = MutableStateFlow<BillingState>(if (BuildConfig.ENABLE_SUBSCRIPTIONS) BillingState.Connecting else BillingState.Disabled)
    val state: StateFlow<BillingState> = _state

    private val client = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** The product shown: the regular Plus plan, or a price test's variant. */
    private var productId = BuildConfig.PLUS_PRODUCT_ID

    fun connect(productId: String = BuildConfig.PLUS_PRODUCT_ID) {
        if (!BuildConfig.ENABLE_SUBSCRIPTIONS) return
        this.productId = productId
        if (client.isReady) {
            scope.launch { loadOffers() }
            return
        }
        _state.value = BillingState.Connecting
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) scope.launch { loadOffers() }
                else _state.value = BillingState.Unavailable
            }

            override fun onBillingServiceDisconnected() = Unit
        })
    }

    private suspend fun loadOffers() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build(),
                ),
            ).build()
        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _state.value = BillingState.Unavailable
            return
        }
        val offers = result.productDetailsList.orEmpty().flatMap { details ->
            details.subscriptionOfferDetails.orEmpty().mapNotNull { offer ->
                val phases = offer.pricingPhases.pricingPhaseList
                val paid = phases.lastOrNull { it.priceAmountMicros > 0 } ?: return@mapNotNull null
                PlanOffer(
                    details = details,
                    offerToken = offer.offerToken,
                    formattedPrice = paid.formattedPrice,
                    billingPeriod = paid.billingPeriod,
                    trialPeriod = phases.firstOrNull { it.priceAmountMicros == 0L }?.billingPeriod,
                )
            }
        }
        // A variant missing from Play falls back to the regular plan.
        if (offers.isEmpty() && productId != BuildConfig.PLUS_PRODUCT_ID) {
            productId = BuildConfig.PLUS_PRODUCT_ID
            return loadOffers()
        }
        _state.value = if (offers.isEmpty()) BillingState.Unavailable else BillingState.Ready(offers)
    }

    fun launch(activity: Activity, offer: PlanOffer) {
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(offer.details)
                        .setOfferToken(offer.offerToken)
                        .build(),
                ),
            ).build()
        client.launchBillingFlow(activity, params)
    }

    fun restore() {
        if (!client.isReady) return connect()
        scope.launch {
            val result = client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
            )
            if (result.purchasesList.isEmpty()) _state.value = BillingState.NothingToRestore
            result.purchasesList.forEach { handle(it) }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode != BillingClient.BillingResponseCode.OK) return
        scope.launch { purchases.orEmpty().forEach { handle(it) } }
    }

    private suspend fun handle(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> _state.value = BillingState.Pending
            Purchase.PurchaseState.PURCHASED -> {
                val productId = purchase.products.firstOrNull() ?: BuildConfig.PLUS_PRODUCT_ID
                val linked = transforms.linkPurchase(productId, purchase.purchaseToken)
                if (!purchase.isAcknowledged) {
                    client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build())
                }
                _state.value = if (linked != null) BillingState.Active(linked.expiresAt) else BillingState.VerifyFailed
            }
            else -> Unit
        }
    }
}
