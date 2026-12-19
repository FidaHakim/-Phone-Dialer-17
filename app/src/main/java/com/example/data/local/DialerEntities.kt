package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class CallDirection {
    OUTGOING,
    INCOMING,
    MISSED
}

@Immutable
@Entity(
    tableName = "call_logs",
    indices = [
        Index(value = ["timestampMillis"], name = "index_call_logs_timestampMillis")
    ]
)
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactName: String,
    val phoneNumber: String,
    val simSlot: Int = 1,
    val isHd: Boolean = true,
    val label: String = "Mobile",
    val direction: String = CallDirection.OUTGOING.name,
    val repeatCount: Int = 1,
    val timestampMillis: Long = System.currentTimeMillis(),
    val formattedTime: String = "Just now",
    val durationSeconds: Int = 0
)

@Immutable
@Entity(
    tableName = "contacts",
    indices = [
        Index(value = ["name"], name = "index_contacts_name"),
        Index(value = ["phoneNumber"], name = "index_contacts_phoneNumber"),
        Index(value = ["speedDialDigit"], name = "index_contacts_speedDialDigit")
    ]
)
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phoneNumber: String,
    val label: String = "Mobile",
    val isFavorite: Boolean = false,
    val speedDialDigit: Int? = null,
    val isWhitelisted: Boolean = false,
    val tagLabel: String? = null,
    val photoUri: String? = null,
    val deviceContactId: Long? = null,
    val deviceLookupKey: String? = null,
    val company: String = "",
    val email: String = "",
    val birthday: String = "",
    val address: String = "",
    val notes: String = "",
    val callingCardTheme: Int = 0,
    val preferredSimSlot: Int = 0,
    val sendToVoicemail: Boolean = false,
    val accountName: String = "",
    val ringtoneName: String = ""
)

@Immutable
@Entity(
    tableName = "blocked_numbers",
    indices = [
        Index(value = ["phoneNumber"], name = "index_blocked_numbers_phoneNumber")
    ]
)
data class BlockedNumberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phoneNumber: String,
    val label: String = "Spam",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "blocked_history",
    indices = [
        Index(value = ["timestampMillis"], name = "index_blocked_history_timestampMillis")
    ]
)
data class BlockedHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phoneNumber: String,
    val reason: String,
    val type: String = "CALL",
    val timestampMillis: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "call_summaries",
    indices = [
        Index(value = ["createdAtMillis"], name = "index_call_summaries_createdAtMillis")
    ]
)
data class CallSummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactName: String,
    val phoneNumber: String,
    val direction: String,
    val durationSeconds: Int,
    val headline: String,
    val highlights: String,
    val actionItems: String,
    val userNote: String = "",
    val recordingFileName: String = "",
    val providerLabel: String = "Free Public AI",
    val createdAtMillis: Long = System.currentTimeMillis()
)
