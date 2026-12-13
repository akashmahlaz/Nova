import { createFileRoute, Link } from '@tanstack/react-router'
import { Mail, Smartphone } from 'lucide-react'
import { PublicPage, Section } from '@/components/public/public-page'
import { COMPANY } from '@/components/public/company'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'

const MAILTO = `mailto:${COMPANY.email}?subject=${encodeURIComponent('Delete my Nova account')}&body=${encodeURIComponent(
  'Please delete my Nova account and its data.\n\nName:\nMobile number on the account:\nEmail on the account:\nRider or driver account:\n',
)}`

export const Route = createFileRoute('/delete-account')({
  head: () => ({
    meta: [
      { title: 'Delete your Nova account | Nova Taxis' },
      {
        name: 'description',
        content: 'How to delete your Nova rider or driver account and its data, what we delete and what we keep.',
      },
    ],
  }),
  component: DeleteAccountPage,
})

function DeleteAccountPage() {
  return (
    <PublicPage
      title="Delete your Nova account"
      intro={
        <p>
          This page explains how to delete your account in the Nova rider app or the Nova driver app, published by{' '}
          {COMPANY.legalName} ({COMPANY.tradingName}), and what happens to your data.
        </p>
      }
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <Card>
          <CardHeader>
            <Badge variant="secondary">Riders</Badge>
            <CardTitle className="flex items-center gap-2">
              <Smartphone className="size-5 text-primary" />
              Delete in the app
            </CardTitle>
            <CardDescription>The quickest way, done in a few taps.</CardDescription>
          </CardHeader>
          <CardContent>
            <ol className="list-decimal space-y-2 pl-5 text-sm leading-6">
              <li>Open the Nova app and sign in.</li>
              <li>
                Tap <strong>Account</strong>, then <strong>Settings</strong>.
              </li>
              <li>
                Tap <strong>Delete account</strong> and confirm.
              </li>
            </ol>
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <Badge variant="secondary">Drivers, or without the app</Badge>
            <CardTitle className="flex items-center gap-2">
              <Mail className="size-5 text-primary" />
              Ask us by email
            </CardTitle>
            <CardDescription>
              Email us from the address or with the mobile number on your account so we can confirm it’s you.
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <Button asChild>
              <a href={MAILTO}>Email a deletion request</a>
            </Button>
            <p className="text-sm text-muted-foreground">
              Or write to {COMPANY.email} with the subject “Delete my Nova account”, or call{' '}
              <a className="font-medium text-primary underline-offset-4 hover:underline" href={COMPANY.phoneHref}>
                {COMPANY.phone}
              </a>
              .
            </p>
          </CardContent>
        </Card>
      </div>

      <Section title="What happens next">
        <ul>
          <li>You are signed out of Nova on every device straight away.</li>
          <li>Any scheduled or requested rides are cancelled.</li>
          <li>
            Your account and its data are permanently deleted 30 days after your request. If you change your mind,
            just sign in again within those 30 days and the deletion is cancelled.
          </li>
          <li>You can’t delete your account while a driver is on the way or a trip is in progress. Finish the trip first.</li>
          <li>We confirm email requests and complete them within 30 days.</li>
        </ul>
      </Section>

      <Section title="What we delete">
        <ul>
          <li>Your profile: name, mobile number, email, photo and sign-in details such as passkeys.</li>
          <li>Saved places, emergency contacts, app settings and notifications.</li>
          <li>Your trip history as a rider, including pickup and drop-off locations and in-trip messages.</li>
          <li>Saved payment card links (the cards themselves are held by Stripe, not by Nova).</li>
          <li>
            For drivers: your driver profile, uploaded documents, vehicle details, payout details and time online.
          </li>
        </ul>
      </Section>

      <Section title="What we may keep, and for how long">
        <ul>
          <li>
            Payment, refund and payout records that the law requires us to keep for tax and accounting, for up to 7
            years under New Zealand tax law. Stripe also keeps its own payment records under its legal obligations.
          </li>
          <li>
            Trips you drove stay in the rider’s history, with your name and details removed from them.
          </li>
          <li>Records of a safety incident or legal claim, for as long as needed to resolve it.</li>
        </ul>
        <p>
          Anything we keep is used only for these purposes and is deleted when it is no longer needed.
        </p>
      </Section>

      <Section title="Delete some data without closing your account">
        <p>
          You can remove saved places and emergency contacts in the app at any time, and riders can download a copy of
          their data under Account, Settings, Download my data. To ask us to delete specific information, email{' '}
          <a href={`mailto:${COMPANY.email}`}>{COMPANY.email}</a>. Read more in our{' '}
          <Link to="/privacy">privacy policy</Link>.
        </p>
      </Section>
    </PublicPage>
  )
}
