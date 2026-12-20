package com.nova.admin.platform

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A phone contact with display name and phone number. */
data class PickedContact(val name: String, val phone: String)

fun hasContactsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

/**
 * Loads contacts with phone numbers directly from the device address book (requires READ_CONTACTS).
 * Deduplicated by normalized digits and sorted alphabetically so the Start Booking screen can
 * filter them instantaneously as the dispatcher types.
 */
suspend fun loadPhoneContacts(context: Context, limit: Int = 500): List<PickedContact> = withContext(Dispatchers.IO) {
    if (!hasContactsPermission(context)) return@withContext emptyList()
    val projection = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
    )
    val seen = LinkedHashSet<String>()
    val result = ArrayList<PickedContact>()
    runCatching {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.NUMBER} IS NOT NULL",
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC",
        )?.use { c ->
            val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext() && result.size < limit) {
                val phone = if (numIdx >= 0) c.getString(numIdx)?.trim().orEmpty() else ""
                if (phone.isEmpty()) continue
                val key = phone.filter { it.isDigit() || it == '+' }
                if (key.length < 4 || !seen.add(key)) continue
                val name = if (nameIdx >= 0) c.getString(nameIdx)?.trim().orEmpty() else ""
                result.add(PickedContact(name = name.ifEmpty { phone }, phone = phone))
            }
        }
    }
    result
}

/**
 * System contact picker fallback (works on all Android versions, with or without READ_CONTACTS).
 * Uses `Phone.CONTENT_URI` directly so OEM pickers return a phone-number row immediately.
 */
class PickPhoneContact : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

/** Reads name and phone from the picked contact URI (handles both Phone and Contact URIs). */
fun readPickedContact(context: Context, uri: Uri): PickedContact? = runCatching {
    val cols = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
    )
    context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val name = if (nameIdx >= 0) c.getString(nameIdx)?.trim().orEmpty() else ""
            val phone = if (numIdx >= 0) c.getString(numIdx)?.trim().orEmpty() else ""
            if (phone.isNotEmpty()) return@runCatching PickedContact(name.ifEmpty { phone }, phone)
        }
    }
    // Fallback if OEM picker returned a ContactsContract.Contacts URI instead of a Phone URI.
    if (hasContactsPermission(context)) {
        val idCols = arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME)
        context.contentResolver.query(uri, idCols, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val id = c.getString(0)
                val name = c.getString(1)?.trim().orEmpty()
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(id),
                    null,
                )?.use { p ->
                    if (p.moveToFirst()) {
                        val phone = p.getString(0)?.trim().orEmpty()
                        if (phone.isNotEmpty()) return@runCatching PickedContact(name.ifEmpty { phone }, phone)
                    }
                }
            }
        }
    }
    null
}.getOrNull()

/** Backwards-compatible wrapper used by AddRiderScreen and Desk.kt. */
object ContactPicker {
    fun intent(): Intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
    suspend fun read(context: Context, uri: Uri): PickedContact? = withContext(Dispatchers.IO) {
        readPickedContact(context, uri)
    }
}
