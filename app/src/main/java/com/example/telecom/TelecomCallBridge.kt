package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "TelecomCallBridge"

enum class TelecomCallStatus {
    NONE,
    DIALING,
    RINGING,
    ACTIVE,
    HOLDING,
    DISCONNECTED
}

data class TelecomCallSnapshot(
    val phoneNumber: String,
    val callerDisplayName: String,
    val status: TelecomCallStatus,
    val simSlot: Int = 1,
    val isMuted: Boolean = false,
    val isSpeaker: Boolean = false,
    val isBluetooth: Boolean = false,
    val isWiredHeadset: Boolean = false,
    val audioRoute: Int = CallAudioState.ROUTE_EARPIECE,
    val supportedAudioRoutes: Int = CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER,
    val connectTimeMillis: Long = 0L,
    val hasSecondCall: Boolean = false,
    val secondaryCallName: String? = null,
    val isConference: Boolean = false,
    val conferenceParticipantCount: Int = 0,
    val hasWaitingCall: Boolean = false,
    val waitingCallName: String? = null,
    val waitingCallNumber: String? = null,
    val canMergeCalls: Boolean = false,
    val canHold: Boolean = true,
    val isVideoCall: Boolean = false,
    val countryName: String? = null,
    val operatorName: String? = null
)

fun TelecomCallSnapshot?.isAlive(): Boolean =
    this != null && status != TelecomCallStatus.NONE && status != TelecomCallStatus.DISCONNECTED

object TelecomCallBridge {
    private val _snapshot = MutableStateFlow<TelecomCallSnapshot?>(null)
    val snapshot: StateFlow<TelecomCallSnapshot?> = _snapshot.asStateFlow()

    @Volatile
    private var activeInCallService: InCallService? = null

    @Volatile
    private var latestMuteState: Boolean? = null

    @Volatile
    private var latestEndpoint: CallEndpoint? = null

    @Volatile
    private var latestAvailableEndpoints: List<CallEndpoint> = emptyList()

    @Volatile
    private var proximitySensorEnabled: Boolean = true

    @Volatile
    private var fullscreenCallerIdPreferred: Boolean = true

    @Volatile
    private var callUiInForeground: Boolean = false

    @Volatile
    private var onProximitySettingChanged: (() -> Unit)? = null

    @Volatile
    private var onSnapshotUpdated: ((TelecomCallSnapshot?) -> Unit)? = null

    private val trackedCalls = mutableListOf<Call>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDtmfCall: Call? = null
    private val stopDtmfRunnable = Runnable {
        activeDtmfCall?.let { call ->
            runCatching { call.stopDtmfTone() }
        }
        activeDtmfCall = null
    }
    private val disconnectedCleanupRunnable = Runnable {
        clearDisconnectedCallsIfIdle()
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            publishAll()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            publishAll()
        }

        override fun onChildrenChanged(call: Call, children: MutableList<Call>) {
            publishAll()
        }
    }

    fun attachService(service: InCallService) {
        activeInCallService = service
    }

    fun detachService(service: InCallService) {
        if (activeInCallService === service) {
            activeInCallService = null
        }
    }

    fun registerProximityRefreshCallback(callback: (() -> Unit)?) {
        onProximitySettingChanged = callback
    }

    fun registerSnapshotUpdateCallback(callback: ((TelecomCallSnapshot?) -> Unit)?) {
        onSnapshotUpdated = callback
    }

    private fun emitSnapshot(next: TelecomCallSnapshot?) {
        _snapshot.value = next
        onSnapshotUpdated?.invoke(next)
    }

    @androidx.annotation.VisibleForTesting
    internal fun setSnapshotForTesting(next: TelecomCallSnapshot?) {
        emitSnapshot(next)
    }

    fun isProximitySensorEnabled(): Boolean = proximitySensorEnabled

    fun setProximitySensorEnabled(enabled: Boolean) {
        if (proximitySensorEnabled != enabled) {
            proximitySensorEnabled = enabled
            onProximitySettingChanged?.invoke()
        }
    }

    fun isFullscreenCallerIdPreferred(): Boolean = fullscreenCallerIdPreferred

    fun setFullscreenCallerIdPreferred(enabled: Boolean) {
        fullscreenCallerIdPreferred = enabled
    }

    fun isCallUiInForeground(): Boolean = callUiInForeground

    fun setCallUiInForeground(inForeground: Boolean) {
        callUiInForeground = inForeground
    }

    @Synchronized
    fun onCallAdded(call: Call): Boolean {
        val isFirstCall = trackedCalls.isEmpty()
        if (!trackedCalls.contains(call)) {
            trackedCalls.add(call)
            call.registerCallback(callCallback)
        }
        publishAll()
        return isFirstCall
    }

    @Synchronized
    fun onCallRemoved(call: Call) {
        if (activeDtmfCall === call) {
            mainHandler.removeCallbacks(stopDtmfRunnable)
            activeDtmfCall = null
        }
        call.unregisterCallback(callCallback)
        trackedCalls.remove(call)
        publishAll()
    }

    fun onAudioStateChanged(audioState: CallAudioState?) {
        val current = _snapshot.value ?: return
        if (audioState != null) {
            latestMuteState = audioState.isMuted
            emitSnapshot(
                current.copy(
                    isMuted = audioState.isMuted,
                    isSpeaker = audioState.route == CallAudioState.ROUTE_SPEAKER,
                    isBluetooth = audioState.route == CallAudioState.ROUTE_BLUETOOTH,
                    isWiredHeadset = audioState.route == CallAudioState.ROUTE_WIRED_HEADSET,
                    audioRoute = audioState.route,
                    supportedAudioRoutes = audioState.supportedRouteMask
                )
            )
        }
    }

    fun endpointTypeToRoute(type: Int): Int = when (type) {
        CallEndpoint.TYPE_SPEAKER -> CallAudioState.ROUTE_SPEAKER
        CallEndpoint.TYPE_BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
        CallEndpoint.TYPE_WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
        else -> CallAudioState.ROUTE_EARPIECE
    }

    fun onCallEndpointChanged(endpoint: CallEndpoint) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        latestEndpoint = endpoint
        val route = endpointTypeToRoute(endpoint.endpointType)
        val current = _snapshot.value ?: return
        emitSnapshot(
            current.copy(
                isSpeaker = route == CallAudioState.ROUTE_SPEAKER,
                isBluetooth = route == CallAudioState.ROUTE_BLUETOOTH,
                isWiredHeadset = route == CallAudioState.ROUTE_WIRED_HEADSET,
                audioRoute = route
            )
        )
    }

    fun onAvailableEndpointsChanged(endpoints: List<CallEndpoint>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        latestAvailableEndpoints = endpoints
        val mask = computeSupportedRouteMask(endpoints)
        val current = _snapshot.value ?: return
        if (mask != 0) {
            emitSnapshot(current.copy(supportedAudioRoutes = mask))
        }
    }

    fun onMuteStateChanged(isMuted: Boolean) {
        latestMuteState = isMuted
        val current = _snapshot.value ?: return
        emitSnapshot(current.copy(isMuted = isMuted))
    }

    private fun computeSupportedRouteMask(endpoints: List<CallEndpoint>): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 0
        var mask = 0
        for (ep in endpoints) {
            mask = mask or endpointTypeToRoute(ep.endpointType)
        }
        return mask
    }

    @Synchronized
    private fun clearDisconnectedCallsIfIdle() {
        val hasLiveCall = trackedCalls.any { call ->
            val st = getCallState(call)
            st != Call.STATE_DISCONNECTED && st != Call.STATE_DISCONNECTING
        }
        if (hasLiveCall) return
        val iter = trackedCalls.iterator()
        var removedAny = false
        while (iter.hasNext()) {
            val call = iter.next()
            val st = getCallState(call)
            if (st == Call.STATE_DISCONNECTED || st == Call.STATE_DISCONNECTING) {
                runCatching { call.unregisterCallback(callCallback) }
                iter.remove()
                removedAny = true
            }
        }
        if (removedAny) {
            publishAll()
        }
    }

    @Synchronized
    private fun publishAll() {
        mainHandler.removeCallbacks(disconnectedCleanupRunnable)
        if (trackedCalls.isEmpty()) {
            latestMuteState = null
            latestEndpoint = null
            latestAvailableEndpoints = emptyList()
            emitSnapshot(null)
            return
        }

        val primary = pickPrimaryCall() ?: run {
            emitSnapshot(null)
            return
        }
        val waitingCall = trackedCalls.firstOrNull { it !== primary && getCallState(it) == Call.STATE_RINGING }
        val secondary = trackedCalls.firstOrNull { it !== primary && it !== waitingCall }
        val details = primary.details
        val number = details?.handle?.schemeSpecificPart.orEmpty().ifBlank { "Unknown" }
        val name = resolveCallLabel(details, number)

        val state = getCallState(primary)
        val mappedStatus = when (state) {
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> TelecomCallStatus.DIALING
            Call.STATE_RINGING -> TelecomCallStatus.RINGING
            Call.STATE_ACTIVE -> TelecomCallStatus.ACTIVE
            Call.STATE_HOLDING -> TelecomCallStatus.HOLDING
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> TelecomCallStatus.DISCONNECTED
            else -> TelecomCallStatus.DIALING
        }
        if (mappedStatus == TelecomCallStatus.DISCONNECTED) {
            mainHandler.postDelayed(disconnectedCleanupRunnable, DISCONNECTED_CLEANUP_DELAY_MS)
        }

        @Suppress("DEPRECATION")
        val audioState = activeInCallService?.callAudioState
        val caps = details?.callCapabilities ?: 0
        val props = details?.callProperties ?: 0
        val canHold = (caps and Call.Details.CAPABILITY_SUPPORT_HOLD) != 0 ||
            (caps and Call.Details.CAPABILITY_HOLD) != 0
        val canMerge = trackedCalls.count { it !== waitingCall } > 1 &&
            ((caps and Call.Details.CAPABILITY_MERGE_CONFERENCE) != 0 || primary.conferenceableCalls.isNotEmpty())
        val isVideo = VideoProfile.isVideo(details?.videoState ?: VideoProfile.STATE_AUDIO_ONLY)
        val childCount = primary.children.size
        val isConference = (props and Call.Details.PROPERTY_CONFERENCE) != 0 || childCount > 0

        val secName = secondary?.details?.let { sec ->
            resolveCallLabel(sec, sec.handle?.schemeSpecificPart.orEmpty().ifBlank { "Other call" })
        }
        val waitingNum = waitingCall?.details?.handle?.schemeSpecificPart.orEmpty().ifBlank { "Unknown" }
        val waitingName = waitingCall?.details?.let { w -> resolveCallLabel(w, waitingNum) }

        val serviceContext = activeInCallService
        val country = serviceContext?.let { resolveCountryName(it, number) }
        val operator = serviceContext?.let { resolveOperatorName(it, details?.accountHandle) }
        val resolvedSimSlot = serviceContext?.let { resolveSimSlot(it, details?.accountHandle) } ?: 1

        val currentEndpoint = latestEndpoint
        val resolvedRoute = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && currentEndpoint != null) {
            endpointTypeToRoute(currentEndpoint.endpointType)
        } else {
            audioState?.route ?: CallAudioState.ROUTE_EARPIECE
        }
        val resolvedMask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && latestAvailableEndpoints.isNotEmpty()) {
            computeSupportedRouteMask(latestAvailableEndpoints)
        } else {
            audioState?.supportedRouteMask ?: (CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
        }
        val resolvedMuted = latestMuteState ?: audioState?.isMuted ?: false

        emitSnapshot(
            TelecomCallSnapshot(
                phoneNumber = number,
                callerDisplayName = if (isConference && name == "Unknown") "Conference Call" else name,
                status = mappedStatus,
                simSlot = resolvedSimSlot,
                isMuted = resolvedMuted,
                isSpeaker = resolvedRoute == CallAudioState.ROUTE_SPEAKER,
                isBluetooth = resolvedRoute == CallAudioState.ROUTE_BLUETOOTH,
                isWiredHeadset = resolvedRoute == CallAudioState.ROUTE_WIRED_HEADSET,
                audioRoute = resolvedRoute,
                supportedAudioRoutes = resolvedMask,
                connectTimeMillis = details?.connectTimeMillis ?: 0L,
                hasSecondCall = secondary != null,
                secondaryCallName = secName,
                isConference = isConference,
                conferenceParticipantCount = childCount,
                hasWaitingCall = waitingCall != null,
                waitingCallName = waitingName,
                waitingCallNumber = waitingCall?.let { waitingNum },
                canMergeCalls = canMerge,
                canHold = canHold,
                isVideoCall = isVideo,
                countryName = country,
                operatorName = operator
            )
        )
    }

    private fun resolveCallLabel(details: Call.Details?, fallback: String): String {
        return details?.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: details?.contactDisplayName?.takeIf { it.isNotBlank() }
            ?: fallback
    }

    /**
     * Keep an active or dialing call as primary when a second call rings (Call Waiting)
     * so the active session surfaces a non-intrusive Call Waiting action bar instead of
     * abruptly replacing the in-call UI.
     */
    private fun pickPrimaryCall(): Call? {
        return trackedCalls.firstOrNull { getCallState(it) == Call.STATE_ACTIVE }
            ?: trackedCalls.firstOrNull { getCallState(it) == Call.STATE_DIALING || getCallState(it) == Call.STATE_CONNECTING }
            ?: trackedCalls.firstOrNull { getCallState(it) == Call.STATE_RINGING }
            ?: trackedCalls.firstOrNull { getCallState(it) == Call.STATE_HOLDING }
            ?: trackedCalls.firstOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getCallState(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details.state
        } else {
            call.state
        }
    }

    fun answerCall() {
        val ringing = synchronized(this) {
            trackedCalls.firstOrNull { getCallState(it) == Call.STATE_RINGING } ?: trackedCalls.firstOrNull()
        }
        ringing?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun holdAndAnswerWaitingCall() {
        val (active, waiting) = synchronized(this) {
            val w = trackedCalls.firstOrNull { getCallState(it) == Call.STATE_RINGING }
            val a = trackedCalls.firstOrNull { it !== w && getCallState(it) == Call.STATE_ACTIVE }
            a to w
        }
        if (waiting == null) return
        runCatching { active?.hold() }
        waiting.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun endAndAnswerWaitingCall() {
        val (active, waiting) = synchronized(this) {
            val w = trackedCalls.firstOrNull { getCallState(it) == Call.STATE_RINGING }
            val a = trackedCalls.firstOrNull { it !== w && getCallState(it) != Call.STATE_RINGING }
            a to w
        }
        if (waiting == null) return
        runCatching { active?.disconnect() }
        waiting.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun declineWaitingCall() {
        val waiting = synchronized(this) {
            trackedCalls.firstOrNull { getCallState(it) == Call.STATE_RINGING }
        } ?: return
        waiting.reject(false, null)
    }

    fun disconnectCall() {
        val call = synchronized(this) { pickPrimaryCall() } ?: return
        val state = getCallState(call)
        if (state == Call.STATE_RINGING) {
            call.reject(false, null)
        } else {
            call.disconnect()
        }
    }

    @SuppressLint("MissingPermission")
    fun silenceRinger(context: Context): Boolean {
        return runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return@runCatching false
            @Suppress("DEPRECATION")
            tm.silenceRinger()
            true
        }.getOrDefault(false)
    }

    fun setMuted(muted: Boolean) {
        activeInCallService?.setMuted(muted)
    }

    fun setSpeaker(speaker: Boolean) {
        val route = if (speaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE
        setAudioRoute(route)
    }

    fun setAudioRoute(route: Int) {
        val service = activeInCallService ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && latestAvailableEndpoints.isNotEmpty()) {
            val targetEndpoint = when (route) {
                CallAudioState.ROUTE_SPEAKER ->
                    latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
                CallAudioState.ROUTE_BLUETOOTH ->
                    latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
                CallAudioState.ROUTE_WIRED_HEADSET ->
                    latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
                CallAudioState.ROUTE_WIRED_OR_EARPIECE ->
                    latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
                        ?: latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
                else ->
                    latestAvailableEndpoints.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
            }
            if (targetEndpoint != null) {
                runCatching {
                    service.requestCallEndpointChange(
                        targetEndpoint,
                        ContextCompat.getMainExecutor(service),
                        object : OutcomeReceiver<Void, CallEndpointException> {
                            override fun onResult(result: Void?) {}
                            override fun onError(error: CallEndpointException) {
                                @Suppress("DEPRECATION")
                                runCatching { service.setAudioRoute(route) }
                            }
                        }
                    )
                }.onSuccess { return }
            }
        }
        @Suppress("DEPRECATION")
        runCatching { service.setAudioRoute(route) }
    }

    fun setHold(hold: Boolean) {
        val call = synchronized(this) { pickPrimaryCall() } ?: return
        if (hold) call.hold() else call.unhold()
    }

    fun swapCalls() {
        val (held, active) = synchronized(this) {
            val h = trackedCalls.firstOrNull { getCallState(it) == Call.STATE_HOLDING }
            val a = trackedCalls.firstOrNull { getCallState(it) == Call.STATE_ACTIVE }
            h to a
        }
        if (held != null) {
            held.unhold()
        } else if (active != null) {
            active.hold()
        }
    }

    fun mergeCalls() {
        val primary = synchronized(this) { pickPrimaryCall() } ?: return
        val target = primary.conferenceableCalls.firstOrNull()
            ?: synchronized(this) { trackedCalls.firstOrNull { it !== primary && getCallState(it) != Call.STATE_RINGING } }
            ?: return
        primary.conference(target)
    }

    fun requestVideoUpgrade() {
        val primary = synchronized(this) { pickPrimaryCall() } ?: return
        primary.videoCall?.sendSessionModifyRequest(VideoProfile(VideoProfile.STATE_BIDIRECTIONAL))
    }

    fun playDtmf(digit: Char) {
        val call = synchronized(this) { pickPrimaryCall() } ?: return
        mainHandler.removeCallbacks(stopDtmfRunnable)
        activeDtmfCall?.let { prev ->
            runCatching { prev.stopDtmfTone() }
        }
        activeDtmfCall = call
        runCatching { call.playDtmfTone(digit) }
        mainHandler.postDelayed(stopDtmfRunnable, 160L)
    }

    @SuppressLint("MissingPermission")
    private fun resolveSimSlot(context: Context, accountHandle: PhoneAccountHandle?): Int {
        if (accountHandle == null) return 1
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return 1
        return runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return@runCatching 1
            val idx = tm.callCapablePhoneAccounts.indexOf(accountHandle)
            if (idx >= 0) (idx + 1).coerceIn(1, 2) else 1
        }.getOrDefault(1)
    }

    fun isDefaultDialer(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager?.isRoleHeld(RoleManager.ROLE_DIALER) == true
            } else {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                tm?.defaultDialerPackage == context.packageName
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isCallScreeningActive(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
            } else {
                isDefaultDialer(context)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun buildDefaultDialerIntent(context: Context): Intent? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                    !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
                ) {
                    roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
                } else {
                    null
                }
            } else {
                Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                    putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to create default dialer role intent", e)
            null
        }
    }

    fun buildCallScreeningIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
            ) {
                roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to create call screening role intent", e)
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun getActiveSimCount(context: Context): Int {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPhoneState) {
            try {
                val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                val subCount = sm?.activeSubscriptionInfoCount ?: 0
                if (subCount > 0) return subCount.coerceAtMost(2)
            } catch (_: Exception) { }
            try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                val acctCount = tm?.callCapablePhoneAccounts?.size ?: 0
                if (acctCount > 0) return acctCount.coerceAtMost(2)
            } catch (_: Exception) { }
        }
        return try {
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val count = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                telephony?.activeModemCount ?: 1
            } else {
                @Suppress("DEPRECATION")
                telephony?.phoneCount ?: 1
            }
            count.coerceIn(1, 2)
        } catch (_: Exception) {
            1
        }
    }

    @SuppressLint("MissingPermission")
    fun getSimLabels(context: Context): List<Pair<Int, String>> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) {
            return listOf(1 to "SIM 1", 2 to "SIM 2")
        }
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                ?: return listOf(1 to "SIM 1", 2 to "SIM 2")
            val accounts: List<PhoneAccountHandle> = tm.callCapablePhoneAccounts
            if (accounts.isEmpty()) {
                listOf(1 to "SIM 1", 2 to "SIM 2")
            } else {
                accounts.take(2).mapIndexed { index, handle ->
                    val acct = tm.getPhoneAccount(handle)
                    val label = acct?.label?.toString()?.takeIf { it.isNotBlank() } ?: "SIM ${index + 1}"
                    (index + 1) to "SIM ${index + 1} · $label"
                }
            }
        } catch (_: Exception) {
            listOf(1 to "SIM 1", 2 to "SIM 2")
        }
    }

    @SuppressLint("MissingPermission")
    fun getVoicemailNumber(context: Context): String? {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return null
        return try {
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            telephony?.voiceMailNumber?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun placeCarrierCall(
        context: Context,
        number: String,
        simSlot: Int = 1,
        isVideo: Boolean = false
    ): Boolean {
        return try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            val uri = Uri.fromParts("tel", number, null)
            val extras = Bundle().apply {
                if (isVideo) {
                    putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
                }
                val hasPhoneState = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPhoneState) {
                    val accounts = tm.callCapablePhoneAccounts
                    val handle = accounts.getOrNull(simSlot - 1) ?: accounts.firstOrNull()
                    if (handle != null) {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    }
                }
            }
            tm.placeCall(uri, extras)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "CALL_PHONE permission missing for TelecomManager.placeCall", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "TelecomManager.placeCall failed", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun resolveOperatorName(context: Context, accountHandle: PhoneAccountHandle? = null): String? {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPhoneState && accountHandle != null) {
            try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                val acctLabel = tm?.getPhoneAccount(accountHandle)?.label?.toString()?.trim()
                if (!acctLabel.isNullOrBlank() && !acctLabel.matches(Regex("SIM\\s*\\d+", RegexOption.IGNORE_CASE))) {
                    return acctLabel
                }
            } catch (_: Exception) { }
        }

        if (hasPhoneState) {
            try {
                val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                val subs = sm?.activeSubscriptionInfoList.orEmpty()
                val carrier = subs.firstOrNull()?.carrierName?.toString()?.trim()
                    ?.takeIf { it.isNotBlank() }
                if (carrier != null) return carrier
            } catch (_: Exception) { }
        }

        return try {
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            telephony?.simOperatorName?.trim()?.takeIf { it.isNotBlank() }
                ?: telephony?.networkOperatorName?.trim()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun resolveCountryName(context: Context, phoneNumber: String): String? {
        val cleaned = phoneNumber.trim()
        val normalized = when {
            cleaned.startsWith("+") -> "+" + cleaned.drop(1).filter { it.isDigit() }
            cleaned.startsWith("00") && cleaned.length > 4 -> "+" + cleaned.drop(2).filter { it.isDigit() }
            else -> ""
        }

        val isoFromPrefix = if (normalized.startsWith("+")) {
            val digits = normalized.drop(1)
            e164PrefixToIso(digits)
        } else {
            null
        }

        val iso = isoFromPrefix ?: run {
            val telephony = try {
                context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            } catch (_: Exception) {
                null
            }
            telephony?.networkCountryIso?.takeIf { it.length == 2 }
                ?: telephony?.simCountryIso?.takeIf { it.length == 2 }
                ?: Locale.getDefault().country.takeIf { it.length == 2 }
        }

        return iso?.let { code ->
            val display = Locale("", code.uppercase(Locale.ENGLISH)).getDisplayCountry(Locale.ENGLISH)
            display.takeIf { it.isNotBlank() }
        }
    }

    private fun e164PrefixToIso(digits: String): String? {
        if (digits.isEmpty()) return null
        for (len in minOf(4, digits.length) downTo 1) {
            val prefix = digits.substring(0, len)
            E164_PREFIX_TO_ISO[prefix]?.let { return it }
        }
        return null
    }

    private val E164_PREFIX_TO_ISO: Map<String, String> = mapOf(
        "1" to "US",
        "7" to "RU",
        "20" to "EG",
        "27" to "ZA",
        "30" to "GR",
        "31" to "NL",
        "32" to "BE",
        "33" to "FR",
        "34" to "ES",
        "36" to "HU",
        "39" to "IT",
        "40" to "RO",
        "41" to "CH",
        "43" to "AT",
        "44" to "GB",
        "45" to "DK",
        "46" to "SE",
        "47" to "NO",
        "48" to "PL",
        "49" to "DE",
        "51" to "PE",
        "52" to "MX",
        "54" to "AR",
        "55" to "BR",
        "56" to "CL",
        "57" to "CO",
        "58" to "VE",
        "60" to "MY",
        "61" to "AU",
        "62" to "ID",
        "63" to "PH",
        "64" to "NZ",
        "65" to "SG",
        "66" to "TH",
        "81" to "JP",
        "82" to "KR",
        "84" to "VN",
        "86" to "CN",
        "90" to "TR",
        "91" to "IN",
        "92" to "PK",
        "93" to "AF",
        "94" to "LK",
        "95" to "MM",
        "98" to "IR",
        "212" to "MA",
        "213" to "DZ",
        "216" to "TN",
        "234" to "NG",
        "254" to "KE",
        "351" to "PT",
        "353" to "IE",
        "358" to "FI",
        "380" to "UA",
        "420" to "CZ",
        "852" to "HK",
        "853" to "MO",
        "855" to "KH",
        "856" to "LA",
        "880" to "BD",
        "886" to "TW",
        "960" to "MV",
        "962" to "JO",
        "964" to "IQ",
        "965" to "KW",
        "966" to "SA",
        "968" to "OM",
        "971" to "AE",
        "972" to "IL",
        "973" to "BH",
        "974" to "QA",
        "975" to "BT",
        "976" to "MN",
        "977" to "NP"
    )

    private const val DISCONNECTED_CLEANUP_DELAY_MS = 500L
}
