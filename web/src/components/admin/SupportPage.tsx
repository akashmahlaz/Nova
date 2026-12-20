import { useCallback, useEffect, useRef, useState } from 'react'
import { MessageSquare, Package, Send } from 'lucide-react'
import { novaAdminApi as api, type AdminLostItem, type AdminSupportMessage, type AdminSupportTicket } from '../../lib/api'
import { subscribeAdminEvents } from '../../lib/ws'
import { ago } from '../../lib/format'
import { PageHeader } from './ui'

type Tab = 'tickets' | 'lost-items'

export function SupportPage({ onOpenTrip }: { onOpenTrip: (id: string) => void }) {
  const [tab, setTab] = useState<Tab>('tickets')
  const [tickets, setTickets] = useState<AdminSupportTicket[]>([])
  const [lostItems, setLostItems] = useState<AdminLostItem[]>([])
  const [selected, setSelected] = useState<AdminSupportTicket | null>(null)
  const [messages, setMessages] = useState<AdminSupportMessage[]>([])
  const [reply, setReply] = useState('')
  const [busy, setBusy] = useState(false)
  const [loading, setLoading] = useState(true)

  const refresh = useCallback(async () => {
    setLoading(true)
    try {
      const [t, l] = await Promise.all([api.listSupportTickets(), api.listLostItems()])
      setTickets(t)
      setLostItems(l)
      setSelected((prev) => (prev ? t.find((x) => x.id === prev.id) ?? t[0] ?? null : t[0] ?? null))
    } finally {
      setLoading(false)
    }
  }, [])

  const selectedIdRef = useRef<string | null>(null)
  selectedIdRef.current = selected?.id ?? null

  useEffect(() => {
    void refresh()
  }, [refresh])

  useEffect(() => {
    if (!selected) {
      setMessages([])
      return
    }
    void api.getSupportMessages(selected.id).then(setMessages).catch(() => setMessages([]))
  }, [selected?.id])

  useEffect(() => {
    return subscribeAdminEvents((ev) => {
      if (ev.type === 'support_message' && typeof ev.ticket_id === 'string') {
        if (ev.ticket_id === selectedIdRef.current && typeof ev.id === 'string' && typeof ev.body === 'string') {
          const incoming: AdminSupportMessage = {
            id: ev.id,
            sender_role: ev.sender_role === 'support' ? 'support' : 'user',
            body: ev.body,
            media_id: null,
            created_at: typeof ev.created_at === 'string' ? ev.created_at : new Date().toISOString(),
          }
          setMessages((prev) => (prev.some((m) => m.id === incoming.id) ? prev : [...prev, incoming]))
        }
        void refresh()
      } else if (ev.type === 'support_ticket' || ev.type === 'support_status') {
        void refresh()
      }
    })
  }, [refresh])

  const sendReply = async () => {
    if (!selected || !reply.trim() || busy) return
    setBusy(true)
    try {
      const msg = await api.replySupportTicket(selected.id, reply.trim())
      setMessages((m) => [...m, msg])
      setReply('')
      void refresh()
    } finally {
      setBusy(false)
    }
  }

  const setStatus = async (status: 'open' | 'resolved' | 'closed') => {
    if (!selected || busy) return
    setBusy(true)
    try {
      await api.updateSupportStatus(selected.id, status)
      await refresh()
    } finally {
      setBusy(false)
    }
  }

  const openCount = tickets.filter((t) => t.status === 'open').length

  return (
    <>
      <PageHeader
        title="Support"
        meta={`${openCount} open · ${tickets.length} tickets · ${lostItems.length} lost items`}
      />

      <div className="mb-4 flex items-center gap-2">
        <button
          type="button"
          onClick={() => setTab('tickets')}
          className={`inline-flex items-center gap-2 rounded-lg border px-3 py-1.5 text-sm font-medium transition ${
            tab === 'tickets'
              ? 'border-foreground bg-foreground text-background'
              : 'border-border bg-card text-muted-foreground hover:text-foreground'
          }`}
        >
          <MessageSquare className="size-4" />
          Tickets ({tickets.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('lost-items')}
          className={`inline-flex items-center gap-2 rounded-lg border px-3 py-1.5 text-sm font-medium transition ${
            tab === 'lost-items'
              ? 'border-foreground bg-foreground text-background'
              : 'border-border bg-card text-muted-foreground hover:text-foreground'
          }`}
        >
          <Package className="size-4" />
          Lost items ({lostItems.length})
        </button>
      </div>

      {tab === 'tickets' ? (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
          <div className="rounded-xl border border-border bg-card lg:col-span-5">
            <div className="border-b border-border px-4 py-3 text-xs font-medium uppercase tracking-wider text-muted-foreground">
              Inbox
            </div>
            {loading && tickets.length === 0 ? (
              <div className="p-6 text-sm text-muted-foreground">Loading tickets…</div>
            ) : tickets.length === 0 ? (
              <div className="p-6 text-sm text-muted-foreground">No support tickets yet.</div>
            ) : (
              <div className="divide-y divide-border">
                {tickets.map((t) => (
                  <button
                    key={t.id}
                    type="button"
                    onClick={() => setSelected(t)}
                    className={`flex w-full flex-col gap-1 px-4 py-3 text-left transition hover:bg-muted/40 ${
                      selected?.id === t.id ? 'bg-muted/60' : ''
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="truncate text-sm font-medium text-foreground">
                        {t.user_name || t.user_contact || 'Rider'}
                      </span>
                      <span
                        className={`rounded-full px-2 py-0.5 text-[11px] font-medium ${
                          t.status === 'open'
                            ? 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
                            : t.status === 'resolved'
                              ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                              : 'bg-muted text-muted-foreground'
                        }`}
                      >
                        {t.status}
                      </span>
                    </div>
                    <div className="truncate text-xs font-medium text-foreground/80">
                      {t.subject || t.category}
                    </div>
                    <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
                      <span className="truncate">{t.last_message ?? 'No messages'}</span>
                      <span className="shrink-0 tabular-nums">{ago(t.updated_at)}</span>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>

          <div className="flex min-h-[420px] flex-col rounded-xl border border-border bg-card lg:col-span-7">
            {selected ? (
              <>
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border px-4 py-3">
                  <div>
                    <div className="text-sm font-semibold text-foreground">
                      {selected.user_name || 'User'} · {selected.user_contact}
                    </div>
                    <div className="text-xs text-muted-foreground">
                      {selected.subject || selected.category}
                      {selected.ride_id && (
                        <>
                          {' · '}
                          <button
                            type="button"
                            onClick={() => onOpenTrip(selected.ride_id!)}
                            className="underline hover:text-foreground"
                          >
                            View trip
                          </button>
                        </>
                      )}
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    {selected.status !== 'resolved' && (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void setStatus('resolved')}
                        className="rounded-md border border-border px-2.5 py-1 text-xs font-medium hover:bg-muted"
                      >
                        Resolve
                      </button>
                    )}
                    {selected.status !== 'closed' && (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void setStatus('closed')}
                        className="rounded-md border border-border px-2.5 py-1 text-xs font-medium hover:bg-muted"
                      >
                        Close
                      </button>
                    )}
                    {selected.status !== 'open' && (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void setStatus('open')}
                        className="rounded-md border border-border px-2.5 py-1 text-xs font-medium hover:bg-muted"
                      >
                        Reopen
                      </button>
                    )}
                  </div>
                </div>

                <div className="flex-1 space-y-2.5 overflow-y-auto p-4">
                  {messages.map((m) => (
                    <div
                      key={m.id}
                      className={`flex ${m.sender_role === 'support' ? 'justify-end' : 'justify-start'}`}
                    >
                      <div
                        className={`max-w-[78%] rounded-xl px-3.5 py-2 text-sm ${
                          m.sender_role === 'support'
                            ? 'bg-foreground text-background'
                            : 'border border-border bg-muted/50 text-foreground'
                        }`}
                      >
                        <div>{m.body}</div>
                        {m.media_id && (
                          <div className="mt-1 text-[11px] opacity-75">Attachment: {m.media_id}</div>
                        )}
                      </div>
                    </div>
                  ))}
                </div>

                <div className="flex items-center gap-2 border-t border-border p-3">
                  <input
                    type="text"
                    value={reply}
                    onChange={(e) => setReply(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') void sendReply()
                    }}
                    placeholder="Reply as Nova Support…"
                    className="flex-1 rounded-lg border border-border bg-background px-3 py-2 text-sm outline-none focus:border-foreground"
                  />
                  <button
                    type="button"
                    disabled={busy || !reply.trim()}
                    onClick={() => void sendReply()}
                    className="inline-flex items-center gap-1.5 rounded-lg bg-foreground px-3.5 py-2 text-sm font-medium text-background disabled:opacity-50"
                  >
                    <Send className="size-3.5" />
                    Send
                  </button>
                </div>
              </>
            ) : (
              <div className="flex flex-1 items-center justify-center p-6 text-sm text-muted-foreground">
                Select a ticket to view the conversation.
              </div>
            )}
          </div>
        </div>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-border bg-card">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-border text-xs uppercase tracking-wider text-muted-foreground">
              <tr>
                <th className="px-4 py-3">Reporter</th>
                <th className="px-4 py-3">Driver</th>
                <th className="px-4 py-3">Item</th>
                <th className="px-4 py-3">Description</th>
                <th className="px-4 py-3">Trip</th>
                <th className="px-4 py-3">Reported</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {lostItems.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-4 py-6 text-center text-muted-foreground">
                    No lost-item reports yet.
                  </td>
                </tr>
              ) : (
                lostItems.map((item) => (
                  <tr key={item.id} className="hover:bg-muted/30">
                    <td className="px-4 py-3 font-medium">{item.reporter_name}</td>
                    <td className="px-4 py-3 text-muted-foreground">{item.driver_name ?? '—'}</td>
                    <td className="px-4 py-3">{item.item_kind || 'Item'}</td>
                    <td className="max-w-xs truncate px-4 py-3 text-muted-foreground">{item.description}</td>
                    <td className="px-4 py-3">
                      <button
                        type="button"
                        onClick={() => onOpenTrip(item.ride_id)}
                        className="text-xs underline hover:text-foreground"
                      >
                        View trip
                      </button>
                    </td>
                    <td className="px-4 py-3 text-xs tabular-nums text-muted-foreground">{ago(item.created_at)}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}
