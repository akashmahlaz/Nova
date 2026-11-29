package com.nova.rider.data.trip

import com.nova.rider.data.auth.ApiException

/** Maps geo/quote error codes from the server (see server/src/geo) to rider-facing copy. */
fun tripErrorMessage(code: String?): String = when (code) {
    "outside_service_area" -> "Nova isn't available at this pickup yet."
    "no_route" -> "We couldn't find a driving route between these places."
    "no_products" -> "No ride types are available here right now."
    "maps_unavailable", "maps_failed" -> "Maps are having trouble. Try again in a moment."
    "too_many_requests" -> "You're going a bit fast. Try again in a minute."
    "network_error" -> "No connection. Check your internet and try again."
    "invalid_payment_method" -> "Choose cash or card to pay."
    "no_saved_card" -> "Add a card in Wallet to pay by card, or pay with cash."
    "card_declined" -> "Your card was declined. Try another card or pay with cash."
    "card_needs_authentication" -> "Your bank needs to confirm this card. Re-add it in Wallet, or pay with cash."
    "card_unavailable_here" -> "Card payments aren't available here yet. Pay with cash."
    "payments_unavailable" -> "Card payments are unavailable right now. Pay with cash."
    "payments_failed" -> "We couldn't take the card payment. Try again or pay with cash."
    "payment_method_not_found" -> "That card is no longer saved. Add it again in Wallet."
    "call_closed" -> "Calls are only open while your driver is assigned."
    "account_deactivated" -> "This account has been closed. Contact support."
    "unauthorized" -> "Please sign in again."
    "quote_expired" -> "That price expired. Check the new price and book again."
    "quote_already_booked" -> "This ride is already booked."
    "ride_in_progress" -> "You already have a ride in progress."
    "schedule_too_soon" -> "Pick a time at least 15 minutes from now."
    "schedule_too_far" -> "You can schedule up to 30 days ahead."
    "invalid_phone" -> "That mobile number isn't valid. Check the number and country code."
    "invalid_passenger_name" -> "Enter the rider's name."
    "ride_not_cancellable" -> "This ride can't be cancelled any more."
    else -> "Something went wrong. Try again."
}

fun tripErrorMessage(error: Throwable): String = tripErrorMessage((error as? ApiException)?.code)
