package com.example.docviewer.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

data class ProPlanUi(
    val productId: String,
    val title: String,
    val subtitle: String,
    val priceText: String,
    val isSubscription: Boolean = false,
    val isBestValue: Boolean = true,
    val productDetails: Any? = null,
)

/**
 * Public contract for Pro entitlement & upgrade flow.
 * Official signed builds compile against the private billing module (excluded from Git);
 * public source checkouts compile cleanly against the open-source free stub.
 */
interface ProAccessController {
    val deviceId: String
    val isPro: StateFlow<Boolean>
    val isStoreReady: StateFlow<Boolean>
    val plans: StateFlow<List<ProPlanUi>>
    val billingNotice: StateFlow<String?>

    fun launchPurchase(activity: Activity, plan: ProPlanUi)
    fun redeemActivationCode(enteredCode: String): Boolean
    fun restorePurchases()
    fun enablePreviewUnlock()
    fun clearNotice()
    fun endConnection()
}
