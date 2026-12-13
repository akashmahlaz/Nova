import { createFileRoute, Link } from '@tanstack/react-router'
import { PublicPage, Section } from '@/components/public/public-page'
import { COMPANY } from '@/components/public/company'

export const Route = createFileRoute('/privacy')({
  head: () => ({
    meta: [
      { title: 'Privacy Policy | Nova Taxis' },
      {
        name: 'description',
        content: 'How Nova Taxis Limited collects, uses, shares and protects personal information in the Nova rider and driver apps.',
      },
    ],
  }),
  component: PrivacyPage,
})

function PrivacyPage() {
  return (
    <PublicPage
      title="Privacy Policy"
      intro={
        <p>
          This policy explains how {COMPANY.legalName} (“{COMPANY.tradingName}”, “we”, “us”) collects, uses, shares and
          protects personal information when you use the Nova rider app, the Nova driver app and our website. We follow
          the New Zealand Privacy Act 2020 and its Information Privacy Principles.
        </p>
      }
    >
      <Section title="1. Who we are">
        <p>
          {COMPANY.legalName}, trading as {COMPANY.tradingName}, {COMPANY.address}. You can reach our privacy officer at{' '}
          <a href={`mailto:${COMPANY.email}`}>{COMPANY.email}</a> or on <a href={COMPANY.phoneHref}>{COMPANY.phone}</a>.
        </p>
      </Section>

      <Section title="2. Information we collect">
        <p>We only collect what we need to arrange rides, pay drivers and keep people safe.</p>
        <ul>
          <li>
            <strong>Account details:</strong> your name, mobile number, email address, profile photo and sign-in
            details such as passkeys. We verify your number with a one-time code sent by SMS.
          </li>
          <li>
            <strong>Location:</strong> riders share their location to set a pickup and follow the trip. By default the
            rider app only uses location during a trip, and you can change this in Settings. Drivers share their
            location while they are online, including when the app is in the background, so we can offer nearby trips
            and show riders where their driver is.
          </li>
          <li>
            <strong>Trip details:</strong> pickup, stops and drop-off, route, distance, time, fare, tips, cancellations,
            ratings and, when you book for someone else, that passenger’s name and phone number.
          </li>
          <li>
            <strong>Payments:</strong> card payments are handled by Stripe. We never see or store your full card
            number. We keep a record of each charge, refund and tip. Cash trips move no money through Nova.
          </li>
          <li>
            <strong>Driver information:</strong> driving licence, passenger (P) endorsement, profile photo, vehicle
            details, registration and WoF/CoF, insurance, payout details (account name, bank account number, IRD
            number and GST status) and time online.
          </li>
          <li>
            <strong>Messages and calls:</strong> in-trip chat messages between rider and driver, and a log of in-app
            calls (who called, when and for how long). Call audio goes directly between the two phones and is not
            recorded. Neither side sees the other’s phone number.
          </li>
          <li>
            <strong>Contacts:</strong> if you allow it, the app reads your phone contacts so you can pick an emergency
            contact or book a ride for someone. We only keep the contacts you choose.
          </li>
          <li>
            <strong>Safety and support:</strong> SOS alerts (who, which trip and where), support requests, lost item
            reports and any attachments you send us.
          </li>
          <li>
            <strong>Device and usage data:</strong> app version, device type, a push notification token, and server
            logs such as IP address and error reports, used to run and secure the service.
          </li>
        </ul>
      </Section>

      <Section title="3. How we use your information">
        <ul>
          <li>To create and secure your account and verify your phone number or email.</li>
          <li>To match riders with nearby drivers, show live trip progress and calculate fares.</li>
          <li>To take payments, issue receipts and refunds, and pay drivers their earnings.</li>
          <li>To check that drivers are licensed, insured and eligible to drive passengers.</li>
          <li>To let riders and drivers chat and call during a trip, and send trip notifications.</li>
          <li>To respond to safety incidents, support requests and lost items.</li>
          <li>To prevent fraud and misuse, and to meet our legal and tax obligations.</li>
          <li>To improve Nova, using information that is combined or no longer identifies you where possible.</li>
        </ul>
        <p>We do not sell your personal information, and we do not use it for third-party advertising.</p>
      </Section>

      <Section title="4. Who we share it with">
        <ul>
          <li>
            <strong>Riders and drivers on the same trip:</strong> a rider sees the driver’s first name, photo, vehicle,
            rating and location. A driver sees the rider’s first name, rating, pickup and drop-off.
          </li>
          <li>
            <strong>People you share a trip with:</strong> if you share a trip link, anyone with the link can see that
            trip’s progress until it ends.
          </li>
          <li>
            <strong>Service providers</strong> who process data for us under contract: Amazon Web Services (hosting and
            file storage), Stripe (payments and driver payouts), Twilio (SMS verification codes), Resend (email),
            Google (maps, places and push notifications through Firebase) and Vercel (website hosting).
          </li>
          <li>
            <strong>Authorities:</strong> the Police, NZ Transport Agency or other agencies when the law requires it,
            or when we believe it is needed to prevent a serious threat to someone’s life, health or safety.
          </li>
          <li>
            <strong>A buyer or successor</strong> of our business, under the same protections as this policy.
          </li>
        </ul>
      </Section>

      <Section title="5. Storage and overseas transfers">
        <p>
          Our database and uploaded files are stored in New Zealand (Amazon Web Services, Auckland). Some service providers, such as Stripe, Twilio and Google,
          process information overseas, including in the United States. When we send information overseas we make sure it is protected in a way comparable to the
          Privacy Act 2020, as Information Privacy Principle 12 requires.
        </p>
      </Section>

      <Section title="6. How we protect it">
        <p>
          We encrypt data in transit, limit staff access to what each role needs, keep an audit log of administrator
          actions, and keep payout and identity documents visible only to the driver and authorised staff.
        </p>
      </Section>

      <Section title="7. How long we keep it">
        <p>
          We keep your information while your account is open. When you delete your account, we remove it and its data
          after a 30-day grace period, as described on our{' '}
          <Link to="/delete-account">account deletion page</Link>. We may keep limited records for longer where the law
          requires it, such as payment and tax records, and Stripe keeps its own payment records under its legal
          obligations.
        </p>
      </Section>

      <Section title="8. Your rights">
        <ul>
          <li>
            <strong>Access:</strong> riders can download a copy of their data in the app under Account, Settings,
            Download my data. Anyone can also ask us by email.
          </li>
          <li>
            <strong>Correction:</strong> you can update your profile in the app, or ask us to correct anything that is
            wrong.
          </li>
          <li>
            <strong>Deletion:</strong> see our <Link to="/delete-account">account deletion page</Link>.
          </li>
          <li>
            <strong>Permissions:</strong> you can turn off location, contacts, microphone and notifications in your
            phone’s settings at any time, though some features will stop working.
          </li>
        </ul>
        <p>
          We respond to requests within 20 working days. If you are not happy with how we handle your information, you
          can complain to the Office of the Privacy Commissioner at{' '}
          <a href="https://www.privacy.org.nz">privacy.org.nz</a>.
        </p>
      </Section>

      <Section title="9. Children">
        <p>
          Nova is not intended for children to use on their own. If you believe a child has given us personal
          information, please contact us and we will delete it.
        </p>
      </Section>

      <Section title="10. Changes to this policy">
        <p>
          We may update this policy. When we make an important change, we will tell you in the app or by email. The
          date at the top shows when it last changed.
        </p>
      </Section>

      <Section title="11. Contact us">
        <p>
          Email <a href={`mailto:${COMPANY.email}`}>{COMPANY.email}</a>, call <a href={COMPANY.phoneHref}>{COMPANY.phone}</a>,
          or write to {COMPANY.legalName}, {COMPANY.address}.
        </p>
      </Section>
    </PublicPage>
  )
}
