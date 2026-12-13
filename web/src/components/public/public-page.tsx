import type { ReactNode } from 'react'
import { Link } from '@tanstack/react-router'
import { Separator } from '@/components/ui/separator'
import { Button } from '@/components/ui/button'
import { COMPANY, LAST_UPDATED } from './company'

const LINKS = [
  { to: '/privacy', label: 'Privacy' },
  { to: '/support', label: 'Support' },
  { to: '/delete-account', label: 'Delete account' },
] as const

/** Shell for the public, no-login pages: brand bar, page title, content, company footer. */
export function PublicPage({
  title,
  intro,
  showUpdated = true,
  children,
}: {
  title: string
  intro?: ReactNode
  showUpdated?: boolean
  children: ReactNode
}) {
  return (
    <div className="min-h-screen bg-background text-foreground">
      <header className="border-b bg-card/80 backdrop-blur supports-[backdrop-filter]:bg-card/60 sticky top-0 z-10">
        <div className="mx-auto flex max-w-3xl items-center justify-between gap-4 px-4 py-3 sm:px-6">
          <a href={COMPANY.website} className="flex items-center gap-2 font-semibold tracking-tight">
            <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-sm font-bold text-primary-foreground">
              N
            </span>
            {COMPANY.tradingName}
          </a>
          <nav className="flex items-center gap-1">
            {LINKS.map((l) => (
              <Button key={l.to} asChild variant="ghost" size="sm">
                <Link to={l.to} activeProps={{ className: 'bg-accent text-accent-foreground' }}>
                  {l.label}
                </Link>
              </Button>
            ))}
          </nav>
        </div>
      </header>

      <main className="mx-auto max-w-3xl px-4 py-10 sm:px-6 sm:py-14">
        <h1 className="text-3xl font-semibold tracking-tight sm:text-4xl">{title}</h1>
        {showUpdated && <p className="mt-2 text-sm text-muted-foreground">Last updated {LAST_UPDATED}</p>}
        {intro && <div className="mt-6 text-base leading-7 text-muted-foreground">{intro}</div>}
        <div className="mt-10 space-y-10">{children}</div>
      </main>

      <footer className="border-t">
        <div className="mx-auto max-w-3xl space-y-3 px-4 py-8 text-sm text-muted-foreground sm:px-6">
          <p className="font-medium text-foreground">
            {COMPANY.legalName}, trading as {COMPANY.tradingName}
          </p>
          <p>{COMPANY.address}</p>
          <p>
            <a className="underline-offset-4 hover:underline" href={`mailto:${COMPANY.email}`}>
              {COMPANY.email}
            </a>
            {' · '}
            <a className="underline-offset-4 hover:underline" href={COMPANY.phoneHref}>
              {COMPANY.phone}
            </a>
            {' · '}
            <a className="underline-offset-4 hover:underline" href={COMPANY.website}>
              novataxis.co.nz
            </a>
          </p>
        </div>
      </footer>
    </div>
  )
}

/** One numbered or titled section of a public page. */
export function Section({ id, title, children }: { id?: string; title: string; children: ReactNode }) {
  return (
    <section id={id} className="scroll-mt-20 space-y-4">
      <h2 className="text-xl font-semibold tracking-tight">{title}</h2>
      <div className="space-y-4 text-[15px] leading-7 text-foreground/90 [&_a]:font-medium [&_a]:text-primary [&_a]:underline-offset-4 hover:[&_a]:underline [&_li]:pl-1 [&_ul]:list-disc [&_ul]:space-y-2 [&_ul]:pl-5">
        {children}
      </div>
      <Separator className="mt-6" />
    </section>
  )
}
