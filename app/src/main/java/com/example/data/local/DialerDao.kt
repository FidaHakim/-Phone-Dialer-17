package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class ContactSyncMeta(
    val id: Long,
    val name: String,
    val phoneNumber: String,
    val photoUri: String?,
    val deviceContactId: Long?,
    val deviceLookupKey: String?
)

data class CallLogSyncKey(
    val phoneNumber: String,
    val timestampMillis: Long
)

@Dao
interface DialerDao {

    @Query("SELECT * FROM call_logs ORDER BY timestampMillis DESC LIMIT 300")
    fun observeCallLogs(): Flow<List<CallLogEntity>>

    @Query("SELECT phoneNumber, timestampMillis FROM call_logs ORDER BY timestampMillis DESC LIMIT 500")
    suspend fun getCallLogSyncKeys(): List<CallLogSyncKey>

    @Query("SELECT COUNT(*) FROM call_logs")
    suspend fun getCallLogCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLog(item: CallLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLogs(items: List<CallLogEntity>)

    @Query("DELETE FROM call_logs WHERE id = :id")
    suspend fun deleteCallLog(id: Long)

    @Query("DELETE FROM call_logs")
    suspend fun clearCallLogs()

    @Query("SELECT * FROM contacts ORDER BY name ASC LIMIT 1500")
    fun observeContacts(): Flow<List<ContactEntity>>

    @Query("SELECT id, name, phoneNumber, photoUri, deviceContactId, deviceLookupKey FROM contacts LIMIT 1500")
    suspend fun getContactSyncMeta(): List<ContactSyncMeta>

    @Query(
        "UPDATE contacts SET name = :name, phoneNumber = :phoneNumber, label = :label, " +
            "photoUri = :photoUri, deviceContactId = :deviceContactId, deviceLookupKey = :deviceLookupKey WHERE id = :id"
    )
    suspend fun updateContactSyncFields(
        id: Long,
        name: String,
        phoneNumber: String,
        label: String,
        photoUri: String?,
        deviceContactId: Long?,
        deviceLookupKey: String?
    )

    @Query("SELECT * FROM contacts WHERE id = :id LIMIT 1")
    suspend fun getContactById(id: Long): ContactEntity?

    @Query("SELECT COUNT(*) FROM contacts")
    suspend fun getContactsCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: ContactEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContacts(contacts: List<ContactEntity>)

    @Update
    suspend fun updateContact(contact: ContactEntity)

    @Update
    suspend fun updateContacts(contacts: List<ContactEntity>)

    @Query("SELECT * FROM contacts ORDER BY id ASC LIMIT 1500")
    suspend fun getAllContactsOnce(): List<ContactEntity>

    @Query("DELETE FROM contacts WHERE id IN (:ids)")
    suspend fun deleteContactsByIds(ids: List<Long>)

    @Query("DELETE FROM contacts WHERE id = :id")
    suspend fun deleteContact(id: Long)

    @Query("SELECT * FROM contacts WHERE speedDialDigit = :digit LIMIT 1")
    suspend fun getContactBySpeedDial(digit: Int): ContactEntity?

    @Query("SELECT * FROM blocked_numbers ORDER BY createdAtMillis DESC")
    fun observeBlockedNumbers(): Flow<List<BlockedNumberEntity>>

    @Query("SELECT COUNT(*) FROM blocked_numbers")
    suspend fun getBlockedCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedNumber(item: BlockedNumberEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedNumbers(items: List<BlockedNumberEntity>)

    @Query("DELETE FROM blocked_numbers WHERE id = :id")
    suspend fun deleteBlockedNumber(id: Long)

    @Query("SELECT * FROM blocked_history ORDER BY timestampMillis DESC LIMIT 150")
    fun observeBlockedHistory(): Flow<List<BlockedHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBlockedHistory(item: BlockedHistoryEntity)

    @Query("SELECT * FROM call_summaries ORDER BY createdAtMillis DESC LIMIT 100")
    fun observeCallSummaries(): Flow<List<CallSummaryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallSummary(summary: CallSummaryEntity): Long

    @Query("UPDATE call_summaries SET userNote = :note WHERE id = :id")
    suspend fun updateCallSummaryNote(id: Long, note: String)

    @Query("DELETE FROM call_summaries WHERE id = :id")
    suspend fun deleteCallSummary(id: Long)
}
