package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.ui.CallSessionActivity

/**
 * Posts WhatsApp-style NotificationCompat.CallStyle notifications for carrier/Telecom calls.
 * Uses a fresh IMPORTANCE_HIGH channel without setSilent(true) so Android 13 and Infinix XOS 13
 * SystemUI always wake the screen and fire the fullScreenIntent reliably over the lock screen.
 * Always targets the isolated [CallSessionActivity] so neither incoming rings nor call hangup
 * ever open the main Dialer app.
 */
internal object CallNotificationHelper {

    private const val LEGACY_INCOMING_CHANNEL_ID = "sufer_telecom_incoming_call_v2"
    internal const val INCOMING_CHANNEL_ID = "sufer_telecom_incoming_call_v3"
    private const val ONGOING_CHANNEL_ID = "sufer_telecom_ongoing_call_v2"
    private const val CALL_NOTIFICATION_ID = 9301

    private const val REQ_OPEN_CALL_UI = 9310
    private const val REQ_ANSWER_CALL = 9311
    private const val REQ_DECLINE_CALL = 9312
    private const val REQ_HANGUP_CALL = 9313

    @Volatile
    private var lastRingingCallKey: String? = null

    @Volatile
    private var lastRingingNonce: Long = 0L

    fun isDeviceLockedOrScreenOff(context: Context): Boolean =
        LockscreenDialerHelper.isDeviceLockedOrScreenOff(context)

    fun isIncomingChannelHealthy(context: Context): Boolean =
        LockscreenDialerHelper.isNotificationChannelHighImportance(context, INCOMING_CHANNEL_ID)

    fun buildCallSessionIntent(
        context: Context,
        action: String,
        wakeNonce: Long = 0L
    ): Intent {
        return Intent(context, CallSessionActivity::class.java).apply {
            this.action = action
            if (wakeNonce != 0L) {
                putExtra(EXTRA_CALL_WAKE_NONCE, wakeNonce)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
    }

    /**
     * Posts or updates the call notification and returns the full-screen [PendingIntent] when
     * the call is ringing so callers can fire it directly if background startActivity is blocked.
     */
    @SuppressLint("MissingPermission")
    fun postOrUpdateForSnapshot(
        context: Context,
        snap: TelecomCallSnapshot?,
        forceFullScreenAlert: Boolean = false
    ): PendingIntent? {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return null
        if (snap == null || snap.status == TelecomCallStatus.NONE || snap.status == TelecomCallStatus.DISCONNECTED) {
            lastRingingCallKey = null
            lastRingingNonce = 0L
            nm.cancel(CALL_NOTIFICATION_ID)
            return null
        }

        ensureChannels(nm)

        val callKey = "${snap.phoneNumber}:${snap.simSlot}"
        val isNewRingingCall = snap.status == TelecomCallStatus.RINGING && lastRingingCallKey != callKey
        val shouldAlertFullScreen = snap.status == TelecomCallStatus.RINGING &&
            (isNewRingingCall || forceFullScreenAlert)
        val wakeNonce = when {
            snap.status != TelecomCallStatus.RINGING -> 0L
            shouldAlertFullScreen || lastRingingNonce == 0L -> {
                SystemClock.elapsedRealtime().also {
                    lastRingingCallKey = callKey
                    lastRingingNonce = it
                }
            }
            else -> lastRingingNonce
        }

        val openPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_CALL_UI,
            buildCallSessionIntent(context, ACTION_OPEN_TELECOM_CALL, wakeNonce = wakeNonce),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return if (snap.status == TelecomCallStatus.RINGING) openPending else null
        }

        val callerLabel = snap.callerDisplayName.ifBlank { snap.phoneNumber.ifBlank { "Caller" } }
        val callerPerson = Person.Builder()
            .setName(callerLabel)
            .setImportant(true)
            .build()

        val notification = when (snap.status) {
            TelecomCallStatus.RINGING -> {
                val answerPending = PendingIntent.getActivity(
                    context,
                    REQ_ANSWER_CALL,
                    buildCallSessionIntent(context, ACTION_ANSWER_TELECOM_CALL, wakeNonce = wakeNonce),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val declinePending = PendingIntent.getBroadcast(
                    context,
                    REQ_DECLINE_CALL,
                    Intent(context, TelecomCallActionReceiver::class.java).apply {
                        action = TelecomCallActionReceiver.ACTION_DECLINE_CALL
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                // Do NOT call .setSilent(true) here: Android 13 / Infinix XOS 13 SystemUI suppresses
                // heads-up display and fullScreenIntent screen-wake when setSilent(true) is set.
                // Audio silence is handled at the channel level (setSound(null, null)) so Telecom
                // plays the real ringtone without double-ringing.
                val builder = NotificationCompat.Builder(context, INCOMING_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.sym_call_incoming)
                    .setContentTitle(callerLabel)
                    .setContentText(
                        listOfNotNull(
                            snap.phoneNumber.takeIf { it.isNotBlank() && it != callerLabel },
                            snap.operatorName ?: "SIM ${snap.simSlot}"
                        ).joinToString(" · ")
                    )
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setDefaults(0)
                    .setSound(null)
                    .setOnlyAlertOnce(!shouldAlertFullScreen)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setContentIntent(openPending)
                    .addPerson(callerPerson)
                    .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePending, answerPending))

                if (LockscreenDialerHelper.canUseFullScreenIntentCompat(context)) {
                    builder.setFullScreenIntent(openPending, true)
                }
                builder.build()
            }

            TelecomCallStatus.DIALING,
            TelecomCallStatus.ACTIVE,
            TelecomCallStatus.HOLDING -> {
                lastRingingCallKey = null
                lastRingingNonce = 0L
                val hangupPending = PendingIntent.getBroadcast(
                    context,
                    REQ_HANGUP_CALL,
                    Intent(context, TelecomCallActionReceiver::class.java).apply {
                        action = TelecomCallActionReceiver.ACTION_HANGUP_CALL
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val subtitle = when (snap.status) {
                    TelecomCallStatus.DIALING -> "Calling…"
                    TelecomCallStatus.HOLDING -> "On hold"
                    else -> snap.operatorName ?: "Ongoing call"
                }
                NotificationCompat.Builder(context, ONGOING_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_phone_call)
                    .setContentTitle(callerLabel)
                    .setContentText(subtitle)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setUsesChronometer(snap.status == TelecomCallStatus.ACTIVE)
                    .apply {
                        if (snap.status == TelecomCallStatus.ACTIVE && snap.connectTimeMillis > 0L) {
                            setWhen(snap.connectTimeMillis)
                        }
                    }
                    .setContentIntent(openPending)
                    .addPerson(callerPerson)
                    .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPending))
                    .build()
            }

            else -> return null
        }

        if (shouldAlertFullScreen && isNewRingingCall) {
            runCatching { nm.cancel(CALL_NOTIFICATION_ID) }
        }
        runCatching { nm.notify(CALL_NOTIFICATION_ID, notification) }
        return if (snap.status == TelecomCallStatus.RINGING) openPending else null
    }

    fun cancel(context: Context) {
        lastRingingCallKey = null
        lastRingingNonce = 0L
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(CALL_NOTIFICATION_ID)
        }
    }

    fun ensureChannels(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { nm.deleteNotificationChannel(LEGACY_INCOMING_CHANNEL_ID) }
        if (nm.getNotificationChannel(INCOMING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    INCOMING_CHANNEL_ID,
                    "Incoming Phone Calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Incoming call full-screen wake and lock-screen caller ID"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                    enableLights(true)
                    setShowBadge(true)
                    setSound(null, null) // Telecom/DialerFeedback manages actual ringtone
                }
            )
        }
        if (nm.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    "Ongoing Phone Calls",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Active call controls"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                }
            )
        }
    }

    const val ACTION_OPEN_TELECOM_CALL = "com.sufer.callservice.telecom.OPEN_CALL_UI"
    const val ACTION_ANSWER_TELECOM_CALL = "com.sufer.callservice.telecom.ANSWER_CALL_UI"
    private const val EXTRA_CALL_WAKE_NONCE = "com.sufer.callservice.telecom.WAKE_NONCE"
}
