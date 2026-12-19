package com.nova.driver.data.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.nova.driver.data.auth.AuthStore
import com.nova.driver.data.api.DriverApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Registers and unregisters the driver's FCM token with the server. */
object PushRegistrar {
    private const val TAG = "NovaPush"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun registerCurrentToken() {
        if (AuthStore.session == null) return
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
        // Server FCM HTTP v1 payload (server/src/push.rs) targets "token"; stay on token until server migrates to FID.
        @Suppress("DEPRECATION")
        messaging.token.addOnCompleteListener { task ->
            val token = runCatching { task.result }.getOrNull() ?: return@addOnCompleteListener
            upload(token)
        }
    }

    fun upload(token: String) {
        if (AuthStore.session == null) return
        scope.launch {
            runCatching { DriverApi.registerPushToken(token, "driver") }
                .onFailure { Log.w(TAG, "token upload failed", it) }
        }
    }

    /** Best-effort removal on logout so another driver signing in on this phone won't get prior pushes. */
    suspend fun unregisterCurrentToken() {
        if (AuthStore.session == null) return
        @Suppress("DEPRECATION")
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull() ?: return
        withContext(Dispatchers.IO) {
            runCatching { DriverApi.unregisterPushToken(token, "driver") }
                .onFailure { Log.w(TAG, "token unregister failed", it) }
        }
    }
}
