package com.nova.admin.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/** Thin wrapper over the Navigation 3 back stack so screens never touch the list directly. */
@Stable
class Navigator(private val backStack: NavBackStack<NavKey>) {
    val current: Route? get() = backStack.lastOrNull() as? Route

    fun go(route: Route) { backStack.add(route) }

    operator fun contains(route: Route): Boolean = backStack.contains(route)

    /** Go back to [route] if it is on the stack, otherwise put it in place of the current screen. */
    fun backToOrReplace(route: Route) { if (route in this) popTo(route) else replaceTop(route) }

    fun back() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }

    fun replaceTop(route: Route) {
        if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
        backStack.add(route)
    }

    fun reset(route: Route) {
        backStack.clear()
        backStack.add(route)
    }

    fun popTo(route: Route) {
        val index = backStack.lastIndexOf(route)
        if (index >= 0) {
            while (backStack.lastIndex > index) backStack.removeAt(backStack.lastIndex)
        } else reset(route)
    }

    /** Tab switch: Desk stays the root, the chosen tab sits above it. */
    fun tab(tab: DeskTab) {
        backStack.clear()
        backStack.add(Desk)
        if (tab.route != Desk) backStack.add(tab.route)
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No Navigator") }
