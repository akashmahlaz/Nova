import { useCallback, useEffect, useState } from "react";
import {
	type AdminCash,
	type AdminCashDriver,
	type AdminCashSettlement,
	type AdminDriverOwed,
	type AdminPayments,
	type AdminTripMoney,
	novaAdminApi as api,
} from "../../lib/api";
import { formatError } from "../../lib/errors";
import { ago, dateTime, money } from "../../lib/format";
import {
	Button,
	type Column,
	DataTable,
	Field,
	Modal,
	notify,
	PageHeader,
	Panel,
	Segmented,
	Tag,
	TextArea,
	TextInput,
	type Tone,
} from "./ui";

const RIDER: Record<AdminTripMoney["rider_state"], [string, Tone]> = {
	paid: ["Paid", "good"],
	held: ["Held on card", "live"],
	owed: ["Card declined, owes", "bad"],
	failed: ["Not charged", "bad"],
	released: ["Released", "neutral"],
	none: ["Nothing to charge", "neutral"],
};

const DRIVER: Record<AdminTripMoney["driver_state"], [string, Tone]> = {
	sent: ["Sent", "good"],
	waiting_setup: ["Waiting for payout setup", "warn"],
	waiting_payment: ["Sending", "live"],
	nothing_due: ["Nothing due", "neutral"],
};

/** One figure: label, amount, and what it means. */
function Figure({
	label,
	value,
	note,
	tone,
}: {
	label: string;
	value: string;
	note: string;
	tone?: Tone;
}) {
	const ink =
		tone === "bad" ? "text-bad" : tone === "warn" ? "text-warn" : "text-fg";
	return (
		<div className="min-w-0 space-y-1">
			<p className="text-sm text-fg-2">{label}</p>
			<p className={`text-2xl font-medium tabular-nums ${ink}`}>{value}</p>
			<p className="text-[13px] text-fg-3">{note}</p>
		</div>
	);
}

const SETTLED: Record<AdminCashSettlement["kind"], [string, Tone]> = {
	payout: ["Off a card payout", "good"],
	paid: ["Paid to Nova", "good"],
	waived: ["Waived", "neutral"],
	clawback: ["Owed again after a refund", "warn"],
};

export function PaymentsPage({
	onOpenTrip,
}: {
	onOpenTrip: (id: string) => void;
}) {
	const [data, setData] = useState<AdminPayments | null>(null);
	const [error, setError] = useState<string | null>(null);
	const [loadedAt, setLoadedAt] = useState<string | null>(null);
	const [retrying, setRetrying] = useState<string | null>(null);
	const [runningPayouts, setRunningPayouts] = useState(false);
	const [cash, setCash] = useState<AdminCash | null>(null);
	const [settling, setSettling] = useState<AdminCashDriver | null>(null);

	const load = useCallback(async () => {
		try {
			const [payments, owed] = await Promise.all([api.payments(), api.cash()]);
			setData(payments);
			setCash(owed);
			setError(null);
			setLoadedAt(new Date().toISOString());
		} catch (e) {
			setError(formatError(e));
		}
	}, []);

	useEffect(() => {
		void load();
		const t = window.setInterval(
			() => document.visibilityState === "visible" && void load(),
			30_000,
		);
		return () => window.clearInterval(t);
	}, [load]);

	const retry = async (rideId: string) => {
		setRetrying(rideId);
		try {
			await api.retryPayment(rideId);
			notify.done("Payment settled again");
			await load();
		} catch (e) {
			notify.failed("Retry failed", formatError(e));
		} finally {
			setRetrying(null);
		}
	};

	const runPayoutsNow = async () => {
		setRunningPayouts(true);
		try {
			const res = await api.runPayouts();
			notify.done(
				res.attempted === 0
					? "No pending payouts right now"
					: `Settled ${res.succeeded} of ${res.attempted} pending payout${res.attempted === 1 ? "" : "s"}`,
			);
			await load();
		} catch (e) {
			notify.failed("Payout run failed", formatError(e));
		} finally {
			setRunningPayouts(false);
		}
	};

	const tripColumns: Column<AdminTripMoney>[] = [
		{
			id: "when",
			header: "Ended",
			cell: (r) => (r.ended_at ? dateTime(r.ended_at) : "—"),
			hideable: false,
		},
		{ id: "rider", header: "Rider", cell: (r) => r.rider_name || "—" },
		{ id: "driver", header: "Driver", cell: (r) => r.driver_name ?? "—" },
		{
			id: "to",
			header: "To",
			cell: (r) => (
				<span className="block max-w-[220px] truncate">{r.dropoff_name}</span>
			),
			defaultHidden: true,
		},
		{
			id: "fare",
			header: "Fare",
			align: "right",
			cell: (r) => (
				<span className="tabular-nums">{money(r.fare_cents, r.currency)}</span>
			),
		},
		{
			id: "charged",
			header: "Charged",
			align: "right",
			cell: (r) => (
				<span className="tabular-nums">
					{money(r.charged_cents, r.currency)}
				</span>
			),
		},
		{
			id: "refunded",
			header: "Refunded",
			align: "right",
			cell: (r) => (
				<span className="tabular-nums">
					{r.refunded_cents > 0 ? money(r.refunded_cents, r.currency) : "—"}
				</span>
			),
		},
		{
			id: "rider_state",
			header: "Rider payment",
			cell: (r) => {
				const [label, tone] = RIDER[r.rider_state];
				return <Tag tone={tone}>{label}</Tag>;
			},
		},
		{
			id: "share",
			header: "Driver share",
			align: "right",
			cell: (r) => (
				<span className="tabular-nums">
					{money(r.driver_share_cents + r.tip_cents, r.currency)}
				</span>
			),
		},
		{
			id: "driver_state",
			header: "Driver payout",
			cell: (r) => {
				const [label, tone] = DRIVER[r.driver_state];
				return <Tag tone={tone}>{label}</Tag>;
			},
		},
		{
			id: "action",
			header: "",
			hideable: false,
			align: "right",
			cell: (r) =>
				r.rider_state === "held" ||
				r.rider_state === "failed" ||
				r.driver_state === "waiting_payment" ? (
					<Button
						size="sm"
						disabled={retrying === r.ride_id}
						onClick={(e) => {
							e.stopPropagation();
							void retry(r.ride_id);
						}}
					>
						{retrying === r.ride_id ? "Retrying…" : "Retry"}
					</Button>
				) : null,
		},
	];

	const driverColumns: Column<AdminDriverOwed>[] = [
		{ id: "name", header: "Driver", cell: (d) => d.name, hideable: false },
		{
			id: "setup",
			header: "Payout setup",
			cell: (d) =>
				d.payouts_enabled ? (
					<Tag tone="good">Ready</Tag>
				) : d.setup_started ? (
					<Tag tone="warn">Started, not finished</Tag>
				) : (
					<Tag tone="bad">Not started</Tag>
				),
		},
		{
			id: "waiting",
			header: "Waiting",
			align: "right",
			cell: (d) => (
				<span className="tabular-nums">
					{money(d.waiting_cents, d.currency)}
				</span>
			),
		},
		{
			id: "sent",
			header: "Sent",
			align: "right",
			cell: (d) => (
				<span className="tabular-nums">{money(d.sent_cents, d.currency)}</span>
			),
		},
	];

	const cashColumns: Column<AdminCashDriver>[] = [
		{
			id: "name",
			header: "Driver",
			cell: (d) => d.name || "—",
			hideable: false,
		},
		{
			id: "trips",
			header: "Cash trips",
			align: "right",
			cell: (d) => <span className="tabular-nums">{d.trips}</span>,
		},
		{
			id: "owed",
			header: "Nova’s fees",
			align: "right",
			cell: (d) => (
				<span className="tabular-nums">{money(d.owed_cents, d.currency)}</span>
			),
			defaultHidden: true,
		},
		{
			id: "settled",
			header: "Settled",
			align: "right",
			cell: (d) => (
				<span className="tabular-nums">
					{money(d.settled_cents, d.currency)}
				</span>
			),
			defaultHidden: true,
		},
		{
			id: "balance",
			header: "Still owed",
			align: "right",
			cell: (d) => (
				<span className="tabular-nums">
					{money(d.balance_cents, d.currency)}
				</span>
			),
		},
		{
			id: "how",
			header: "How it settles",
			cell: (d) =>
				d.payouts_enabled ? (
					<Tag tone="good">Off card payouts</Tag>
				) : (
					<Tag tone="warn">No payout setup</Tag>
				),
		},
		{
			id: "action",
			header: "",
			hideable: false,
			align: "right",
			cell: (d) =>
				d.balance_cents > 0 ? (
					<Button
						size="sm"
						onClick={(e) => {
							e.stopPropagation();
							setSettling(d);
						}}
					>
						Settle
					</Button>
				) : null,
		},
	];

	const settledColumns: Column<AdminCashSettlement>[] = [
		{
			id: "when",
			header: "When",
			cell: (s) => dateTime(s.created_at),
			hideable: false,
		},
		{ id: "driver", header: "Driver", cell: (s) => s.driver_name || "—" },
		{
			id: "kind",
			header: "What",
			cell: (s) => {
				const [label, tone] = SETTLED[s.kind];
				return <Tag tone={tone}>{label}</Tag>;
			},
		},
		{
			id: "amount",
			header: "Amount",
			align: "right",
			cell: (s) => (
				<span className="tabular-nums">
					{money(s.amount_cents, s.currency)}
				</span>
			),
		},
		{ id: "by", header: "By", cell: (s) => s.admin_name ?? "—" },
		{
			id: "note",
			header: "Note",
			cell: (s) => (
				<span className="block max-w-[260px] truncate">{s.note ?? "—"}</span>
			),
		},
	];

	return (
		<>
			<SettleCashDialog
				driver={settling}
				onOpenChange={(o) => !o && setSettling(null)}
				onDone={() => void load()}
			/>
			<PageHeader
				title="Payments"
				meta={`Card trips in the last 30 days${loadedAt ? ` · Updated ${ago(loadedAt)}` : ""}`}
				actions={
					<div className="flex items-center gap-2">
						{data?.stripe_enabled && (
							<Button
								size="sm"
								variant="primary"
								disabled={runningPayouts}
								onClick={() => void runPayoutsNow()}
							>
								{runningPayouts ? "Sending payouts…" : "Send pending payouts"}
							</Button>
						)}
						<Button size="sm" onClick={() => void load()}>
							Refresh
						</Button>
					</div>
				}
			/>

			{error && (
				<div
					role="alert"
					className="rounded-xl border border-bad/30 bg-bad/8 px-4 py-3 text-sm text-fg"
				>
					{error}
				</div>
			)}
			{data && !data.stripe_enabled && (
				<div
					role="alert"
					className="rounded-xl border border-warn/30 bg-warn/8 px-4 py-3 text-sm text-fg"
				>
					Stripe isn't configured on the server, so no card can be charged. Set
					STRIPE_SECRET_KEY.
				</div>
			)}

			{(data?.totals.length ? data.totals : [null]).map((t, i) => {
				const cur = t?.currency;
				const m = (c: number | undefined) => money(c ?? 0, cur);
				return (
					<Panel
						key={t?.currency ?? i}
						title={t ? `Money in ${t.currency}` : "Money"}
						meta={t ? `${t.trips} completed card trips` : "No card trips yet"}
					>
						<div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-4">
							<Figure
								label="Charged to riders"
								value={m(t?.charged_cents)}
								note={`Plus ${m(t?.tips_cents)} in tips${t && t.refunded_cents > 0 ? `, ${m(t.refunded_cents)} refunded` : ""}`}
							/>
							<Figure
								label="Nova's service fees"
								value={m(t?.service_fee_cents)}
								note="Kept from completed trips"
							/>
							<Figure
								label="Sent to drivers"
								value={m(t?.sent_to_drivers_cents)}
								note="Fare shares and tips, transferred on Stripe"
							/>
							<Figure
								label="Riders owe"
								value={m(t?.owed_by_riders_cents)}
								note="Cards declined after the trip. They can't book until they pay"
								tone={t && t.owed_by_riders_cents > 0 ? "bad" : undefined}
							/>
						</div>
						<div className="mt-6 grid gap-6 border-t border-line pt-6 sm:grid-cols-2 xl:grid-cols-4">
							<Figure
								label="Drivers waiting: no payout setup"
								value={m(t?.waiting_setup_cents)}
								note="Sent automatically once they finish Stripe setup in the app"
								tone={t && t.waiting_setup_cents > 0 ? "warn" : undefined}
							/>
							<Figure
								label="Drivers waiting: being sent"
								value={m(t?.waiting_payment_cents)}
								note="Retried every 5 minutes until Stripe accepts"
							/>
							{data?.balance.map((b) => (
								<Figure
									key={b.currency}
									label={`Stripe balance (${b.currency})`}
									value={money(b.available_cents, b.currency)}
									note={`${money(b.pending_cents, b.currency)} on its way from card networks`}
								/>
							))}
						</div>
					</Panel>
				);
			})}

			<DataTable
				id="payments-trips"
				label="Card trips"
				columns={tripColumns}
				rows={data?.trips ?? []}
				rowKey={(r) => r.ride_id}
				onRowClick={(r) => onOpenTrip(r.ride_id)}
				rowLabel={(r) => `Trip to ${r.dropoff_name}`}
				empty={{
					title: "No card trips yet",
					body: "Each card trip shows here with what the rider paid and what the driver was sent.",
				}}
			/>

			<DataTable
				id="payments-cash"
				label="Cash owed to Nova"
				columns={cashColumns}
				rows={cash?.drivers ?? []}
				rowKey={(d) => `${d.driver_id}-${d.currency}`}
				rowLabel={(d) =>
					`${d.name}: ${money(d.balance_cents, d.currency)} owed`
				}
				empty={{
					title: "No cash owed",
					body: "On a cash trip the driver keeps the fare, so Nova’s fees are owed back. They come off the driver’s next card payout by itself.",
				}}
			/>

			<DataTable
				id="payments-cash-settled"
				label="Cash settled"
				columns={settledColumns}
				rows={cash?.recent ?? []}
				rowKey={(s) => s.id}
				onRowClick={(s) => s.ride_id && onOpenTrip(s.ride_id)}
				rowLabel={(s) => `${s.driver_name}: ${SETTLED[s.kind][0]}`}
				empty={{
					title: "Nothing settled yet",
					body: "Cash taken off payouts, paid to Nova or waived shows here.",
				}}
			/>

			<DataTable
				id="payments-drivers"
				label="Driver payouts"
				columns={driverColumns}
				rows={data?.drivers ?? []}
				rowKey={(d) => `${d.driver_id}-${d.currency}`}
				empty={{
					title: "No driver earnings yet",
					body: "Drivers appear here once they finish a card trip.",
				}}
			/>
		</>
	);
}

/** Records cash a driver paid Nova directly, or waives it, with a note for the activity log. */
function SettleCashDialog({
	driver,
	onOpenChange,
	onDone,
}: {
	driver: AdminCashDriver | null;
	onOpenChange: (o: boolean) => void;
	onDone: () => void;
}) {
	const [kind, setKind] = useState<"paid" | "waived">("paid");
	const [amount, setAmount] = useState("");
	const [note, setNote] = useState("");
	const [busy, setBusy] = useState(false);
	const [error, setError] = useState<string | null>(null);
	useEffect(() => {
		if (driver) {
			setKind("paid");
			setAmount((driver.balance_cents / 100).toFixed(2));
			setNote("");
			setError(null);
			setBusy(false);
		}
	}, [driver]);
	const value = Number.parseFloat(amount.replace("$", "").trim());
	const cents = Number.isFinite(value) ? Math.round(value * 100) : null;
	const ok =
		driver != null &&
		cents != null &&
		cents > 0 &&
		cents <= driver.balance_cents &&
		note.trim().length >= 3;
	return (
		<Modal
			open={driver != null}
			onOpenChange={(o) => !busy && onOpenChange(o)}
			title={kind === "waived" ? "Waive cash owed" : "Record cash paid"}
			description={
				driver
					? `${driver.name || "This driver"} owes ${money(driver.balance_cents, driver.currency)} for cash trips. ${
							kind === "waived"
								? "Nova lets this amount go, and it won’t come off their payouts."
								: "Use this when they’ve paid Nova directly, so it won’t come off their payouts too."
						}`
					: undefined
			}
			footer={
				<>
					<Button
						variant="ghost"
						disabled={busy}
						onClick={() => onOpenChange(false)}
					>
						Cancel
					</Button>
					<Button
						variant="primary"
						disabled={busy || !ok}
						onClick={async () => {
							if (!driver || cents == null) return;
							setBusy(true);
							setError(null);
							try {
								const out = await api.settleCash(
									driver.driver_id,
									kind,
									cents,
									driver.currency,
									note.trim(),
								);
								notify.done(
									kind === "waived" ? "Cash waived" : "Cash recorded",
									out.balance_cents > 0
										? `${driver.name} still owes ${money(out.balance_cents, out.currency)}.`
										: `${driver.name} is settled.`,
								);
								onOpenChange(false);
								onDone();
							} catch (e) {
								setError(formatError(e));
							} finally {
								setBusy(false);
							}
						}}
					>
						{busy ? "Saving…" : kind === "waived" ? "Waive" : "Record"}
					</Button>
				</>
			}
		>
			<Segmented
				label="What happened"
				value={kind}
				onValueChange={setKind}
				options={[
					{ value: "paid", label: "Driver paid Nova" },
					{ value: "waived", label: "Waive it" },
				]}
			/>
			<Field
				label={driver?.currency ? `Amount (${driver.currency})` : "Amount"}
				htmlFor="settle-amount"
			>
				<TextInput
					id="settle-amount"
					inputMode="decimal"
					placeholder="0.00"
					value={amount}
					onChange={(e) => setAmount(e.target.value)}
				/>
			</Field>
			<Field
				label="Note"
				htmlFor="settle-note"
				hint="Required. Saved in the activity log; the driver doesn’t see it."
			>
				<TextArea
					id="settle-note"
					rows={3}
					maxLength={500}
					value={note}
					placeholder="For example: paid at the office"
					onChange={(e) => setNote(e.target.value)}
				/>
			</Field>
			{error && (
				<p role="alert" className="text-sm text-bad">
					{error}
				</p>
			)}
		</Modal>
	);
}
