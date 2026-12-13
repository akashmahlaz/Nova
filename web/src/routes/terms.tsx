import { createFileRoute } from '@tanstack/react-router'
import { LegalPage } from '@/components/legal-page'
import { COMPANY, COMPANY_ADDRESS_LINE, POLICY_UPDATED } from '@/lib/company'

export const Route = createFileRoute('/terms')({
  head: () => ({
    meta: [
      { title: 'Terms of Service — Nova Taxis' },
      {
        name: 'description',
        content:
          'The terms that apply when you use the Nova rider app, Nova Driver app and Nova Taxis services.',
      },
    ],
  }),
  component: TermsPage,
})

const CONTACT = COMPANY.email

function TermsPage() {
  return (
    <LegalPage title="Terms of Service" updated={POLICY_UPDATED}>
      <p>
        These terms are an agreement between you and {COMPANY.name} (trading as{' '}
        {COMPANY.tradingName}, NZBN {COMPANY.nzbn}) for the use of the Nova rider app, the Nova
        Driver app and our booking platform. By creating an account or booking a ride, you accept
        them.
      </p>

      <h2>Who can use Nova</h2>
      <p>
        You must be at least 18 years old and able to enter a binding contract. You need a valid
        mobile number to create an account. One person should not maintain more than one rider
        account without our permission.
      </p>

      <h2>Your account</h2>
      <ul>
        <li>Give accurate details and keep them up to date.</li>
        <li>Keep your phone and sign-in codes secure. You are responsible for activity on your account.</li>
        <li>Tell us immediately if you think someone else has access to your account.</li>
        <li>We may suspend or close an account that breaches these terms or creates a safety risk.</li>
      </ul>

      <h2>Bookings and fares</h2>
      <ul>
        <li>
          A booking is confirmed when the app shows you a driver and an estimated arrival time. The
          fare shown before you book is an estimate; the final fare can change if the route, waiting
          time, stops or tolls change.
        </li>
        <li>
          Fares, fees and cancellation charges are shown in the app before you confirm. Prices are in
          New Zealand dollars and include GST where applicable.
        </li>
        <li>
          You may cancel before the driver arrives. A cancellation fee may apply once a driver has
          been dispatched or has waited at the pickup point.
        </li>
        <li>
          Drivers are independent contractors. They are responsible for the safe operation of their
          vehicle and for holding the licences and endorsements the law requires.
        </li>
      </ul>

      <h2>Paying</h2>
      <p>
        You can pay by card through our payment provider or in cash where the app offers it. Card
        details are handled by Stripe and are not stored by us. If a card payment fails, we may ask
        you to pay another way before your next ride. Receipts are available in the app.
      </p>

      <h2>Riding with us</h2>
      <ul>
        <li>Be ready at the pickup point and wear a seatbelt.</li>
        <li>Do not ask a driver to break traffic law, carry more passengers than the vehicle allows, or transport prohibited or dangerous goods.</li>
        <li>Treat drivers and other riders with respect. Abuse, threats, discrimination and damage are not tolerated.</li>
        <li>Do not use the service for anything unlawful, or to carry items that are illegal or unsafe.</li>
      </ul>

      <h2>Driving with Nova</h2>
      <p>
        Driver accounts are subject to verification and approval. Drivers must hold and maintain a
        valid New Zealand driver licence, the required passenger endorsement, a compliant vehicle,
        a current certificate of fitness and the insurance their obligations require. Drivers must
        follow dispatch, safety and conduct rules, keep their availability accurate, and accept
        rides they can complete lawfully. Earnings, commission and payout timing are shown in the
        driver app.
      </p>

      <h2>Safety and emergencies</h2>
      <p>
        The app includes safety tools, but it is not an emergency service and location or mobile
        coverage can fail. If anyone is in immediate danger, call 111. Report safety incidents to us
        as soon as it is safe to do so.
      </p>

      <h2>Lost property</h2>
      <p>
        Tell us as soon as you notice something left in a vehicle. We will help contact the driver,
        but we cannot guarantee that an item will be found or returned.
      </p>

      <h2>Our liability</h2>
      <p>
        We provide the platform with reasonable care and skill. To the extent the law allows, we are
        not liable for indirect or consequential loss, or for loss caused by events outside our
        reasonable control. Nothing in these terms limits your rights under the Consumer Guarantees
        Act 1993 or any other law that cannot be excluded.
      </p>

      <h2>Suspension and termination</h2>
      <p>
        We may suspend or end your access if you breach these terms, fail verification, create a
        safety or fraud risk, or if we are required to by law. You can stop using the service and
        delete your account at any time — see <a href="/delete-account">Delete your account</a>.
      </p>

      <h2>Privacy</h2>
      <p>
        Our <a href="/privacy">Privacy Policy</a> explains what personal information we collect and
        how we use it. It forms part of these terms.
      </p>

      <h2>Changes</h2>
      <p>
        We may update these terms when the service or the law changes. We will post the new version
        here and update the date above. Continuing to use the service after a change means you
        accept the updated terms.
      </p>

      <h2>Governing law</h2>
      <p>
        These terms are governed by New Zealand law, and the New Zealand courts have jurisdiction.
      </p>

      <h2>Contact</h2>
      <p>
        <a href={`mailto:${CONTACT}`}>{CONTACT}</a> · {COMPANY.phone}
        <br />
        {COMPANY.name}, {COMPANY_ADDRESS_LINE}
        <br />
        NZBN {COMPANY.nzbn} · Company number {COMPANY.companyNumber}
      </p>
    </LegalPage>
  )
}
