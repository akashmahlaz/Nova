import { createFileRoute } from '@tanstack/react-router'
import { LegalPage } from '@/components/legal-page'
import { COMPANY, COMPANY_ADDRESS_LINE, POLICY_UPDATED } from '@/lib/company'

export const Route = createFileRoute('/delete-account')({
  head: () => ({
    meta: [
      { title: 'Delete your account — Nova Taxis' },
      {
        name: 'description',
        content:
          'How to delete your Nova or Nova Driver account, what is removed, and what we must keep by law.',
      },
    ],
  }),
  component: DeleteAccountPage,
})

const CONTACT = COMPANY.email
const DELETION_MAILTO = `mailto:${CONTACT}?subject=Account%20deletion%20request`

function DeleteAccountPage() {
  return (
    <LegalPage title="Delete your account" updated={POLICY_UPDATED}>
      <p>
        You can delete your Nova account from inside the rider app, or ask us by email. You do not
        need to contact support to start the process. Deletion is permanent once the 30-day period
        ends.
      </p>

      <h2>Delete from the rider app</h2>
      <ol>
        <li>Open Nova and sign in.</li>
        <li>
          Go to <strong>Profile</strong>, then <strong>Settings</strong>.
        </li>
        <li>
          Tap <strong>Delete account</strong>.
        </li>
        <li>
          Confirm. You will be signed out on every device and any scheduled rides will be cancelled.
        </li>
      </ol>
      <p>
        A ride that is already underway cannot be abandoned by deleting the account. Finish or
        cancel the ride first.
      </p>

      <h2>Delete by email</h2>
      <p>
        If you cannot sign in, email{' '}
        <a href={DELETION_MAILTO}>{CONTACT}</a> from the address on your account with the subject{' '}
        <strong>“Account deletion request”</strong>. Include your name and the mobile number on the
        account. We may ask you to verify your identity before scheduling the deletion.
      </p>
      <p>
        Drivers can also use this email route. Include the mobile number on the driver account and
        confirm that you have no unsettled earnings.
      </p>

      <h2>What happens, and when</h2>
      <table>
        <thead>
          <tr>
            <th>When</th>
            <th>What happens</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>Day 0</td>
            <td>
              You request deletion. We record the request, sign you out on every device and cancel
              scheduled rides. The account stops appearing in dispatch and contact matching.
            </td>
          </tr>
          <tr>
            <td>Days 0–30</td>
            <td>
              The request is in its grace period. If you change your mind, email us before day 30
              and we can stop the deletion.
            </td>
          </tr>
          <tr>
            <td>Day 30</td>
            <td>
              Your account is erased. Your profile, saved places, contacts, documents, push token
              and login are deleted. This cannot be undone.
            </td>
          </tr>
        </tbody>
      </table>

      <h2>What is deleted</h2>
      <ul>
        <li>Name, email address, mobile number and profile photo</li>
        <li>Saved places, ride preferences and booked-for contacts</li>
        <li>
          Driver documents (licence, endorsement, vehicle registration, certificate of fitness,
          insurance, vehicle photos)
        </li>
        <li>Push notification token and passkeys</li>
        <li>Bank account and tax identifiers held on your driver profile</li>
        <li>Your login credentials</li>
      </ul>

      <h2>What we may keep</h2>
      <p>
        We keep limited trip, payment and payout records for as long as tax and transport law
        requires — generally up to 7 years under the Tax Administration Act 1994. Records kept for
        legal reasons are de-identified where possible, cannot be used to sign in, and are not used
        for marketing.
      </p>

      <h2>Rider and driver on one login</h2>
      <p>
        Nova can hold a rider profile and a driver profile under one mobile number. Deleting the
        rider account removes the rider profile and the login. If you also drive, email us and ask
        for the driver profile to be removed as well.
      </p>

      <h2>Questions</h2>
      <p>
        Email <a href={`mailto:${CONTACT}`}>{CONTACT}</a> or call {COMPANY.phone}. We respond within
        20 working days. If you are not satisfied with how we handled your request, you can complain
        to the Office of the Privacy Commissioner at{' '}
        <a href="https://privacy.org.nz" rel="noreferrer" target="_blank">
          privacy.org.nz
        </a>
        .
      </p>

      <h2>Who we are</h2>
      <p>
        {`${COMPANY.name} (${COMPANY_ADDRESS_LINE}, NZBN ${COMPANY.nzbn}) operates Nova and Nova Driver.`}
      </p>
    </LegalPage>
  )
}
