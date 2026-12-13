import { createFileRoute } from '@tanstack/react-router'

// Stripe sends drivers here when they finish (or pause) payout setup. The Nova Driver app checks
// the real status with Stripe as soon as it's back on screen, so this page only points them back.
export const Route = createFileRoute('/payouts/return')({
  component: PayoutsReturnPage,
})

function PayoutsReturnPage() {
  return (
    <main className="min-h-screen bg-[#faf9f7] text-[#191c1e] flex items-center justify-center p-6">
      <div className="w-full max-w-md rounded-2xl border border-black/10 bg-white p-6 space-y-4 shadow-sm">
        <span className="text-xs font-medium text-black/50">Nova Driver</span>
        <h1 className="text-xl font-semibold">Payout details sent to Stripe</h1>
        <p className="text-sm text-black/70 leading-relaxed">
          Go back to the Nova Driver app. It checks your payout status with Stripe straight away,
          and your earnings start reaching your bank once Stripe has verified you.
        </p>
        <p className="text-xs text-black/50">
          Stopped part-way? Open Payouts in the app and tap Continue setup to pick up where you left off.
        </p>
      </div>
    </main>
  )
}
