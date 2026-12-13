import { createFileRoute } from '@tanstack/react-router'
import { LegalPage } from '@/components/legal-page'
import { COMPANY, COMPANY_ADDRESS_LINE, POLICY_UPDATED } from '@/lib/company'

export const Route = createFileRoute('/privacy')({
  head: () => ({
    meta: [
      { title: 'Privacy Policy — Nova Taxis' },
      {
        name: 'description',
        content:
          'How Nova Taxis collects, uses, shares and retains personal information in the Nova rider and Nova Driver apps.',
      },
    ],
  }),
  component: PrivacyPage,
})

const CONTACT = COMPANY.email

function PrivacyPage() {
  return (
    <LegalPage title="Privacy Policy" updated={POLICY_UPDATED}>
      <p>
        {`${COMPANY.name} (trading as ${COMPANY.tradingName}, NZBN ${COMPANY.nzbn}) operates the Nova rider app, the Nova Driver app and this website in New Zealand. We decide how your personal information is handled, and we follow the Privacy Act 2020.`}
      </p>
      <p>
        Privacy contact: <a href={`mailto:${CONTACT}`}>{CONTACT}</a> · Postal address:{' '}
        {COMPANY_ADDRESS_LINE}
      </p>

      <h2>What we collect</h2>
      <ul>
        <li>
          <strong>Account details:</strong> your name, mobile number, email address where you
          provide one, and an optional profile photo. Sign-in codes are stored hashed, and a passkey
          is stored as a public key on your device — we never see your fingerprint or face.
        </li>
        <li>
          <strong>Saved places and preferences:</strong> home, work and other addresses you save,
          plus settings such as ride type, quiet ride, wheelchair access and language.
        </li>
        <li>
          <strong>Rider contacts (optional):</strong> if you book a ride for someone else, you can
          choose a contact. Phone numbers are hashed on your phone before they reach us and are used
          only to match that person to the booking.
        </li>
        <li>
          <strong>Identity and vehicle documents (drivers):</strong> your driver licence (front and
          back), passenger endorsement, vehicle registration, certificate of fitness, insurance,
          vehicle photos, and the bank account used for payouts. Administrators review these before
          you can drive.
        </li>
        <li>
          <strong>Location:</strong> precise location while you use the app, to set your pickup
          point, find nearby drivers, calculate fares and show the live trip. Drivers share location
          in the background only while they are online, so dispatch keeps working when the driver
          switches to Maps or takes a call. Riders can turn on “Location only during trips” so
          location sharing is limited to an active trip. We do not track riders when the app is
          closed.
        </li>
        <li>
          <strong>Trips and payments:</strong> pickup, stops and drop-off, route, distance, duration,
          fare, fees, tolls and payment status, plus receipts and driver payout history. Card details
          are handled by Stripe — we do not store full card numbers. Cash trips are recorded without
          card data.
        </li>
        <li>
          <strong>Calls and support:</strong> in-app voice calls between rider and driver are carried
          over an encrypted WebRTC connection. Calls are not recorded. Support messages, complaint
          details and photos you send us are stored so we can resolve them.
        </li>
        <li>
          <strong>Trip audio (optional, rider):</strong> a rider can start recording audio during a
          trip from the safety screen. The recording stays on that phone and is not uploaded to us.
          It is removed when the rider deletes it or uninstalls the app.
        </li>
        <li>
          <strong>Device and technical data:</strong> push notification token, device model and
          operating system, app version, language, crash logs, diagnostics and IP address.
        </li>
        <li>
          <strong>Website:</strong> the administrator console uses a session cookie to keep staff
          signed in. We do not use advertising cookies or third-party trackers on this site.
        </li>
      </ul>

      <h2>Why we use it</h2>
      <ul>
        <li>To provide the service: matching, navigation, live tracking, trip history and receipts.</li>
        <li>To charge fares, pay drivers and keep tax and accounting records.</li>
        <li>To verify drivers and meet NZTA, licensing and tax obligations.</li>
        <li>For safety and security: SOS handling, fraud prevention and investigating complaints.</li>
        <li>To respond to your requests and send service messages such as trip updates.</li>
      </ul>
      <p>
        We do not sell your personal information, and we do not use it for third-party advertising.
        We do not use your data for automated decisions that have a legal or similarly significant
        effect on you.
      </p>

      <h2>Who we share it with</h2>
      <table>
        <thead>
          <tr>
            <th>Provider</th>
            <th>What they receive</th>
            <th>Why</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>Google Maps Platform</td>
            <td>Pickup, drop-off and location queries</td>
            <td>Maps, places, routing and geocoding</td>
          </tr>
          <tr>
            <td>Stripe</td>
            <td>Payment and payout details</td>
            <td>Card payments and driver payouts</td>
          </tr>
          <tr>
            <td>Twilio</td>
            <td>Mobile number and one-time code</td>
            <td>Text message sign-in codes</td>
          </tr>
          <tr>
            <td>Resend</td>
            <td>Email address and one-time code</td>
            <td>Email sign-in codes</td>
          </tr>
          <tr>
            <td>Amazon Web Services</td>
            <td>Driver documents, profile photos and support attachments</td>
            <td>Private file storage</td>
          </tr>
          <tr>
            <td>Google Firebase</td>
            <td>Device push token</td>
            <td>Delivering ride and shift notifications</td>
          </tr>
          <tr>
            <td>Our hosting and messaging providers</td>
            <td>App traffic, server logs and message metadata</td>
            <td>Running the service securely</td>
          </tr>
        </tbody>
      </table>
      <p>
        We may also disclose information when the law requires it or a lawful authority requests it,
        to investigate a safety incident, insurance claim or dispute, to our professional advisers
        under confidentiality, or as part of a business sale where the buyer agrees to the same
        protections. The other party to a trip sees your first name and pickup area — never your
        phone number.
      </p>

      <h2>Overseas storage</h2>
      <p>
        Some providers store data outside New Zealand, mainly in Australia, the United States and the
        European Union. Where information goes overseas, we take reasonable steps to ensure it is
        protected by safeguards comparable to the Privacy Act, including contractual terms with each
        provider.
      </p>

      <h2>How long we keep it</h2>
      <table>
        <thead>
          <tr>
            <th>Data</th>
            <th>Retention</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>Active account</td>
            <td>While your account is open</td>
          </tr>
          <tr>
            <td>Account after a deletion request</td>
            <td>Personal details erased 30 days after the request</td>
          </tr>
          <tr>
            <td>Trip and payment records</td>
            <td>7 years as de-identified financial records, where tax law requires it</td>
          </tr>
          <tr>
            <td>Driver tax and payout records</td>
            <td>7 years, de-identified once the account closes</td>
          </tr>
          <tr>
            <td>Support and complaint records</td>
            <td>2 years after resolution</td>
          </tr>
          <tr>
            <td>Safety reports</td>
            <td>2 years</td>
          </tr>
          <tr>
            <td>Server and security logs</td>
            <td>90 days</td>
          </tr>
          <tr>
            <td>Trip audio</td>
            <td>On your phone until you delete it</td>
          </tr>
        </tbody>
      </table>
      <p>
        <strong>Account deletion:</strong> you can request it in either app, or by email. We sign you
        out on every device as soon as you request it, and erase your profile, documents, saved
        places, contacts and login 30 days later. Limited trip and payment records may be kept for
        the period tax law requires. See <a href="/delete-account">Delete your account</a>.
      </p>

      <h2>How we protect it</h2>
      <ul>
        <li>Encryption in transit (TLS) for app, website and API traffic.</li>
        <li>
          Database access is scoped so a rider or driver can only read their own records; staff tools
          are limited to administrators.
        </li>
        <li>Driver documents are stored in a private bucket and served through short-lived links.</li>
        <li>Sign-in codes and refresh tokens are stored hashed. Card data never reaches our servers.</li>
      </ul>
      <p>
        No system is perfectly secure. If a breach affects your information, we will notify you and
        the Privacy Commissioner as the Privacy Act requires.
      </p>

      <h2>Your rights</h2>
      <p>
        You can ask us to access the personal information we hold, correct anything wrong, delete
        your account subject to legal retention, or explain how we handle your information. You can
        also download a copy of your data from the rider app. Email{' '}
        <a href={`mailto:${CONTACT}`}>{CONTACT}</a>. We respond within 20 working days and may need to
        verify your identity.
      </p>
      <p>
        If you are not satisfied, you can complain to the Office of the Privacy Commissioner at{' '}
        <a href="https://privacy.org.nz" rel="noreferrer" target="_blank">
          privacy.org.nz
        </a>
        .
      </p>

      <h2>Children</h2>
      <p>
        Nova is for people aged 18 and over. We do not knowingly collect information from children.
        If you believe a child has created an account, contact us and we will remove it.
      </p>

      <h2>Changes</h2>
      <p>
        We may update this policy when the apps or the law change. We will post the new version here
        and update the date above. Material changes will be notified in the apps.
      </p>

      <h2>Contact</h2>
      <p>
        <a href={`mailto:${CONTACT}`}>{CONTACT}</a>
        <br />
        {COMPANY.phone} · {COMPANY.name}, {COMPANY_ADDRESS_LINE}
        <br />
        NZBN {COMPANY.nzbn} · Company number {COMPANY.companyNumber}
      </p>
    </LegalPage>
  )
}
