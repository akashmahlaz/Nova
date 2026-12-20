package com.nova.admin.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Every Nova Desk screen. Keys are @Serializable so the back stack survives process death,
 * rotation and folding (Navigation 3 saves it with rememberNavBackStack).
 * The numbers match the 54 screens on the Nova Desk design canvas.
 */
@Serializable
sealed interface Route : NavKey

// Splash decides where to start (signed in or not, onboarded or not).
@Serializable data object Splash : Route

// 1-10 Sign in and set up
@Serializable data object Welcome : Route                       // 1
@Serializable data object Intro2 : Route                        // 2
@Serializable data object Intro3 : Route                        // 3
@Serializable data object SignIn : Route                        // 4
@Serializable data object Invite : Route                        // 5
@Serializable data class Verify(val channel: String, val destination: String) : Route // 6
@Serializable data object Onboard1 : Route                      // 7 where calls ring
@Serializable data object Onboard2 : Route                      // 8 permissions
@Serializable data object Onboard3 : Route                      // 9 your desk
@Serializable data object Onboard4 : Route                      // 10 practice call

// 11-27 Desk, calls, trips, people
@Serializable data object Desk : Route                          // 11 switchboard (tab)
@Serializable data object StartBooking : Route                  // clean passenger / contact picker step
@Serializable data class Incoming(val phone: String, val name: String = "") : Route // 12 known caller, 13 new caller
@Serializable data class Pickup(val field: String = "pickup") : Route // 14 find the pickup (or drop-off)
@Serializable data object CallSheet : Route                     // 15 call to trip
@Serializable data object Dispatch : Route                      // 16 send to a driver
@Serializable data class Confirm(val rideId: String) : Route    // 17 booked, read back
@Serializable data class TripLive(val rideId: String) : Route   // 18 live trip
@Serializable data object Calls : Route                         // 19
@Serializable data object Trips : Route                         // 20 trips board (tab)
@Serializable data object Later : Route                         // 21 later & repeat
@Serializable data class Problem(val rideId: String) : Route    // 22 rider not at pickup
@Serializable data object Drivers : Route                       // 23 (tab)
@Serializable data class DriverProfile(val driverId: String) : Route // 24
@Serializable data object Approvals : Route                     // 25
@Serializable data object Riders : Route                        // 26 (tab)
@Serializable data class RiderProfile(val userId: String? = null, val phone: String? = null) : Route // 27

// 28-49 More and the rest
@Serializable data object More : Route                          // 28
@Serializable data object Reports : Route                       // 29
@Serializable data object Money : Route                         // 30
@Serializable data object Team : Route                          // 32
@Serializable data class Sos(val incidentId: String? = null) : Route // 33
@Serializable data object Voice : Route                         // 34
@Serializable data object Offline : Route                       // 35
@Serializable data object CallDropped : Route                   // 36
@Serializable data object NoDrivers : Route                     // 37
@Serializable data class TripDetail(val rideId: String) : Route // 38
@Serializable data class CancelTrip(val rideId: String) : Route // 39
@Serializable data class Reassign(val rideId: String) : Route   // 40
@Serializable data object Search : Route                        // 41
@Serializable data object Inbox : Route                         // 42
@Serializable data object Accounts : Route                      // 43
@Serializable data object Activity : Route                      // 44
@Serializable data object LostProperty : Route                  // 45
@Serializable data object Feedback : Route                      // 46
@Serializable data class FeedbackThread(val ticketId: String) : Route
@Serializable data object Broadcast : Route                     // 47
@Serializable data object Queues : Route                        // 48
@Serializable data object Settings : Route                      // 49

// 50-54 Android system surfaces. LockCall and Bubble are separate activities; Shade is the
// Live Updates notifications (this route is their settings and preview); Contacts is the
// Android 17 contact picker; Gemini is the assistant hand-off review screen.
@Serializable data object LiveUpdates : Route                   // 51
@Serializable data object AddRider : Route                      // 53
@Serializable data class AssistantBooking(val text: String) : Route // 54

enum class DeskTab(val route: Route, val label: String) {
    Desk(com.nova.admin.navigation.Desk, "Desk"),
    Trips(com.nova.admin.navigation.Trips, "Trips"),
    Drivers(com.nova.admin.navigation.Drivers, "Drivers"),
    Riders(com.nova.admin.navigation.Riders, "Riders"),
}

/** The tab a route belongs to, so the bar or rail shows it selected; null hides the bar. */
fun Route.tab(): DeskTab? = when (this) {
    Desk -> DeskTab.Desk
    Trips -> DeskTab.Trips
    Drivers -> DeskTab.Drivers
    Riders -> DeskTab.Riders
    Calls, Inbox, More, Search -> DeskTab.Desk
    Later -> DeskTab.Trips
    Approvals -> DeskTab.Drivers
    else -> null
}
