# Nova

Nova is a ride-hailing platform: rider and driver apps for Android and iOS, a phone-desk app for
dispatchers, an admin web dashboard, and a Rust dispatch API behind all of them.

Live endpoints: `api.novataxis.co.nz` (API), `app.novataxis.co.nz` (public site and ride tracking),
`admin.novataxis.co.nz` (dashboard).

## Apps

| Path | What it is | Stack | Package / id |
|------|------------|-------|--------------|
| `Nova/` | Rider app (Android) | Kotlin, Jetpack Compose, Material 3 Expressive, Navigation 3 | `com.nova.kiwiriders` |
| `NovaDriver/` | Driver app (Android) | Same, shares `:core:designsystem` with the rider app | `com.nova.drivers` |
| `Admin/` | Nova Desk — phone dispatch desk for bookings, drivers, money, safety | Kotlin, Jetpack Compose | `com.nova.admin` |
| `ios/` | Rider app (iOS, SwiftUI) | Swift 5, `@MainActor` by default | `ios/ios.xcodeproj` |
| `iosd/` | Driver app (iOS, SwiftUI) | Swift 5 | `iosd/iosd.xcodeproj` |
| `web/` | Admin dashboard, ride tracking links and legal pages | TanStack Start, React 19, Vite, Tailwind 4, Biome | Vercel |
| `server/` | REST + WebSocket API, dispatch engine, migrations | Rust, axum, sqlx/PostgreSQL + PostGIS, Redis | ECR `nova-server` |
| `infra/` | AWS stack: EC2 + RDS + ECR + SSM | Terraform | — |
| `docs/` | Architecture, dispatch, design and platform notes | Markdown | — |
| `store-assets/` | Play Store icon and feature graphic | HTML → PNG | — |

Android apps: `minSdk` 26, `targetSdk`/`compileSdk` 37, JDK 17.

## Architecture

```
Android / iOS apps ──┐
                     ├── HTTPS + WebSocket ──> Rust API (axum) ──> PostgreSQL 16 + PostGIS
Admin web (web/)  ───┘                              │                (rides, users, pricing,
                                                    │                 ledger, audit)
                                                    ├── Redis (driver positions, presence, OTP limits)
                                                    └── Twilio (SMS OTP), Resend (email),
                                                        Stripe (cards, payouts), FCM (push),
                                                        S3 (documents), Google Maps (search, routes)
```

The server owns matching: drivers stream position pings, the dispatch engine keeps an in-memory H3
spatial index, offers a ride on a short timer and cascades to the next driver if it is not accepted.
Trips move through `draft → searching → offered → accepted → arrived → inProgress → completed`, and
every state change is validated server-side (pickup PIN, GPS proximity, fare, ledger entries). See
`docs/arc.md` for the design notes behind this.

Schema changes are SQL migrations in `server/migrations/` (`sqlx::migrate!`), applied automatically
when the server starts, before it listens.

## Run it locally

### API (`server/`)

Needs Rust stable, PostgreSQL 16 with PostGIS, and Redis.

```bash
cd server
cp .env.example .env          # then fill in DATABASE_URL, JWT_SECRET, OTP_HMAC_SECRET, ...
cargo run                     # migrations run on startup; serves on http://0.0.0.0:3000
curl localhost:3000/health
```

`server/.env.example` documents every variable. Nothing but `DATABASE_URL` and a 32+ byte
`JWT_SECRET` is required to boot; Twilio, Resend, Stripe, FCM, S3, Maps and TURN each switch their
feature on when set and degrade cleanly when absent. For local work set `OTP_DEV_LOG=true` to log
codes instead of sending SMS.

Place lists for the pricing explorer load from GeoNames:

```bash
DATABASE_URL=postgres://localhost/nova_dev server/scripts/load_geonames.sh
```

### Android (`Nova/`, `NovaDriver/`, `Admin/`)

Open the folder in Android Studio, or from the command line:

```bash
cd Nova
./gradlew :app:assembleDebug      # APK in app/build/outputs/apk/debug
./gradlew :app:installDebug       # install on a connected phone or emulator
```

Debug builds call production so a phone never waits on a laptop. To point them at a local server,
add to `local.properties` (not committed):

```properties
nova.api.dev.url=http://10.0.2.2:3000   # emulator -> this Mac
# or nova.api.dev.url=lan              # this Mac's Wi-Fi address, port 3000
```

`MAPS_API_KEY` and `MAPS_MAP_ID` in the same file enable the Google map; without a key the app falls
back to a drawn backdrop. Release builds require `nova.api.base.url` to be `https://` and a
`release-key.jks` signing config.

### Web (`web/`)

```bash
cd web
bun install
bun run dev                       # http://localhost:3000
```

`VITE_API_BASE_URL` overrides the API origin (defaults to production). Lint and format with
`bun run check` (Biome).

### iOS (`ios/`, `iosd/`)

Open the `.xcodeproj` in Xcode and run on a simulator. The API base URL is set in
`ios/ios/Core/APIClient.swift`.

## CI and deployment

| Workflow | Trigger | Does |
|----------|---------|------|
| `android-ci.yml` | PR touching an Android app | Builds a debug APK of each app changed |
| `android-play.yml` | Push to `main`, or manual | Signs release bundles and uploads to a Play track (fastlane, versionCode = max + 1) |
| `server-deploy.yml` | PR or push touching `server/` | `cargo build`/`cargo test`; on `main` builds the image, pushes to ECR and rolls it out on EC2 |
| `ios-rider-ci.yml` | PR or push touching `ios/` | Type-checks every Swift file with the newest Xcode |
| `admin-screens.yml` | Push to `admin-design/**`, or manual | Renders design and app screens side by side for review |

The API deploys through SSM Run Command — no SSH and no AWS keys in GitHub (OIDC role). Secrets live
in SSM Parameter Store under `/nova/prod/*` and are written to `/opt/nova/.env` on each deploy; a
deploy only passes if `/health` answers, otherwise it rolls back to the previous image. Full setup,
rollback and logging notes are in [`infra/README.md`](infra/README.md). The web dashboard deploys to
Vercel from `web/` (see `web/vercel.json`).

## Documentation

- [`infra/README.md`](infra/README.md) — AWS layout, first-time setup, operating the server
- [`docs/arc.md`](docs/arc.md) — why Rust, dispatch engine, surge, ledger, edge cases
- [`docs/Architecture-research.md`](docs/Architecture-research.md) — stack decisions
- [`docs/ui-edge-to-edge-and-status-bar-guide.md`](docs/ui-edge-to-edge-and-status-bar-guide.md) — Android 15–17 edge-to-edge
- [`docs/admin-app/`](docs/admin-app/README.md) — Nova Desk screens, Material 3 Expressive and responsive notes
- [`web/README.md`](web/README.md) — TanStack Start conventions used by the dashboard

## Licence

Proprietary. Copyright (c) 2025–2026 Akashdeep Singh. All rights reserved — see [`LICENSE`](LICENSE).
