package com.nova.rider.data.payments

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nova.rider.data.auth.NovaApi

/**
 * How the rider pays: by card (riders can't pay cash), when the server has Stripe on, the trip's currency is
 * one it charges in, and the rider has a saved card (the server charges the newest one).
 */
object Payments {
    var config: NovaApi.PaymentsConfig? by mutableStateOf(null)
        private set
    var cards: List<NovaApi.SavedCard> by mutableStateOf(emptyList())
        private set
    var loaded: Boolean by mutableStateOf(false)
        private set

    var lastError: String? by mutableStateOf(null)
        private set

    private fun recordError(result: Result<*>) {
        lastError = result.exceptionOrNull()?.let { com.nova.rider.data.trip.tripErrorMessage(it) }
    }

    /** Trips whose card was declined and still need paying; bookings wait until they're paid. */
    var due: List<NovaApi.Due> by mutableStateOf(emptyList())
        private set

    val cardsEnabled: Boolean get() = config?.enabled == true

    suspend fun refreshDue() {
        val result = runCatching { NovaApi.paymentsDue() }
        recordError(result)
        result.onSuccess { due = it }
    }

    /** After PaymentSheet: the server checks the payment with Stripe. */
    suspend fun checkDue(rideId: String) {
        val result = runCatching { NovaApi.checkDue(rideId) }
        recordError(result)
        result.onSuccess { due = it }
    }

    /** The card the server will charge. */
    val chargedCard: NovaApi.SavedCard? get() = cards.firstOrNull()

    suspend fun refresh() {
        lastError = null
        val configResult = runCatching { NovaApi.paymentsConfig() }
        configResult.onSuccess { config = it }
        if (configResult.isFailure) {
            recordError(configResult)
            loaded = false
            return
        }

        val cardsResult = if (cardsEnabled) {
            runCatching { NovaApi.paymentMethods() }
        } else {
            cards = emptyList()
            Result.success(emptyList())
        }
        recordError(cardsResult)
        cardsResult.onSuccess { cards = it }
        loaded = cardsResult.isSuccess
    }

    suspend fun refreshIfNeeded() { if (!loaded) refresh() }

    fun takesCardsIn(currency: String?): Boolean {
        val cfg = config ?: return false
        if (!cfg.enabled || currency.isNullOrBlank()) return false
        if (cfg.allCurrencies || cfg.currencies.any { it == "*" || it.equals("all", ignoreCase = true) }) {
            return true
        }
        return cfg.currencies.any { it.equals(currency, ignoreCase = true) }
    }

    /** Card can be picked for a trip in [currency]. */
    fun cardAvailable(currency: String?): Boolean = takesCardsIn(currency) && cards.isNotEmpty()

    suspend fun remove(card: NovaApi.SavedCard): Boolean {
        val result = runCatching { NovaApi.removePaymentMethod(card.id) }
        recordError(result)
        result.onSuccess { cards = cards - card }
        return result.isSuccess
    }

    fun clear() {
        config = null
        cards = emptyList()
        due = emptyList()
        loaded = false
        lastError = null
    }

    /** "Visa •••• 4242". */
    fun label(card: NovaApi.SavedCard): String =
        "${card.brand.replaceFirstChar { it.uppercase() }.replace("Amex", "American Express")} •••• ${card.last4}"
}
