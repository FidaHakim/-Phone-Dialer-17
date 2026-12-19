package com.example.telecom

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import com.example.data.local.BlockedHistoryEntity
import com.example.data.local.DialerDatabase
import com.example.data.preferences.DialerSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DialerCallScreeningService : CallScreeningService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING
        ) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()
        val normalized = rawNumber.filter { it.isDigit() }

        scope.launch {
            val settings = DialerSettingsStore(applicationContext).settingsFlow.first()
            val dao = DialerDatabase.getInstance(applicationContext).dialerDao()
            val blocked = dao.observeBlockedNumbers().first()
            val contacts = dao.observeContacts().first()

            val isBlacklisted = normalized.isNotEmpty() && blocked.any {
                it.phoneNumber.filter { c -> c.isDigit() } == normalized
            }
            val isHidden = normalized.isEmpty()
            val inContacts = normalized.isNotEmpty() && contacts.any {
                it.phoneNumber.filter { c -> c.isDigit() } == normalized
            }
            val isWhitelisted = normalized.isNotEmpty() && contacts.any {
                it.isWhitelisted && it.phoneNumber.filter { c -> c.isDigit() } == normalized
            }

            val shouldBlock = isBlacklisted ||
                (settings.blockUnknownHidden && isHidden) ||
                (settings.blockNotInContacts && !inContacts) ||
                (settings.whitelistOnlyMode && !isWhitelisted)

            if (shouldBlock) {
                dao.insertBlockedHistory(
                    BlockedHistoryEntity(
                        phoneNumber = rawNumber.ifBlank { "Private / Hidden" },
                        reason = if (isBlacklisted) "Blacklisted" else "Blocked by Filter Rules",
                        type = "CALL"
                    )
                )
                respondToCall(
                    callDetails,
                    CallResponse.Builder()
                        .setDisallowCall(true)
                        .setRejectCall(true)
                        .setSkipCallLog(false)
                        .setSkipNotification(true)
                        .build()
                )
            } else {
                respondToCall(callDetails, CallResponse.Builder().build())
            }
        }
    }
}
