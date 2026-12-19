package com.example.data.repository

import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity

data class ConsolidatedCallLog(
    val representative: CallLogEntity,
    val resolvedName: String,
    val totalCount: Int,
    val normalizedDigits: String
)

/**
 * Shared phone number and contact deduplication utility so Sync, Room DB,
 * Recents Call Logs, Contacts Tab, and T9 Search apply one consistent rule.
 */
object PhoneNumberCanonicalizer {

    fun digitsOnly(raw: String): String = raw.filter { it in '0'..'9' }

    /**
     * Generates a fast O(1) hash bucket key for indexing phone numbers before
     * running exact/suffix comparison via [numbersMatch].
     */
    fun bucketKey(raw: String): String {
        val d = digitsOnly(raw)
        if (d.isEmpty()) return "RAW:${raw.trim().lowercase()}"
        return if (d.length >= 7) "L7:${d.takeLast(7)}" else "EXACT:$d"
    }

    /**
     * Matches two phone numbers even when one includes country code (+880 / +1),
     * leading zero (017...), or punctuation/spaces while avoiding false positives
     * on short service codes (< 7 digits).
     */
    fun numbersMatch(a: String, b: String): Boolean {
        val da = digitsOnly(a)
        val db = digitsOnly(b)
        if (da.isEmpty() || db.isEmpty()) {
            return da.isEmpty() && db.isEmpty() && a.trim().equals(b.trim(), ignoreCase = true)
        }
        if (da == db) return true
        val minLen = minOf(da.length, db.length)
        if (minLen < 7) return false
        val suffixLen = minOf(10, minLen)
        return da.takeLast(suffixLen) == db.takeLast(suffixLen)
    }

    fun buildContactPhoneIndex(contacts: List<ContactEntity>): Map<String, List<ContactEntity>> {
        if (contacts.isEmpty()) return emptyMap()
        val index = HashMap<String, MutableList<ContactEntity>>(contacts.size)
        for (c in contacts) {
            if (c.phoneNumber.isBlank()) continue
            index.getOrPut(bucketKey(c.phoneNumber)) { ArrayList(2) }.add(c)
        }
        return index
    }

    fun findMatchingContact(
        phoneNumber: String,
        contactIndex: Map<String, List<ContactEntity>>
    ): ContactEntity? {
        if (phoneNumber.isBlank() || contactIndex.isEmpty()) return null
        val candidates = contactIndex[bucketKey(phoneNumber)] ?: return null
        return candidates.firstOrNull { numbersMatch(it.phoneNumber, phoneNumber) }
    }

    /**
     * Groups call log entries with matching canonical phone numbers (e.g. "+15550148"
     * and "5550148", or "+88017..." and "017...") into one consolidated entry ordered
     * by most recent call, summing repeat counts and resolving the cleanest contact name.
     */
    fun consolidateCallLogs(
        logs: List<CallLogEntity>,
        contacts: List<ContactEntity> = emptyList(),
        missedOnly: Boolean = false
    ): List<ConsolidatedCallLog> {
        if (logs.isEmpty()) return emptyList()
        val contactIndex = buildContactPhoneIndex(contacts)

        class MutableGroup(
            var representative: CallLogEntity,
            var resolvedName: String,
            var totalCount: Int,
            val normDigits: String
        )

        val groups = ArrayList<MutableGroup>(logs.size)
        val bucketToGroupIndices = HashMap<String, MutableList<Int>>(logs.size)

        for (item in logs) {
            if (missedOnly && item.direction != CallDirection.MISSED.name) continue

            val bucket = bucketKey(item.phoneNumber)
            val normDigits = digitsOnly(item.phoneNumber)
            val candidates = bucketToGroupIndices[bucket]
            var matchedGroupIdx: Int? = null
            if (candidates != null) {
                for (gIdx in candidates) {
                    if (numbersMatch(groups[gIdx].representative.phoneNumber, item.phoneNumber)) {
                        matchedGroupIdx = gIdx
                        break
                    }
                }
            }

            val savedContact = findMatchingContact(item.phoneNumber, contactIndex)
            val itemDisplayCandidate = item.contactName.trim()
            val itemHasRealName = itemDisplayCandidate.isNotBlank() &&
                digitsOnly(itemDisplayCandidate) != normDigits &&
                !numbersMatch(itemDisplayCandidate, item.phoneNumber)

            if (matchedGroupIdx != null) {
                val grp = groups[matchedGroupIdx]
                grp.totalCount += item.repeatCount.coerceAtLeast(1)
                if (item.timestampMillis > grp.representative.timestampMillis) {
                    grp.representative = item
                }
                val currentHasRealName = grp.resolvedName.isNotBlank() &&
                    digitsOnly(grp.resolvedName) != grp.normDigits &&
                    !numbersMatch(grp.resolvedName, grp.representative.phoneNumber)
                if (savedContact != null && savedContact.name.isNotBlank()) {
                    grp.resolvedName = savedContact.name
                } else if (!currentHasRealName && itemHasRealName) {
                    grp.resolvedName = itemDisplayCandidate
                }
            } else {
                val initialName = savedContact?.name?.takeIf { it.isNotBlank() }
                    ?: itemDisplayCandidate.ifBlank { item.phoneNumber }
                val gIdx = groups.size
                groups.add(
                    MutableGroup(
                        representative = item,
                        resolvedName = initialName,
                        totalCount = item.repeatCount.coerceAtLeast(1),
                        normDigits = normDigits
                    )
                )
                bucketToGroupIndices.getOrPut(bucket) { ArrayList(2) }.add(gIdx)
            }
        }

        return groups.map { grp ->
            val updatedRep = grp.representative.copy(
                contactName = grp.resolvedName,
                repeatCount = grp.totalCount
            )
            ConsolidatedCallLog(
                representative = updatedRep,
                resolvedName = grp.resolvedName,
                totalCount = grp.totalCount,
                normalizedDigits = grp.normDigits
            )
        }
    }

    /**
     * Collapses duplicate [ContactEntity] items into single unified contacts in O(N) time.
     * Matches duplicates by:
     * 1. Same non-null [ContactEntity.deviceContactId]
     * 2. Matching phone numbers via [numbersMatch]
     * Preserves favorites, whitelist flags, speed dial digits, photos, and metadata.
     */
    fun deduplicateContacts(contacts: List<ContactEntity>): List<ContactEntity> {
        if (contacts.size <= 1) return contacts
        val merged = ArrayList<ContactEntity>(contacts.size)
        val byDeviceId = HashMap<Long, Int>(contacts.size)
        val byPhoneBucket = HashMap<String, MutableList<Int>>(contacts.size)

        for (candidate in contacts) {
            var existingIdx: Int? = candidate.deviceContactId?.let { byDeviceId[it] }
            val bucket = if (candidate.phoneNumber.isNotBlank()) bucketKey(candidate.phoneNumber) else null
            if (existingIdx == null && bucket != null) {
                val bucketIndices = byPhoneBucket[bucket]
                if (bucketIndices != null) {
                    for (idx in bucketIndices) {
                        if (numbersMatch(merged[idx].phoneNumber, candidate.phoneNumber)) {
                            existingIdx = idx
                            break
                        }
                    }
                }
            }

            if (existingIdx != null) {
                val current = merged[existingIdx]
                val combined = mergePair(current, candidate)
                merged[existingIdx] = combined
                combined.deviceContactId?.let { byDeviceId[it] = existingIdx }
                if (combined.phoneNumber.isNotBlank()) {
                    val combinedBucket = bucketKey(combined.phoneNumber)
                    byPhoneBucket.getOrPut(combinedBucket) { ArrayList(2) }.let { list ->
                        if (!list.contains(existingIdx)) list.add(existingIdx)
                    }
                }
            } else {
                val newIdx = merged.size
                merged.add(candidate)
                candidate.deviceContactId?.let { byDeviceId[it] = newIdx }
                if (bucket != null) {
                    byPhoneBucket.getOrPut(bucket) { ArrayList(2) }.add(newIdx)
                }
            }
        }
        return merged
    }

    fun mergePair(a: ContactEntity, b: ContactEntity): ContactEntity {
        val aScore = richnessScore(a)
        val bScore = richnessScore(b)
        val primary = if (aScore >= bScore) a else b
        val secondary = if (aScore >= bScore) b else a

        val bestName = when {
            primary.name.isNotBlank() && digitsOnly(primary.name) != digitsOnly(primary.phoneNumber) -> primary.name
            secondary.name.isNotBlank() && digitsOnly(secondary.name) != digitsOnly(secondary.phoneNumber) -> secondary.name
            else -> primary.name.ifBlank { secondary.name }
        }
        val bestNumber = pickPreferredNumber(primary.phoneNumber, secondary.phoneNumber)

        return primary.copy(
            name = bestName,
            phoneNumber = bestNumber,
            label = primary.label.ifBlank { secondary.label }.ifBlank { "Mobile" },
            isFavorite = primary.isFavorite || secondary.isFavorite,
            speedDialDigit = primary.speedDialDigit ?: secondary.speedDialDigit,
            isWhitelisted = primary.isWhitelisted || secondary.isWhitelisted,
            tagLabel = primary.tagLabel?.takeIf { it.isNotBlank() } ?: secondary.tagLabel?.takeIf { it.isNotBlank() },
            photoUri = primary.photoUri?.takeIf { it.isNotBlank() } ?: secondary.photoUri?.takeIf { it.isNotBlank() },
            deviceContactId = primary.deviceContactId ?: secondary.deviceContactId,
            deviceLookupKey = primary.deviceLookupKey?.takeIf { it.isNotBlank() } ?: secondary.deviceLookupKey?.takeIf { it.isNotBlank() },
            company = primary.company.ifBlank { secondary.company },
            email = primary.email.ifBlank { secondary.email },
            birthday = primary.birthday.ifBlank { secondary.birthday },
            address = primary.address.ifBlank { secondary.address },
            notes = mergeNotes(primary.notes, secondary.notes),
            callingCardTheme = if (primary.callingCardTheme != 0) primary.callingCardTheme else secondary.callingCardTheme,
            preferredSimSlot = if (primary.preferredSimSlot != 0) primary.preferredSimSlot else secondary.preferredSimSlot,
            sendToVoicemail = primary.sendToVoicemail || secondary.sendToVoicemail,
            accountName = primary.accountName.ifBlank { secondary.accountName },
            ringtoneName = primary.ringtoneName.ifBlank { secondary.ringtoneName }
        )
    }

    fun pickPreferredNumber(a: String, b: String): String {
        val ca = a.trim()
        val cb = b.trim()
        if (ca.isBlank()) return cb
        if (cb.isBlank()) return ca
        // Prefer international (+) format or fuller digit count when representing the same number
        if (ca.startsWith("+") && !cb.startsWith("+")) return ca
        if (cb.startsWith("+") && !ca.startsWith("+")) return cb
        return if (digitsOnly(ca).length >= digitsOnly(cb).length) ca else cb
    }

    private fun mergeNotes(a: String, b: String): String {
        val ta = a.trim()
        val tb = b.trim()
        return when {
            ta.isEmpty() -> tb
            tb.isEmpty() -> ta
            ta.equals(tb, ignoreCase = true) -> ta
            ta.contains(tb, ignoreCase = true) -> ta
            tb.contains(ta, ignoreCase = true) -> tb
            else -> "$ta\n$tb"
        }
    }

    private fun richnessScore(c: ContactEntity): Int {
        var score = 0
        if (c.deviceContactId != null) score += 20
        if (!c.photoUri.isNullOrBlank()) score += 10
        if (c.isFavorite) score += 8
        if (c.speedDialDigit != null) score += 8
        if (c.isWhitelisted) score += 6
        if (c.phoneNumber.trim().startsWith("+")) score += 4
        if (c.company.isNotBlank()) score += 3
        if (c.email.isNotBlank()) score += 3
        if (c.notes.isNotBlank()) score += 2
        if (c.name.isNotBlank() && digitsOnly(c.name) != digitsOnly(c.phoneNumber)) score += 5
        return score
    }
}
