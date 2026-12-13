import { createFileRoute, Link } from '@tanstack/react-router'
import { Mail, Phone, MapPin, ShieldAlert } from 'lucide-react'
import { PublicPage, Section } from '@/components/public/public-page'
import { COMPANY } from '@/components/public/company'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Button } from '@/components/ui/button'

export const Route = createFileRoute('/support')({
  head: () => ({
    meta: [
      { title: 'Support | Nova Taxis' },
      { name: 'description', content: 'Get help with the Nova rider and driver apps from Nova Taxis.' },
    ],
  }),
  component: SupportPage,
})

function SupportPage() {
  return (
    <PublicPage
      title="Support"
      showUpdated={false}
      intro={<p>Need help with a trip, a payment or your account? Get in touch and the Nova Taxis team will help.</p>}
    >
      <Card className="border-destructive/30 bg-destructive/5">
        <CardHeader>
          <CardTitle className="flex items-center gap-2">
            <ShieldAlert className="size-5 text-destructive" />
            In an emergency, call 111
          </CardTitle>
          <CardDescription>
            If you or someone else is in danger, call 111 first. During a trip you can also press SOS in the app, which
            opens your phone’s dialler and alerts our safety team.
          </CardDescription>
        </CardHeader>
      </Card>

      <div className="grid gap-4 sm:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle className="flex items-center gap-2">
              <Mail className="size-5 text-primary" />
              Email
            </CardTitle>
            <CardDescription>Best for receipts, lost items and account questions.</CardDescription>
          </CardHeader>
          <CardContent>
            <Button asChild>
              <a href={`mailto:${COMPANY.email}`}>{COMPANY.email}</a>
            </Button>
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <CardTitle className="flex items-center gap-2">
              <Phone className="size-5 text-primary" />
              Phone
            </CardTitle>
            <CardDescription>Free to call from anywhere in New Zealand.</CardDescription>
          </CardHeader>
          <CardContent>
            <Button asChild variant="outline">
              <a href={COMPANY.phoneHref}>{COMPANY.phone}</a>
            </Button>
          </CardContent>
        </Card>
      </div>

      <Section title="Help in the app">
        <p>
          Open the Nova app and go to <strong>Account</strong>, then <strong>Help &amp; support</strong>. From there you can report a
          problem with a trip, ask about a charge or report a lost item. Including the trip date and time helps us
          sort it out faster.
        </p>
      </Section>

      <Section title="Common questions">
        <ul>
          <li>
            <strong>I was charged the wrong amount.</strong> Email us with the trip date and the receipt, and we will
            check the fare and put right any mistake.
          </li>
          <li>
            <strong>I left something in a car.</strong> Report a lost item in the app or email us, and we will put you in
            touch with your driver.
          </li>
          <li>
            <strong>I want to drive with Nova.</strong> Download the Nova driver app, sign up and upload your licence, P
            endorsement, vehicle and insurance documents. We review each application.
          </li>
          <li>
            <strong>I want to delete my account.</strong> See our <Link to="/delete-account">account deletion page</Link>.
          </li>
          <li>
            <strong>How do you use my data?</strong> Read our <Link to="/privacy">privacy policy</Link>.
          </li>
        </ul>
      </Section>

      <Section title="Our office">
        <p className="flex items-start gap-2">
          <MapPin className="mt-1 size-4 shrink-0 text-muted-foreground" />
          <span>
            {COMPANY.legalName}, {COMPANY.address}
          </span>
        </p>
      </Section>
    </PublicPage>
  )
}
