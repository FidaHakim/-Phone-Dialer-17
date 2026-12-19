package com.example.data.repository

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.example.data.local.BlockedHistoryEntity
import com.example.data.local.BlockedNumberEntity
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.CallSummaryEntity
import com.example.data.local.ContactEntity
import com.example.data.local.DialerDao
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
data class ContactPhoneEntry(
    val number: String,
    val label: String = "Mobile"
)

@Immutable
data class ContactRichDetails(
    val firstName: String = "",
    val surname: String = "",
    val company: String = "",
    val phones: List<ContactPhoneEntry> = emptyList(),
    val email: String = "",
    val birthday: String = "",
    val address: String = "",
    val notes: String = "",
    val accountName: String = "",
    val carrierName: String = ""
)

private val repoTimeFmt = ThreadLocal.withInitial {
    SimpleDateFormat("hh:mm a", Locale.getDefault())
}

private const val TAG = "DialerRepository"

class DialerRepository(
    private val context: Context,
    private val dao: DialerDao
) {
    val callLogs: Flow<List<CallLogEntity>> = dao.observeCallLogs()
    val contacts: Flow<List<ContactEntity>> = dao.observeContacts()
    val blockedNumbers: Flow<List<BlockedNumberEntity>> = dao.observeBlockedNumbers()
    val blockedHistory: Flow<List<BlockedHistoryEntity>> = dao.observeBlockedHistory()
    val callSummaries: Flow<List<CallSummaryEntity>> = dao.observeCallSummaries()
    private val carrierCache = LruCache<String, String>(128)

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Reconciles Room cache with real Android ContactsContract and CallLog.Calls.
     * Preserves local favorites/speed-dial/whitelist assignments while keeping names,
     * numbers, photos, and call history strictly faithful to the device.
     */
    suspend fun syncDeviceContactsAndLogs(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var importedContacts = 0
        var importedLogs = 0

        if (hasContactsPermission()) {
            try {
                // First merge & prune any duplicate contacts already cached in Room
                val preExisting = dao.getAllContactsOnce()
                val dedupedExisting = reconcileDuplicateContactsInDb(preExisting)

                val existingByDeviceId = HashMap<Long, ContactEntity>(dedupedExisting.size)
                val existingByBucket = HashMap<String, MutableList<ContactEntity>>(dedupedExisting.size)
                for (c in dedupedExisting) {
                    c.deviceContactId?.let { existingByDeviceId[it] = c }
                    if (c.phoneNumber.isNotBlank()) {
                        existingByBucket
                            .getOrPut(PhoneNumberCanonicalizer.bucketKey(c.phoneNumber)) { ArrayList(2) }
                            .add(c)
                    }
                }

                val toInsert = mutableListOf<ContactEntity>()
                val toUpdate = mutableListOf<ContactEntity>()
                val seenDeviceIds = HashSet<Long>(256)
                val seenPhoneBuckets = HashMap<String, MutableList<String>>(256)

                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.STARRED,
                        ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                        ContactsContract.CommonDataKinds.Phone.TYPE
                    ),
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                    val keyIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val starIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.STARRED)
                    val photoIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI)
                    val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)

                    while (cursor.moveToNext() && seenPhoneBuckets.size < 1500) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                        val digits = PhoneNumberCanonicalizer.digitsOnly(number)
                        if (name.isBlank() || digits.isBlank()) continue

                        val devId = if (idIdx >= 0) cursor.getLong(idIdx) else null
                        if (devId != null && !seenDeviceIds.add(devId)) {
                            // Same system contact with multiple numbers/accounts; secondary numbers stay in Contact Details
                            continue
                        }

                        val bucket = PhoneNumberCanonicalizer.bucketKey(number)
                        val seenInBucket = seenPhoneBuckets.getOrPut(bucket) { ArrayList(2) }
                        if (seenInBucket.any { PhoneNumberCanonicalizer.numbersMatch(it, number) }) {
                            continue
                        }
                        seenInBucket.add(number)

                        val lookup = if (keyIdx >= 0) cursor.getString(keyIdx) else null
                        val starred = starIdx >= 0 && cursor.getInt(starIdx) == 1
                        val photo = if (photoIdx >= 0) cursor.getString(photoIdx) else null
                        val phoneType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                        val label = when (phoneType) {
                            ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
                            ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
                            else -> "Mobile"
                        }

                        val existing = devId?.let { existingByDeviceId[it] }
                            ?: existingByBucket[bucket]?.firstOrNull {
                                PhoneNumberCanonicalizer.numbersMatch(it.phoneNumber, number)
                            }
                        if (existing == null) {
                            toInsert.add(
                                ContactEntity(
                                    name = name,
                                    phoneNumber = number,
                                    label = label,
                                    isFavorite = starred,
                                    photoUri = photo,
                                    deviceContactId = devId,
                                    deviceLookupKey = lookup
                                )
                            )
                        } else {
                            val preferredNum = PhoneNumberCanonicalizer.pickPreferredNumber(existing.phoneNumber, number)
                            val mergedPhoto = photo ?: existing.photoUri
                            if (existing.name != name ||
                                existing.phoneNumber != preferredNum ||
                                existing.label != label ||
                                existing.photoUri != mergedPhoto ||
                                existing.deviceContactId != devId ||
                                existing.deviceLookupKey != lookup
                            ) {
                                toUpdate.add(
                                    existing.copy(
                                        name = name,
                                        phoneNumber = preferredNum,
                                        label = label,
                                        photoUri = mergedPhoto,
                                        deviceContactId = devId,
                                        deviceLookupKey = lookup
                                    )
                                )
                            }
                        }
                    }
                }
                if (toUpdate.isNotEmpty()) {
                    toUpdate.chunked(200).forEach { chunk ->
                        dao.updateContacts(chunk)
                    }
                }
                if (toInsert.isNotEmpty()) {
                    toInsert.chunked(200).forEach { chunk ->
                        dao.insertContacts(chunk)
                    }
                    importedContacts = toInsert.size
                }
            } catch (e: Exception) {
                Log.w(TAG, "Device contacts sync failed", e)
            }
        }

        if (hasCallLogPermission()) {
            try {
                val existingKeys = dao.getCallLogSyncKeys()
                    .mapTo(HashSet(128)) { "${normalizeNumber(it.phoneNumber)}_${it.timestampMillis}" }
                val logs = mutableListOf<CallLogEntity>()
                val timeFmt = repoTimeFmt.get() ?: SimpleDateFormat("hh:mm a", Locale.getDefault())
                context.contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(
                        CallLog.Calls.CACHED_NAME,
                        CallLog.Calls.NUMBER,
                        CallLog.Calls.TYPE,
                        CallLog.Calls.DATE,
                        CallLog.Calls.DURATION
                    ),
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                    val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                    val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                    val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                    val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                    var scannedRows = 0
                    while (cursor.moveToNext() && logs.size < 250 && scannedRows < 600) {
                        scannedRows++
                        val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                        val cachedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        val typeInt = if (typeIdx >= 0) cursor.getInt(typeIdx) else CallLog.Calls.OUTGOING_TYPE
                        val dateMs = if (dateIdx >= 0) cursor.getLong(dateIdx) else System.currentTimeMillis()
                        val duration = if (durIdx >= 0) cursor.getInt(durIdx) else 0
                        val direction = when (typeInt) {
                            CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> CallDirection.MISSED
                            CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING
                            else -> CallDirection.OUTGOING
                        }
                        val key = "${normalizeNumber(number)}_$dateMs"
                        if (number.isNotBlank() && existingKeys.add(key)) {
                            logs.add(
                                CallLogEntity(
                                    contactName = cachedName.ifBlank { number },
                                    phoneNumber = number,
                                    direction = direction.name,
                                    timestampMillis = dateMs,
                                    formattedTime = timeFmt.format(Date(dateMs)),
                                    durationSeconds = duration
                                )
                            )
                        }
                    }
                }
                if (logs.isNotEmpty()) {
                    dao.insertCallLogs(logs)
                    importedLogs = logs.size
                }
            } catch (e: Exception) {
                Log.w(TAG, "Device call log sync failed", e)
            }
        }

        importedContacts to importedLogs
    }

    suspend fun logCall(
        contactName: String,
        phoneNumber: String,
        simSlot: Int,
        direction: CallDirection,
        durationSeconds: Int,
        isHd: Boolean
    ) {
        val timeFmt = repoTimeFmt.get() ?: SimpleDateFormat("hh:mm a", Locale.getDefault())
        val now = System.currentTimeMillis()
        dao.insertCallLog(
            CallLogEntity(
                contactName = contactName.ifBlank { phoneNumber },
                phoneNumber = phoneNumber,
                simSlot = simSlot,
                isHd = isHd,
                label = "Mobile",
                direction = direction.name,
                repeatCount = 1,
                timestampMillis = now,
                formattedTime = timeFmt.format(Date(now)),
                durationSeconds = durationSeconds
            )
        )
    }

    suspend fun deleteCallLog(log: CallLogEntity) {
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_CALL_LOG
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                try {
                    context.contentResolver.delete(
                        CallLog.Calls.CONTENT_URI,
                        "${CallLog.Calls.DATE} = ?",
                        arrayOf(log.timestampMillis.toString())
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "System CallLog delete failed", e)
                }
            }
            dao.deleteCallLog(log.id)
        }
    }

    suspend fun clearCallLogs() = dao.clearCallLogs()

    suspend fun addContact(name: String, phoneNumber: String, label: String): Long = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val cleanNumber = phoneNumber.trim()
        val existingMatch = dao.getAllContactsOnce().firstOrNull {
            PhoneNumberCanonicalizer.numbersMatch(it.phoneNumber, cleanNumber)
        }
        if (existingMatch != null) {
            val merged = existingMatch.copy(
                name = cleanName.ifBlank { existingMatch.name },
                phoneNumber = PhoneNumberCanonicalizer.pickPreferredNumber(existingMatch.phoneNumber, cleanNumber),
                label = label.ifBlank { existingMatch.label }
            )
            dao.updateContact(merged)
            existingMatch.id
        } else {
            dao.insertContact(
                ContactEntity(
                    name = cleanName,
                    phoneNumber = cleanNumber,
                    label = label
                )
            )
        }
    }

    suspend fun updateContact(contact: ContactEntity) = dao.updateContact(contact)

    suspend fun deleteContact(id: Long) = dao.deleteContact(id)

    suspend fun getContactById(id: Long): ContactEntity? = withContext(Dispatchers.IO) {
        dao.getContactById(id)
    }

    suspend fun loadContactRichDetails(contact: ContactEntity): ContactRichDetails = withContext(Dispatchers.IO) {
        val parts = contact.name.trim().split(" ", limit = 2)
        var firstName = parts.getOrElse(0) { "" }
        var surname = parts.getOrElse(1) { "" }
        var company = contact.company
        var email = contact.email
        var birthday = contact.birthday
        var address = contact.address
        var notes = contact.notes
        var accountName = contact.accountName
        val phones = mutableListOf<ContactPhoneEntry>()

        if (hasContactsPermission() && contact.deviceContactId != null) {
            try {
                context.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.Data.DATA1,
                        ContactsContract.Data.DATA2,
                        ContactsContract.Data.DATA3,
                        ContactsContract.Data.DATA4
                    ),
                    "${ContactsContract.Data.CONTACT_ID} = ?",
                    arrayOf(contact.deviceContactId.toString()),
                    null
                )?.use { cursor ->
                    val mimeIdx = cursor.getColumnIndex(ContactsContract.Data.MIMETYPE)
                    val d1Idx = cursor.getColumnIndex(ContactsContract.Data.DATA1)
                    val d2Idx = cursor.getColumnIndex(ContactsContract.Data.DATA2)
                    val d3Idx = cursor.getColumnIndex(ContactsContract.Data.DATA3)
                    val d4Idx = cursor.getColumnIndex(ContactsContract.Data.DATA4)

                    while (cursor.moveToNext()) {
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        val d1 = if (d1Idx >= 0) cursor.getString(d1Idx).orEmpty() else ""
                        val d2 = if (d2Idx >= 0) cursor.getString(d2Idx).orEmpty() else ""
                        val d3 = if (d3Idx >= 0) cursor.getString(d3Idx).orEmpty() else ""
                        val d4 = if (d4Idx >= 0) cursor.getString(d4Idx).orEmpty() else ""

                        when (mime) {
                            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                                if (d2.isNotBlank()) firstName = d2
                                if (d3.isNotBlank()) surname = d3
                            }
                            ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                                if (company.isBlank() && d1.isNotBlank()) company = d1
                            }
                            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE -> {
                                if (email.isBlank() && d1.isNotBlank()) email = d1
                            }
                            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE -> {
                                if (address.isBlank() && d1.isNotBlank()) address = d1
                            }
                            ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                                if (notes.isBlank() && d1.isNotBlank()) notes = d1
                            }
                            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE -> {
                                if (birthday.isBlank() && d1.isNotBlank() &&
                                    d2 == ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()
                                ) {
                                    birthday = d1
                                }
                            }
                            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> {
                                if (d1.isNotBlank()) {
                                    val lbl = when (d2.toIntOrNull()) {
                                        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
                                        ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
                                        else -> "Mobile"
                                    }
                                    if (phones.none { PhoneNumberCanonicalizer.numbersMatch(it.number, d1) }) {
                                        phones.add(ContactPhoneEntry(d1, lbl))
                                    }
                                }
                            }
                        }
                    }
                }

                if (accountName.isBlank()) {
                    context.contentResolver.query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME),
                        "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                        arrayOf(contact.deviceContactId.toString()),
                        null
                    )?.use { rawCursor ->
                        if (rawCursor.moveToFirst()) {
                            accountName = rawCursor.getString(0).orEmpty()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Extended contact query failed", e)
            }
        }

        if (phones.isEmpty() && contact.phoneNumber.isNotBlank()) {
            phones.add(ContactPhoneEntry(contact.phoneNumber, contact.label))
        }

        ContactRichDetails(
            firstName = firstName,
            surname = surname,
            company = company,
            phones = phones,
            email = email,
            birthday = birthday,
            address = address,
            notes = notes,
            accountName = accountName.ifBlank { "Device storage" },
            carrierName = resolveCarrierName(contact.phoneNumber)
        )
    }

    fun resolveCarrierName(phoneNumber: String): String {
        val cleaned = phoneNumber.trim()
        if (cleaned.isEmpty()) return ""
        carrierCache.get(cleaned)?.let { return it }
        val resolved = try {
            val util = PhoneNumberUtil.getInstance()
            val locale = Locale.getDefault()
            val defaultRegion = when {
                cleaned.startsWith("01") && cleaned.length == 11 -> "BD"
                locale.country.length == 2 -> locale.country
                else -> "US"
            }
            val parsed = util.parse(cleaned, defaultRegion)
            PhoneNumberToCarrierMapper.getInstance().getNameForNumber(parsed, Locale.ENGLISH).orEmpty()
        } catch (_: Throwable) {
            ""
        }
        carrierCache.put(cleaned, resolved)
        return resolved
    }

    suspend fun saveFullContact(
        existing: ContactEntity?,
        firstName: String,
        surname: String,
        company: String,
        phones: List<ContactPhoneEntry>,
        email: String,
        birthday: String,
        address: String,
        notes: String,
        tagLabel: String?,
        photoUri: String?,
        isFavorite: Boolean,
        callingCardTheme: Int,
        accountName: String
    ): Long = withContext(Dispatchers.IO) {
        val fullName = listOf(firstName.trim(), surname.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifBlank { phones.firstOrNull()?.number ?: "Unnamed" }
        val primary = phones.firstOrNull { it.number.isNotBlank() }
        val primaryNumber = primary?.number?.trim().orEmpty()
        val primaryLabel = primary?.label ?: "Mobile"

        val matchedExisting = existing ?: dao.getAllContactsOnce().firstOrNull {
            primaryNumber.isNotBlank() && PhoneNumberCanonicalizer.numbersMatch(it.phoneNumber, primaryNumber)
        }

        val updated = if (matchedExisting != null) {
            matchedExisting.copy(
                name = fullName,
                phoneNumber = primaryNumber.ifBlank { matchedExisting.phoneNumber },
                label = primaryLabel,
                isFavorite = isFavorite || matchedExisting.isFavorite,
                tagLabel = tagLabel?.takeIf { it.isNotBlank() } ?: matchedExisting.tagLabel,
                photoUri = photoUri ?: matchedExisting.photoUri,
                company = company.trim().ifBlank { matchedExisting.company },
                email = email.trim().ifBlank { matchedExisting.email },
                birthday = birthday.trim().ifBlank { matchedExisting.birthday },
                address = address.trim().ifBlank { matchedExisting.address },
                notes = notes.trim().ifBlank { matchedExisting.notes },
                callingCardTheme = callingCardTheme,
                accountName = accountName
            ).also { dao.updateContact(it) }
        } else {
            val entity = ContactEntity(
                name = fullName,
                phoneNumber = primaryNumber,
                label = primaryLabel,
                isFavorite = isFavorite,
                tagLabel = tagLabel?.takeIf { it.isNotBlank() },
                photoUri = photoUri,
                company = company.trim(),
                email = email.trim(),
                birthday = birthday.trim(),
                address = address.trim(),
                notes = notes.trim(),
                callingCardTheme = callingCardTheme,
                accountName = accountName
            )
            val insertedId = dao.insertContact(entity)
            entity.copy(id = insertedId)
        }

        // Also sync display name / favorite back to system ContactsContract if permitted
        if (updated.deviceContactId != null &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                val starValues = ContentValues().apply {
                    put(ContactsContract.Contacts.STARRED, if (isFavorite) 1 else 0)
                }
                context.contentResolver.update(
                    ContactsContract.Contacts.CONTENT_URI,
                    starValues,
                    "${ContactsContract.Contacts._ID} = ?",
                    arrayOf(updated.deviceContactId.toString())
                )
                val ops = arrayListOf<ContentProviderOperation>()
                ops.add(
                    ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                        .withSelection(
                            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                            arrayOf(
                                updated.deviceContactId.toString(),
                                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                            )
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, firstName.trim())
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, surname.trim())
                        .build()
                )
                context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            } catch (e: Exception) {
                Log.w(TAG, "Device ContactsContract update skipped", e)
            }
        }

        updated.id
    }

    suspend fun assignSpeedDial(digit: Int, contact: ContactEntity?) {
        val existing = dao.getContactBySpeedDial(digit)
        if (existing != null && existing.id != contact?.id) {
            dao.updateContact(existing.copy(speedDialDigit = null))
        }
        if (contact != null) {
            dao.updateContact(contact.copy(speedDialDigit = digit))
        }
    }

    suspend fun addBlockedNumber(phoneNumber: String, label: String = "Manual") {
        if (phoneNumber.isNotBlank()) {
            dao.insertBlockedNumber(
                BlockedNumberEntity(phoneNumber = phoneNumber.trim(), label = label)
            )
        }
    }

    suspend fun removeBlockedNumber(id: Long) = dao.deleteBlockedNumber(id)

    suspend fun recordBlockedAttempt(phoneNumber: String, reason: String, type: String = "CALL") {
        dao.insertBlockedHistory(
            BlockedHistoryEntity(
                phoneNumber = phoneNumber,
                reason = reason,
                type = type
            )
        )
    }

    suspend fun insertCallSummary(summary: CallSummaryEntity): Long = dao.insertCallSummary(summary)

    suspend fun updateCallSummaryNote(id: Long, note: String) = dao.updateCallSummaryNote(id, note)

    suspend fun deleteCallSummary(id: Long) = dao.deleteCallSummary(id)

    private suspend fun reconcileDuplicateContactsInDb(rawContacts: List<ContactEntity>): List<ContactEntity> {
        if (rawContacts.size <= 1) return rawContacts
        val deduped = PhoneNumberCanonicalizer.deduplicateContacts(rawContacts)
        if (deduped.size == rawContacts.size) return rawContacts

        val keptById = deduped.associateBy { it.id }
        val originalById = rawContacts.associateBy { it.id }
        val toUpdate = ArrayList<ContactEntity>()
        val toDeleteIds = ArrayList<Long>()

        for (winner in deduped) {
            val orig = originalById[winner.id]
            if (orig != null && orig != winner) {
                toUpdate.add(winner)
            }
        }
        for (orig in rawContacts) {
            if (!keptById.containsKey(orig.id)) {
                toDeleteIds.add(orig.id)
            }
        }
        if (toUpdate.isNotEmpty()) {
            dao.updateContacts(toUpdate)
        }
        if (toDeleteIds.isNotEmpty()) {
            toDeleteIds.chunked(200).forEach { chunk ->
                dao.deleteContactsByIds(chunk)
            }
        }
        return deduped
    }

    private fun normalizeNumber(raw: String): String = PhoneNumberCanonicalizer.digitsOnly(raw)
}
