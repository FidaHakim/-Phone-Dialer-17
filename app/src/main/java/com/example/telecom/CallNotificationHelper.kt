package com.example.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.ui.CallSessionActivity

/**
 * Posts WhatsApp-style NotificationCompat.CallStyle notifications for carrier/Telecom calls.
 * Always targets the isolated [CallSessionActivity] so neither incoming rings nor call hangup
 * ever open the main Dialer app.
 */
internal object CallNotificationHelper {

    private const val INCOMING_CHANNEL_ID = "sufer_telecom_incoming_call_v2"
    private const val ONGOING_CHANNEL_ID = "sufer_telecom_ongoing_call_v2"
    private const val CALL_NOTIFICATION_ID = 9301

    private const val REQ_OPEN_CALL_UI = 9310
    private const val REQ_ANSWER_CALL = 9311
    private const val REQ_DECLINE_CALL = 9312
    private const val REQ_HANGUP_CALL = 9313

    fun isDeviceLockedOrScreenOff(context: Context): Boolean =
        LockscreenDialerHelper.isDeviceLockedOrScreenOff(context)

    fun buildCallSessionIntent(context: Context, action: String): Intent {
        return Intent(context, CallSessionActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
    }

    @SuppressLint("MissingPermission")
    fun postOrUpdateForSnapshot(context: Context, snap: TelecomCallSnapshot?) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (snap == null || snap.status == TelecomCallStatus.NONE || snap.status == TelecomCallStatus.DISCONNECTED) {
            nm.cancel(CALL_NOTIFICATION_ID)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannels(nm)

        val callerLabel = snap.callerDisplayName.ifBlank { snap.phoneNumber.ifBlank { "Caller" } }
        val callerPerson = Person.Builder()
            .setName(callerLabel)
            .setImportant(true)
            .build()

        val openPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_CALL_UI,
            buildCallSessionIntent(context, ACTION_OPEN_TELECOM_CALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = when (snap.status) {
            TelecomCallStatus.RINGING -> {
                val answerPending = PendingIntent.getActivity(
                    context,
                    REQ_ANSWER_CALL,
                    buildCallSessionIntent(context, ACTION_ANSWER_TELECOM_CALL),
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
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setSilent(true)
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

            else -> return
        }

        runCatching { nm.notify(CALL_NOTIFICATION_ID, notification) }
    }

    fun cancel(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(CALL_NOTIFICATION_ID)
        }
    }

    private fun ensureChannels(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (nm.getNotificationChannel(INCOMING_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    INCOMING_CHANNEL_ID,
                    "Incoming Phone Calls",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Incoming call heads-up banners and lock-screen wake"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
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
}
