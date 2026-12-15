package com.nova.admin.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Contact picker. Apps that target Android 17 get the new system contact picker for
 * Intent.ACTION_PICK automatically, and the app sees only the one contact the dispatcher picks,
 * with no READ_CONTACTS permission (developer.android.com/about/versions/17/features/contact-picker).
 */
object ContactPicker {
    fun intent(): Intent = Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)

    data class Picked(val name: String, val phone: String)

    suspend fun read(context: Context, uri: Uri): Picked? = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val name = c.getString(c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)) ?: ""
                val phone = c.getString(c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)) ?: ""
                Picked(name, phone)
            }
        }.getOrNull()
    }
}
