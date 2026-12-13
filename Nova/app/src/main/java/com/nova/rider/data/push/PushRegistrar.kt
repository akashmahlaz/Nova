package com.nova.rider.data.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.nova.rider.data.auth.AuthStore
import com.nova.rider.data.auth.NovaApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Registers the device's FCM token with the server after sign-in. */
object PushRegistrar {
    private const val TAG = "NovaPush"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun registerCurrentToken() {
        if (AuthStore.session == null) return
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
        messaging.token.addOnCompleteListener { task ->
            val token = task.result ?: return@addOnCompleteListener
            upload(token)
        }
    }

    fun upload(token: String) {
        if (AuthStore.session == null) return
        scope.launch {
            runCatching { NovaApi.registerPushToken(token, "rider") }
                .onFailure { Log.w(TAG, "token upload failed", it) }
        }
    }
}
