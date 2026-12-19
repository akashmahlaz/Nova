import { useEffect, useMemo, useState } from 'react'
import { CornerLeftUp, Undo2 } from 'lucide-react'
import type { PricingCard, PricingRule, PricingRules } from '@/lib/api'
import { formatError } from '@/lib/errors'
import { money } from '@/lib/format'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Separator } from '@/components/ui/separator'
import { Switch } from '@/components/ui/switch'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { Textarea } from '@/components/ui/textarea'

type MoneyKey = 'base_cents' | 'per_km_cents' | 'per_min_cents' | 'minimum_cents' | 'booking_fee_cents' | 'wait_per_min_cents' | 'cancel_fee_cents'
type TimeKey = 'wait_grace_secs' | 'cancel_grace_secs' | 'no_show_wait_secs' | 'long_pickup_after_secs'

const MONEY: [MoneyKey, string][] = [
  ['base_cents', 'Base fare'],
  ['per_km_cents', 'Per km'],
  ['per_min_cents', 'Per minute'],
  ['minimum_cents', 'Minimum fare'],
  ['booking_fee_cents', 'Booking fee'],
  ['wait_per_min_cents', 'Wait, per minute'],
  ['cancel_fee_cents', 'Cancellation fee'],
]
const TIMES: [TimeKey, string, string][] = [
  ['wait_grace_secs', 'Free wait', 'After the driver arrives'],
  ['cancel_grace_secs', 'Free cancellation', 'After a driver accepts'],
  ['no_show_wait_secs', 'No-show wait', 'Before the driver may leave'],
  ['long_pickup_after_secs', 'Long pickup after', 'Nova pays the driver beyond this'],
]

type CardDraft = { product_id: string; product_name: string; active: boolean } & Record<MoneyKey | TimeKey, string>
type RulesNumberKey = 'max_surge' | 'service_fee' | 'cancel_cap' | 'rounding' | 'reprice_over_pct' | 'dropoff_radius_m' | 'arrive_radius_m' | 'destination_uses_per_day'
type RulesDraft = Record<RulesNumberKey, string> & { timezone: string }

const RULES_NUMBERS: RulesNumberKey[] = ['max_surge', 'service_fee', 'cancel_cap', 'rounding', 'reprice_over_pct', 'dropoff_radius_m', 'arrive_radius_m', 'destination_uses_per_day']

const major = (minor: number) => (minor / 100).toFixed(2)
const minor = (v: string) => Math.round(Number(v) * 100)
const mins = (secs: number) => String(Math.round((secs / 60) * 10) / 10)
const secs = (v: string) => Math.round(Number(v) * 60)
const isNum = (v: string) => v.trim() !== '' && Number.isFinite(Number(v)) && Number(v) >= 0

function toDraft(c: PricingCard): CardDraft {
  const d = { product_id: c.product_id, product_name: c.product_name, active: c.active } as CardDraft
  for (const [k] of MONEY) d[k] = major(c[k])
  for (const [k] of TIMES) d[k] = mins(c[k])
  return d
}
function toCard(d: CardDraft): PricingCard {
  const c = { product_id: d.product_id, product_name: d.product_name, active: d.active } as PricingCard
  for (const [k] of MONEY) c[k] = minor(d[k])
  for (const [k] of TIMES) c[k] = secs(d[k])
  return c
}
const rulesDraft = (r: PricingRules): RulesDraft => ({
  max_surge: String(r.max_surge),
  service_fee: String(r.service_fee_bps / 100),
  cancel_cap: String(r.cancel_fee_max_bps / 100),
  rounding: major(r.fare_rounding_minor),
  timezone: r.timezone,
  reprice_over_pct: String(r.reprice_over_pct),
  dropoff_radius_m: String(r.dropoff_radius_m),
  arrive_radius_m: String(r.arrive_radius_m),
  destination_uses_per_day: String(r.destination_uses_per_day),
})
const toRules = (d: RulesDraft): PricingRules => ({
  max_surge: Number(d.max_surge),
  service_fee_bps: Math.round(Number(d.service_fee) * 100),
  cancel_fee_max_bps: Math.round(Number(d.cancel_cap) * 100),
  fare_rounding_minor: Math.max(1, minor(d.rounding)),
  timezone: d.timezone.trim(),
  reprice_over_pct: Math.round(Number(d.reprice_over_pct)),
  dropoff_radius_m: Math.round(Number(d.dropoff_radius_m)),
  arrive_radius_m: Math.round(Number(d.arrive_radius_m)),
  destination_uses_per_day: Math.round(Number(d.destination_uses_per_day)),
})

/** A 10 km, 20 minute trip before surge, so a change reads as a price riders will see. */
function exampleFare(c: PricingCard) {
  return Math.max(c.minimum_cents, c.base_cents + c.per_km_cents * 10 + c.per_min_cents * 20 + c.booking_fee_cents)
}

const LEVEL_WORD = { country: 'country', state: 'state', city: 'city', zone: 'zone' } as const

export function RateCardEditor({
  rule,
  target,
  parentName,
  zoneCount,
  onSave,
  onReset,
}: {
  rule: PricingRule
  /** "Punjab", "Amritsar", "3 zones in Amritsar". */
  target: string
  /** What it inherits from when reset, e.g. "Punjab". */
  parentName: string | null
  zoneCount: number
  onSave: (rules: PricingRules, rates: PricingCard[], reason: string) => Promise<void>
  onReset: (reason: string) => Promise<void>
}) {
  const [rules, setRules] = useState(() => rulesDraft(rule.rules))
  const [cards, setCards] = useState(() => rule.rates.map(toDraft))
  const [tab, setTab] = useState(rule.rates[0]?.product_id ?? '')
  const [confirm, setConfirm] = useState<'save' | 'reset' | null>(null)

  useEffect(() => {
    setRules(rulesDraft(rule.rules))
    setCards(rule.rates.map(toDraft))
    setTab((t) => (rule.rates.some((r) => r.product_id === t) ? t : (rule.rates[0]?.product_id ?? '')))
  }, [rule])

  const initial = useMemo(() => JSON.stringify([rulesDraft(rule.rules), rule.rates.map(toDraft)]), [rule])
  const dirty = JSON.stringify([rules, cards]) !== initial
  const valid =
    RULES_NUMBERS.every((k) => isNum(rules[k])) &&
    rules.timezone.trim() !== '' &&
    cards.every((c) => [...MONEY, ...TIMES].every(([k]) => isNum(c[k])))
  // Saving inherited prices unchanged still makes sense: it pins them to this level.
  const canSave = valid && (dirty || !rule.own)
  const word = zoneCount > 1 ? `${zoneCount} zones` : LEVEL_WORD[rule.level]

  const status = rule.own ? (
    <Badge variant="secondary" className="gap-1.5">
      <span className="size-1.5 rounded-full bg-[#3f7d4e]" aria-hidden />
      Own prices
    </Badge>
  ) : (
    <Badge variant="outline" className="gap-1 font-normal text-muted-foreground">
      <CornerLeftUp className="size-3" aria-hidden />
      {rule.source.level === 'none' ? 'No prices yet' : `Inherited from ${rule.source.name}`}
    </Badge>
  )

  return (
    <div className="flex h-full flex-col">
      <div className="space-y-2 px-5 pt-5 pb-4">
        <div className="flex items-center justify-between gap-3">
          <h2 className="truncate text-base font-medium">{target}</h2>
          {status}
        </div>
        <p className="text-sm text-muted-foreground">
          {rule.own
            ? `Riders picked up in this ${word} pay these prices. Places inside it without their own prices use them too.`
            : `This ${word} uses the prices above it. Change any value and save to give it its own.`}
        </p>
      </div>
      <Separator />

      <div className="min-h-0 flex-1 space-y-6 overflow-y-auto px-5 py-5">
        <section aria-labelledby="market-rules" className="space-y-3">
          <h3 id="market-rules" className="text-sm font-medium">
            Market rules
          </h3>
          <div className="grid grid-cols-2 gap-3">
            <NumField id="r-surge" label="Surge cap" suffix="×" value={rules.max_surge} onChange={(v) => setRules({ ...rules, max_surge: v })} hint="Highest busy-time multiplier" />
            <NumField id="r-fee" label="Service fee" suffix="%" value={rules.service_fee} onChange={(v) => setRules({ ...rules, service_fee: v })} hint="Nova’s share" />
            <NumField id="r-cancel" label="Cancellation cap" suffix="%" value={rules.cancel_cap} onChange={(v) => setRules({ ...rules, cancel_cap: v })} hint="Of the fare" />
            <NumField id="r-round" label="Round fares to" suffix={rule.currency} value={rules.rounding} onChange={(v) => setRules({ ...rules, rounding: v })} />
            <NumField id="r-reprice" label="Reprice when over" suffix="%" value={rules.reprice_over_pct} onChange={(v) => setRules({ ...rules, reprice_over_pct: v })} hint="Trip longer than route by" />
            <NumField id="r-dest" label="Destination uses" suffix="per day" value={rules.destination_uses_per_day} onChange={(v) => setRules({ ...rules, destination_uses_per_day: v })} hint="Driver destination filters" />
            <NumField id="r-dropoff" label="Drop-off radius" suffix="m" value={rules.dropoff_radius_m} onChange={(v) => setRules({ ...rules, dropoff_radius_m: v })} hint="Ending farther reprices on actuals" />
            <NumField id="r-arrive" label="Arrived radius" suffix="m" value={rules.arrive_radius_m} onChange={(v) => setRules({ ...rules, arrive_radius_m: v })} hint="How close counts as arrived" />
            <div className="col-span-2 space-y-1.5">
              <Label htmlFor="r-timezone" className="text-xs font-normal text-muted-foreground">
                Time zone
              </Label>
              <Input
                id="r-timezone"
                value={rules.timezone}
                aria-invalid={rules.timezone.trim() === ''}
                placeholder="Pacific/Auckland"
                onChange={(e) => setRules({ ...rules, timezone: e.target.value })}
              />
              <p className="text-xs text-muted-foreground">IANA time zone for scheduled rides and daily driver limits.</p>
            </div>
          </div>
        </section>

        <section aria-labelledby="ride-types" className="space-y-3">
          <h3 id="ride-types" className="text-sm font-medium">
            Ride types
          </h3>
          <Tabs value={tab} onValueChange={setTab}>
            <TabsList className="w-full">
              {cards.map((c) => (
                <TabsTrigger key={c.product_id} value={c.product_id} className={c.active ? '' : 'text-muted-foreground'}>
                  {c.product_name}
                </TabsTrigger>
              ))}
            </TabsList>
            {cards.map((c, i) => {
              const set = (patch: Partial<CardDraft>) => setCards(cards.map((x, j) => (j === i ? { ...x, ...patch } : x)))
              const ok = [...MONEY, ...TIMES].every(([k]) => isNum(c[k]))
              return (
                <TabsContent key={c.product_id} value={c.product_id} className="space-y-5 pt-3">
                  <div className="flex items-center justify-between rounded-lg border px-3 py-2.5">
                    <Label htmlFor={`on-${c.product_id}`} className="font-normal">
                      Offer {c.product_name} here
                    </Label>
                    <Switch id={`on-${c.product_id}`} checked={c.active} onCheckedChange={(v) => set({ active: v })} />
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    {MONEY.map(([k, label]) => (
                      <NumField key={k} id={`${c.product_id}-${k}`} label={label} suffix={rule.currency} value={c[k]} onChange={(v) => set({ [k]: v })} />
                    ))}
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    {TIMES.map(([k, label, hint]) => (
                      <NumField key={k} id={`${c.product_id}-${k}`} label={label} suffix="min" hint={hint} value={c[k]} onChange={(v) => set({ [k]: v })} />
                    ))}
                  </div>
                  <p className="rounded-lg bg-muted px-3 py-2.5 text-sm text-muted-foreground">
                    A 10 km, 20 minute trip costs{' '}
                    <span className="font-medium text-foreground tabular-nums">{ok ? money(exampleFare(toCard(c)), rule.currency) : '—'}</span> before surge
                  </p>
                </TabsContent>
              )
            })}
          </Tabs>
        </section>
      </div>

      <Separator />
      <div className="flex items-center gap-2 px-5 py-4">
        {rule.own && (
          <Button variant="ghost" size="sm" onClick={() => setConfirm('reset')}>
            <Undo2 aria-hidden />
            {parentName ? `Use ${parentName}’s prices` : `Pause ${target}`}
          </Button>
        )}
        <div className="ml-auto flex items-center gap-2">
          {dirty && (
            <Button variant="outline" size="sm" onClick={() => (setRules(rulesDraft(rule.rules)), setCards(rule.rates.map(toDraft)))}>
              Discard
            </Button>
          )}
          <Button size="sm" disabled={!canSave} onClick={() => setConfirm('save')}>
            {rule.own ? 'Save prices' : zoneCount > 1 ? `Set prices for these ${word}` : `Set prices for this ${word}`}
          </Button>
        </div>
      </div>

      <ReasonDialog
        open={confirm === 'save'}
        onOpenChange={(o) => !o && setConfirm(null)}
        title={`Set prices for ${target}?`}
        description="New quotes use these prices straight away. Trips already booked keep the price they were booked at."
        confirmLabel="Save prices"
        onConfirm={(reason) => onSave(toRules(rules), cards.map(toCard), reason)}
      />
      <ReasonDialog
        open={confirm === 'reset'}
        onOpenChange={(o) => !o && setConfirm(null)}
        title={parentName ? `Use ${parentName}’s prices in ${target}?` : `Pause bookings in ${target}?`}
        description={
          parentName
            ? `${target} stops having its own prices and follows ${parentName}. If ${parentName} has no active prices, bookings in ${target} will pause.`
            : `${target} will stop taking new bookings until prices are set again. Trips already booked are unaffected.`
        }
        confirmLabel={parentName ? 'Use inherited prices' : 'Pause bookings'}
        onConfirm={onReset}
      />
    </div>
  )
}

function NumField({ id, label, suffix, hint, value, onChange }: { id: string; label: string; suffix: string; hint?: string; value: string; onChange: (v: string) => void }) {
  const bad = !isNum(value)
  return (
    <div className="space-y-1.5">
      <Label htmlFor={id} className="text-xs font-normal text-muted-foreground">
        {label}
      </Label>
      <div className="relative">
        <Input
          id={id}
          inputMode="decimal"
          value={value}
          aria-invalid={bad}
          aria-describedby={hint ? `${id}-hint` : undefined}
          onChange={(e) => onChange(e.target.value)}
          className="pr-12 tabular-nums"
        />
        <span className="pointer-events-none absolute inset-y-0 right-3 flex items-center text-xs text-muted-foreground">{suffix}</span>
      </div>
      {hint && (
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">
          {hint}
        </p>
      )}
    </div>
  )
}

function ReasonDialog({
  open,
  onOpenChange,
  title,
  description,
  confirmLabel,
  onConfirm,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  title: string
  description: string
  confirmLabel: string
  onConfirm: (reason: string) => Promise<void>
}) {
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    if (open) {
      setReason('')
      setError(null)
    }
  }, [open])
  return (
    <Dialog open={open} onOpenChange={(o) => !busy && onOpenChange(o)}>
      <DialogContent>
        <form
          className="space-y-4"
          onSubmit={async (e) => {
            e.preventDefault()
            if (!reason.trim()) return setError('Add a short reason. It goes in the activity log.')
            setBusy(true)
            setError(null)
            try {
              await onConfirm(reason.trim())
              onOpenChange(false)
            } catch (err) {
              setError(formatError(err))
            } finally {
              setBusy(false)
            }
          }}
        >
          <DialogHeader>
            <DialogTitle>{title}</DialogTitle>
            <DialogDescription>{description}</DialogDescription>
          </DialogHeader>
          <div className="space-y-1.5">
            <Label htmlFor="price-reason">Reason</Label>
            <Textarea id="price-reason" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Match the state-notified fare of 1 July" rows={3} autoFocus />
          </div>
          {error && (
            <p role="alert" className="text-sm text-destructive">
              {error}
            </p>
          )}
          <DialogFooter>
            <Button type="button" variant="outline" disabled={busy} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={busy}>
              {busy ? 'Saving…' : confirmLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
