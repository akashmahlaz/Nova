import { createFileRoute } from '@tanstack/react-router'
import { LegalPage } from '@/components/legal-page'
import { COMPANY, COMPANY_ADDRESS_LINE, POLICY_UPDATED } from '@/lib/company'

export const Route = createFileRoute('/support')({
  head: () => ({
    meta: [
      { title: 'Support — Nova Taxis' },
      {
        name: 'description',
        content:
          'Contact Nova Taxis support for help with rides, payments, accounts or driving in Invercargill and Southland.',
      },
    ],
  }),
  component: SupportPage,
})

const CONTACT = COMPANY.email

function SupportPage() {
  return (
    <LegalPage title="Support" updated={POLICY_UPDATED}>
      <p>
        Need a hand? Call or email us and a person will reply. Include the mobile number on your
        account and, for a trip issue, the date and approximate pickup time.
      </p>

      <h2>Contact</h2>
      <table>
        <tbody>
          <tr>
            <th>Phone</th>
            <td>
              <a href={`tel:${COMPANY.phoneHref}`}>{COMPANY.phone}</a>
            </td>
          </tr>
          <tr>
            <th>Email</th>
            <td>
              <a href={`mailto:${CONTACT}`}>{CONTACT}</a>
            </td>
          </tr>
          <tr>
            <th>Rides and payments</th>
            <td>Reply within 1 business day</td>
          </tr>
          <tr>
            <th>Safety concerns</th>
            <td>Call us, or mark the email subject “Safety” — triaged first</td>
          </tr>
          <tr>
            <th>Privacy requests</th>
            <td>Mark the subject “Privacy” — answered within 20 working days</td>
          </tr>
          <tr>
            <th>Hours</th>
            <td>Monday to Friday, 9am–5pm NZ time (excluding public holidays)</td>
          </tr>
          <tr>
            <th>Address</th>
            <td>{COMPANY_ADDRESS_LINE}</td>
          </tr>
        </tbody>
      </table>

      <h2>Common requests</h2>

      <h3>I was charged incorrectly</h3>
      <p>
        Send the trip date, the amount and what you expected. Fare disputes must be raised within 7
        days of the trip. Card refunds go back to the card used for that trip; cash adjustments are
        handled with you directly.
      </p>

      <h3>I left something in the vehicle</h3>
      <p>
        Contact us with the trip details and a description of the item. We will contact the driver.
        We do not guarantee that lost property can be recovered.
      </p>

      <h3>I want to delete my account</h3>
      <p>
        You can do it from Profile → Settings in the rider app, or follow the steps on{' '}
        <a href="/delete-account">Delete your account</a>. You do not need to contact support first.
      </p>

      <h3>I want to drive with Nova</h3>
      <p>
        Download Nova Driver and apply with your driver licence, passenger endorsement, vehicle
        details, certificate of fitness and insurance. All drivers are verified before their first
        trip.
      </p>

      <h3>I want to report a safety incident</h3>
      <p>
        If anyone is in immediate danger, call your local emergency number. Then contact us with the subject “Safety”, the
        trip details and what happened. We keep these reports confidential and investigate them.
      </p>

      <h3>The app will not sign me in</h3>
      <p>
        Check that you are using the same mobile number or email as your account and that you have
        signal to receive the one-time code. If the code does not arrive, wait a minute before
        requesting another, then call us and we will check the account.
      </p>

      <h2>Legal</h2>
      <ul>
        <li>
          <a href="/privacy">Privacy policy</a>
        </li>
        <li>
          <a href="/terms">Terms of service</a>
        </li>
        <li>
          <a href="/delete-account">Delete your account</a>
        </li>
      </ul>

      <h2>Company</h2>
      <p>
        {COMPANY.name} (trading as {COMPANY.tradingName})
        <br />
        {COMPANY_ADDRESS_LINE}
        <br />
        NZBN {COMPANY.nzbn} · Company number {COMPANY.companyNumber}
      </p>
    </LegalPage>
  )
}
