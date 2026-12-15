package com.nova.admin.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** One screen's data: the last good value, whether a load is running, and the last error. */
@Stable
class Loaded<T> {
    var data by mutableStateOf<T?>(null)
    var loading by mutableStateOf(true)
    var error by mutableStateOf<Throwable?>(null)
    internal var tick by mutableIntStateOf(0)
    fun refresh() { tick++ }
}

/**
 * Loads [block] when the screen opens, again on [Loaded.refresh], and every [pollMs] while the
 * screen is showing (live screens poll so the desk sees new trips and drivers without tapping).
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, pollMs: Long = 0, block: suspend () -> T): Loaded<T> {
    val state = remember(*keys) { Loaded<T>() }
    LaunchedEffect(state, state.tick) {
        while (true) {
            state.loading = true
            try {
                state.data = block()
                state.error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.error = e
                if (e is ApiException && e.status == 401) SessionStore.clear()
            }
            state.loading = false
            if (pollMs <= 0) break
            delay(pollMs)
        }
    }
    return state
}
