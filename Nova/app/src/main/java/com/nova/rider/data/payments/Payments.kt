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

    /** Trips whose card was declined and still need paying; bookings wait until they're paid. */
    var due: List<NovaApi.Due> by mutableStateOf(emptyList())
        private set

    val cardsEnabled: Boolean get() = config?.enabled == true

    suspend fun refreshDue() {
        runCatching { NovaApi.paymentsDue() }.onSuccess { due = it }
    }

    /** After PaymentSheet: the server checks the payment with Stripe. */
    suspend fun checkDue(rideId: String) {
        runCatching { NovaApi.checkDue(rideId) }.onSuccess { due = it }
    }

    /** The card the server will charge. */
    val chargedCard: NovaApi.SavedCard? get() = cards.firstOrNull()

    suspend fun refresh() {
        val gotConfig = runCatching { NovaApi.paymentsConfig() }.onSuccess { config = it }.isSuccess
        val gotCards = if (cardsEnabled) runCatching { NovaApi.paymentMethods() }.onSuccess { cards = it }.isSuccess
        else { cards = emptyList(); true }
        // A failed read (no signal at app start) is tried again next time instead of leaving
        // cards switched off for the whole session.
        loaded = gotConfig && gotCards
    }

    suspend fun refreshIfNeeded() { if (!loaded) refresh() }

    fun takesCardsIn(currency: String?): Boolean =
        cardsEnabled && currency != null && currency.lowercase() in config?.currencies.orEmpty().map { it.lowercase() }

    /** Card can be picked for a trip in [currency]. */
    fun cardAvailable(currency: String?): Boolean = takesCardsIn(currency) && cards.isNotEmpty()

    suspend fun remove(card: NovaApi.SavedCard): Boolean =
        runCatching { NovaApi.removePaymentMethod(card.id) }.onSuccess { cards = cards - card }.isSuccess

    fun clear() { config = null; cards = emptyList(); due = emptyList(); loaded = false }

    /** "Visa •••• 4242". */
    fun label(card: NovaApi.SavedCard): String =
        "${card.brand.replaceFirstChar { it.uppercase() }.replace("Amex", "American Express")} •••• ${card.last4}"
}
