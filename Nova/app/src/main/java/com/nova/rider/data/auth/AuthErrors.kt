package com.nova.rider.data.auth

import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException

/** Maps server and Credential Manager error codes to clear messages shown in auth & account UI. */
fun authErrorMessage(error: Throwable): String {
    if (error is CreateCredentialCancellationException || error is GetCredentialCancellationException) {
        return "Passkey setup was cancelled."
    }
    if (error is CreatePublicKeyCredentialDomException) {
        android.util.Log.e("AuthErrors", "Passkey DOM error: ${error.domError.type} — ${error.errorMessage}", error)
        val detail = error.errorMessage?.toString().orEmpty()
        return if (detail.contains("asset", ignoreCase = true) || detail.contains("validat", ignoreCase = true) || detail.contains("origin", ignoreCase = true) || detail.contains("rp", ignoreCase = true)) {
            "This build's signing key isn't verified on novataxis.co.nz/.well-known/assetlinks.json yet."
        } else {
            "Passkey couldn't be created (${error.domError.type}). Check your screen lock and try again."
        }
    }
    if (error is CreateCredentialProviderConfigurationException || error is CreateCredentialNoCreateOptionException) {
        android.util.Log.e("AuthErrors", "Passkey provider error: ${error.type} — ${error.errorMessage}", error)
        return "No passkey manager is enabled on this device. Enable Google Password Manager and a screen lock in Android Settings."
    }
    if (error is NoCredentialException) {
        return "No saved Nova passkey was found on this device."
    }
    if (error is CreateCredentialException || error is GetCredentialException) {
        android.util.Log.e("AuthErrors", "CredentialManager error: ${error.javaClass.simpleName} — ${error.message}", error)
        return error.message?.takeIf { it.isNotBlank() } ?: "Couldn't complete passkey verification. Try again."
    }
    val apiEx = error as? ApiException
    if (apiEx == null) {
        android.util.Log.e("AuthErrors", "Unexpected non-API error during auth", error)
        return "Something went wrong. Try again."
    }
    return when (apiEx.code) {
        "invalid_phone" -> "Enter a valid mobile number."
        "invalid_email" -> "Enter a valid email address."
        "invalid_code" -> "That code isn't right. Check it and try again."
        "code_expired" -> "That code has expired. Send a new one."
        "code_not_found" -> "Send a new code to continue."
        "too_many_attempts" -> "Too many wrong codes. Send a new one."
        "already_registered" -> "An account already exists for this. Log in instead."
        "account_not_found" -> "No Nova account for this. Create an account first."
        "too_many_requests" -> {
            val secs = apiEx.retryAfterSeconds
            if (secs != null && secs > 0) "Please wait ${secs}s before requesting a new code."
            else "Too many requests. Please wait a moment and try again."
        }
        "sms_not_configured", "email_not_configured", "sms_failed", "email_failed" -> "We couldn't send the code. Try again shortly."
        "passkey_invalid" -> "That passkey response wasn't valid. Try again."
        "passkey_challenge_expired" -> "That passkey request expired. Try again."
        "passkey_verification_failed" -> "Couldn't verify your passkey. Try again."
        "passkey_already_registered" -> "This passkey is already on your account."
        "passkey_options_failed" -> "Couldn't start the passkey flow. Try again."
        "account_deactivated" -> "This account has been closed. Contact support."
        "unauthorized" -> "You need to be signed in for that."
        "server_timeout" -> "The server took too long to respond. Try again."
        "server_unreachable" -> "Couldn't reach Nova's servers. Try again shortly."
        "network_error" -> "No connection. Check your internet and try again."
        else -> "Something went wrong. Try again."
    }
}
