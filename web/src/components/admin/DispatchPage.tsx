import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Accessibility, MapPin, RefreshCw } from 'lucide-react'
import {
  type AdminRide,
  type DispatchDriver,
  type LatLng,
  type PlaceDetails,
  type PlaceSuggestion,
  type RideQuote,
  ApiError,
  novaAdminApi,
} from '@/lib/api'
import { formatError } from '@/lib/errors'
import { ago, count, km, minutes, money } from '@/lib/format'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { Button, EmptyState, Field, ICON, PageHeader, Panel, Plate, Segmented, StatusTag, Tag, TextArea, TextInput, isLiveTrip, notify } from './ui'

/** Quotes are locked for five minutes on the server; take a fresh one a little before that. */
// Re-price this long before the server's price lock runs out, so a send never lands on a dead quote.
const QUOTE_MARGIN_MS = 30 * 1000

type When = 'now' | 'later'
type Pick = 'nearest' | 'choose'

const newToken = () => crypto.randomUUID().replace(/-/g, '')

/** Now as a datetime-local value, so the picker starts at the present and not in the past. */
const localNow = () => {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
}

/**
 * Manual dispatch: someone phones the office, the admin books the ride here and sends it to a
 * driver. The caller pays the driver in cash, so nothing is charged here.
 */
export function DispatchPage({ rides, onOpenTrip, onChanged }: { rides: AdminRide[]; onOpenTrip: (id: string) => void; onChanged: () => Promise<void> }) {
  const [name, setName] = useState('')
  const [phone, setPhone] = useState('')
  const [pickup, setPickup] = useState<PlaceDetails | null>(null)
  const [dropoff, setDropoff] = useState<PlaceDetails | null>(null)
  const [when, setWhen] = useState<When>('now')
  const [later, setLater] = useState('')
  const [note, setNote] = useState('')
  const [wheelchair, setWheelchair] = useState(false)
  const [pick, setPick] = useState<Pick>('nearest')
  const [driverId, setDriverId] = useState<string | null>(null)
  const [fallback, setFallback] = useState(true)
  const [formKey, setFormKey] = useState(0)

  const [quote, setQuote] = useState<RideQuote | null>(null)
  const [quoteExpiresAt, setQuoteExpiresAt] = useState(0)
  const [quoteError, setQuoteError] = useState<string | null>(null)
  const [quoting, setQuoting] = useState(false)
  const [productId, setProductId] = useState<string | null>(null)

  const [drivers, setDrivers] = useState<DispatchDriver[]>([])
  const [driversError, setDriversError] = useState<string | null>(null)

  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // Only the newest quote request may land: an older one is for a route that has since changed.
  const quoteSeq = useRef(0)
  const takeQuote = useCallback(async (from: PlaceDetails, to: PlaceDetails) => {
    const mine = ++quoteSeq.current
    // The old price is for the old route, so it can't be sent while the new one loads.
    setQuote(null)
    setQuoting(true)
    setQuoteError(null)
    try {
      const q = await novaAdminApi.quote({ lat: from.lat, lng: from.lng }, { lat: to.lat, lng: to.lng })
      if (mine !== quoteSeq.current) return null
      setQuote(q)
      setQuoteExpiresAt(Date.now() + q.expires_in * 1000)
      setProductId((current) => (current && q.options.some((o) => o.product_id === current) ? current : (q.options[0]?.product_id ?? null)))
      return q
    } catch (err) {
      if (mine === quoteSeq.current) setQuoteError(formatError(err))
      return null
    } finally {
      if (mine === quoteSeq.current) setQuoting(false)
    }
  }, [])

  useEffect(() => {
    if (pickup && dropoff) void takeQuote(pickup, dropoff)
    else {
      quoteSeq.current++
      setQuote(null)
      setQuoting(false)
    }
  }, [pickup, dropoff, takeQuote])

  const driversSeq = useRef(0)
  const loadDrivers = useCallback(async () => {
    const seq = ++driversSeq.current
    try {
      const next = await novaAdminApi.dispatchDrivers(pickup ? { lat: pickup.lat, lng: pickup.lng } : undefined, productId ?? undefined)
      if (seq !== driversSeq.current) return
      setDrivers(next)
      setDriversError(null)
    } catch (err) {
      if (seq !== driversSeq.current) return
      setDriversError(formatError(err))
    }
  }, [pickup, productId])

  useEffect(() => {
    void loadDrivers()
    const poll = window.setInterval(() => document.visibilityState === 'visible' && void loadDrivers(), 15_000)
    return () => window.clearInterval(poll)
  }, [loadDrivers])

  const chosen = drivers.find((d) => d.id === driverId) ?? null
  const option = quote?.options.find((o) => o.product_id === productId) ?? null
  const laterIso = when === 'later' && later ? new Date(later).toISOString() : null
  const missing = [
    !name.trim() && 'the caller’s name',
    !phone.trim() && 'their number',
    !pickup && 'a pickup',
    !dropoff && 'a drop-off',
    !option && !quoting && 'a ride type',
    when === 'later' && (!later ? 'a pickup time' : new Date(later).getTime() < Date.now() - 60_000 && 'a pickup time that hasn’t passed'),
    pick === 'choose' && !driverId && 'a driver',
  ].filter(Boolean) as string[]

  const reset = () => {
    setName('')
    setPhone('')
    setPickup(null)
    setDropoff(null)
    setWhen('now')
    setLater('')
    setNote('')
    setWheelchair(false)
    setPick('nearest')
    setDriverId(null)
    setFallback(true)
    // A price still loading belongs to the old form.
    quoteSeq.current++
    setQuote(null)
    setQuoting(false)
    setQuoteError(null)
    setError(null)
    setFormKey((k) => k + 1)
  }

  const send = async () => {
    if (!pickup || !dropoff || !productId || quoting || missing.length > 0) return
    setSending(true)
    setError(null)
    try {
      // The price is locked for a few minutes; a call that ran long gets a fresh one at today's prices.
      let q = quote
      if (!q || Date.now() > quoteExpiresAt - QUOTE_MARGIN_MS) {
        q = await takeQuote(pickup, dropoff)
        if (!q) return
        if (!q.options.some((o) => o.product_id === productId)) {
          setError('That ride type isn’t available now. Choose another ride type and send again.')
          return
        }
      }
      const res = await novaAdminApi.dispatchRide({
        quote_id: q.quote_id,
        product_id: productId,
        pickup_name: pickup.name,
        pickup_address: pickup.address,
        dropoff_name: dropoff.name,
        dropoff_address: dropoff.address,
        passenger_name: name.trim(),
        passenger_phone: phone.trim(),
        scheduled_at: laterIso,
        note: note.trim() || null,
        driver_id: pick === 'choose' ? driverId : null,
        fallback: pick === 'choose' ? fallback : true,
        wheelchair,
      })
      const to = pick === 'choose' && chosen ? `Sent to ${chosen.name}.` : res.status === 'scheduled' ? 'It goes out 10 minutes before pickup.' : 'Finding the nearest driver.'
      notify.done(`Booked for ${name.trim()}`, to)
      reset()
      onOpenTrip(res.ride_id)
      await onChanged()
    } catch (err) {
      setError(formatError(err))
      // The server let the price go: show a fresh one so the admin can check it and send again.
      if (err instanceof ApiError && err.code === 'quote_expired') void takeQuote(pickup, dropoff)
    } finally {
      setSending(false)
    }
  }

  const phoneBookings = useMemo(() => rides.filter((r) => r.dispatched).slice(0, 12), [rides])
  const liveCount = phoneBookings.filter((r) => isLiveTrip(r.status)).length

  return (
    <div className="space-y-6">
      <PageHeader title="Dispatch" meta="Book a ride for someone who phoned in and send it to a driver. They pay the driver in cash." />
      <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_380px]">
        <Panel title="New phone booking" bodyClassName="p-6 pt-0">
          <form
            key={formKey}
            className="space-y-8"
            onSubmit={(e) => {
              e.preventDefault()
              void send()
            }}
          >
            <Section title="Caller">
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Name" htmlFor="dispatch-name" hint="The driver sees this name.">
                  <TextInput id="dispatch-name" autoComplete="off" maxLength={80} value={name} onChange={(e) => setName(e.target.value)} placeholder="Aroha" />
                </Field>
                <Field label="Phone" htmlFor="dispatch-phone" hint="The driver can call this number until the trip ends.">
                  <TextInput id="dispatch-phone" type="tel" autoComplete="off" value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="021 123 4567" />
                </Field>
              </div>
            </Section>

            <Section title="Trip">
              <div className="grid gap-4 sm:grid-cols-2">
                <PlaceField id="dispatch-pickup" label="Pickup" value={pickup} onChange={setPickup} />
                <PlaceField id="dispatch-dropoff" label="Drop-off" value={dropoff} onChange={setDropoff} near={pickup ?? undefined} />
              </div>
              <div className="flex flex-wrap items-end gap-4">
                <div className="space-y-1.5">
                  <p className="text-[13px] font-medium text-fg">Pickup time</p>
                  <Segmented
                    label="Pickup time"
                    value={when}
                    onValueChange={setWhen}
                    options={[
                      { value: 'now', label: 'Now' },
                      { value: 'later', label: 'Later' },
                    ]}
                  />
                </div>
                {when === 'later' && (
                  <Field label="Date and time" htmlFor="dispatch-later">
                    <TextInput id="dispatch-later" type="datetime-local" min={localNow()} value={later} onChange={(e) => setLater(e.target.value)} className="w-56" />
                  </Field>
                )}
              </div>
              <FareChoice quote={quote} quoting={quoting} error={quoteError} productId={productId} onChange={setProductId} onRefresh={() => pickup && dropoff && void takeQuote(pickup, dropoff)} />
              <div className="flex items-center justify-between gap-4 rounded-lg border border-line px-3 py-2.5">
                <Label htmlFor="dispatch-wheelchair" className="flex items-center gap-2 font-normal">
                  <Accessibility className={ICON} aria-hidden="true" /> Needs a wheelchair-accessible car
                </Label>
                <Switch id="dispatch-wheelchair" checked={wheelchair} onCheckedChange={setWheelchair} />
              </div>
              <Field label="Note for the driver" htmlFor="dispatch-note" hint="Optional. For example a gate code, or where to wait.">
                <TextArea id="dispatch-note" rows={2} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
              </Field>
            </Section>

            <Section title="Driver">
              <Segmented
                label="Who gets the job"
                value={pick}
                onValueChange={setPick}
                options={[
                  { value: 'nearest', label: 'Nearest driver' },
                  { value: 'choose', label: 'Choose a driver' },
                ]}
              />
              {pick === 'nearest' ? (
                <p className="text-sm text-fg-2">
                  Nova offers it to the nearest free driver, the same way as an app booking.{' '}
                  {count(drivers.filter((d) => d.can_take && !d.on_trip).length)} free {drivers.filter((d) => d.can_take && !d.on_trip).length === 1 ? 'driver is' : 'drivers are'}{' '}
                  online now.
                </p>
              ) : (
                <>
                  <DriverList drivers={drivers} error={driversError} value={driverId} onChange={setDriverId} wheelchair={wheelchair} />
                  <div className="flex items-center justify-between gap-4 rounded-lg border border-line px-3 py-2.5">
                    <Label htmlFor="dispatch-fallback" className="font-normal">
                      If they don’t accept, send it to the nearest driver
                      <span className="mt-0.5 block text-xs text-fg-3">
                        {fallback ? 'They have 45 seconds to accept.' : 'Off: the booking ends after 45 seconds and you can call the caller back.'}
                      </span>
                    </Label>
                    <Switch id="dispatch-fallback" checked={fallback} onCheckedChange={setFallback} />
                  </div>
                </>
              )}
            </Section>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-5">
              <p className="text-sm text-fg-2">
                {missing.length > 0
                  ? `Add ${missing.join(', ')}.`
                  : option && quote
                    ? `${option.name} for ${money(option.fare_cents, quote.currency)}, paid in cash${when === 'later' ? ' at pickup' : ''}.`
                    : ''}
              </p>
              <div className="flex gap-2">
                <Button type="button" variant="ghost" onClick={reset} disabled={sending}>
                  Clear
                </Button>
                <Button type="submit" variant="primary" disabled={sending || quoting || missing.length > 0}>
                  {sending ? 'Sending…' : when === 'later' ? 'Book ride' : pick === 'choose' && chosen ? `Send to ${chosen.name.split(' ')[0]}` : 'Send to nearest driver'}
                </Button>
              </div>
            </div>
            {error && (
              <p role="alert" className="text-sm text-bad">
                {error}
              </p>
            )}
          </form>
        </Panel>

        <Panel title="Phone bookings" meta={liveCount > 0 ? `${count(liveCount)} live now` : 'Latest first'} bodyClassName="p-0">
          {phoneBookings.length === 0 ? (
            <EmptyState title="No phone bookings yet" body="Rides you book here show up in this list and on the Trips page." />
          ) : (
            <ul className="divide-y divide-line border-t border-line">
              {phoneBookings.map((r) => (
                <li key={r.id}>
                  <button type="button" onClick={() => onOpenTrip(r.id)} className="flex w-full cursor-pointer items-start justify-between gap-3 px-6 py-3 text-left transition-colors hover:bg-sunken">
                    <span className="min-w-0">
                      <span className="block truncate text-sm font-medium text-fg">{r.rider_name}</span>
                      <span className="block truncate text-xs text-fg-3">
                        {r.pickup_name} → {r.dropoff_name}
                      </span>
                      <span className="block text-xs text-fg-3">
                        {r.driver_name ?? 'No driver yet'} · {ago(r.created_at)}
                      </span>
                    </span>
                    <StatusTag status={r.status} />
                  </button>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>
    </div>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <fieldset className="space-y-4">
      <legend className="mb-3 text-sm font-medium text-fg">{title}</legend>
      {children}
    </fieldset>
  )
}

/** Google place search with a short list of matches. One session token per search, as Google bills it. */
function PlaceField({ id, label, value, onChange, near }: { id: string; label: string; value: PlaceDetails | null; onChange: (p: PlaceDetails | null) => void; near?: LatLng }) {
  const [text, setText] = useState(value?.name ?? '')
  const [results, setResults] = useState<PlaceSuggestion[]>([])
  const [error, setError] = useState<string | null>(null)
  const token = useRef(newToken())
  const seq = useRef(0)
  // Only the latest pick may fill the field: typing or picking again makes older details stale.
  const pickSeq = useRef(0)

  useEffect(() => {
    const input = text.trim()
    if (value && input === value.name) return setResults([])
    if (input.length < 2) return setResults([])
    const mine = ++seq.current
    const timer = window.setTimeout(async () => {
      try {
        const res = await novaAdminApi.searchPlaces(input, token.current, near)
        if (mine === seq.current) {
          setResults(res.suggestions)
          setError(null)
        }
      } catch (err) {
        if (mine === seq.current) setError(formatError(err))
      }
    }, 250)
    return () => window.clearTimeout(timer)
  }, [text, value, near])

  const choose = async (s: PlaceSuggestion) => {
    const mine = ++pickSeq.current
    setResults([])
    setText(s.primary_text)
    try {
      const place = await novaAdminApi.placeDetails(s.place_id, token.current)
      if (mine !== pickSeq.current) return
      token.current = newToken()
      setText(place.name)
      onChange(place)
    } catch (err) {
      if (mine === pickSeq.current) setError(formatError(err))
    }
  }

  return (
    <div className="relative">
      <Field label={label} htmlFor={id} hint={value ? value.address : 'Type a street, a place or a business.'}>
        <TextInput
          id={id}
          autoComplete="off"
          value={text}
          aria-autocomplete="list"
          aria-controls={`${id}-results`}
          onChange={(e) => {
            pickSeq.current++
            setText(e.target.value)
            if (value) onChange(null)
          }}
        />
      </Field>
      {results.length > 0 && (
        <ul id={`${id}-results`} className="absolute inset-x-0 top-[62px] z-20 overflow-hidden rounded-xl border border-line bg-surface shadow-[0_12px_32px_rgb(0_0_0/0.14)]">
          {results.slice(0, 6).map((s) => (
            <li key={s.place_id}>
              <button type="button" onClick={() => void choose(s)} className="flex w-full cursor-pointer items-start gap-2 px-3 py-2 text-left hover:bg-sunken focus-visible:bg-sunken focus-visible:outline-none">
                <MapPin className={`${ICON} mt-0.5 text-fg-3`} aria-hidden="true" />
                <span className="min-w-0">
                  <span className="block truncate text-sm text-fg">{s.primary_text}</span>
                  <span className="block truncate text-xs text-fg-3">{s.secondary_text}</span>
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {error && (
        <p role="alert" className="mt-1 text-xs text-bad">
          {error}
        </p>
      )}
    </div>
  )
}

function FareChoice({
  quote,
  quoting,
  error,
  productId,
  onChange,
  onRefresh,
}: {
  quote: RideQuote | null
  quoting: boolean
  error: string | null
  productId: string | null
  onChange: (id: string) => void
  onRefresh: () => void
}) {
  if (error)
    return (
      <div className="flex flex-wrap items-center gap-3">
        <p role="alert" className="text-sm text-bad">
          {error}
        </p>
        <Button type="button" variant="secondary" size="sm" onClick={onRefresh} disabled={quoting}>
          <RefreshCw className={ICON} aria-hidden="true" /> Try again
        </Button>
      </div>
    )
  if (!quote) return <p className="text-sm text-fg-3">{quoting ? 'Getting prices…' : 'Prices show once you choose a pickup and a drop-off.'}</p>
  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between gap-3">
        <p className="text-[13px] font-medium text-fg">Ride type</p>
        <p className="flex items-center gap-2 text-xs text-fg-3">
          {km(quote.distance_meters)} · {minutes(quote.duration_seconds)}
          {quote.surge_multiplier > 1 && ` · ${quote.surge_multiplier.toFixed(1)}× busy pricing`}
          <button type="button" onClick={onRefresh} className="inline-flex cursor-pointer items-center gap-1 text-fg-2 hover:text-fg" disabled={quoting}>
            <RefreshCw className="size-3" aria-hidden="true" /> {quoting ? 'Updating' : 'Update'}
          </button>
        </p>
      </div>
      <div role="radiogroup" aria-label="Ride type" className="grid gap-2 sm:grid-cols-2">
        {quote.options.map((o) => {
          const on = o.product_id === productId
          return (
            <label
              key={o.product_id}
              className={`flex cursor-pointer items-center justify-between gap-3 rounded-lg border px-3 py-2.5 transition-colors has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-fg/30 ${on ? 'border-fg bg-sunken' : 'border-line hover:border-fg-3'}`}
            >
              <input type="radio" name="dispatch-product" className="sr-only" checked={on} onChange={() => onChange(o.product_id)} />
              <span>
                <span className="block text-sm font-medium text-fg">{o.name}</span>
                <span className="block text-xs text-fg-3">{o.seats} seats</span>
              </span>
              <span className="font-mono text-sm text-fg tabular-nums">{money(o.fare_cents, quote.currency)}</span>
            </label>
          )
        })}
      </div>
    </div>
  )
}

function DriverList({
  drivers,
  error,
  value,
  onChange,
  wheelchair,
}: {
  drivers: DispatchDriver[]
  error: string | null
  value: string | null
  onChange: (id: string) => void
  wheelchair: boolean
}) {
  if (error)
    return (
      <p role="alert" className="text-sm text-bad">
        {error}
      </p>
    )
  if (drivers.length === 0) return <EmptyState title="No drivers online" body="Drivers show here while their app is online. Choose Nearest driver to keep looking automatically." />
  return (
    <div role="radiogroup" aria-label="Driver" className="max-h-80 divide-y divide-line overflow-y-auto rounded-lg border border-line">
      {drivers.map((d) => {
        const unfit = !d.can_take || (wheelchair && !d.wheelchair_accessible)
        const on = d.id === value
        return (
          <label
            key={d.id}
            className={`flex w-full items-center justify-between gap-3 px-3 py-2.5 transition-colors has-[:focus-visible]:bg-sunken ${unfit ? 'cursor-not-allowed opacity-50' : 'cursor-pointer'} ${on ? 'bg-sunken' : 'hover:bg-sunken'}`}
          >
            <input type="radio" name="dispatch-driver" className="sr-only" checked={on} disabled={unfit} onChange={() => onChange(d.id)} />
            <span className="min-w-0">
              <span className="flex items-center gap-2 text-sm font-medium text-fg">
                <span aria-hidden="true" className={`size-3 shrink-0 rounded-full border ${on ? 'border-[4px] border-fg' : 'border-line-strong'}`} />
                {d.name}
              </span>
              <span className="mt-0.5 flex flex-wrap items-center gap-2 pl-5 text-xs text-fg-3">
                {d.plate && <Plate plate={d.plate} />}
                {d.vehicle ?? 'No active car'}
              </span>
            </span>
            <span className="flex shrink-0 flex-col items-end gap-1">
              <span className="font-mono text-xs text-fg-2 tabular-nums">{d.distance_meters != null ? `${km(d.distance_meters)} away` : ''}</span>
              {d.on_trip ? (
                <Tag tone="warn">On a trip</Tag>
              ) : d.deciding ? (
                <Tag tone="warn">Deciding an offer</Tag>
              ) : unfit ? (
                <Tag>{!d.can_take ? 'Doesn’t take this ride type' : 'Not wheelchair accessible'}</Tag>
              ) : (
                <Tag tone="good">Free</Tag>
              )}
            </span>
          </label>
        )
      })}
    </div>
  )
}
