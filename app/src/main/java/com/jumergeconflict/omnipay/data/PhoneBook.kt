package com.jumergeconflict.omnipay.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.jumergeconflict.omnipay.util.PhoneNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A name and a Bangladeshi mobile number from the phone's own contacts. */
data class PhoneEntry(val name: String, val phone: String)

/** The phone's contacts. Read only on this phone; just the numbers are sent to the server, to learn which have OmniPay. */
interface PhoneBook {
    fun allowed(): Boolean
    suspend fun read(): List<PhoneEntry>

    companion object {
        val NONE = object : PhoneBook {
            override fun allowed() = false
            override suspend fun read() = emptyList<PhoneEntry>()
        }
    }
}

class AndroidPhoneBook(private val context: Context) : PhoneBook {
    override fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    override suspend fun read(): List<PhoneEntry> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        val found = LinkedHashMap<String, PhoneEntry>() // one entry per number, the first name it is saved under
        val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        try {
            context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, columns, null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC")?.use { c ->
                while (c.moveToNext() && found.size < MAX) {
                    val name = c.getString(0)?.trim().orEmpty()
                    val phone = PhoneNumber.normalize(c.getString(1).orEmpty()) ?: continue // only Bangladeshi mobile numbers can use OmniPay
                    found.getOrPut(phone) { PhoneEntry(name.ifEmpty { phone }, phone) }
                }
            }
        } catch (_: SecurityException) { } // the permission was taken away a moment ago
        found.values.toList()
    }

    private companion object { const val MAX = 2_000 }
}
