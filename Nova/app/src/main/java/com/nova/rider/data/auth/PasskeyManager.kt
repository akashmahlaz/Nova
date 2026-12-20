package com.nova.rider.data.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential

/**
 * Official Android Credential Manager wrapper for passkeys.
 *
 * Unwraps any [ContextWrapper] to obtain the foreground [Activity] so Android's biometric /
 * passkey sheet attaches cleanly to the Activity window on Android 14–17.
 */
class PasskeyManager(context: Context) {
    private val hostContext: Context = context.findActivity() ?: context
    private val manager = CredentialManager.create(hostContext)

    /**
     * Creates a new passkey for the signed-in user. [optionsJson] is the unwrapped `publicKey`
     * `PublicKeyCredentialCreationOptions` JSON from the server.
     */
    suspend fun createPasskey(optionsJson: String): String {
        val request = CreatePublicKeyCredentialRequest(requestJson = optionsJson)
        val result = manager.createCredential(
            context = hostContext,
            request = request,
        )
        val response = result as CreatePublicKeyCredentialResponse
        return response.registrationResponseJson
    }

    /**
     * Signs in with an existing passkey. [optionsJson] is the unwrapped `publicKey`
     * `PublicKeyCredentialRequestOptions` JSON from the server.
     */
    suspend fun getPasskey(optionsJson: String): String {
        val option = GetPublicKeyCredentialOption(
            requestJson = optionsJson,
            clientDataHash = null,
        )
        val request = GetCredentialRequest(
            credentialOptions = listOf(option),
        )
        val result = manager.getCredential(
            context = hostContext,
            request = request,
        )
        val credential = result.credential as PublicKeyCredential
        return credential.authenticationResponseJson
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
