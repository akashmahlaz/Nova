# Responsive and adaptive layout for Nova Desk

Sources (checked 15 Dec 2026):
- Compose Material 3 Adaptive release notes: https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive
- Build adaptive navigation: https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation
- Android 17 orientation and resizability: https://developer.android.com/about/versions/17

## Window size classes

Width classes, measured on the app's window (not the screen), so split screen and desktop windows
get the right layout:

| Class | Width | Typical device | Nova Desk layout |
|---|---|---|---|
| Compact | < 600 dp | phone portrait | bottom navigation bar, one pane |
| Medium | 600 to 839 dp | foldable open, small tablet, phone landscape | navigation rail, one pane, wider cards |
| Expanded | ≥ 840 dp | tablet, desktop window | navigation rail, list and detail side by side |

Adaptive 1.2.0 added Large and Extra-large classes; the desk treats both as Expanded.

## Adaptive navigation

`NavigationSuiteScaffold` (artifact `androidx.compose.material3:material3-adaptive-navigation-suite`)
picks a bottom bar, rail or drawer from the window. The official sample:

```kotlin
val adaptiveInfo = currentWindowAdaptiveInfo()
val customNavSuiteType = with(adaptiveInfo) {
    if (windowSizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_EXPANDED_LOWER_BOUND)) {
        NavigationSuiteType.NavigationDrawer
    } else {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(adaptiveInfo)
    }
}
NavigationSuiteScaffold(
    navigationSuiteItems = { /* item(icon, label, selected, onClick) */ },
    layoutType = customNavSuiteType,
) { /* content */ }
```

Nova Desk keeps the rail on Expanded (not the drawer) because the desk only has four tabs.

To keep the build to libraries the rider app already proves in CI, the desk computes the width
class itself from `LocalWindowInfo.current.containerSize` (the same code as the rider app's
`Adaptive.kt`) and draws `NavigationBar` or `NavigationRail` itself. The behaviour matches the
suite scaffold: bar below 600 dp, rail from 600 dp.

## List and detail

Trips, Drivers, Riders, Calls and Feedback are lists whose rows open a detail. On Expanded windows
the desk shows the list and the open detail side by side (list 360 to 420 dp, detail fills the
rest), so a dispatcher on a tablet never loses their place. On Compact and Medium the detail opens
as its own screen. Material's own version of this is `ListDetailPaneScaffold` (adaptive-layout) and,
with Navigation 3, `ListDetailSceneStrategy` (adaptive-navigation3).

## Android 17: orientation and resizability are ignored on large screens

Apps that target API 37 on displays with smallest width ≥ 600 dp can no longer lock orientation
or stay unresizable: `screenOrientation`, `resizeableActivity`, `minAspectRatio`,
`maxAspectRatio` and `setRequestedOrientation()` are ignored (games and users who opt in through
settings excepted). The Android 16 opt-out is gone.

What Nova Desk does about it:
- No orientation lock, no aspect ratio limits, `resizeableActivity` left at its default.
- Every screen scrolls and reflows from 320 dp to desktop width; content keeps a readable column
  (`widthIn(max = 640.dp)`) on wide windows.
- State lives in saveable state and view models, so rotate, fold and resize keep the call sheet.
- Test with the `UNIVERSAL_RESIZABLE_BY_DEFAULT` compat flag, in a resizable emulator.

## Insets

Edge to edge is on (`enableEdgeToEdge()`); scaffolds pass `WindowInsets.safeDrawing` and the
display cutout is padded horizontally so landscape phones keep buttons clear of a punch-hole.
