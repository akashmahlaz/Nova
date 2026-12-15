package com.nova.admin.platform

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import com.nova.admin.data.Api
import com.nova.admin.data.DeskPrefs
import com.nova.admin.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Holds the call screening role (RoleManager.ROLE_CALL_SCREENING) when the dispatcher allows it.
 * Every call is let through untouched; Nova Desk only reads the caller's number and shows their
 * card (name, usual trip) from GET /v1/admin/callers. No call log or phone state permission.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class DeskCallScreeningService : CallScreeningService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onScreenCall(details: Call.Details) {
        // Allow the call: no block, no silence, no skipping the call log.
        respondToCall(details, CallResponse.Builder().build())
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        SessionStore.init(this)
        DeskPrefs.init(this)
        if (SessionStore.session == null || !DeskPrefs.screenCalls) return
        val number = details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
        val app = applicationContext
        scope.launch {
            val info = runCatching { Api.caller(com.nova.admin.data.Fmt.toE164(number)) }.getOrNull()
            Notifier.showIncomingCall(app, info?.phone ?: com.nova.admin.data.Fmt.toE164(number), info)
        }
    }
}
