package com.example.docviewer.billing

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Open-source free-tier stub compiled when the private billing module is not present.
 * Contains no payment credentials, billing logic, or licensing keys.
 */
private class PublicProAccessStub : ProAccessController {
    override val deviceId: String = "PUBLIC-BUILD"

    private val _isPro = MutableStateFlow(false)
    override val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    private val _isStoreReady = MutableStateFlow(false)
    override val isStoreReady: StateFlow<Boolean> = _isStoreReady.asStateFlow()

    private val _plans = MutableStateFlow<List<ProPlanUi>>(emptyList())
    override val plans: StateFlow<List<ProPlanUi>> = _plans.asStateFlow()

    private val _billingNotice = MutableStateFlow<String?>(null)
    override val billingNotice: StateFlow<String?> = _billingNotice.asStateFlow()

    override fun launchPurchase(activity: Activity, plan: ProPlanUi) {
        _billingNotice.value = "Download the official signed DocViewer APK to unlock Pro."
    }

    override fun redeemActivationCode(enteredCode: String): Boolean {
        _billingNotice.value = "Activation is only available in official signed DocViewer builds."
        return false
    }

    override fun restorePurchases() {
        _billingNotice.value = "Install the official signed release to restore purchases."
    }

    override fun enablePreviewUnlock() = Unit

    override fun clearNotice() {
        _billingNotice.value = null
    }

    override fun endConnection() = Unit
}

object ProAccessFactory {
    fun create(context: Context): ProAccessController = PublicProAccessStub()
}
