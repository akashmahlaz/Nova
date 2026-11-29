package com.nova.rider.data

import com.nova.rider.data.auth.NovaApi

/**
 * Public settings from `GET /v1/config`: the support line and the legal pages. Loaded once per
 * launch, so ops can fix a wrong number or move the privacy policy without an app release.
 *
 * Nothing here is user data and the endpoint needs no token, so a failure is silent: the UI hides
 * the actions that need a value instead of showing a placeholder.
 */
object AppConfigStore {
    @Volatile
    private var loaded: NovaApi.AppConfig? = null

    /** Blocking; call from a coroutine. Safe to call repeatedly (one network call per launch). */
    suspend fun loadIfNeeded() {
        if (loaded != null) return
        runCatching { NovaApi.appConfig() }.onSuccess { loaded = it }
    }

    /** The support line to dial, or null when the operator hasn't set one. */
    val supportPhone: String? get() = loaded?.supportPhone?.takeIf { it.isNotBlank() }

    val supportEmail: String? get() = loaded?.supportEmail?.takeIf { it.isNotBlank() }

    val privacyUrl: String? get() = loaded?.privacyUrl?.takeIf { it.isNotBlank() }

    val termsUrl: String? get() = loaded?.termsUrl?.takeIf { it.isNotBlank() }
}
