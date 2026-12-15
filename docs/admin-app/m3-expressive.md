# Material 3 Expressive: what Nova Desk uses and why

Sources (checked 15 Dec 2026):
- Compose Material 3 release notes: https://developer.android.com/jetpack/androidx/releases/compose-material3
- Material Design 3: https://m3.material.io

## Versions

| Library | Version used | Status |
|---|---|---|
| `androidx.compose.material3:material3` | 1.5.0 | stable, 18 Nov 2026 |
| `androidx.compose.material3:material3-adaptive-navigation-suite` | 1.5.0 | stable, same release train |
| Compose BOM | 2026.09.00 | the BOM the rider app ships with; material3 is pinned above it |

1.6.0-alpha02 (2 Dec 2026) exists but is alpha, so the app stays on 1.5.0.

## What became stable in 1.5.0 (usable without opt-in)

- Button family: `ToggleButton`, `ElevatedToggleButton`, `TonalToggleButton`, `OutlinedToggleButton`,
  `SplitButton`, `ButtonGroup` (connected button groups, with `Modifier.animateWidth`).
- Expressive text fields: `TextFieldDefaults.roundedShape`, tonal colours, `TextFieldLabelPosition`.
- `FilterChip` / `InputChip` updates, `VibrantTimePickerDialog`.
- Wavy progress: `LinearWavyProgressIndicator`, `CircularWavyProgressIndicator`.
- Floating toolbars: `HorizontalFloatingToolbar`, `FloatingToolbar`.
- Segmented `ListItem` rows.
- `MaterialTheme.motionScheme` (the old `LocalMotionScheme` is deprecated).

## Still experimental in 1.5.0 (opt-in `ExperimentalMaterial3ExpressiveApi`)

- `LoadingIndicator`, `ContainedLoadingIndicator`.
- `MaterialShapes` (Cookie, Clover, Sunny, Pill ...) and `RoundedPolygon.toShape()`.
- `AppBarWithSearch`, carousel parallax, static bottom sheet.

Nova Desk turns the opt-in on once in `app/build.gradle.kts` (same as the rider app), and keeps
experimental calls to avoidable decoration: the cookie avatar shapes and the loading indicator.

## 1.5.0 breaking changes that matter here

- `Slider` needs `onValueChange`.
- `SecureTextField` obfuscates with `TextObfuscationMode.System` by default.
- `TopAppBarDefaults` scroll behaviours take a `ScrollableState`; `isAtTop` is now `isAtStart`.

## Nova Desk tokens (from the design canvas)

Light scheme, no dynamic colour, so the brand reads the same on every phone.

| Role | Colour | Used for |
|---|---|---|
| primary | `#A33B12` coral | the desk's own actions, FAB, send |
| primaryContainer / on | `#FFDBCF` / `#3A0B00` | selected states, call sheet header |
| secondary (cobalt) | `#3549D6`, container `#DFE0FF`, on `#0A1A7A` | riders and callers |
| tertiary (volt) | `#4A6400`, container `#DDF39A`, on `#1A2400`, accent `#CFF24A` | drivers |
| error | `#BA1A1A`, container `#FFDAD6`, on `#410002` | SOS, failures |
| success (extended) | `#1B6C3A`, container `#B7F1CC`, on `#00210E` | done, online |
| caution (extended) | `#7A4A00`, container `#FFDDB0` | waiting, scheduled |
| background | `#FBF8FF` | |
| surface containers | low `#F5F2FC`, `#F3EFF7`, high `#E9E7F2`, highest `#E3E1EC` | cards, rows |
| outline / variant | `#767680` / `#C6C5D0` | |

Type: Roboto Flex, heavy weights for titles (22/26), list titles 15/20, labels 12/16, big
numbers 30 to 44. Shapes: pills for buttons and chips, 24 to 36 dp corners for cards, cookie
shapes for avatars. Motion: `MotionScheme.expressive()` springs everywhere.

## How the app applies it

- `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), shapes, typography)`.
- Big tap targets (56 dp+) on the call path, because the desk works while on the phone.
- One primary action per screen in coral; riders in cobalt, drivers in volt, so a glance at
  colour says who a row is about.
- Wavy progress for live trips, loading indicator while the server answers.
