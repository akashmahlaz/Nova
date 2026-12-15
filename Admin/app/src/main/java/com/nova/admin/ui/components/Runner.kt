package com.nova.admin.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.nova.admin.data.friendly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The app-wide snackbar, shown above the bottom bar. */
val LocalSnack = staticCompositionLocalOf { SnackbarHostState() }

/** Runs one action at a time for a screen: shows busy state and a snackbar on success or error. */
@Stable
class Runner(private val scope: CoroutineScope, private val snack: SnackbarHostState) {
    var busy by mutableStateOf(false)
        private set

    fun say(message: String) { scope.launch { snack.showSnackbar(message) } }

    fun run(success: String? = null, onError: (Throwable) -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                block()
                if (success != null) snack.showSnackbar(success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onError(e)
                snack.showSnackbar(e.friendly())
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberRunner(): Runner {
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    return remember(scope, snack) { Runner(scope, snack) }
}
