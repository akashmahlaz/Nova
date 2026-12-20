package com.nova.admin.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay

/** Lightweight in-memory SWR cache so returning to a screen renders immediately while revalidating. */
internal object LoadCache {
    private val store = ConcurrentHashMap<String, Any?>()

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String): T? = store[key] as? T

    fun put(key: String, value: Any?) {
        if (value == null) store.remove(key) else store[key] = value
    }

    fun clear() = store.clear()
}

/** One screen's data: the last good value, whether a load is running, and the last error. */
@Stable
class Loaded<T>(initial: T? = null) {
    var data by mutableStateOf<T?>(initial)
    var loading by mutableStateOf(initial == null)
    var error by mutableStateOf<Throwable?>(null)
    internal var tick by mutableIntStateOf(0)
    fun refresh() { tick++ }
}

/**
 * Loads [block] when the screen opens (seeding from SWR cache when available so navigation has
 * zero spinner flash), again on [Loaded.refresh], and every [pollMs] while the screen is STARTED
 * (automatically pausing polling when backgrounded to save battery and bandwidth).
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, pollMs: Long = 0, block: suspend () -> T): Loaded<T> {
    val cacheKey = remember(*keys) {
        buildString {
            append(block::class.java.name)
            keys.forEach { append('|').append(it) }
        }
    }
    val state = remember(cacheKey) { Loaded<T>(LoadCache.get(cacheKey)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(state, state.tick, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                state.loading = state.data == null
                try {
                    val fresh = block()
                    state.data = fresh
                    LoadCache.put(cacheKey, fresh)
                    state.error = null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    state.error = e
                    if (e is ApiException && e.status == 401) {
                        LoadCache.clear()
                        SessionStore.clear()
                    }
                }
                state.loading = false
                if (pollMs <= 0) break
                delay(pollMs)
            }
        }
    }
    return state
}
