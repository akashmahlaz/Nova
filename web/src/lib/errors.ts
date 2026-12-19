import { ApiError } from "./api";

const MESSAGES: Record<string, string> = {
	account_not_found: "No Nova account uses that email or phone.",
	invalid_code:
		"That code isn't right. Check the latest message and try again.",
	code_not_found: "That code has expired. Send a new one.",
	too_many_requests: "Too many attempts. Wait a moment and try again.",
	unauthorized:
		"Your session ended or this account isn't an admin. Sign in again.",
	account_deactivated: "This account is deactivated.",
	s3_unavailable: "File storage isn't configured on the server.",
	user_already_exists: "An account with that email or phone already exists.",
	contact_already_in_use: "Another account already uses that email or phone.",
	documents_missing:
		"Can't approve yet: a required document or the car is missing.",
	reason_required: "Add a short reason. It goes in the activity log.",
	invalid_rate_card:
		"Check the prices: amounts can’t be negative and times must be under 3 hours.",
	invalid_pricing_rules:
		"Check the rules: surge cap 1–5×, percentages 0–100, radii within range, and use an IANA time zone like Pacific/Auckland.",
	cannot_change_own_role: "You can't change your own role. Ask another admin.",
	cannot_deactivate_self: "You can't deactivate your own account.",
	last_admin:
		"This is the last active admin. Make someone else an admin first.",
	driver_profile_exists:
		"This account has a driver application, so it stays a driver.",
	record_kept:
		"Driver documents and profile photos are kept as records. Send it back instead.",
	user_not_found: "That account no longer exists.",
	driver_not_found: "That driver application no longer exists.",
	media_not_found: "That file no longer exists.",
	ride_not_found: "That trip no longer exists.",
	invalid_role: "Choose rider, driver or admin.",
	contact_required: "Add an email or a phone number.",
	invalid_name: "Add a first name.",
	maps_unavailable: "Google Maps isn’t configured on the server.",
	maps_failed: "Google Maps didn’t answer. Try again in a moment.",
	place_not_found: "That place isn’t in the list any more.",
	boundary_not_found:
		"Google has no boundary for this place, so riders can’t be matched to it. Price its state or zones instead.",
	invalid_zone: "That zone isn’t a pricing zone.",
	invalid_scope: "Pick a country, then a state, then a city.",
	too_many_zones: "Too many zones at once. Select fewer.",
	outside_service_area: "Nova isn’t available at this pickup yet. No active prices cover this area.",
	no_products: "No ride types are priced for that trip yet.",
	quote_expired: "The price expired. Get a new price and send again.",
	quote_already_booked:
		"This price was already used for a booking. Get a new price.",
	invalid_place: "Choose a pickup and a drop-off from the list.",
	invalid_passenger_name: "Add the caller’s name.",
	invalid_phone: "Check the caller’s number, for example 021 123 4567.",
	invalid_product: "Choose a ride type from the price list.",
	schedule_too_far: "A pickup can be booked up to 30 days ahead.",
	schedule_in_past:
		"That pickup time has already passed. Choose a later time, or Now.",
	driver_cannot_take_ride:
		"That driver can’t take this ride type, or doesn’t have a suitable car.",
	ride_not_cancellable:
		"This trip has started or already ended, so it can’t be cancelled.",
	ride_not_reassignable:
		"This trip has started or ended, so it can’t go to another driver.",
	nothing_to_refund: "Nothing is left to refund on this trip.",
	refund_too_large: "That’s more than is left to refund on this trip.",
	fare_can_only_go_down: "The new fare has to be lower than the current one.",
	cash_trip: "This was a cash trip, so there’s no card to refund.",
	trip_not_finished: "The trip has to be finished first.",
	note_required: "Add a short note saying why. It goes in the activity log.",
	more_than_owed: "That’s more than this driver owes for cash trips.",
	invalid_amount: "Enter an amount above zero.",
	payments_unavailable:
		"Card payments aren’t switched on for Nova (Stripe keys missing on the server).",
	payments_failed: "Stripe didn’t take it. Try again in a minute.",
	sos_not_open: "Someone already closed this SOS.",
	sos_not_found: "That SOS no longer exists.",
	message_required: "Write a title and a message.",
	invalid_audience: "Choose who gets the message.",
};

export function formatError(err: unknown): string {
	if (err instanceof ApiError)
		return MESSAGES[err.code] ?? `Something went wrong (${err.code}).`;
	return "Couldn't reach the server. Check your connection and try again.";
}
