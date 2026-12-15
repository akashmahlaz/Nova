package com.nova.admin.platform

import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.nova.admin.data.Api
import com.nova.admin.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Sends this phone's FCM token to the server after sign-in (server keeps it for admins only). */
object DeskPush {
    private const val TAG = "NovaDeskPush"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun registerCurrentToken() {
        if (SessionStore.session == null) return
        // No google-services.json in the build: Firebase isn't set up, so there's nothing to register.
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
        messaging.token.addOnCompleteListener { task ->
            if (!task.isSuccessful) { Log.w(TAG, "no FCM token", task.exception); return@addOnCompleteListener }
            upload(task.result ?: return@addOnCompleteListener)
        }
    }

    fun upload(token: String) {
        if (SessionStore.session == null) return
        scope.launch {
            runCatching { Api.registerPushToken(token) }.onFailure { Log.w(TAG, "token upload failed", it) }
        }
    }
}
