import { useCallback, useEffect, useState } from 'react'
import { Plus, Tag } from 'lucide-react'
import { Dialog, DialogBackdrop, DialogContent, DialogTitle } from '@ui-sdk/react/dialog'
import { novaAdminApi as api, type AdminPromo } from '../../lib/api'
import { formatError } from '../../lib/errors'
import { ago, money } from '../../lib/format'
import { Button, Field, PageHeader, TextInput, toast } from './ui'

export function PromosPage() {
  const [promos, setPromos] = useState<AdminPromo[]>([])
  const [loading, setLoading] = useState(true)
  const [busyId, setBusyId] = useState<string | null>(null)
  const [creating, setCreating] = useState(false)

  const refresh = useCallback(async () => {
    setLoading(true)
    try {
      setPromos(await api.listPromos())
    } catch (err) {
      toast(formatError(err), 'bad')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void refresh()
  }, [refresh])

  const toggleActive = async (p: AdminPromo) => {
    setBusyId(p.id)
    try {
      const updated = await api.updatePromo(p.id, { active: !p.active })
      setPromos((list) => list.map((x) => (x.id === p.id ? updated : x)))
      toast(updated.active ? `${updated.code} activated` : `${updated.code} paused`)
    } catch (err) {
      toast(formatError(err), 'bad')
    } finally {
      setBusyId(null)
    }
  }

  const activeCount = promos.filter((p) => p.active).length
  const totalClaimed = promos.reduce((acc, p) => acc + p.uses_count, 0)
  const totalApplied = promos.reduce((acc, p) => acc + p.rides_used, 0)

  return (
    <>
      <PageHeader
        title="Promos & offers"
        meta={`${activeCount} active · ${totalClaimed} claimed · ${totalApplied} applied to rides`}
        action={
          <Button variant="primary" size="sm" onClick={() => setCreating(true)}>
            <Plus className="size-4" />
            New promo
          </Button>
        }
      />

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <div className="rounded-xl border border-border bg-card p-4">
          <div className="text-xs text-muted-foreground">Active codes</div>
          <div className="mt-1 text-2xl font-semibold tabular-nums">{activeCount}</div>
        </div>
        <div className="rounded-xl border border-border bg-card p-4">
          <div className="text-xs text-muted-foreground">Total claims</div>
          <div className="mt-1 text-2xl font-semibold tabular-nums">{totalClaimed}</div>
        </div>
        <div className="rounded-xl border border-border bg-card p-4">
          <div className="text-xs text-muted-foreground">Rides discounted</div>
          <div className="mt-1 text-2xl font-semibold tabular-nums">{totalApplied}</div>
        </div>
      </div>

      <div className="overflow-x-auto rounded-xl border border-border bg-card">
        <table className="w-full text-left text-sm">
          <thead className="border-b border-border text-xs uppercase tracking-wider text-muted-foreground">
            <tr>
              <th className="px-4 py-3">Code</th>
              <th className="px-4 py-3">Offer</th>
              <th className="px-4 py-3">Discount</th>
              <th className="px-4 py-3">Claims / Rides</th>
              <th className="px-4 py-3">Expires</th>
              <th className="px-4 py-3">Status</th>
              <th className="px-4 py-3 text-right">Action</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {loading && promos.length === 0 ? (
              <tr>
                <td colSpan={7} className="px-4 py-8 text-center text-muted-foreground">
                  Loading promo codes…
                </td>
              </tr>
            ) : promos.length === 0 ? (
              <tr>
                <td colSpan={7} className="px-4 py-8 text-center text-muted-foreground">
                  No promo codes yet. Create one to offer riders automatic discounts at quote time.
                </td>
              </tr>
            ) : (
              promos.map((p) => (
                <tr key={p.id} className="hover:bg-muted/30">
                  <td className="px-4 py-3">
                    <span className="inline-flex items-center gap-1.5 rounded-md border border-border bg-muted/50 px-2 py-0.5 font-mono text-xs font-semibold">
                      <Tag className="size-3" />
                      {p.code}
                    </span>
                  </td>
                  <td className="px-4 py-3">
                    <div className="font-medium text-foreground">{p.title}</div>
                    {p.description && <div className="max-w-xs truncate text-xs text-muted-foreground">{p.description}</div>}
                  </td>
                  <td className="px-4 py-3 font-medium tabular-nums">
                    {money(p.discount_cents, p.currency)}
                  </td>
                  <td className="px-4 py-3 tabular-nums text-muted-foreground">
                    {p.uses_count}
                    {p.max_uses ? ` / ${p.max_uses}` : ''} claimed · {p.rides_used} used
                  </td>
                  <td className="px-4 py-3 text-xs tabular-nums text-muted-foreground">
                    {p.expires_at ? new Date(p.expires_at).toLocaleDateString() : 'Never'}
                  </td>
                  <td className="px-4 py-3">
                    <span
                      className={`rounded-full px-2 py-0.5 text-[11px] font-medium ${
                        p.active
                          ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                          : 'bg-muted text-muted-foreground'
                      }`}
                    >
                      {p.active ? 'Active' : 'Paused'}
                    </span>
                  </td>
                  <td className="px-4 py-3 text-right">
                    <Button
                      size="sm"
                      variant="ghost"
                      disabled={busyId === p.id}
                      onClick={() => void toggleActive(p)}
                    >
                      {p.active ? 'Pause' : 'Activate'}
                    </Button>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      <CreatePromoDialog
        open={creating}
        onOpenChange={setCreating}
        onCreated={(promo) => {
          setPromos((list) => [promo, ...list])
          setCreating(false)
          toast(`Created promo ${promo.code}`)
        }}
      />
    </>
  )
}

function CreatePromoDialog({
  open,
  onOpenChange,
  onCreated,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  onCreated: (p: AdminPromo) => void
}) {
  const [code, setCode] = useState('')
  const [title, setTitle] = useState('')
  const [description, setDescription] = useState('')
  const [amount, setAmount] = useState('5.00')
  const [currency, setCurrency] = useState('NZD')
  const [maxUses, setMaxUses] = useState('')
  const [expires, setExpires] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    const cents = Math.round(Number.parseFloat(amount) * 100)
    if (!Number.isFinite(cents) || cents <= 0) {
      setError('Enter a valid discount amount.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const created = await api.createPromo({
        code: code.trim().toUpperCase(),
        title: title.trim(),
        description: description.trim(),
        discount_cents: cents,
        currency: currency.trim().toUpperCase() || 'NZD',
        max_uses: maxUses.trim() ? Number.parseInt(maxUses.trim(), 10) : null,
        expires_at: expires.trim() ? new Date(`${expires.trim()}T23:59:59Z`).toISOString() : null,
      })
      setCode('')
      setTitle('')
      setDescription('')
      setAmount('5.00')
      setMaxUses('')
      setExpires('')
      onCreated(created)
    } catch (err) {
      setError(formatError(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogBackdrop className="fixed inset-0 z-50 bg-black/40" />
      <DialogContent className="fixed top-1/2 left-1/2 z-50 w-[calc(100%-2rem)] max-w-md -translate-x-1/2 -translate-y-1/2 rounded-2xl border border-line bg-surface p-6 shadow-xl">
        <DialogTitle className="text-lg font-semibold text-fg">Create promo code</DialogTitle>
        <p className="mt-1 text-xs text-fg-3">
          Riders redeem this code in Offers; the discount is automatically deducted on their next quote in the matching currency.
        </p>
        <form onSubmit={(e) => void submit(e)} className="mt-4 space-y-3.5">
          <div className="grid grid-cols-2 gap-3">
            <Field label="Code" htmlFor="promo-code">
              <TextInput
                id="promo-code"
                value={code}
                onChange={(e) => setCode(e.target.value.toUpperCase().replace(/[^A-Z0-9_-]/g, '').slice(0, 32))}
                placeholder="WELCOME5"
                required
              />
            </Field>
            <Field label="Currency" htmlFor="promo-currency">
              <TextInput
                id="promo-currency"
                value={currency}
                onChange={(e) => setCurrency(e.target.value.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 3))}
                placeholder="NZD"
                required
              />
            </Field>
          </div>
          <Field label="Title" htmlFor="promo-title">
            <TextInput
              id="promo-title"
              value={title}
              onChange={(e) => setTitle(e.target.value.slice(0, 120))}
              placeholder="$5 off your next ride"
              required
            />
          </Field>
          <Field label="Description (optional)" htmlFor="promo-desc">
            <TextInput
              id="promo-desc"
              value={description}
              onChange={(e) => setDescription(e.target.value.slice(0, 300))}
              placeholder="Valid on any ride type"
            />
          </Field>
          <div className="grid grid-cols-3 gap-3">
            <Field label="Discount" htmlFor="promo-amount">
              <TextInput
                id="promo-amount"
                type="number"
                step="0.01"
                min="0.50"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                required
              />
            </Field>
            <Field label="Max claims" htmlFor="promo-max">
              <TextInput
                id="promo-max"
                type="number"
                min="1"
                value={maxUses}
                onChange={(e) => setMaxUses(e.target.value)}
                placeholder="Unlimited"
              />
            </Field>
            <Field label="Expires" htmlFor="promo-exp">
              <TextInput
                id="promo-exp"
                type="date"
                value={expires}
                onChange={(e) => setExpires(e.target.value)}
              />
            </Field>
          </div>
          {error && <p className="text-xs text-bad">{error}</p>}
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" disabled={busy || code.length < 3 || !title.trim()}>
              {busy ? 'Creating…' : 'Create promo'}
            </Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  )
}
