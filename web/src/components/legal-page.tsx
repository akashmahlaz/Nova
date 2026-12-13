import { Link } from '@tanstack/react-router'
import type { ReactNode } from 'react'
import { COMPANY, COMPANY_ADDRESS_LINE, LEGAL_LINKS } from '@/lib/company'

/**
 * Shared shell for the public legal and support pages.
 *
 * These routes must stay readable without a session — Google Play links to them
 * from the store listing and the Data safety form, and both apps open them in a
 * browser. Keep this file free of API calls and admin chrome.
 */
export function LegalPage({
  title,
  updated,
  children,
}: {
  title: string
  updated: string
  children: ReactNode
}) {
  return (
    <div className="min-h-screen bg-[#faf9f7] text-[#191c1e]">
      <header className="border-b border-black/10 bg-white">
        <div className="mx-auto flex w-full max-w-3xl flex-col gap-3 px-6 py-4 sm:flex-row sm:items-center sm:justify-between">
          <a href={COMPANY.website} className="inline-flex items-center gap-2.5">
            <span
              aria-hidden="true"
              className="inline-flex size-8 items-center justify-center rounded-lg bg-[#191c1e] text-sm font-semibold text-white"
            >
              N
            </span>
            <span className="text-[15px] font-semibold tracking-tight">
              Nova Taxis
            </span>
          </a>
          <nav aria-label="Legal and support" className="flex flex-wrap gap-x-5 gap-y-1">
            {LEGAL_LINKS.map((item) => (
              <Link
                key={item.to}
                to={item.to}
                className="text-sm text-black/60 transition-colors hover:text-black"
                activeProps={{ className: 'text-sm font-medium text-black' }}
              >
                {item.label}
              </Link>
            ))}
          </nav>
        </div>
      </header>

      <main className="mx-auto w-full max-w-3xl px-6 py-12 sm:py-16">
        <h1 className="text-3xl font-semibold tracking-tight sm:text-4xl">{title}</h1>
        <p className="mt-2 text-sm text-black/50">Last updated {updated}</p>

        <div className="mt-8 space-y-6 text-[15px] leading-7 text-black/80 [&_a]:font-medium [&_a]:text-[#191c1e] [&_a]:underline [&_a]:underline-offset-4 [&_h2]:mt-10 [&_h2]:text-xl [&_h2]:font-semibold [&_h2]:tracking-tight [&_h2]:text-[#191c1e] [&_h3]:mt-6 [&_h3]:font-semibold [&_h3]:text-[#191c1e] [&_li]:pl-1 [&_ol]:list-decimal [&_ol]:space-y-2 [&_ol]:pl-6 [&_p]:text-pretty [&_strong]:text-[#191c1e] [&_table]:w-full [&_table]:border-collapse [&_table]:text-sm [&_td]:border-b [&_td]:border-black/10 [&_td]:py-2.5 [&_td]:pr-4 [&_td]:align-top [&_th]:border-b [&_th]:border-black/10 [&_th]:py-2.5 [&_th]:pr-4 [&_th]:text-left [&_th]:font-medium [&_th]:text-[#191c1e] [&_ul]:list-disc [&_ul]:space-y-2 [&_ul]:pl-6">
          {children}
        </div>
      </main>

      <footer className="border-t border-black/10 bg-white">
        <div className="mx-auto w-full max-w-3xl space-y-4 px-6 py-8 text-sm text-black/60">
          <div className="flex flex-wrap gap-x-5 gap-y-1">
            {LEGAL_LINKS.map((item) => (
              <Link key={item.to} to={item.to} className="transition-colors hover:text-black">
                {item.label}
              </Link>
            ))}
          </div>
          <div className="space-y-1">
            <p>
              {COMPANY.name} · NZBN {COMPANY.nzbn} · Company {COMPANY.companyNumber}
            </p>
            <p>{COMPANY_ADDRESS_LINE}</p>
            <p>
              <a href={`mailto:${COMPANY.email}`} className="transition-colors hover:text-black">
                {COMPANY.email}
              </a>{' '}
              ·{' '}
              <a href={`tel:${COMPANY.phoneHref}`} className="transition-colors hover:text-black">
                {COMPANY.phone}
              </a>
            </p>
          </div>
          <p className="text-xs text-black/40">
            © {new Date().getFullYear()} {COMPANY.tradingName}. All rights reserved.
          </p>
        </div>
      </footer>
    </div>
  )
}
