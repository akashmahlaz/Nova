import { useCallback, useEffect, useRef, useState } from "react";
import {
	type AdminBroadcast,
	type AdminSos,
	novaAdminApi as api,
} from "../../lib/api";
import { formatError } from "../../lib/errors";
import { ago, dateTime } from "../../lib/format";
import {
	Button,
	ConfirmAction,
	DataTable,
	Field,
	PageHeader,
	Panel,
	Segmented,
	Tag,
	TextArea,
	TextInput,
	notify,
	type Column,
} from "./ui";

/**
 * SOS alerts from riders and drivers (open first), and messages to drivers.
 * Open SOS alerts also reach Nova Desk phones as a push; this page is the desk-side record.
 */
export function SafetyPage({
	onOpenTrip,
	onChanged,
}: {
	onOpenTrip: (id: string) => void;
	onChanged?: () => void;
}) {
	const [sos, setSos] = useState<AdminSos[] | null>(null);
	const [broadcasts, setBroadcasts] = useState<AdminBroadcast[] | null>(null);
	const [error, setError] = useState<string | null>(null);
	const [closing, setClosing] = useState<AdminSos | null>(null);
	const [audience, setAudience] = useState<"online" | "approved">("online");
	const [title, setTitle] = useState("");
	const [body, setBody] = useState("");
	const [sending, setSending] = useState(false);
	const [confirmSend, setConfirmSend] = useState(false);

	const loadingRef = useRef(false);
	const load = useCallback(async () => {
		if (loadingRef.current) return;
		loadingRef.current = true;
		try {
			const [s, b] = await Promise.all([
				api.listSos(true),
				api.listBroadcasts(),
			]);
			setSos(s);
			setBroadcasts(b);
			setError(null);
		} catch (e) {
			setError(formatError(e));
		} finally {
			loadingRef.current = false;
		}
	}, []);

	useEffect(() => {
		void load();
		// An open SOS is urgent: check often while this page is open.
		const t = window.setInterval(
			() => document.visibilityState === "visible" && void load(),
			10_000,
		);
		return () => window.clearInterval(t);
	}, [load]);

	const open = (sos ?? []).filter((s) => s.status === "open");

	const sosColumns: Column<AdminSos>[] = [
		{
			id: "when",
			header: "Pressed",
			cell: (s) => `${ago(s.created_at)} · ${dateTime(s.created_at)}`,
			hideable: false,
		},
		{
			id: "who",
			header: "Who",
			cell: (s) => `${s.user_name || "Unknown"} (${s.role})`,
		},
		{
			id: "phone",
			header: "Phone",
			cell: (s) =>
				s.user_phone ? (
					<a
						className="underline"
						href={`tel:${s.user_phone}`}
						onClick={(e) => e.stopPropagation()}
					>
						{s.user_phone}
					</a>
				) : (
					"—"
				),
		},
		{
			id: "where",
			header: "Where",
			cell: (s) =>
				s.lat != null && s.lng != null ? (
					<a
						className="underline"
						target="_blank"
						rel="noreferrer"
						href={`https://www.google.com/maps/search/?api=1&query=${s.lat},${s.lng}`}
						onClick={(e) => e.stopPropagation()}
					>
						Open map
					</a>
				) : (
					"—"
				),
		},
		{
			id: "state",
			header: "Status",
			cell: (s) =>
				s.status === "open" ? (
					<Tag tone="bad">Open</Tag>
				) : (
					<Tag tone="neutral">
						Closed{s.resolved_by_name ? ` by ${s.resolved_by_name}` : ""}
					</Tag>
				),
		},
		{
			id: "note",
			header: "Note",
			cell: (s) => (
				<span className="block max-w-[260px] truncate">
					{s.resolution_note ?? ""}
				</span>
			),
			defaultHidden: true,
		},
		{
			id: "action",
			header: "",
			hideable: false,
			align: "right",
			cell: (s) =>
				s.status === "open" ? (
					<Button
						size="sm"
						onClick={(e) => {
							e.stopPropagation();
							setClosing(s);
						}}
					>
						Close
					</Button>
				) : null,
		},
	];

	const broadcastColumns: Column<AdminBroadcast>[] = [
		{
			id: "when",
			header: "Sent",
			cell: (b) => dateTime(b.created_at),
			hideable: false,
		},
		{
			id: "title",
			header: "Message",
			cell: (b) => (
				<span className="block max-w-[320px] truncate">{`${b.title}: ${b.body}`}</span>
			),
		},
		{
			id: "to",
			header: "To",
			cell: (b) =>
				`${b.recipients} ${b.audience === "online" ? "online" : "approved"} drivers`,
		},
		{ id: "by", header: "By", cell: (b) => b.admin_name },
	];

	return (
		<>
			<PageHeader
				title="Safety"
				meta={`${open.length} open SOS${open.length === 1 ? "" : " alerts"}`}
				actions={
					<Button size="sm" onClick={() => void load()}>
						Refresh
					</Button>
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
			{open.length > 0 && (
				<div
					role="alert"
					className="rounded-xl border border-bad/30 bg-bad/8 px-4 py-3 text-sm text-fg"
				>
					{open.length === 1
						? "Someone pressed SOS."
						: `${open.length} people pressed SOS.`}{" "}
					Call them first, then call local emergency services if they're in danger or don't answer.
				</div>
			)}

			<DataTable
				id="safety-sos"
				label="SOS alerts"
				columns={sosColumns}
				rows={sos ?? []}
				rowKey={(s) => s.id}
				onRowClick={(s) => s.ride_id && onOpenTrip(s.ride_id)}
				rowLabel={(s) => `SOS from ${s.user_name}`}
				empty={{
					title: "No SOS alerts",
					body: "When a rider or driver presses SOS it shows here and on Nova Desk phones.",
				}}
			/>

			<Panel
				title="Message drivers"
				meta="Goes to the driver app inbox and as a notification"
			>
				<div className="space-y-4">
					<Segmented
						label="Who gets it"
						value={audience}
						onValueChange={setAudience}
						options={[
							{ value: "online", label: "Drivers online now" },
							{ value: "approved", label: "Every approved driver" },
						]}
					/>
					<Field label="Title" htmlFor="broadcast-title">
						<TextInput
							id="broadcast-title"
							maxLength={80}
							value={title}
							placeholder="For example: Airport is busy"
							onChange={(e) => setTitle(e.target.value)}
						/>
					</Field>
					<Field label="Message" htmlFor="broadcast-body">
						<TextArea
							id="broadcast-body"
							rows={3}
							maxLength={400}
							value={body}
							onChange={(e) => setBody(e.target.value)}
						/>
					</Field>
					<Button
						variant="primary"
						disabled={sending || !title.trim() || !body.trim()}
						onClick={() => setConfirmSend(true)}
					>
						{sending ? "Sending…" : "Send"}
					</Button>
				</div>
			</Panel>

			<DataTable
				id="safety-broadcasts"
				label="Messages sent"
				columns={broadcastColumns}
				rows={broadcasts ?? []}
				rowKey={(b) => b.id}
				empty={{
					title: "No messages sent yet",
					body: "Messages to drivers show here with who sent them.",
				}}
			/>

			<ConfirmAction
				open={confirmSend}
				onOpenChange={setConfirmSend}
				title={
					audience === "online"
						? "Send to every driver online now?"
						: "Send to every approved driver?"
				}
				description={`“${title.trim()}” goes to their inbox and as a notification. It can’t be taken back.`}
				confirmLabel="Send"
				formatError={formatError}
				onConfirm={async () => {
					setSending(true);
					try {
						const b = await api.sendBroadcast(
							audience,
							title.trim(),
							body.trim(),
						);
						notify.done("Message sent", `${b.recipients} drivers`);
						setTitle("");
						setBody("");
						await load();
					} finally {
						setSending(false);
					}
				}}
			/>

			{closing && (
				<ConfirmAction
					open={closing !== null}
					onOpenChange={(o) => !o && setClosing(null)}
					title={`Close ${closing.user_name || "this"} SOS?`}
					description="Only close it once you've spoken to them or help is with them."
					confirmLabel="Close SOS"
					reason={{
						label: "What happened",
						placeholder: "For example: called them, they are safe",
						required: true,
					}}
					formatError={formatError}
					onConfirm={async (note) => {
						await api.closeSos(closing.id, note);
						notify.done("SOS closed");
						setClosing(null);
						await load();
						onChanged?.();
					}}
				/>
			)}
		</>
	);
}
