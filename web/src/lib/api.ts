const rawEnv =
	typeof import.meta !== "undefined"
		? (import.meta as unknown as { env?: Record<string, string> }).env
		: undefined;

export const API_BASE = (
	rawEnv?.SERVER_BASE_URL ||
	rawEnv?.VITE_API_BASE_URL ||
	"https://api.novataxis.co.nz"
).replace(/\/+$/, "");

export interface User {
	id: string;
	phone_e164: string | null;
	email: string | null;
	first_name: string;
	last_name: string;
	role: "rider" | "driver" | "admin";
	phone_verified_at: string | null;
	email_verified_at: string | null;
	created_at: string;
}

export interface Session {
	access_token: string;
	refresh_token: string;
	expires_in: number;
	user: User;
}

/** An account as the console sees it: profile plus status and history counts. */
export interface AdminUser extends User {
	deactivated_at: string | null;
	deactivated_reason: string | null;
	rides_count: number;
	has_driver_profile: boolean;
}

export interface AuditEntry {
	id: string;
	admin_id: string;
	admin_name: string;
	action: string;
	target_type: "user" | "driver" | "media" | "geo_pricing_rule" | "service_area" | "ride" | "promo_code";
	target_id: string;
	summary: string;
	reason: string | null;
	created_at: string;
}

export interface AdminRideDetail {
	id: string;
	status: string;
	product_id: string;
	rider_id: string;
	rider_name: string;
	rider_phone: string | null;
	passenger_name: string | null;
	passenger_phone: string | null;
	/** Phone bookings: who dispatched it, the driver they chose, and their note to the driver. */
	dispatched_by_name: string | null;
	assigned_driver_name: string | null;
	dispatch_note: string | null;
	driver_id: string | null;
	driver_name: string | null;
	driver_phone: string | null;
	vehicle: string | null;
	pickup_name: string;
	pickup_address: string;
	dropoff_name: string;
	dropoff_address: string;
	currency: string;
	fare_cents: number;
	surge_multiplier: number;
	distance_meters: number;
	duration_seconds: number;
	payment_method: string;
	cancel_reason: string | null;
	scheduled_at: string | null;
	created_at: string;
	accepted_at: string | null;
	arrived_at: string | null;
	started_at: string | null;
	completed_at: string | null;
	ended_at: string | null;
	offers_sent: number;
	offers_declined: number;
	upfront_fare_cents: number | null;
	fare_basis: "upfront" | "actual";
	fare_change_reason: "longer_trip" | "ended_away" | null;
	actual_distance_meters: number | null;
	actual_duration_seconds: number | null;
	wait_seconds: number | null;
	wait_fee_cents: number;
	cancel_fee_cents: number;
	long_pickup_cents: number;
	service_fee_cents: number | null;
	driver_earnings_cents: number | null;
	booking_fee_cents: number | null;
	arrived_distance_m: number | null;
	dropoff_distance_m: number | null;
	trail_points: number;
}

export interface DailyRidePoint {
	/** YYYY-MM-DD */
	date: string;
	day: string;
	total: number;
	completed: number;
	fare_cents: number;
}

export interface AdminOverview {
	total_users: number;
	rider_users: number;
	driver_users: number;
	admin_users: number;
	verified_phones: number;
	verified_emails: number;
	total_drivers: number;
	pending_drivers: number;
	approved_drivers: number;
	suspended_drivers: number;
	total_rides: number;
	active_rides: number;
	completed_rides: number;
	cancelled_rides: number;
	scheduled_rides: number;
	gross_fare_cents: number;
	saved_places: number;
	emergency_contacts: number;
	media_total: number;
	media_pending_review: number;
	media_verified: number;
	media_bytes: number;
	s3_configured: boolean;
	s3_bucket: string | null;
	s3_region: string | null;
	/** Drivers with a live heartbeat in dispatch right now. */
	online_drivers: number;
	/** The requested number of days (14 by default), oldest first. */
	daily_rides: DailyRidePoint[];
}

export interface AdminDriver {
	user_id: string;
	first_name: string;
	last_name: string;
	phone_e164: string | null;
	status: "pending" | "approved" | "suspended";
	licence_number: string;
	licence_expiry: string | null;
	vehicle: string | null;
	submitted_at: string | null;
	docs_ready: number;
	docs_required: number;
	created_at: string;
}

export interface AdminDriverDoc {
	category: string;
	name: string;
	description: string;
	required: boolean;
	media_id: string | null;
	status: "pending" | "uploaded" | "verified" | "rejected" | null;
	rejection_reason: string | null;
	uploaded_at: string | null;
	content_type: string | null;
	view_url: string | null;
}

export interface AdminDriverDetail {
	driver: {
		user_id: string;
		first_name: string;
		last_name: string;
		phone_e164: string | null;
		email: string | null;
		status: "pending" | "approved" | "suspended";
		licence_number: string;
		licence_expiry: string | null;
		submitted_at: string | null;
		approved_at: string | null;
		review_note: string | null;
		created_at: string;
	};
	vehicle: {
		make: string;
		model: string;
		color: string;
		plate: string;
		year: number;
		seats: number;
		is_electric: boolean;
		wheelchair_accessible: boolean;
	} | null;
	products: string[];
	payout: {
		account_name: string;
		account_number: string;
		tax_number: string;
		gst_registered: boolean;
		payout_schedule: string;
	} | null;
	documents: AdminDriverDoc[];
	completed_trips: number;
	ready_for_approval: boolean;
}

export interface AdminRide {
	id: string;
	rider_id: string;
	driver_id: string | null;
	status: string;
	product_id: string;
	rider_name: string;
	driver_name: string | null;
	pickup_name: string;
	dropoff_name: string;
	currency: string;
	fare_cents: number;
	distance_meters: number;
	duration_seconds: number;
	payment_method: string;
	created_at: string;
	/** Booked by an admin for someone who phoned in; rider_name is then the caller. */
	dispatched: boolean;
}

export interface PlaceSuggestion {
	place_id: string;
	primary_text: string;
	secondary_text: string;
	distance_meters: number | null;
}

export interface PlaceDetails {
	place_id: string;
	name: string;
	address: string;
	lat: number;
	lng: number;
}

export interface LatLng {
	lat: number;
	lng: number;
}

export interface FareOption {
	product_id: string;
	name: string;
	seats: number;
	description: string;
	fare_cents: number;
}

export interface RideQuote {
	quote_id: string;
	expires_in: number;
	currency: string;
	distance_meters: number;
	duration_seconds: number;
	polyline: string;
	surge_multiplier: number;
	options: FareOption[];
}

export interface DispatchDriver {
	id: string;
	name: string;
	phone: string | null;
	vehicle: string | null;
	plate: string | null;
	wheelchair_accessible: boolean;
	products: string[];
	distance_meters: number | null;
	on_trip: boolean;
	deciding: boolean;
	can_take: boolean;
}

export interface DispatchRequest {
	quote_id: string;
	product_id: string;
	pickup_name: string;
	pickup_address: string;
	dropoff_name: string;
	dropoff_address: string;
	stop_names?: string[];
	passenger_name: string;
	passenger_phone: string;
	scheduled_at?: string | null;
	note?: string | null;
	driver_id?: string | null;
	fallback: boolean;
	wheelchair: boolean;
}

export interface AdminMediaItem {
	id: string;
	owner_user_id: string;
	owner_name: string;
	owner_role: string;
	bucket: string;
	object_key: string;
	category:
		| "avatar"
		| "driver_licence"
		| "driver_endorsement"
		| "driver_photo"
		| "driver_insurance"
		| "vehicle_reg"
		| "support_attachment"
		| "admin_asset";
	file_name: string;
	content_type: string;
	size_bytes: number;
	status: "pending" | "uploaded" | "verified" | "rejected";
	rejection_reason: string | null;
	view_url: string | null;
	created_at: string;
}

interface PresignUploadRes {
	media_id: string;
	bucket: string;
	object_key: string;
	upload_url: string;
	expires_in: number;
}

const SESSION_KEY = "nova_admin_session";

export function getStoredSession(): Session | null {
	if (typeof window === "undefined") return null;
	try {
		const raw = window.localStorage.getItem(SESSION_KEY);
		return raw ? (JSON.parse(raw) as Session) : null;
	} catch {
		return null;
	}
}

export function saveStoredSession(session: Session | null) {
	if (typeof window === "undefined") return;
	try {
		if (session) {
			window.localStorage.setItem(SESSION_KEY, JSON.stringify(session));
		} else {
			window.localStorage.removeItem(SESSION_KEY);
		}
	} catch {
		// Ignore storage quota or private-mode errors.
	}
}

export class ApiError extends Error {
	constructor(public code: string) {
		super(code);
	}
}

/**
 * One refresh at a time. Refresh tokens rotate and the server treats a reused one as stolen
 * (it revokes every session of the account), so parallel 401s must share a single refresh
 * instead of each spending the same token. Only a definite rejection signs the admin out;
 * a network blip keeps the stored session for the next try.
 */
let refreshing: Promise<Session | null> | null = null;

function refreshSession(refreshToken: string): Promise<Session | null> {
	if (!refreshing) {
		refreshing = (async () => {
			try {
				const res = await fetch(`${API_BASE}/v1/auth/refresh`, {
					method: "POST",
					headers: {
						"Content-Type": "application/json",
						Accept: "application/json",
					},
					body: JSON.stringify({ refresh_token: refreshToken }),
				});
				if (res.ok) {
					const next = (await res.json()) as Session;
					saveStoredSession(next);
					return next;
				}
				if (res.status === 401 || res.status === 403) saveStoredSession(null);
				return null;
			} catch {
				return null;
			} finally {
				refreshing = null;
			}
		})();
	}
	return refreshing;
}

async function requestJson<T>(
	path: string,
	options: RequestInit = {},
	auth = false,
): Promise<T> {
	const headers = new Headers(options.headers);
	headers.set("Accept", "application/json");
	if (options.body && !headers.has("Content-Type")) {
		headers.set("Content-Type", "application/json");
	}
	const session = auth ? getStoredSession() : null;
	if (auth && session?.access_token) {
		headers.set("Authorization", `Bearer ${session.access_token}`);
	}

	let res = await fetch(`${API_BASE}${path}`, { ...options, headers });

	if (res.status === 401 && auth && session?.refresh_token) {
		const next = await refreshSession(session.refresh_token);
		if (next) {
			headers.set("Authorization", `Bearer ${next.access_token}`);
			res = await fetch(`${API_BASE}${path}`, { ...options, headers });
		}
	}

	const text = await res.text();
	let parsed: Record<string, unknown> = {};
	if (text) {
		try {
			parsed = JSON.parse(text) as Record<string, unknown>;
		} catch {
			if (!res.ok) {
				throw new ApiError(`http_${res.status}`);
			}
			throw new ApiError("invalid_response");
		}
	}
	if (!res.ok) {
		throw new ApiError(
			(typeof parsed.error === "string" && parsed.error) ||
				`http_${res.status}`,
		);
	}
	return parsed as T;
}

export interface AdminPaymentTotals {
	currency: string;
	charged_cents: number;
	tips_cents: number;
	refunded_cents: number;
	service_fee_cents: number;
	owed_by_riders_cents: number;
	sent_to_drivers_cents: number;
	waiting_setup_cents: number;
	waiting_payment_cents: number;
	trips: number;
}

export interface AdminTripMoney {
	ride_id: string;
	ended_at: string | null;
	status: string;
	currency: string;
	rider_name: string;
	driver_name: string | null;
	dropoff_name: string;
	fare_cents: number;
	charged_cents: number;
	refunded_cents: number;
	tip_cents: number;
	driver_share_cents: number;
	sent_cents: number;
	rider_state: "paid" | "held" | "owed" | "failed" | "released" | "none";
	driver_state: "sent" | "waiting_setup" | "waiting_payment" | "nothing_due";
	failure_code: string | null;
}

export interface AdminDriverOwed {
	driver_id: string;
	name: string;
	payouts_enabled: boolean;
	setup_started: boolean;
	currency: string;
	waiting_cents: number;
	sent_cents: number;
}

export interface AdminPayments {
	stripe_enabled: boolean;
	totals: AdminPaymentTotals[];
	balance: {
		currency: string;
		available_cents: number;
		pending_cents: number;
	}[];
	trips: AdminTripMoney[];
	drivers: AdminDriverOwed[];
}

/** One driver's cash balance with Nova: Nova's fees on cash trips, less what settled them. */
export interface AdminCashDriver {
	driver_id: string;
	name: string;
	phone: string | null;
	currency: string;
	trips: number;
	owed_cents: number;
	settled_cents: number;
	balance_cents: number;
	last_settled_at: string | null;
	payouts_enabled: boolean;
}

/** payout: taken off card earnings; paid: the driver paid Nova; waived; clawback: owed again after a refund. */
export interface AdminCashSettlement {
	id: string;
	driver_id: string;
	driver_name: string;
	kind: "payout" | "paid" | "waived" | "clawback";
	currency: string;
	amount_cents: number;
	ride_id: string | null;
	note: string | null;
	admin_name: string | null;
	created_at: string;
}

export interface AdminCash {
	drivers: AdminCashDriver[];
	recent: AdminCashSettlement[];
}

/** What a refund or fare correction did. */
export interface RefundOutcome {
	currency: string;
	refunded_cents: number;
	pending_cents: number;
	failed_cents: number;
	driver_cents: number;
}

export interface AdminSos {
	id: string;
	user_id: string;
	user_name: string;
	user_phone: string | null;
	role: "rider" | "driver";
	ride_id: string | null;
	lat: number | null;
	lng: number | null;
	status: "open" | "closed";
	created_at: string;
	resolved_at: string | null;
	resolved_by_name: string | null;
	resolution_note: string | null;
}

export interface AdminBroadcast {
	id: string;
	admin_name: string;
	audience: "online" | "approved";
	title: string;
	body: string;
	recipients: number;
	created_at: string;
}

export const novaAdminApi = {
	sendOtp: (channel: "email" | "phone", destination: string) =>
		requestJson("/v1/auth/otp/send", {
			method: "POST",
			body: JSON.stringify({ channel, destination, purpose: "login" }),
		}),

	verifyOtp: (channel: "email" | "phone", destination: string, code: string) =>
		requestJson<Session>("/v1/auth/otp/verify", {
			method: "POST",
			body: JSON.stringify({ channel, destination, purpose: "login", code }),
		}),

	logout: async () => {
		const session = getStoredSession();
		if (session?.refresh_token) {
			await fetch(`${API_BASE}/v1/auth/logout`, {
				method: "POST",
				headers: { "Content-Type": "application/json" },
				body: JSON.stringify({ refresh_token: session.refresh_token }),
			}).catch(() => {});
		}
		saveStoredSession(null);
	},

	/** `days` of daily trips, ending today (server default 14, clamped to 1–180). */
	getOverview: (days?: number) =>
		requestJson<AdminOverview>(
			`/v1/admin/overview${days ? `?days=${days}` : ""}`,
			{},
			true,
		),

	listUsers: () => requestJson<AdminUser[]>("/v1/admin/users", {}, true),

	/** Signs the account out everywhere and blocks sign-in. History is kept. */
	deactivateUser: (userId: string, reason: string) =>
		requestJson<void>(
			`/v1/admin/users/${userId}/deactivate`,
			{ method: "POST", body: JSON.stringify({ reason }) },
			true,
		),

	reactivateUser: (userId: string, reason: string) =>
		requestJson<void>(
			`/v1/admin/users/${userId}/reactivate`,
			{ method: "POST", body: JSON.stringify({ reason }) },
			true,
		),

	listAudit: (
		params: {
			target_type?: AuditEntry["target_type"];
			target_id?: string;
			limit?: number;
		} = {},
	) => {
		const q = new URLSearchParams();
		if (params.target_type) q.set("target_type", params.target_type);
		if (params.target_id) q.set("target_id", params.target_id);
		if (params.limit) q.set("limit", String(params.limit));
		const qs = q.toString();
		return requestJson<AuditEntry[]>(
			`/v1/admin/audit${qs ? `?${qs}` : ""}`,
			{},
			true,
		);
	},

	getRide: (id: string) =>
		requestJson<AdminRideDetail>(`/v1/admin/rides/${id}`, {}, true),

	updateRole: (userId: string, role: "rider" | "driver" | "admin") =>
		requestJson<User>(
			`/v1/admin/users/${userId}/role`,
			{ method: "PATCH", body: JSON.stringify({ role }) },
			true,
		),

	createUser: (payload: {
		first_name: string;
		last_name: string;
		email?: string;
		phone_e164?: string;
		role: "rider" | "driver" | "admin";
	}) =>
		requestJson<User>(
			"/v1/admin/users",
			{ method: "POST", body: JSON.stringify(payload) },
			true,
		),

	updateUser: (
		userId: string,
		payload: {
			first_name?: string;
			last_name?: string;
			email?: string;
			phone_e164?: string;
			role?: "rider" | "driver" | "admin";
			verify_email?: boolean;
			verify_phone?: boolean;
		},
	) =>
		requestJson<User>(
			`/v1/admin/users/${userId}`,
			{ method: "PATCH", body: JSON.stringify(payload) },
			true,
		),

	listDrivers: () => requestJson<AdminDriver[]>("/v1/admin/drivers", {}, true),

	getDriver: (userId: string) =>
		requestJson<AdminDriverDetail>(`/v1/admin/drivers/${userId}`, {}, true),

	/** `note` is shown to the driver when an application is sent back or an account is suspended. */
	updateDriverStatus: (
		userId: string,
		status: "pending" | "approved" | "suspended",
		note?: string,
	) =>
		requestJson<void>(
			`/v1/admin/drivers/${userId}`,
			{
				method: "PATCH",
				body: JSON.stringify({ status, note: note?.trim() || null }),
			},
			true,
		),

	listRides: () => requestJson<AdminRide[]>("/v1/admin/rides", {}, true),

	/** Place search for the dispatch form (the same Google lookups the rider app uses). */
	searchPlaces: (input: string, sessionToken: string, near?: LatLng) =>
		requestJson<{ suggestions: PlaceSuggestion[] }>(
			"/v1/geo/autocomplete",
			{
				method: "POST",
				body: JSON.stringify({
					input,
					session_token: sessionToken,
					near: near ?? null,
				}),
			},
			true,
		),
	placeDetails: (placeId: string, sessionToken: string) =>
		requestJson<PlaceDetails>(
			`/v1/geo/places/${encodeURIComponent(placeId)}?session_token=${encodeURIComponent(sessionToken)}`,
			{},
			true,
		),
	/** Locks prices for five minutes; the dispatch is booked at these prices. */
	quote: (pickup: LatLng, dropoff: LatLng, stops: LatLng[] = []) =>
		requestJson<RideQuote>(
			"/v1/rides/quote",
			{ method: "POST", body: JSON.stringify({ pickup, dropoff, stops }) },
			true,
		),
	/** Approved drivers whose app is online now, nearest to the pickup first. */
	dispatchDrivers: (near?: LatLng, productId?: string) => {
		const q = new URLSearchParams();
		if (near) {
			q.set("lat", String(near.lat));
			q.set("lng", String(near.lng));
		}
		if (productId) q.set("product_id", productId);
		const qs = q.toString();
		return requestJson<DispatchDriver[]>(
			`/v1/admin/dispatch/drivers${qs ? `?${qs}` : ""}`,
			{},
			true,
		);
	},
	/** Books a phone caller's ride (paid in cash to the driver) and sends it out. */
	dispatchRide: (body: DispatchRequest) =>
		requestJson<{ ride_id: string; status: string }>(
			"/v1/admin/dispatch",
			{ method: "POST", body: JSON.stringify(body) },
			true,
		),
	cancelDispatch: (rideId: string, reason: string) =>
		requestJson<{ ride_id: string; status: string }>(
			`/v1/admin/dispatch/${rideId}/cancel`,
			{ method: "POST", body: JSON.stringify({ reason }) },
			true,
		),

	listMedia: () => requestJson<AdminMediaItem[]>("/v1/admin/media", {}, true),

	payments: () => requestJson<AdminPayments>("/v1/admin/payments", {}, true),
	runPayouts: () =>
		requestJson<{ attempted: number; succeeded: number }>(
			"/v1/admin/payments/payouts/run",
			{ method: "POST" },
			true,
		),
	retryPayment: (rideId: string) =>
		requestJson<{ ok: boolean }>(
			`/v1/admin/payments/${rideId}/retry`,
			{ method: "POST" },
			true,
		),
	/** Money back to the rider's card; `amountCents` null refunds everything still refundable. */
	refund: (
		rideId: string,
		amountCents: number | null,
		note: string,
		fromDriver: boolean,
	) =>
		requestJson<RefundOutcome>(
			`/v1/admin/payments/${rideId}/refund`,
			{
				method: "POST",
				body: JSON.stringify({
					amount_cents: amountCents ?? undefined,
					note,
					from_driver: fromDriver,
				}),
			},
			true,
		),
	/** Lowers a finished card trip's fare; what the rider paid above it goes back to their card. */
	correctFare: (rideId: string, fareCents: number, note: string) =>
		requestJson<RefundOutcome>(
			`/v1/admin/rides/${rideId}/fare`,
			{ method: "POST", body: JSON.stringify({ fare_cents: fareCents, note }) },
			true,
		),
	/** What each driver owes Nova from cash trips, and the latest settlements. */
	cash: () => requestJson<AdminCash>("/v1/admin/cash", {}, true),
	/** Records cash a driver paid Nova, or lets it go. */
	settleCash: (
		driverId: string,
		kind: "paid" | "waived",
		amountCents: number,
		currency: string,
		note: string,
	) =>
		requestJson<{ currency: string; balance_cents: number }>(
			`/v1/admin/cash/${driverId}/settle`,
			{
				method: "POST",
				body: JSON.stringify({
					kind,
					amount_cents: amountCents,
					currency,
					note,
				}),
			},
			true,
		),
	/** Sends a phone booking that hasn't started back to the nearest-driver search. */
	reassignRide: (rideId: string, reason: string) =>
		requestJson<{ ride_id: string; status: string }>(
			`/v1/admin/rides/${rideId}/reassign`,
			{ method: "POST", body: JSON.stringify({ reason }) },
			true,
		),
	listSos: (all = false) =>
		requestJson<AdminSos[]>(
			`/v1/admin/sos${all ? "?status=all" : ""}`,
			{},
			true,
		),
	closeSos: (id: string, note: string) =>
		requestJson<void>(
			`/v1/admin/sos/${id}/close`,
			{ method: "POST", body: JSON.stringify({ note }) },
			true,
		),
	listBroadcasts: () =>
		requestJson<AdminBroadcast[]>("/v1/admin/broadcasts", {}, true),
	sendBroadcast: (
		audience: "online" | "approved",
		title: string,
		body: string,
	) =>
		requestJson<AdminBroadcast>(
			"/v1/admin/broadcast",
			{ method: "POST", body: JSON.stringify({ audience, title, body }) },
			true,
		),
	listSupportTickets: () =>
		requestJson<AdminSupportTicket[]>("/v1/admin/support", {}, true),
	getSupportMessages: (id: string) =>
		requestJson<AdminSupportMessage[]>(`/v1/admin/support/${id}`, {}, true),
	replySupportTicket: (id: string, body: string) =>
		requestJson<AdminSupportMessage>(
			`/v1/admin/support/${id}/reply`,
			{ method: "POST", body: JSON.stringify({ body }) },
			true,
		),
	updateSupportStatus: (id: string, status: "open" | "resolved" | "closed") =>
		requestJson<void>(
			`/v1/admin/support/${id}`,
			{ method: "PATCH", body: JSON.stringify({ status }) },
			true,
		),
	listLostItems: () =>
		requestJson<AdminLostItem[]>("/v1/admin/lost-items", {}, true),
	listPromos: () =>
		requestJson<AdminPromo[]>("/v1/admin/promos", {}, true),
	createPromo: (body: {
		code: string;
		title: string;
		description: string;
		discount_cents: number;
		currency: string;
		max_uses: number | null;
		expires_at: string | null;
	}) =>
		requestJson<AdminPromo>(
			"/v1/admin/promos",
			{ method: "POST", body: JSON.stringify(body) },
			true,
		),
	updatePromo: (
		id: string,
		body: {
			active?: boolean;
			title?: string;
			description?: string;
			max_uses?: number | null;
			expires_at?: string | null;
		},
	) =>
		requestJson<AdminPromo>(
			`/v1/admin/promos/${id}`,
			{ method: "PATCH", body: JSON.stringify(body) },
			true,
		),

	listQueues: () =>
		requestJson<AdminQueueZone[]>("/v1/admin/queues", {}, true),
	createQueue: (body: {
		name: string;
		center_lat: number;
		center_lng: number;
		radius_meters: number;
	}) =>
		requestJson<AdminQueueZone>(
			"/v1/admin/queues",
			{ method: "POST", body: JSON.stringify(body) },
			true,
		),
	deleteQueue: (id: string) =>
		requestJson<void>(`/v1/admin/queues/${id}`, { method: "DELETE" }, true),

	reviewMedia: (
		id: string,
		status: "verified" | "rejected",
		rejection_reason?: string,
	) =>
		requestJson<void>(
			`/v1/admin/media/${id}`,
			{
				method: "PATCH",
				body: JSON.stringify({
					status,
					rejection_reason: rejection_reason || null,
				}),
			},
			true,
		),

	deleteMedia: (id: string) =>
		requestJson<void>(`/v1/admin/media/${id}`, { method: "DELETE" }, true),

	uploadToS3: async (
		file: File,
		category: AdminMediaItem["category"] = "admin_asset",
	) => {
		const presign = await requestJson<PresignUploadRes>(
			"/v1/media/presign-upload",
			{
				method: "POST",
				body: JSON.stringify({
					category,
					content_type: file.type || "image/png",
					file_name: file.name,
				}),
			},
			true,
		);
		const putRes = await fetch(presign.upload_url, {
			method: "PUT",
			headers: { "Content-Type": file.type || "image/png" },
			body: file,
		});
		if (!putRes.ok) {
			throw new ApiError(`s3_upload_${putRes.status}`);
		}
		return requestJson(
			`/v1/media/${presign.media_id}/confirm`,
			{ method: "POST" },
			true,
		);
	},

	getMapsConfig: () =>
		requestJson<{ api_key: string }>("/v1/admin/maps-config", {}, true),

	// ---- Set prices: Country -> State -> City -> H3 zone ----
	pricingCountries: (q?: string) =>
		requestJson<PricingCountry[]>(
			`/v1/admin/pricing/countries${q ? `?q=${encodeURIComponent(q)}` : ""}`,
			{},
			true,
		),
	pricingStates: (iso: string, q?: string) =>
		requestJson<PricingState[]>(
			`/v1/admin/pricing/countries/${encodeURIComponent(iso)}/states${q ? `?q=${encodeURIComponent(q)}` : ""}`,
			{},
			true,
		),
	pricingCities: (stateId: string, q?: string) =>
		requestJson<PricingCity[]>(
			`/v1/admin/pricing/states/${encodeURIComponent(stateId)}/cities${q ? `?q=${encodeURIComponent(q)}` : ""}`,
			{},
			true,
		),
	pricingZones: (cityId: number) =>
		requestJson<PricingZone[]>(
			`/v1/admin/pricing/cities/${cityId}/zones`,
			{},
			true,
		),
	pricingPlace: (level: Exclude<PricingLevel, "zone">, id: string) =>
		requestJson<PricingPlace>(
			`/v1/admin/pricing/place?level=${level}&id=${encodeURIComponent(id)}`,
			{},
			true,
		),
	pricingRule: (scope: PricingScope) =>
		requestJson<PricingRule>(
			`/v1/admin/pricing/rule?${scopeQuery(scope)}`,
			{},
			true,
		),
	savePricingRule: (
		body: PricingScope & {
			zones?: string[];
			rules: PricingRules;
			rates: PricingCard[];
			reason: string;
		},
	) =>
		requestJson<PricingRule>(
			"/v1/admin/pricing/rule",
			{ method: "PUT", body: JSON.stringify(body) },
			true,
		),
	resetPricingRule: (
		body: PricingScope & { zones?: string[]; reason: string },
	) =>
		requestJson<PricingRule>(
			"/v1/admin/pricing/rule/reset",
			{ method: "POST", body: JSON.stringify(body) },
			true,
		),
};

function scopeQuery(s: PricingScope) {
	const q = new URLSearchParams({ country: s.country });
	if (s.state) q.set("state", s.state);
	if (s.city != null) q.set("city", String(s.city));
	if (s.zone) q.set("zone", s.zone);
	return q.toString();
}

export type PricingLevel = "country" | "state" | "city" | "zone";

export interface GeoBounds {
	west: number;
	south: number;
	east: number;
	north: number;
}

interface PricingCounts {
	has_rule: boolean;
	rules_below: number;
}
export interface PricingCountry extends PricingCounts {
	iso: string;
	name: string;
	currency: string | null;
	population: number;
}
export interface PricingState extends PricingCounts {
	id: string;
	name: string;
	population: number;
	city_count: number;
}
export interface PricingCity extends PricingCounts {
	id: number;
	name: string;
	population: number;
	lat: number;
	lng: number;
}
export interface PricingZone {
	h3_index: string;
	center_lat: number;
	center_lng: number;
	boundary: [number, number][];
	has_rule: boolean;
}
export interface PricingPlace {
	level: PricingLevel;
	id: string;
	name: string;
	google_place_id: string | null;
	center_lat: number;
	center_lng: number;
	bounds: GeoBounds | null;
}
export interface PricingScope {
	country: string;
	state?: string;
	city?: number;
	zone?: string;
}
export interface PricingRules {
	max_surge: number;
	service_fee_bps: number;
	cancel_fee_max_bps: number;
	fare_rounding_minor: number;
	timezone: string;
	reprice_over_pct: number;
	dropoff_radius_m: number;
	arrive_radius_m: number;
	destination_uses_per_day: number;
}
export interface PricingCard {
	product_id: string;
	product_name: string;
	base_cents: number;
	per_km_cents: number;
	per_min_cents: number;
	minimum_cents: number;
	booking_fee_cents: number;
	wait_per_min_cents: number;
	wait_grace_secs: number;
	cancel_fee_cents: number;
	cancel_grace_secs: number;
	no_show_wait_secs: number;
	long_pickup_after_secs: number;
	active: boolean;
}
export interface PricingRule {
	level: PricingLevel;
	currency: string;
	own: boolean;
	source: { level: PricingLevel | "none"; name: string };
	rules: PricingRules;
	rates: PricingCard[];
	updated_at: string | null;
}

export interface AdminSupportTicket {
	id: string;
	user_id: string;
	user_name: string;
	user_contact: string;
	ride_id: string | null;
	category: string;
	subject: string;
	status: "open" | "resolved" | "closed";
	message_count: number;
	last_message: string | null;
	updated_at: string;
}

export interface AdminSupportMessage {
	id: string;
	sender_role: "user" | "support";
	body: string;
	media_id: string | null;
	created_at: string;
}

export interface AdminLostItem {
	id: string;
	ride_id: string;
	reporter_name: string;
	driver_name: string | null;
	item_kind: string;
	description: string;
	status: string;
	created_at: string;
}

export interface AdminPromo {
	id: string;
	code: string;
	title: string;
	description: string;
	discount_cents: number;
	currency: string;
	max_uses: number | null;
	uses_count: number;
	rides_used: number;
	active: boolean;
	expires_at: string | null;
	created_at: string;
}

export interface AdminQueueDriver {
	driver_id: string;
	name: string;
	vehicle: string | null;
	plate: string | null;
	position: number;
	entered_at: string;
}

export interface AdminQueueZone {
	id: string;
	name: string;
	center_lat: number;
	center_lng: number;
	radius_meters: number;
	active: boolean;
	drivers: AdminQueueDriver[];
}
