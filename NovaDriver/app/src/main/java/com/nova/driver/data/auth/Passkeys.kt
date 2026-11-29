package com.nova.driver.data.auth

import android.content.Context
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.nova.driver.data.api.ApiException
import com.nova.driver.data.api.DriverApi
import com.nova.driver.data.api.Session

/**
 * Passkeys through Android Credential Manager (the system sheet), against the same Nova passkey
 * server as the rider app. [context] must be the Activity so the sheet opens on top of it.
 */
object Passkeys {
    /** Signs in with a passkey saved on this phone. Null when the driver closed the sheet. */
    suspend fun signIn(context: Context): Session? {
        val (options, state) = DriverApi.passkeyLoginOptions()
        val result = try {
            CredentialManager.create(context).getCredential(context, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(options))))
        } catch (e: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            throw ApiException("no_passkey")
        } catch (e: androidx.credentials.exceptions.GetCredentialException) {
            throw ApiException("passkey_unavailable")
        }
        val credential = result.credential as? PublicKeyCredential ?: throw ApiException("passkey_invalid")
        return DriverApi.passkeyLoginVerify(credential.authenticationResponseJson, state)
    }

    /** Saves a new passkey for the signed-in driver. False when they closed the sheet. */
    suspend fun create(context: Context): Boolean {
        val options = DriverApi.passkeyRegisterOptions()
        val response = try {
            CredentialManager.create(context).createCredential(context, CreatePublicKeyCredentialRequest(options)) as CreatePublicKeyCredentialResponse
        } catch (e: CreateCredentialCancellationException) {
            return false
        } catch (e: androidx.credentials.exceptions.CreateCredentialException) {
            throw ApiException("passkey_unavailable")
        }
        DriverApi.passkeyRegisterVerify(response.registrationResponseJson)
        return true
    }
}
