# Android 17 and the latest platform features for Nova Desk

Sources (checked 15 Dec 2026):
- Android 17 features: https://developer.android.com/about/versions/17/features
- Android 17 summary and behaviour changes: https://developer.android.com/about/versions/17
- Contact picker: https://developer.android.com/about/versions/17/features/contact-picker
- Live Updates: https://developer.android.com/develop/ui/views/notifications/live-update
- Progress-centric notifications: https://developer.android.com/about/versions/16/features/progress-centric-notifications
- androidx.core releases: https://developer.android.com/jetpack/androidx/releases/core

## Where the platform is

- Android 17 (API 37) is stable (June 2026); 17 QPR2 came out in November 2026.
- Android 18 Beta 1 (API 38) came out on 3 December 2026. Nova Desk targets 37 and does not build
  against a beta SDK, so Play uploads keep working.
- androidx.core: 1.19.1 stable, 1.20.0-rc01 (2 Dec 2026). `core-ktx` is now an empty artifact;
  the Kotlin extensions moved into `core`.

## Features the desk uses

### Live Updates (promoted ongoing notifications)
A trip the desk is following shows as a Live Update chip in the status bar with a progress bar
(booked, driver on the way, arrived, on trip, done). Requirements from the official page:
ongoing, `setRequestPromotedOngoing(true)`, a content title, `POST_PROMOTED_NOTIFICATIONS` in the
manifest, no custom views, not colourised, not a group summary, channel importance above MIN.
`NotificationManagerCompat.canPostPromotedNotifications()` (core 1.17+) tells whether the user
allows it; if not, the desk opens `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`.
`NotificationCompat.ProgressStyle` (core 1.17) draws the segments and points. Android 17 adds
semantic colours for the text (`Notification.createSemanticStyleAnnotation`, INFO / SAFE /
CAUTION / DANGER); the desk uses CAUTION for a late driver and DANGER only for SOS.

### Contact picker (Android 17)
"Pick from contacts" on the call sheet uses the new system contact picker. The app asks only
for the phone number, gets a session URI back and reads it once; no `READ_CONTACTS` permission.
Intent: `ACTION_PICK on the Contacts content URI (apps targeting Android 17 get the new system contact picker automatically)` with
`EXTRA_PICK_CONTACTS_REQUESTED_DATA_FIELDS` = phone. On older Android the app falls back to
`Intent.ACTION_PICK` on `Phone.CONTENT_URI`, which also needs no permission.

### Call screening (where calls ring)
The desk phone is the dispatcher's own phone. With the user's consent the app holds the
call screening role (`RoleManager.ROLE_CALL_SCREENING`), and `CallScreeningService` hands it the
number of each incoming call. The app never blocks or answers calls; it lets every call through
and shows who is calling (known rider, trips, usual pickup) from `GET /v1/admin/callers`. No call
log or phone state permission is needed.

### Bubbles
A trip being followed can float as a bubble (`NotificationCompat.BubbleMetadata`) over other
apps, so the dispatcher can watch it while on the phone.

### Full-screen incoming card over the lock screen
The incoming-caller card uses a full-screen intent notification (`USE_FULL_SCREEN_INTENT`),
which Android 14+ limits to calling and alarm apps; on phones where the system does not grant
it, the same card shows as a heads-up notification.

### Predictive back, edge to edge
`android:enableOnBackInvokedCallback="true"`, Navigation 3's back stack handles predictive back.

## Features documented but behind a flag (off by default)

- AppFunctions (Gemini can ask the desk "how many trips are live"): the Jetpack library is alpha
  and Gemini's side is in private preview, so the Gemini screen is a preview behind the
  `appfunctions` flag in Settings and does not register any functions.
- Jetpack Telecom `CallsManager` (VoIP calls inside the app): needed only if Nova moves the desk
  line into the app (for example through Twilio Voice). The current desk line is the phone's own,
  so it is not used.
- Call recording: needs a decision from Nova (consent wording, retention). The switch exists in
  Settings, is off, and nothing is recorded either way.
- Total Mobility accounts: only if Nova joins the scheme; the Accounts screen shows the card behind
  a flag.

## Other Android 17 items checked

- Handoff (`Activity.setHandoffEnabled`): continue on another device. Not used yet.
- ProfilingManager triggers, ECH, advanced protection mode, PQC signing: no app changes needed.
- SMS OTP: Android 17 delays some SMS codes up to 3 hours for apps that read SMS. The desk signs
  in with email first and never reads SMS, so it is not affected.
