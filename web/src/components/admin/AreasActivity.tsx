import { useEffect, useMemo, useState } from 'react'
import { type AuditEntry, novaAdminApi } from '../../lib/api'
import { formatError } from '../../lib/errors'
import { date, time } from '../../lib/format'
import { EmptyState, PageHeader, Panel, Segmented } from './ui'

type Kind = 'all' | AuditEntry['target_type']

export function ActivityPage({ version }: { version: number }) {
  const [entries, setEntries] = useState<AuditEntry[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [kind, setKind] = useState<Kind>('all')
  useEffect(() => {
    novaAdminApi
      .listAudit({ limit: 300 })
      .then((e) => {
        setEntries(e)
        setError(null)
      })
      .catch((e) => setError(formatError(e)))
  }, [version])
  const groups = useMemo(() => {
    const list = (entries ?? []).filter((e) => kind === 'all' || e.target_type === kind)
    const out: { day: string; items: AuditEntry[] }[] = []
    for (const e of list) {
      const day = date(e.created_at)
      if (out.at(-1)?.day !== day) out.push({ day, items: [] })
      out.at(-1)!.items.push(e)
    }
    return out
  }, [entries, kind])

  return (
    <div className="space-y-6">
      <PageHeader title="Activity" meta="Every admin action, who took it and why. Entries can't be edited or removed." />
      <Panel
        title={
          <Segmented
            label="Activity filter"
            value={kind}
            onValueChange={setKind}
            options={[
              { value: 'all', label: 'All' },
              { value: 'geo_pricing_rule', label: 'Pricing' },
              { value: 'driver', label: 'Drivers' },
              { value: 'user', label: 'Accounts' },
              { value: 'media', label: 'Files' },
            ]}
          />
        }
        bodyClassName="px-5 py-2"
      >
        {error && (
          <p role="alert" className="py-4 text-sm text-bad">
            {error}
          </p>
        )}
        {entries && groups.length === 0 && <EmptyState title="No activity yet" body="Approvals, role changes and other admin actions appear here." />}
        {groups.map((g) => (
          <section key={g.day} aria-label={g.day} className="py-3">
            <h3 className="pb-2 text-xs text-fg-3">{g.day}</h3>
            <ol>
              {g.items.map((e) => (
                <li key={e.id} className="grid grid-cols-[64px_1fr] gap-4 border-t border-line py-3 first:border-t-0">
                  <span className="font-mono text-xs leading-5 text-fg-3">{time(e.created_at)}</span>
                  <div className="min-w-0">
                    <p className="text-sm text-fg">{e.summary}</p>
                    <p className="text-xs text-fg-3">
                      by {e.admin_name}
                      {e.reason && <span className="text-fg-2"> · “{e.reason}”</span>}
                    </p>
                  </div>
                </li>
              ))}
            </ol>
          </section>
        ))}
      </Panel>
    </div>
  )
}
