import { useCallback, useEffect, useState } from "react";
import { MapPin, Plus, RefreshCw, Trash2, Users } from "lucide-react";
import {
	type AdminQueueZone,
	novaAdminApi,
} from "../../lib/api";
import { formatError } from "../../lib/errors";
import { ago } from "../../lib/format";
import { Button, Field, PageHeader, TextInput, toast } from "./ui";

export function QueuesPage() {
	const [zones, setZones] = useState<AdminQueueZone[]>([]);
	const [loading, setLoading] = useState(true);
	const [error, setError] = useState<string | null>(null);
	const [creating, setCreating] = useState(false);
	const [busy, setBusy] = useState(false);
	const [name, setName] = useState("");
	const [lat, setLat] = useState("");
	const [lng, setLng] = useState("");
	const [radius, setRadius] = useState("400");

	const load = useCallback(async () => {
		setLoading(true);
		try {
			const data = await novaAdminApi.listQueues();
			setZones(data);
			setError(null);
		} catch (err) {
			setError(formatError(err));
		} finally {
			setLoading(false);
		}
	}, []);

	useEffect(() => {
		void load();
		const timer = window.setInterval(() => {
			if (document.visibilityState === "visible") void load();
		}, 15_000);
		return () => window.clearInterval(timer);
	}, [load]);

	async function handleCreate(e: React.FormEvent) {
		e.preventDefault();
		const center_lat = Number.parseFloat(lat);
		const center_lng = Number.parseFloat(lng);
		const radius_meters = Number.parseInt(radius, 10);
		if (!name.trim() || !Number.isFinite(center_lat) || !Number.isFinite(center_lng) || !Number.isFinite(radius_meters)) {
			toast("Enter a valid zone name, coordinates, and radius", "bad");
			return;
		}
		setBusy(true);
		try {
			await novaAdminApi.createQueue({
				name: name.trim(),
				center_lat,
				center_lng,
				radius_meters: Math.max(50, Math.min(5000, radius_meters)),
			});
			toast(`Queue zone "${name.trim()}" created`, "good");
			setName("");
			setLat("");
			setLng("");
			setRadius("400");
			setCreating(false);
			await load();
		} catch (err) {
			toast(formatError(err), "bad");
		} finally {
			setBusy(false);
		}
	}

	async function handleDelete(zone: AdminQueueZone) {
		if (!window.confirm(`Remove queue zone "${zone.name}"? Drivers currently waiting in it will return to normal dispatch.`)) {
			return;
		}
		try {
			await novaAdminApi.deleteQueue(zone.id);
			toast(`Removed "${zone.name}"`, "info");
			await load();
		} catch (err) {
			toast(formatError(err), "bad");
		}
	}

	const totalWaiting = zones.reduce((acc, z) => acc + z.drivers.length, 0);

	return (
		<div className="space-y-6">
			<PageHeader
				title="Airport & Rank Queues"
				meta={`${zones.length} active zone${zones.length === 1 ? "" : "s"} · ${totalWaiting} driver${totalWaiting === 1 ? "" : "s"} waiting FIFO`}
				actions={
					<div className="flex items-center gap-2">
						<Button variant="ghost" size="sm" onClick={() => void load()} disabled={loading}>
							<RefreshCw className={`size-4 ${loading ? "animate-spin" : ""}`} />
							Refresh
						</Button>
						<Button variant="primary" size="sm" onClick={() => setCreating((v) => !v)}>
							<Plus className="size-4" />
							New queue zone
						</Button>
					</div>
				}
			/>

			{error && (
				<div role="alert" className="flex items-center justify-between gap-4 rounded-xl border border-bad/30 bg-bad/8 px-4 py-3 text-sm text-fg">
					<span>{error}</span>
					<Button size="sm" onClick={() => void load()}>Try again</Button>
				</div>
			)}

			{creating && (
				<form onSubmit={handleCreate} className="rounded-2xl border border-line bg-surface p-5 space-y-4">
					<div className="flex items-center justify-between">
						<h2 className="text-base font-medium text-fg">Create FIFO queue zone</h2>
						<Button type="button" variant="ghost" size="sm" onClick={() => setCreating(false)}>Cancel</Button>
					</div>
					<div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
						<Field label="Zone name" htmlFor="q-name">
							<TextInput id="q-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="Invercargill Airport Rank" required />
						</Field>
						<Field label="Center latitude" htmlFor="q-lat">
							<TextInput id="q-lat" value={lat} onChange={(e) => setLat(e.target.value)} placeholder="-46.4124" required />
						</Field>
						<Field label="Center longitude" htmlFor="q-lng">
							<TextInput id="q-lng" value={lng} onChange={(e) => setLng(e.target.value)} placeholder="168.3129" required />
						</Field>
						<Field label="Radius (meters)" htmlFor="q-rad" hint="50–5000 m">
							<TextInput id="q-rad" type="number" min={50} max={5000} value={radius} onChange={(e) => setRadius(e.target.value)} required />
						</Field>
					</div>
					<div className="flex justify-end">
						<Button type="submit" variant="primary" disabled={busy}>
							{busy ? "Creating…" : "Create queue zone"}
						</Button>
					</div>
				</form>
			)}

			{loading && zones.length === 0 ? (
				<div className="rounded-2xl border border-line bg-surface p-10 text-center text-sm text-fg-3">
					Loading queue zones…
				</div>
			) : zones.length === 0 ? (
				<div className="rounded-2xl border border-line bg-surface p-10 text-center space-y-2">
					<MapPin className="mx-auto size-8 text-fg-3" />
					<p className="text-sm font-medium text-fg">No airport or taxi-rank queues configured</p>
					<p className="text-xs text-fg-3">Create a geofenced zone to dispatch waiting drivers first-in, first-out for pickups inside that zone.</p>
				</div>
			) : (
				<div className="grid gap-4 lg:grid-cols-2">
					{zones.map((z) => (
						<div key={z.id} className="rounded-2xl border border-line bg-surface p-5 space-y-4">
							<div className="flex items-start justify-between gap-3">
								<div>
									<div className="flex items-center gap-2">
										<MapPin className="size-4 text-fg-2" />
										<h3 className="text-base font-medium text-fg">{z.name}</h3>
									</div>
									<p className="mt-1 text-xs text-fg-3 font-mono">
										{z.center_lat.toFixed(5)}, {z.center_lng.toFixed(5)} · {z.radius_meters} m radius
									</p>
								</div>
								<div className="flex items-center gap-2">
									<span className="inline-flex items-center gap-1 rounded-full bg-sunken px-2.5 py-1 text-xs font-medium text-fg">
										<Users className="size-3.5" />
										{z.drivers.length} waiting
									</span>
									<Button variant="ghost" size="sm" onClick={() => void handleDelete(z)} aria-label={`Delete ${z.name}`}>
										<Trash2 className="size-4 text-bad" />
									</Button>
								</div>
							</div>

							{z.drivers.length === 0 ? (
								<p className="rounded-xl bg-sunken/60 px-3.5 py-3 text-xs text-fg-3">
									No drivers waiting in this geofence right now.
								</p>
							) : (
								<ol className="divide-y divide-line rounded-xl border border-line bg-canvas/40">
									{z.drivers.map((d) => (
										<li key={d.driver_id} className="flex items-center justify-between gap-3 px-3.5 py-2.5 text-sm">
											<div className="flex items-center gap-3 min-w-0">
												<span className="inline-flex size-6 shrink-0 items-center justify-center rounded-full bg-volt text-xs font-semibold text-on-volt">
													{d.position}
												</span>
												<div className="min-w-0">
													<p className="truncate font-medium text-fg">{d.name}</p>
													<p className="truncate text-xs text-fg-3">
														{d.vehicle ?? "Vehicle"}
														{d.plate ? ` · ${d.plate}` : ""}
													</p>
												</div>
											</div>
											<span className="shrink-0 text-xs text-fg-3">
												Joined {ago(d.entered_at)}
											</span>
										</li>
									))}
								</ol>
							)}
						</div>
					))}
				</div>
			)}
		</div>
	);
}
