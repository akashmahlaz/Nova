# Nova Desk (admin Android app)

Nova Desk is the phone desk for Nova Taxis: a caller rings, the dispatcher books the trip in four
taps, sends it to a driver and follows it until drop-off. It also runs the office: drivers,
riders, approvals, money, fares, safety and the team.

- Code: `Admin/` (Gradle project, module `:app`, package `com.nova.admin`).
- Server: the same Nova API as the rider and driver apps (`https://api.novataxis.co.nz`), admin
  routes under `/v1/admin/*`. Only accounts with role `admin` can sign in.
- Design: canvas "Nova Desk: admin app (Android, M3 Expressive)", 54 screens.

## Research notes

- [Material 3 Expressive design system](m3-expressive.md)
- [Responsive and adaptive layouts](responsive.md)
- [Android 17 and the latest platform features](android-17.md)

## Run it locally

```bash
cd Admin
./gradlew :app:installDebug        # build and install on a connected phone or emulator
./gradlew :app:assembleDebug       # just build the APK (app/build/outputs/apk/debug)
```

Debug builds talk to production. To use a server on this Mac instead, add to
`Admin/local.properties` (not committed):

```properties
nova.api.dev.url=http://10.0.2.2:3000   # emulator -> this Mac
# or nova.api.dev.url=lan                # this Mac's Wi-Fi address, port 3000
```

Sign in with the email or phone of an admin account. The server sends a 6-digit code.

## The 54 screens

| # | Screen | What it does | Data |
|---|--------|--------------|------|
| 1 | Welcome | First intro page | local |
| 2 | Intro 2 "One call. Four taps." | How booking works | local |
| 3 | Intro 3 "Nothing slips through" | Alerts and follow-up | local |
| 4 | Sign in | Email or phone | `POST /v1/auth/otp/send` |
| 5 | Invite | Opened from a team invite; asks for the invited email | `POST /v1/auth/otp/send` |
| 6 | Verify | 6-digit code, admin role check | `POST /v1/auth/otp/verify` |
| 7 | Onboard 1 Where calls ring | Ask to be the call screening app | `RoleManager` (call screening) |
| 8 | Onboard 2 Permissions | Notifications, contacts | runtime permissions |
| 9 | Onboard 3 Your desk | Name, area, shift | `GET /v1/admin/service-areas` |
| 10 | Onboard 4 Practice call | Dry run of the call sheet, nothing is sent | local |
| 11 | Switchboard (main) | Live numbers, trips needing action, alerts | `/v1/admin/overview`, `/v1/admin/rides`, `/v1/admin/sos` |
| 12 | Incoming | Known caller card while the phone rings | `GET /v1/admin/callers` |
| 13 | Incoming (new caller) | Unknown number | `GET /v1/admin/callers` |
| 14 | Pickup | Pick-up search | `POST /v1/geo/autocomplete`, `GET /v1/geo/places/{id}` |
| 15 | Call sheet | Build the trip: pickup, drop-off, ride type, time, note | `POST /v1/rides/quote` |
| 16 | Dispatch | Choose a driver or nearest | `GET /v1/admin/dispatch/drivers` |
| 17 | Confirm | Read-back to the caller, then send | `POST /v1/admin/dispatch` |
| 18 | Trip live | Status timeline of one trip | `GET /v1/admin/rides/{id}` |
| 19 | Calls | Call log | `GET /v1/admin/calls` |
| 20 | Trips board | Live, later, done, problems | `GET /v1/admin/rides` |
| 21 | Later & repeat | Scheduled trips | `GET /v1/admin/rides?status=scheduled` |
| 22 | Problem | Rider not at pickup, no driver etc. | ride detail + actions |
| 23 | Drivers | Online, on trip, pending | `GET /v1/admin/drivers` |
| 24 | Driver profile | Car, documents, trips, status | `GET/PATCH /v1/admin/drivers/{id}` |
| 25 | Approvals | New driver checks, document review | `PATCH /v1/admin/media/{id}`, driver status |
| 26 | Riders | Accounts | `GET /v1/admin/users?role=rider` |
| 27 | Rider profile | Trips, deactivate/reactivate | `/v1/admin/users/{id}` |
| 28 | More | Everything else | local |
| 29 | Reports | Today's numbers, 7/30 day chart | `GET /v1/admin/overview` |
| 30 | Money | Takings, owed to drivers, failed payments | `GET /v1/admin/payments`, retry |
| 31 | Fares & areas | Service areas and rate cards | `/v1/admin/service-areas/*` |
| 32 | Team & roles | Admins, add a teammate | `/v1/admin/users` |
| 33 | SOS | Open safety incidents, close with note | `GET /v1/admin/sos`, close |
| 34 | Voice (AI, later) | Placeholder, behind a flag | none |
| 35 | Offline | No connection state | `ConnectivityManager` |
| 36 | Call dropped | Call ended before booking: call back, keep draft | local + `POST /v1/admin/calls` |
| 37 | No drivers | Nobody free: wait, widen, schedule | dispatch drivers |
| 38 | Trip detail | Full record, money, timeline | `GET /v1/admin/rides/{id}` |
| 39 | Cancel trip | Reason, no fee | `POST /v1/admin/dispatch/{id}/cancel` |
| 40 | Reassign | Another driver | `POST /v1/admin/rides/{id}/reassign` |
| 41 | Search | Trips, people by name or number | rides, users, drivers |
| 42 | Inbox | Alerts: SOS, support, approvals | sos, support, drivers |
| 43 | Accounts | Business accounts; Total Mobility behind a flag | flag only |
| 44 | Activity log | Who did what | `GET /v1/admin/audit` |
| 45 | Lost property | Reports and their status | `GET/PATCH /v1/admin/lost-items` |
| 46 | Feedback | Support tickets and replies | `/v1/admin/support/*` |
| 47 | Tell drivers | Message to online or all drivers | `POST /v1/admin/broadcast` |
| 48 | Queues | Who is waiting where: requests, scheduled, drivers | rides + drivers |
| 49 | Settings | Account, flags (record calls, Total Mobility, AppFunctions) | local |
| 50 | Lock call | Incoming call over the lock screen | full-screen intent notification |
| 51 | Shade Live Updates | Active trip in the status bar | `NotificationCompat` Live Update |
| 52 | Bubble | Trip in a bubble | `BubbleMetadata` |
| 53 | Contacts picker | Pick the caller from contacts | Android 17 contact picker |
| 54 | Gemini | AppFunctions, behind a flag | AppFunctions (alpha) |
