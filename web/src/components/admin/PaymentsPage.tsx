import { useCallback, useEffect, useState } from 'react'
import { novaAdminApi as api, type AdminDriverOwed, type AdminPayments, type AdminTripMoney } from '../../lib/api'
import { formatError } from '../../lib/errors'
import { ago, dateTime, money } from '../../lib/format'
import { Button, DataTable, PageHeader, Panel, Tag, notify, type Column, type Tone } from './ui'

const RIDER: Record<AdminTripMoney['rider_state'], [string, Tone]> = {
  paid: ['Paid', 'good'],
  held: ['Held on card', 'live'],
  owed: ['Card declined, owes', 'bad'],
  failed: ['Not charged', 'bad'],
  released: ['Released', 'neutral'],
  none: ['Nothing to charge', 'neutral'],
}

const DRIVER: Record<AdminTripMoney['driver_state'], [string, Tone]> = {
  sent: ['Sent', 'good'],
  waiting_setup: ['Waiting for payout setup', 'warn'],
  waiting_payment: ['Sending', 'live'],
  nothing_due: ['Nothing due', 'neutral'],
}

/** One figure: label, amount, and what it means. */
function Figure({ label, value, note, tone }: { label: string; value: string; note: string; tone?: Tone }) {
  const ink = tone === 'bad' ? 'text-bad' : tone === 'warn' ? 'text-warn' : 'text-fg'
  return (
    <div className="min-w-0 space-y-1">
      <p className="text-sm text-fg-2">{label}</p>
      <p className={`text-2xl font-medium tabular-nums ${ink}`}>{value}</p>
      <p className="text-[13px] text-fg-3">{note}</p>
    </div>
  )
}

export function PaymentsPage({ onOpenTrip }: { onOpenTrip: (id: string) => void }) {
  const [data, setData] = useState<AdminPayments | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loadedAt, setLoadedAt] = useState<string | null>(null)
  const [retrying, setRetrying] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      setData(await api.payments())
      setError(null)
      setLoadedAt(new Date().toISOString())
    } catch (e) {
      setError(formatError(e))
    }
  }, [])

  useEffect(() => {
    void load()
    const t = window.setInterval(() => void load(), 30_000)
    return () => window.clearInterval(t)
  }, [load])

  const retry = async (rideId: string) => {
    setRetrying(rideId)
    try {
      await api.retryPayment(rideId)
      notify.done('Payment settled again')
      await load()
    } catch (e) {
      notify.failed('Retry failed', formatError(e))
    } finally {
      setRetrying(null)
    }
  }

  const tripColumns: Column<AdminTripMoney>[] = [
    { id: 'when', header: 'Ended', cell: (r) => (r.ended_at ? dateTime(r.ended_at) : '—'), hideable: false },
    { id: 'rider', header: 'Rider', cell: (r) => r.rider_name || '—' },
    { id: 'driver', header: 'Driver', cell: (r) => r.driver_name ?? '—' },
    { id: 'to', header: 'To', cell: (r) => <span className="block max-w-[220px] truncate">{r.dropoff_name}</span>, defaultHidden: true },
    { id: 'fare', header: 'Fare', align: 'right', cell: (r) => <span className="tabular-nums">{money(r.fare_cents, r.currency)}</span> },
    { id: 'charged', header: 'Charged', align: 'right', cell: (r) => <span className="tabular-nums">{money(r.charged_cents, r.currency)}</span> },
    {
      id: 'refunded',
      header: 'Refunded',
      align: 'right',
      cell: (r) => <span className="tabular-nums">{r.refunded_cents > 0 ? money(r.refunded_cents, r.currency) : '—'}</span>,
    },
    {
      id: 'rider_state',
      header: 'Rider payment',
      cell: (r) => {
        const [label, tone] = RIDER[r.rider_state]
        return <Tag tone={tone}>{label}</Tag>
      },
    },
    { id: 'share', header: 'Driver share', align: 'right', cell: (r) => <span className="tabular-nums">{money(r.driver_share_cents + r.tip_cents, r.currency)}</span> },
    {
      id: 'driver_state',
      header: 'Driver payout',
      cell: (r) => {
        const [label, tone] = DRIVER[r.driver_state]
        return <Tag tone={tone}>{label}</Tag>
      },
    },
    {
      id: 'action',
      header: '',
      hideable: false,
      align: 'right',
      cell: (r) =>
        r.rider_state === 'held' || r.rider_state === 'failed' || r.driver_state === 'waiting_payment' ? (
          <Button
            size="sm"
            disabled={retrying === r.ride_id}
            onClick={(e) => {
              e.stopPropagation()
              void retry(r.ride_id)
            }}
          >
            {retrying === r.ride_id ? 'Retrying…' : 'Retry'}
          </Button>
        ) : null,
    },
  ]

  const driverColumns: Column<AdminDriverOwed>[] = [
    { id: 'name', header: 'Driver', cell: (d) => d.name, hideable: false },
    {
      id: 'setup',
      header: 'Payout setup',
      cell: (d) =>
        d.payouts_enabled ? <Tag tone="good">Ready</Tag> : d.setup_started ? <Tag tone="warn">Started, not finished</Tag> : <Tag tone="bad">Not started</Tag>,
    },
    { id: 'waiting', header: 'Waiting', align: 'right', cell: (d) => <span className="tabular-nums">{money(d.waiting_cents, d.currency)}</span> },
    { id: 'sent', header: 'Sent', align: 'right', cell: (d) => <span className="tabular-nums">{money(d.sent_cents, d.currency)}</span> },
  ]

  return (
    <>
      <PageHeader
        title="Payments"
        meta={`Card trips in the last 30 days${loadedAt ? ` · Updated ${ago(loadedAt)}` : ''}`}
        actions={<Button size="sm" onClick={() => void load()}>Refresh</Button>}
      />

      {error && (
        <div role="alert" className="rounded-xl border border-bad/30 bg-bad/8 px-4 py-3 text-sm text-fg">
          {error}
        </div>
      )}
      {data && !data.stripe_enabled && (
        <div role="alert" className="rounded-xl border border-warn/30 bg-warn/8 px-4 py-3 text-sm text-fg">
          Stripe isn't configured on the server, so no card can be charged. Set STRIPE_SECRET_KEY.
        </div>
      )}

      {(data?.totals.length ? data.totals : [null]).map((t, i) => {
        const cur = t?.currency ?? 'NZD'
        const m = (c: number | undefined) => money(c ?? 0, cur)
        return (
          <Panel key={t?.currency ?? i} title={t ? `Money in ${t.currency}` : 'Money'} meta={t ? `${t.trips} completed card trips` : 'No card trips yet'}>
            <div className="grid gap-6 sm:grid-cols-2 xl:grid-cols-4">
              <Figure
                label="Charged to riders"
                value={m(t?.charged_cents)}
                note={`Plus ${m(t?.tips_cents)} in tips${t && t.refunded_cents > 0 ? `, ${m(t.refunded_cents)} refunded` : ''}`}
              />
              <Figure label="Nova's service fees" value={m(t?.service_fee_cents)} note="Kept from completed trips" />
              <Figure label="Sent to drivers" value={m(t?.sent_to_drivers_cents)} note="Fare shares and tips, transferred on Stripe" />
              <Figure
                label="Riders owe"
                value={m(t?.owed_by_riders_cents)}
                note="Cards declined after the trip. They can't book until they pay"
                tone={t && t.owed_by_riders_cents > 0 ? 'bad' : undefined}
              />
            </div>
            <div className="mt-6 grid gap-6 border-t border-line pt-6 sm:grid-cols-2 xl:grid-cols-4">
              <Figure
                label="Drivers waiting: no payout setup"
                value={m(t?.waiting_setup_cents)}
                note="Sent automatically once they finish Stripe setup in the app"
                tone={t && t.waiting_setup_cents > 0 ? 'warn' : undefined}
              />
              <Figure label="Drivers waiting: being sent" value={m(t?.waiting_payment_cents)} note="Retried every 5 minutes until Stripe accepts" />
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
        )
      })}

      <DataTable
        id="payments-trips"
        label="Card trips"
        columns={tripColumns}
        rows={data?.trips ?? []}
        rowKey={(r) => r.ride_id}
        onRowClick={(r) => onOpenTrip(r.ride_id)}
        rowLabel={(r) => `Trip to ${r.dropoff_name}`}
        empty={{ title: 'No card trips yet', body: 'Each card trip shows here with what the rider paid and what the driver was sent.' }}
      />

      <DataTable
        id="payments-drivers"
        label="Driver payouts"
        columns={driverColumns}
        rows={data?.drivers ?? []}
        rowKey={(d) => `${d.driver_id}-${d.currency}`}
        empty={{ title: 'No driver earnings yet', body: 'Drivers appear here once they finish a card trip.' }}
      />
    </>
  )
}
