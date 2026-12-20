package com.nova.rider.data.trip

import com.nova.rider.data.auth.ApiException

/** Maps geo/quote error codes from the server (see server/src/geo) to rider-facing copy. */
fun tripErrorMessage(code: String?): String = when (code) {
    "outside_service_area" -> "Nova isn't available at this pickup yet."
    "no_route" -> "We couldn't find a driving route between these places."
    "no_products" -> "No ride types are available here right now."
    "maps_unavailable", "maps_failed" -> "Maps are having trouble. Try again in a moment."
    "too_many_requests" -> "You're going a bit fast. Try again in a minute."
    "server_timeout" -> "The server took too long to respond. Try again."
    "server_unreachable" -> "Couldn't reach Nova's servers. Try again shortly."
    "network_error" -> "No connection. Check your internet and try again."
    "invalid_payment_method" -> "Add a card in Wallet to book a ride."
    "no_saved_card" -> "Add a card in Wallet to book a ride."
    "card_declined" -> "Your card was declined. Add another card in Wallet and try again."
    "card_needs_authentication" -> "Your bank needs to confirm this card. Remove it and add it again in Wallet."
    "card_unavailable_here" -> "Nova doesn't take cards in this area yet."
    "fare_below_card_minimum" -> "This amount is below the minimum card charge."
    "tip_too_large" -> "A tip can't be more than the trip fare."
    "invalid_tip" -> "That tip amount isn't valid."
    "tip_closed" -> "Tips can be added up to 72 hours after a trip."
    "rating_closed" -> "This trip is too old to rate."
    "payment_due" -> "You have an unpaid balance from an earlier trip. Settle it first to book."
    "payments_unavailable" -> "Card payments are unavailable right now. Try again later."
    "payments_failed" -> "We couldn't reach our card provider. Try again in a moment."
    "payment_method_not_found" -> "That card is no longer saved. Add it again in Wallet."
    "call_closed" -> "Calls are only open while your driver is assigned."
    "account_deactivated" -> "This account has been closed. Contact support."
    "unauthorized" -> "Please sign in again."
    "quote_expired" -> "That price expired. Check the new price and book again."
    "price_changed" -> "The fare increased while you were booking. Check the updated price and confirm again."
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
