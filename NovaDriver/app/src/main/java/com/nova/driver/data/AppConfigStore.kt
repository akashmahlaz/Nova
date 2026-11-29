package com.nova.driver.data

import com.nova.driver.data.api.DriverApi

/**
 * Public settings from `GET /v1/config` (shared with the rider app): the support line and the legal
 * pages. Ops change them without shipping; a missing value just hides the action.
 */
object AppConfigStore {
    @Volatile
    private var loaded: DriverApi.AppConfig? = null

    suspend fun loadIfNeeded() {
        if (loaded != null) return
        runCatching { DriverApi.appConfig() }.onSuccess { loaded = it }
    }

    /** The support line to dial, or null when the operator hasn't set one. */
    val supportPhone: String? get() = loaded?.supportPhone?.takeIf { it.isNotBlank() }

    val supportEmail: String? get() = loaded?.supportEmail?.takeIf { it.isNotBlank() }

    val privacyUrl: String? get() = loaded?.privacyUrl?.takeIf { it.isNotBlank() }

    val termsUrl: String? get() = loaded?.termsUrl?.takeIf { it.isNotBlank() }
}
