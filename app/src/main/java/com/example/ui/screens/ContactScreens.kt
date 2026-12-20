package com.example.ui.screens

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneBluetoothSpeaker
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Voicemail
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiCalling3
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.localcall.LocalCallTransport
import com.example.localcall.LocalPeerDevice
import com.example.localcall.LocalPeerIdentity
import com.example.localcall.RegisteredNumberDevice
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.sufer.callservice.R
import com.example.data.local.CallDirection
import com.example.data.local.CallLogEntity
import com.example.data.local.ContactEntity
import com.example.data.repository.ContactPhoneEntry
import com.example.data.repository.ContactRichDetails
import com.example.ui.components.ContactAvatar
import com.example.ui.components.WhatsAppIcon
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// Material You Warm Ivory/Olive Palette matching the reference Contact Info UI
private val ContactCreamBg = Color(0xFFF7F5EE)
private val ContactCardBg = Color(0xFFFFFFFF)
private val ContactPillBg = Color(0xFFE5E3D9)
private val ContactPillMutedBg = Color(0xFFECEBE3)
private val ContactYellowAccent = Color(0xFFEFE000)
private val ContactOlivePrimary = Color(0xFF5E6300)
private val ContactTealCarrier = Color(0xFF006A6A)
private val ContactInkPrimary = Color(0xFF1C1C17)
private val ContactInkSecondary = Color(0xFF47473D)
private val ContactOutline = Color(0xFF5A5A53)
private val ContactDivider = Color(0xFFEAE8DF)
private val ContactErrorRed = Color(0xFFA52822)

private val ContactChevronPillBg = Color(0xFFEFEDE0)
private val GroupCardTopShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 5.dp, bottomEnd = 5.dp)
private val GroupCardMidShape = RoundedCornerShape(5.dp)
private val GroupCardBottomShape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
private val GroupCardSingleShape = RoundedCornerShape(26.dp)

private val infoAvatarPalettes = listOf(
    Color(0xFFF2A8A8) to Color(0xFF4E1515),
    Color(0xFFBBD7FF) to Color(0xFF0C346D),
    Color(0xFFC2E7C5) to Color(0xFF114D1A),
    Color(0xFFFFDFA6) to Color(0xFF573B00),
    Color(0xFFE2CAFF) to Color(0xFF3E1C6B)
)

private val callingCardThemes = listOf(
    Color(0xFFEFE000) to "Sunny Yellow",
    Color(0xFF93E2A6) to "Mint Sage",
    Color(0xFFA7D3FF) to "Sky Blue",
    Color(0xFFFFC1C1) to "Warm Coral"
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactInfoScreen(
    contact: ContactEntity,
    details: ContactRichDetails,
    callLogs: List<CallLogEntity>,
    defaultSimSlot: Int,
    activeSimCount: Int,
    whatsappEnhancement: Boolean,
    onBack: () -> Unit,
    onCall: (phoneNumber: String, simSlot: Int, isVideo: Boolean) -> Unit,
    onMessage: (phoneNumber: String) -> Unit,
    onEmail: (email: String) -> Unit,
    onWhatsApp: (phoneNumber: String) -> Unit,
    onEditClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWhitelist: () -> Unit,
    onToggleVoicemail: (Boolean) -> Unit,
    onSelectCallingSim: (Int) -> Unit,
    onSelectRingtone: (String) -> Unit,
    onSaveReminder: (String) -> Unit,
    onShare: () -> Unit,
    onMoveToAccount: (String) -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit,
    onShowMessage: (String) -> Unit,
    onLocalCall: ((contactName: String, phoneNumber: String) -> Unit)? = null,
    registeredPeers: List<LocalPeerDevice> = emptyList(),
    selfPhoneNumber: String = "",
    onRefreshRegisteredDevices: (() -> Unit)? = null,
    onSaveSelfPhoneNumber: ((String) -> Unit)? = null
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var isWhatsAppExpanded by remember { mutableStateOf(false) }
    var showTipCard by remember { mutableStateOf(true) }
    var showSimDialog by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }
    var showVerifyDialog by remember { mutableStateOf(false) }
    var showLocalCallDialog by remember { mutableStateOf(false) }
    var showMoveAccountDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            val title = if (uri == null) {
                "Silent"
            } else {
                RingtoneManager.getRingtone(context, uri)?.getTitle(context) ?: "Custom ringtone"
            }
            onSelectRingtone(title)
        }
    }

    val normalizedTarget = remember(contact.phoneNumber) { contact.phoneNumber.filter(Char::isDigit) }
    val contactCalls = remember(callLogs, normalizedTarget) {
        if (normalizedTarget.isEmpty()) emptyList()
        else callLogs.filter { entry ->
            val d = entry.phoneNumber.filter(Char::isDigit)
            if (d.isEmpty()) false
            else if (d == normalizedTarget) true
            else {
                val minLen = minOf(d.length, normalizedTarget.length)
                minLen >= 7 && d.takeLast(minOf(10, minLen)) == normalizedTarget.takeLast(minOf(10, minLen))
            }
        }.take(15)
    }
    val phones = details.phones.ifEmpty { listOf(ContactPhoneEntry(contact.phoneNumber, contact.label)) }
    val primaryPhone = phones.firstOrNull()?.number ?: contact.phoneNumber
    var deviceCacheRevision by remember { mutableStateOf(0) }
    val bondedBtPeers = remember(context, deviceCacheRevision) {
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) emptyList()
        else runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.takeIf { it.isEnabled }?.bondedDevices.orEmpty().map { dev ->
                LocalPeerDevice(
                    peerId = dev.address.orEmpty(),
                    displayName = dev.name?.takeIf { it.isNotBlank() } ?: dev.address.orEmpty(),
                    transport = LocalCallTransport.BLUETOOTH,
                    bluetoothAddress = dev.address
                )
            }
        }.getOrDefault(emptyList())
    }
    val registeredDevices: List<RegisteredNumberDevice> = remember(phones, contact.name, registeredPeers, bondedBtPeers, deviceCacheRevision) {
        phones.mapNotNull { entry ->
            LocalPeerIdentity.getRegisteredDeviceForNumber(
                context = context,
                phoneNumber = entry.number,
                contactName = contact.name,
                livePeers = registeredPeers,
                bondedBtPeers = bondedBtPeers
            )
        }.distinctBy { "${it.deviceName}|${it.transport}|${it.phoneHash}" }
    }
    val primaryRegisteredDevice = registeredDevices.firstOrNull()
    val effectiveSimSlot = if (contact.preferredSimSlot in 1..2) contact.preferredSimSlot else defaultSimSlot.coerceIn(1, 2)
    val carrierDisplay = details.carrierName.ifBlank {
        when (contact.preferredSimSlot) {
            1 -> "SIM 1"
            2 -> "SIM 2"
            else -> ""
        }
    }
    val hasEmail = details.email.isNotBlank() || contact.email.isNotBlank()
    val emailValue = details.email.ifBlank { contact.email }
    val infoAvatarColor = remember(contact.name) {
        infoAvatarPalettes[(contact.name.hashCode() and 0x7FFFFFFF) % infoAvatarPalettes.size]
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ContactCreamBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top App Bar matching Images 3 & 4
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("contact_info_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = ContactInkPrimary
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
            ) {
                Text(
                    text = contact.name,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Normal,
                    color = ContactInkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Circular Yellow Star Button
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("contact_info_favorite_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (contact.isFavorite) ContactYellowAccent else ContactPillBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (contact.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (contact.isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = ContactInkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            IconButton(
                onClick = onEditClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("contact_info_edit_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit contact",
                    tint = ContactInkPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = {
                    scope.launch {
                        listState.animateScrollToItem(5)
                    }
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("contact_info_settings_shortcut")
            ) {
                Icon(
                    imageVector = Icons.Outlined.ManageAccounts,
                    contentDescription = "Jump to contact settings",
                    tint = ContactInkPrimary,
                    modifier = Modifier.size(23.dp)
                )
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .clipToBounds(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0: Hero Avatar & Name
                item(key = "hero_avatar_name") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (!contact.photoUri.isNullOrBlank()) {
                            ContactAvatar(
                                name = contact.name,
                                photoUri = contact.photoUri,
                                size = 108.dp,
                                fontSizeSp = 44
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(108.dp)
                                    .clip(CircleShape)
                                    .background(infoAvatarColor.first),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = contact.name.trim().take(1).uppercase().ifEmpty { "?" },
                                    color = infoAvatarColor.second,
                                    fontSize = 46.sp,
                                    fontWeight = FontWeight.Normal
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = contact.name,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Normal,
                            color = ContactInkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (details.company.isNotBlank() || !contact.tagLabel.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = listOfNotNull(
                                    details.company.takeIf { it.isNotBlank() },
                                    contact.tagLabel?.takeIf { it.isNotBlank() }
                                ).joinToString(" · "),
                                fontSize = 13.sp,
                                color = ContactInkSecondary
                            )
                        }
                    }
                }

                // 1: Sticky 5 Circular Action Buttons (Call, Message, Video + WhatsApp badge, Local Call, Email)
                stickyHeader(key = "action_pills") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ContactCreamBg)
                            .padding(top = 4.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ContactInfoCircleAction(
                            icon = Icons.Filled.Call,
                            label = "Call",
                            enabled = primaryPhone.isNotBlank(),
                            testTag = "contact_info_call_pill",
                            modifier = Modifier.weight(1f),
                            onClick = { onCall(primaryPhone, effectiveSimSlot, false) }
                        )
                        ContactInfoCircleAction(
                            icon = Icons.AutoMirrored.Outlined.Chat,
                            label = "Message",
                            enabled = primaryPhone.isNotBlank(),
                            testTag = "contact_info_message_pill",
                            modifier = Modifier.weight(1f),
                            onClick = { onMessage(primaryPhone) }
                        )
                        ContactInfoCircleAction(
                            icon = Icons.Filled.Videocam,
                            label = "Video",
                            enabled = primaryPhone.isNotBlank(),
                            showWhatsAppBadge = whatsappEnhancement,
                            testTag = "contact_info_video_pill",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (whatsappEnhancement) {
                                    onWhatsApp(primaryPhone)
                                } else {
                                    onCall(primaryPhone, effectiveSimSlot, true)
                                }
                            }
                        )
                        ContactInfoCircleAction(
                            icon = Icons.Filled.PhoneBluetoothSpeaker,
                            label = "Local Call",
                            enabled = true,
                            testTag = "contact_info_local_call_pill",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (onLocalCall != null) {
                                    onLocalCall(contact.name, primaryPhone)
                                } else {
                                    showLocalCallDialog = true
                                }
                            }
                        )
                        ContactInfoCircleAction(
                            icon = Icons.Outlined.Email,
                            label = "Email",
                            enabled = hasEmail,
                            testTag = "contact_info_email_pill",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (hasEmail) {
                                    onEmail(emailValue)
                                } else {
                                    onShowMessage("No email saved. Tap Edit to add an email.")
                                }
                            }
                        )
                    }
                }

                // 2: Primary Phone & Info Card
                item(key = "phone_card") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(GroupCardSingleShape)
                            .background(ContactCardBg)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            phones.forEachIndexed { index, phone ->
                                if (index > 0) {
                                    HorizontalDivider(color = ContactDivider, modifier = Modifier.padding(horizontal = 16.dp))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onCall(phone.number, effectiveSimSlot, false) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Call,
                                        contentDescription = "Phone number",
                                        tint = ContactInkSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = formatFriendlyPhoneDisplay(phone.number),
                                            fontSize = 16.sp,
                                            color = ContactInkPrimary
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = if (carrierDisplay.isNotBlank()) "${phone.label} via " else phone.label,
                                                fontSize = 13.sp,
                                                color = ContactInkSecondary
                                            )
                                            if (carrierDisplay.isNotBlank()) {
                                                Text(
                                                    text = carrierDisplay,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = ContactTealCarrier
                                                )
                                            }
                                        }
                                    }
                                    IconButton(
                                        onClick = { onMessage(phone.number) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChatBubbleOutline,
                                            contentDescription = "Send message",
                                            tint = ContactInkSecondary,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            }

                            if (hasEmail) {
                                HorizontalDivider(color = ContactDivider, modifier = Modifier.padding(horizontal = 16.dp))
                                InfoDetailRow(
                                    icon = Icons.Outlined.Email,
                                    title = emailValue,
                                    subtitle = "Email",
                                    onClick = { onEmail(emailValue) }
                                )
                            }
                            if (details.address.isNotBlank()) {
                                HorizontalDivider(color = ContactDivider, modifier = Modifier.padding(horizontal = 16.dp))
                                InfoDetailRow(
                                    icon = Icons.Outlined.LocationOn,
                                    title = details.address,
                                    subtitle = "Address",
                                    onClick = {}
                                )
                            }
                            if (details.birthday.isNotBlank()) {
                                HorizontalDivider(color = ContactDivider, modifier = Modifier.padding(horizontal = 16.dp))
                                InfoDetailRow(
                                    icon = Icons.Outlined.Cake,
                                    title = details.birthday,
                                    subtitle = "Birthday",
                                    onClick = {}
                                )
                            }
                            if (details.notes.isNotBlank()) {
                                HorizontalDivider(color = ContactDivider, modifier = Modifier.padding(horizontal = 16.dp))
                                InfoDetailRow(
                                    icon = Icons.Outlined.Notes,
                                    title = details.notes,
                                    subtitle = "Notes",
                                    onClick = onEditClick
                                )
                            }
                        }
                    }
                }

                // 2b: Registered device for contact number(s) shown directly below contact info
                item(key = "registered_device_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_info_registered_device_card"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardTopShape)
                                .background(ContactPillBg)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Registered device",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = ContactInkPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        deviceCacheRevision++
                                        onRefreshRegisteredDevices?.invoke()
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("contact_info_refresh_device_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = "Refresh registered device",
                                        tint = ContactInkSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        if (registeredDevices.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(GroupCardBottomShape)
                                    .background(ContactCardBg)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Smartphone,
                                        contentDescription = "No registered device",
                                        tint = ContactInkSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "No device registered with this number",
                                            fontSize = 15.sp,
                                            color = ContactInkPrimary,
                                            modifier = Modifier.testTag("contact_info_registered_device_name")
                                        )
                                        Text(
                                            text = if (primaryPhone.isNotBlank()) {
                                                "${formatFriendlyPhoneDisplay(primaryPhone)} · Tap refresh when nearby on Wi-Fi"
                                            } else {
                                                "Add a phone number to match devices automatically"
                                            },
                                            fontSize = 12.5.sp,
                                            color = ContactInkSecondary
                                        )
                                    }
                                }
                            }
                        } else {
                            registeredDevices.forEachIndexed { idx, reg ->
                                val isLast = idx == registeredDevices.lastIndex
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(if (isLast) GroupCardBottomShape else GroupCardMidShape)
                                        .background(ContactCardBg)
                                        .clickable {
                                            val numToDial = reg.phoneNumber.ifBlank { primaryPhone }
                                            if (onLocalCall != null) {
                                                onLocalCall(contact.name, numToDial)
                                            } else {
                                                showLocalCallDialog = true
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (reg.transport == LocalCallTransport.BLUETOOTH) {
                                                Icons.Outlined.Bluetooth
                                            } else {
                                                Icons.Outlined.Smartphone
                                            },
                                            contentDescription = "Registered device",
                                            tint = if (reg.isLiveOnline) ContactOlivePrimary else ContactInkSecondary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = reg.deviceName,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = ContactInkPrimary,
                                                modifier = Modifier.testTag(
                                                    if (idx == 0) "contact_info_registered_device_name"
                                                    else "contact_info_registered_device_name_$idx"
                                                )
                                            )
                                            val transportLabel = if (reg.transport == LocalCallTransport.WIFI_LAN) {
                                                "Wi-Fi"
                                            } else {
                                                "Bluetooth"
                                            }
                                            val stateLabel = if (reg.isLiveOnline) "Available" else "Registered"
                                            val numDisplay = formatFriendlyPhoneDisplay(reg.phoneNumber.ifBlank { primaryPhone })
                                            Text(
                                                text = "$stateLabel via $transportLabel · $numDisplay",
                                                fontSize = 12.5.sp,
                                                color = if (reg.isLiveOnline) ContactOlivePrimary else ContactInkSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3: Recent activity grouped section
                item(key = "recent_activity") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardTopShape)
                                .background(ContactPillBg)
                        ) {
                            Text(
                                text = "Recent activity",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = ContactInkPrimary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                            )
                        }

                        if (contactCalls.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(if (showTipCard) GroupCardMidShape else GroupCardBottomShape)
                                    .background(ContactCardBg)
                            ) {
                                Text(
                                    text = "No recent calls with ${contact.name}",
                                    fontSize = 14.sp,
                                    color = ContactInkSecondary,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                                )
                            }
                        } else {
                            contactCalls.forEachIndexed { idx, log ->
                                val isLast = idx == contactCalls.lastIndex && !showTipCard
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(if (isLast) GroupCardBottomShape else GroupCardMidShape)
                                        .background(ContactCardBg)
                                        .clickable { onCall(log.phoneNumber, log.simSlot, false) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Call,
                                            contentDescription = null,
                                            tint = ContactInkSecondary,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = when {
                                                    log.direction == CallDirection.MISSED.name -> "Missed call"
                                                    log.durationSeconds > 0 -> "Call time ${formatCallDurationShort(log.durationSeconds)}"
                                                    else -> "Call ${log.direction.lowercase()}"
                                                },
                                                fontSize = 15.sp,
                                                color = if (log.direction == CallDirection.MISSED.name) ContactErrorRed else ContactInkPrimary
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = when (log.direction) {
                                                        CallDirection.MISSED.name -> Icons.AutoMirrored.Filled.CallMissed
                                                        CallDirection.INCOMING.name -> Icons.AutoMirrored.Filled.CallReceived
                                                        else -> Icons.AutoMirrored.Filled.CallMade
                                                    },
                                                    contentDescription = null,
                                                    tint = if (log.direction == CallDirection.MISSED.name) ContactErrorRed else ContactInkSecondary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = log.label.ifBlank { "Mobile" },
                                                    fontSize = 13.sp,
                                                    color = ContactInkSecondary
                                                )
                                            }
                                        }
                                        Text(
                                            text = formatRecentDayLabel(log.timestampMillis, log.formattedTime),
                                            fontSize = 12.sp,
                                            color = ContactInkSecondary
                                        )
                                    }
                                }
                            }
                        }

                        if (showTipCard) {
                            val accessTipText = remember {
                                buildAnnotatedString {
                                    append("To view messages from your contacts, ")
                                    withStyle(SpanStyle(color = ContactOlivePrimary, fontWeight = FontWeight.Medium)) {
                                        append("allow this app to access that info")
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(GroupCardBottomShape)
                                    .background(ContactCardBg)
                                    .clickable {
                                        val appSettingsIntent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        ).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(appSettingsIntent) }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = accessTipText,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = ContactInkSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { showTipCard = false }) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Dismiss tip",
                                            tint = ContactInkSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4: Connected apps card
                item(key = "connected_apps") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardTopShape)
                                .background(ContactPillBg)
                        ) {
                            Text(
                                text = "Connected apps",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = ContactInkPrimary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardBottomShape)
                                .background(ContactCardBg)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { isWhatsAppExpanded = !isWhatsAppExpanded }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    WhatsAppIcon(size = 24.dp)
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Text(
                                        text = "WhatsApp",
                                        fontSize = 15.sp,
                                        color = ContactInkPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(ContactChevronPillBg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isWhatsAppExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                            contentDescription = "Toggle WhatsApp options",
                                            tint = ContactInkSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                AnimatedVisibility(visible = isWhatsAppExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 54.dp, end = 16.dp, bottom = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Voice call $primaryPhone",
                                            fontSize = 14.sp,
                                            color = ContactTealCarrier,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onWhatsApp(primaryPhone) }
                                                .padding(vertical = 6.dp)
                                        )
                                        Text(
                                            text = "Message $primaryPhone",
                                            fontSize = 14.sp,
                                            color = ContactTealCarrier,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onWhatsApp(primaryPhone) }
                                                .padding(vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5: Contact settings segmented card list (matching screenshot 1:1)
                item(key = "contact_settings") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Contact settings",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = ContactInkPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        )

                        // Top utility group
                        ContactSettingsRow(
                            icon = Icons.Outlined.SimCard,
                            title = "Calling SIM",
                            subtitle = when (contact.preferredSimSlot) {
                                1 -> "SIM 1"
                                2 -> "SIM 2"
                                else -> carrierDisplay.ifBlank { if (activeSimCount >= 2) "Default (SIM $defaultSimSlot)" else "SIM 1" }
                            },
                            shape = GroupCardTopShape,
                            onClick = { showSimDialog = true }
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.MusicNote,
                            title = "Contact ringtone",
                            subtitle = contact.ringtoneName.ifBlank { "Default (System)" },
                            shape = GroupCardMidShape,
                            onClick = {
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Ringtone for ${contact.name}")
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Settings.System.DEFAULT_RINGTONE_URI)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                }
                                runCatching { ringtoneLauncher.launch(intent) }.onFailure {
                                    onShowMessage("Ringtone picker unavailable")
                                }
                            }
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.Share,
                            title = "Share contact",
                            shape = GroupCardMidShape,
                            onClick = onShare
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.AddToHomeScreen,
                            title = "Add to home screen",
                            shape = GroupCardBottomShape,
                            onClick = {
                                val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$primaryPhone")).apply {
                                    setPackage(context.packageName)
                                }
                                val shortcut = ShortcutInfoCompat.Builder(context, "contact_${contact.id}")
                                    .setShortLabel(contact.name)
                                    .setLongLabel("Call ${contact.name}")
                                    .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                                    .setIntent(dialIntent)
                                    .build()
                                if (ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
                                    ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
                                    onShowMessage("Pinned ${contact.name} to Home screen")
                                } else {
                                    onShowMessage("Launcher does not support pinned shortcuts")
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Middle feature group matching screenshot: Reminders, Verify keys, Local Call (Bluetooth / Wi-Fi)
                        val reminderSubtitle = listOfNotNull(
                            contact.tagLabel?.takeIf { it.isNotBlank() },
                            if (contact.isWhitelisted) "VIP Whitelist enabled" else null
                        ).joinToString(" · ").ifBlank { null }
                        ContactSettingsRow(
                            icon = Icons.Outlined.EventNote,
                            title = "Reminders",
                            subtitle = reminderSubtitle,
                            shape = GroupCardTopShape,
                            onClick = { showReminderDialog = true }
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.VerifiedUser,
                            title = "Verify keys",
                            subtitle = "Verify end-to-end encryption with this contact",
                            shape = GroupCardMidShape,
                            onClick = { showVerifyDialog = true }
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.WifiCalling3,
                            title = "Local Call (Bluetooth / Wi-Fi)",
                            subtitle = if (primaryRegisteredDevice != null) {
                                "Device: ${primaryRegisteredDevice.deviceName} · Number-verified"
                            } else {
                                "Identified by contact number · Never rings strangers"
                            },
                            shape = GroupCardBottomShape,
                            modifier = Modifier.testTag("contact_info_local_call_row"),
                            onClick = {
                                if (onLocalCall != null) {
                                    onLocalCall(contact.name, primaryPhone)
                                } else {
                                    showLocalCallDialog = true
                                }
                            }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Lower account & management group matching screenshot
                        ContactSettingsRow(
                            icon = Icons.AutoMirrored.Outlined.ExitToApp,
                            title = "Move to another account",
                            shape = GroupCardTopShape,
                            onClick = { showMoveAccountDialog = true }
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardMidShape)
                                .background(ContactCardBg)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleVoicemail(!contact.sendToVoicemail) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Voicemail,
                                    contentDescription = null,
                                    tint = ContactInkSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(
                                    text = "Send to voicemail",
                                    fontSize = 15.sp,
                                    color = ContactInkPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = contact.sendToVoicemail,
                                    onCheckedChange = onToggleVoicemail,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = ContactOlivePrimary,
                                        uncheckedThumbColor = ContactOutline,
                                        uncheckedTrackColor = ContactCardBg,
                                        uncheckedBorderColor = ContactOutline
                                    )
                                )
                            }
                        }
                        ContactSettingsRow(
                            icon = Icons.Outlined.Block,
                            title = "Block numbers",
                            tint = ContactErrorRed,
                            shape = GroupCardMidShape,
                            onClick = onBlock
                        )
                        ContactSettingsRow(
                            icon = Icons.Outlined.DeleteOutline,
                            title = "Delete",
                            tint = ContactErrorRed,
                            shape = GroupCardBottomShape,
                            onClick = { showDeleteConfirm = true }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Full pill footer card matching screenshot
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(GroupCardSingleShape)
                                .background(ContactCardBg)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Contact info from",
                                    fontSize = 13.sp,
                                    color = ContactInkSecondary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(ContactOlivePrimary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = details.accountName.trim().take(1).uppercase().ifEmpty { "D" },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = details.accountName,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = ContactInkPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSimDialog) {
        AlertDialog(
            onDismissRequest = { showSimDialog = false },
            containerColor = ContactCardBg,
            title = { Text("Calling SIM for ${contact.name}", color = ContactInkPrimary) },
            text = {
                Column {
                    listOf(
                        0 to "App default (SIM $defaultSimSlot)",
                        1 to "Always use SIM 1",
                        2 to "Always use SIM 2"
                    ).forEach { (slot, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectCallingSim(slot)
                                    showSimDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = contact.preferredSimSlot == slot,
                                onClick = {
                                    onSelectCallingSim(slot)
                                    showSimDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(label, color = ContactInkPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSimDialog = false }) {
                    Text("Close", color = ContactOlivePrimary)
                }
            }
        )
    }

    if (showReminderDialog) {
        var note by remember(contact.tagLabel) { mutableStateOf(contact.tagLabel.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            containerColor = ContactCardBg,
            title = { Text("Reminders & Priority", color = ContactInkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Reminder shown on contact card") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ContactPillBg.copy(alpha = 0.5f))
                            .clickable(onClick = onToggleWhitelist)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("VIP / Family whitelist", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ContactInkPrimary)
                            Text("Allow calls even in DND", fontSize = 12.sp, color = ContactInkSecondary)
                        }
                        Switch(
                            checked = contact.isWhitelisted,
                            onCheckedChange = { onToggleWhitelist() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ContactOlivePrimary,
                                uncheckedThumbColor = ContactOutline,
                                uncheckedTrackColor = ContactCardBg,
                                uncheckedBorderColor = ContactOutline
                            )
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveReminder(note)
                        showReminderDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ContactOlivePrimary)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReminderDialog = false }) {
                    Text("Cancel", color = ContactInkSecondary)
                }
            }
        )
    }

    if (showMoveAccountDialog) {
        var customAccount by remember(details.accountName) {
            mutableStateOf(
                if (details.accountName.contains("@")) details.accountName else ""
            )
        }
        val presetAccounts = remember(details.accountName) {
            buildList {
                add("Device")
                add("SIM 1")
                if (details.accountName.isNotBlank() && details.accountName != "Device" && details.accountName != "SIM 1") {
                    add(details.accountName)
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showMoveAccountDialog = false },
            containerColor = ContactCardBg,
            title = { Text("Move to another account", color = ContactInkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presetAccounts.forEach { acc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onMoveToAccount(acc)
                                    showMoveAccountDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = details.accountName == acc,
                                onClick = {
                                    onMoveToAccount(acc)
                                    showMoveAccountDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(acc, color = ContactInkPrimary)
                        }
                    }
                    OutlinedTextField(
                        value = customAccount,
                        onValueChange = { customAccount = it },
                        label = { Text("Email / account name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = customAccount.trim().ifEmpty { details.accountName }
                        onMoveToAccount(target)
                        showMoveAccountDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ContactOlivePrimary)
                ) {
                    Text("Move")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMoveAccountDialog = false }) {
                    Text("Cancel", color = ContactInkSecondary)
                }
            }
        )
    }

    if (showVerifyDialog) {
        val safetyCode = remember(primaryPhone) { buildSafetyFingerprint(primaryPhone) }
        val initialSelfPhone = remember(selfPhoneNumber, showVerifyDialog) {
            selfPhoneNumber.ifBlank { LocalPeerIdentity.getSelfPhoneNumber(context) }
        }
        var myPhoneInput by remember(initialSelfPhone) { mutableStateOf(initialSelfPhone) }
        val myNumberValid = LocalPeerIdentity.hashPhoneDigits(myPhoneInput).isNotEmpty()
        AlertDialog(
            onDismissRequest = { showVerifyDialog = false },
            containerColor = ContactCardBg,
            title = { Text("Verify Number & Device", color = ContactInkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Local calls verify identity using your contact's phone number (${formatFriendlyPhoneDisplay(primaryPhone)}).",
                        fontSize = 12.5.sp,
                        color = ContactInkSecondary
                    )
                    OutlinedTextField(
                        value = myPhoneInput,
                        onValueChange = { myPhoneInput = it.take(24) },
                        label = { Text("Your Local Call Number") },
                        placeholder = { Text("e.g. +91 9876543210") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verify_dialog_self_number_input")
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ContactPillBg)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Registered device for ${contact.name}",
                                fontSize = 12.sp,
                                color = ContactInkSecondary
                            )
                            Text(
                                text = primaryRegisteredDevice?.deviceName ?: "No device registered yet",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ContactOlivePrimary
                            )
                        }
                    }
                    Text(
                        text = "Call verification fingerprint: $safetyCode",
                        fontSize = 11.5.sp,
                        color = ContactInkSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (myNumberValid) {
                            LocalPeerIdentity.saveSelfPhoneNumber(context, myPhoneInput.trim())
                            onSaveSelfPhoneNumber?.invoke(myPhoneInput.trim())
                            onShowMessage("Saved your Local Call number")
                        }
                        showVerifyDialog = false
                    }
                ) {
                    Text(
                        if (myNumberValid) "Save Number" else "Done",
                        color = ContactOlivePrimary
                    )
                }
            },
            dismissButton = {
                if (primaryRegisteredDevice != null) {
                    TextButton(
                        onClick = {
                            LocalPeerIdentity.clearBoundDeviceForContact(context, primaryPhone, contact.name)
                            deviceCacheRevision++
                            onShowMessage("Cleared registered device for ${contact.name}")
                        }
                    ) {
                        Text("Clear Device", color = ContactInkSecondary)
                    }
                }
            }
        )
    }

    if (showLocalCallDialog) {
        val btEnabled = remember(showLocalCallDialog) {
            runCatching {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                bm?.adapter?.isEnabled == true
            }.getOrDefault(false)
        }
        val wifiEnabled = remember(showLocalCallDialog) {
            runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.isWifiEnabled == true
            }.getOrDefault(false)
        }
        AlertDialog(
            onDismissRequest = { showLocalCallDialog = false },
            containerColor = ContactCardBg,
            title = {
                Text(
                    "Local Call (${contact.name})",
                    color = ContactInkPrimary,
                    fontWeight = FontWeight.Medium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Call offline over Bluetooth or same Wi-Fi network when both devices register their phone numbers in this dialer.",
                        fontSize = 13.sp,
                        color = ContactInkSecondary
                    )
                    if (primaryRegisteredDevice != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ContactPillBg)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Smartphone,
                                contentDescription = "Registered device",
                                tint = ContactOlivePrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Registered Device", fontSize = 12.sp, color = ContactInkSecondary)
                                Text(primaryRegisteredDevice.deviceName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ContactInkPrimary)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ContactPillBg.copy(alpha = 0.6f))
                            .clickable {
                                showLocalCallDialog = false
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure { onShowMessage("Bluetooth settings unavailable") }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bluetooth,
                            contentDescription = "Bluetooth",
                            tint = if (btEnabled) ContactOlivePrimary else ContactInkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bluetooth Audio & Pairing", fontSize = 14.sp, color = ContactInkPrimary)
                            Text(
                                text = if (btEnabled) "Bluetooth is ON — tap to connect peer" else "Bluetooth is OFF — tap to enable",
                                fontSize = 12.sp,
                                color = ContactInkSecondary
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ContactPillBg.copy(alpha = 0.6f))
                            .clickable {
                                showLocalCallDialog = false
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure { onShowMessage("Wi-Fi settings unavailable") }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = "Wi-Fi",
                            tint = if (wifiEnabled) ContactOlivePrimary else ContactInkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi Local Network", fontSize = 14.sp, color = ContactInkPrimary)
                            Text(
                                text = if (wifiEnabled) "Wi-Fi is ON — ready for local network" else "Wi-Fi is OFF — Bluetooth will be used instead",
                                fontSize = 12.sp,
                                color = ContactInkSecondary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (primaryPhone.isNotBlank()) {
                    Button(
                        onClick = {
                            showLocalCallDialog = false
                            onCall(primaryPhone, effectiveSimSlot, false)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ContactOlivePrimary)
                    ) {
                        Text("Call Normally")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocalCallDialog = false }) {
                    Text("Close", color = ContactInkSecondary)
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = ContactCardBg,
            title = { Text("Delete contact?", color = ContactInkPrimary) },
            text = { Text("Remove ${contact.name} from your contacts?", color = ContactInkSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    }
                ) {
                    Text("Delete", color = ContactErrorRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = ContactInkSecondary)
                }
            }
        )
    }
}

@Composable
fun EditContactScreen(
    existingContact: ContactEntity?,
    initialDetails: ContactRichDetails,
    prefillNumber: String,
    onClose: () -> Unit,
    onSave: (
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
    ) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenSystemEditor: (String, String) -> Unit
) {
    BackHandler(onBack = onClose)

    val isCreate = existingContact == null
    var firstName by remember(existingContact?.id, initialDetails.firstName) {
        mutableStateOf(
            if (existingContact != null) {
                initialDetails.firstName.ifBlank { existingContact.name.substringBefore(" ") }
            } else {
                ""
            }
        )
    }
    var surname by remember(existingContact?.id, initialDetails.surname) {
        mutableStateOf(
            if (existingContact != null) {
                initialDetails.surname.ifBlank { existingContact.name.substringAfter(" ", "") }
            } else {
                ""
            }
        )
    }
    var company by remember(existingContact?.id, initialDetails.company) {
        mutableStateOf(initialDetails.company)
    }

    val phoneEntries = remember(existingContact?.id, initialDetails.phones, prefillNumber) {
        mutableStateListOf<ContactPhoneEntry>().apply {
            val seed = when {
                initialDetails.phones.isNotEmpty() -> initialDetails.phones
                existingContact != null -> listOf(ContactPhoneEntry(existingContact.phoneNumber, existingContact.label))
                prefillNumber.isNotBlank() -> listOf(ContactPhoneEntry(prefillNumber, "Mobile"))
                else -> listOf(ContactPhoneEntry("", "Mobile"))
            }
            addAll(seed)
        }
    }

    var notes by remember(existingContact?.id, initialDetails.notes) {
        mutableStateOf(initialDetails.notes)
    }
    var email by remember(existingContact?.id, initialDetails.email) {
        mutableStateOf(initialDetails.email)
    }
    var birthday by remember(existingContact?.id, initialDetails.birthday) {
        mutableStateOf(initialDetails.birthday)
    }
    var address by remember(existingContact?.id, initialDetails.address) {
        mutableStateOf(initialDetails.address)
    }
    var labels by remember(existingContact?.id) {
        mutableStateOf(existingContact?.tagLabel.orEmpty())
    }
    var otherField by remember(existingContact?.id) {
        mutableStateOf("")
    }

    var showEmail by remember(existingContact?.id, initialDetails.email) {
        mutableStateOf(initialDetails.email.isNotBlank())
    }
    var showBirthday by remember(existingContact?.id, initialDetails.birthday) {
        mutableStateOf(initialDetails.birthday.isNotBlank())
    }
    var showAddress by remember(existingContact?.id, initialDetails.address) {
        mutableStateOf(initialDetails.address.isNotBlank())
    }
    var showLabels by remember(existingContact?.id) {
        mutableStateOf(!existingContact?.tagLabel.isNullOrBlank())
    }
    var showOther by remember { mutableStateOf(false) }

    var isFavorite by remember(existingContact?.id) {
        mutableStateOf(existingContact?.isFavorite == true)
    }
    var photoUri by remember(existingContact?.id) {
        mutableStateOf(existingContact?.photoUri)
    }
    var cardThemeIdx by remember(existingContact?.id) {
        mutableIntStateOf(existingContact?.callingCardTheme ?: 0)
    }
    var showTopOverflow by remember { mutableStateOf(false) }
    var showCardOverflow by remember { mutableStateOf(false) }
    var activeLabelDropdownIndex by remember { mutableIntStateOf(-1) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoUri = uri.toString()
        }
    }

    val accountDisplay = initialDetails.accountName.ifBlank { "device storage" }
    val cardThemeColor = callingCardThemes[cardThemeIdx % callingCardThemes.size].first

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ContactOlivePrimary,
        unfocusedBorderColor = ContactOutline,
        focusedLabelColor = ContactOlivePrimary,
        unfocusedLabelColor = ContactInkSecondary,
        focusedTextColor = ContactInkPrimary,
        unfocusedTextColor = ContactInkPrimary,
        cursorColor = ContactOlivePrimary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ContactCreamBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Top App Bar matching Screenshots 1 & 2
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("edit_contact_close_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Discard changes",
                    tint = ContactInkPrimary
                )
            }

            Text(
                text = if (isCreate) "Create contact" else "Edit contact",
                fontSize = 20.sp,
                fontWeight = FontWeight.Normal,
                color = ContactInkPrimary,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )

            // Star toggle circle
            IconButton(
                onClick = { isFavorite = !isFavorite },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("edit_contact_star_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (isFavorite) ContactYellowAccent else ContactPillBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Favorite contact",
                        tint = ContactInkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Olive-green Save pill button
            Button(
                onClick = {
                    val combinedNotes = listOf(notes.trim(), otherField.trim())
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                    onSave(
                        firstName,
                        surname,
                        company,
                        phoneEntries.toList(),
                        email,
                        birthday,
                        address,
                        combinedNotes,
                        labels.trim().ifBlank { null },
                        photoUri,
                        isFavorite,
                        cardThemeIdx,
                        accountDisplay
                    )
                },
                enabled = firstName.isNotBlank() || surname.isNotBlank() || phoneEntries.any { it.number.isNotBlank() },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ContactOlivePrimary,
                    contentColor = Color.White,
                    disabledContainerColor = ContactOlivePrimary.copy(alpha = 0.4f),
                    disabledContentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(40.dp)
                    .testTag("edit_contact_save_button")
            ) {
                Text(
                    text = "Save",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Box {
                IconButton(
                    onClick = { showTopOverflow = true },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More edit options",
                        tint = ContactInkPrimary
                    )
                }
                DropdownMenu(
                    expanded = showTopOverflow,
                    onDismissRequest = { showTopOverflow = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Open system editor") },
                        onClick = {
                            showTopOverflow = false
                            val fullName = listOf(firstName, surname).filter { it.isNotBlank() }.joinToString(" ")
                            onOpenSystemEditor(fullName, phoneEntries.firstOrNull()?.number.orEmpty())
                        }
                    )
                    if (onDelete != null) {
                        DropdownMenuItem(
                            text = { Text("Delete contact", color = ContactErrorRed) },
                            onClick = {
                                showTopOverflow = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Picture and calling card container (Screenshot 1)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ContactCardBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Picture and calling card",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = ContactInkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Box {
                                IconButton(
                                    onClick = { showCardOverflow = true },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "Card options",
                                        tint = ContactInkSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showCardOverflow,
                                    onDismissRequest = { showCardOverflow = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Choose photo") },
                                        onClick = {
                                            showCardOverflow = false
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                    )
                                    if (!photoUri.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text("Remove photo") },
                                            onClick = {
                                                showCardOverflow = false
                                                photoUri = null
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Switch calling card theme") },
                                        onClick = {
                                            showCardOverflow = false
                                            cardThemeIdx = (cardThemeIdx + 1) % callingCardThemes.size
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Left: Picture picker with yellow silhouette & '+' badge
                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clickable {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (!photoUri.isNullOrBlank()) {
                                    ContactAvatar(
                                        name = firstName.ifBlank { "?" },
                                        photoUri = photoUri,
                                        size = 104.dp,
                                        fontSizeSp = 40
                                    )
                                } else {
                                    Canvas(modifier = Modifier.size(104.dp)) {
                                        drawCircle(color = cardThemeColor)
                                        // Soft silhouette + subtle cool rim accent like screenshot 1
                                        val headRadius = size.minDimension * 0.16f
                                        val headCenter = Offset(size.width * 0.5f, size.height * 0.36f)
                                        drawCircle(
                                            color = Color(0xFFB7C5C8),
                                            radius = headRadius * 1.07f,
                                            center = headCenter + Offset(-1.5f, 1.5f)
                                        )
                                        drawCircle(
                                            color = cardThemeColor.copy(alpha = 0.85f),
                                            radius = headRadius,
                                            center = headCenter
                                        )
                                        drawCircle(
                                            color = Color(0xFFD7C800),
                                            radius = headRadius,
                                            center = headCenter
                                        )
                                        drawArc(
                                            color = Color(0xFFD7C800),
                                            startAngle = 195f,
                                            sweepAngle = 150f,
                                            useCenter = true,
                                            topLeft = Offset(size.width * 0.14f, size.height * 0.56f),
                                            size = Size(size.width * 0.72f, size.height * 0.60f)
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFECE9D8),
                                    modifier = Modifier
                                        .size(30.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-2).dp, y = 4.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = "Add contact photo",
                                            tint = ContactInkPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            // Right: Calling card phone preview with '+' badge
                            Box(
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(152.dp)
                                    .clickable {
                                        cardThemeIdx = (cardThemeIdx + 1) % callingCardThemes.size
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(
                                    modifier = Modifier
                                        .width(82.dp)
                                        .height(142.dp)
                                ) {
                                    val corner = 12.dp.toPx()
                                    drawRoundRect(
                                        color = cardThemeColor,
                                        cornerRadius = CornerRadius(corner, corner)
                                    )
                                    // Top caller title & pill bars
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.7f),
                                        topLeft = Offset(size.width * 0.28f, size.height * 0.08f),
                                        size = Size(size.width * 0.44f, 4.dp.toPx()),
                                        cornerRadius = CornerRadius(4f, 4f)
                                    )
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.92f),
                                        topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
                                        size = Size(size.width * 0.72f, 9.dp.toPx()),
                                        cornerRadius = CornerRadius(10f, 10f)
                                    )
                                    // Sun + mountain art inside preview
                                    drawCircle(
                                        color = Color(0xFFCEBE00),
                                        radius = size.width * 0.075f,
                                        center = Offset(size.width * 0.28f, size.height * 0.42f)
                                    )
                                    val mountain = Path().apply {
                                        moveTo(size.width * 0.10f, size.height * 0.66f)
                                        lineTo(size.width * 0.34f, size.height * 0.49f)
                                        lineTo(size.width * 0.52f, size.height * 0.60f)
                                        lineTo(size.width * 0.70f, size.height * 0.42f)
                                        lineTo(size.width * 0.92f, size.height * 0.66f)
                                        close()
                                    }
                                    drawPath(mountain, color = Color(0xFFCEBE00))
                                    // Subtle cool accent edge on mountain
                                    drawLine(
                                        color = Color(0xFFB7C5C8),
                                        start = Offset(size.width * 0.70f, size.height * 0.42f),
                                        end = Offset(size.width * 0.92f, size.height * 0.66f),
                                        strokeWidth = 2.5f
                                    )
                                    // Bottom call pill bar + center green/white circle
                                    drawRoundRect(
                                        color = Color(0xFFCEBE00).copy(alpha = 0.65f),
                                        topLeft = Offset(size.width * 0.14f, size.height * 0.80f),
                                        size = Size(size.width * 0.72f, 18.dp.toPx()),
                                        cornerRadius = CornerRadius(20f, 20f)
                                    )
                                    drawCircle(
                                        color = Color.White,
                                        radius = 8.dp.toPx(),
                                        center = Offset(size.width * 0.50f, size.height * 0.86f)
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFECE9D8),
                                    modifier = Modifier
                                        .size(30.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-2).dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = "Customize calling card theme",
                                            tint = ContactInkPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Core Contact Fields matching Screenshot 1 & 2
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it },
                    label = { Text("First name") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_contact_first_name")
                )

                OutlinedTextField(
                    value = surname,
                    onValueChange = { surname = it },
                    label = { Text("Surname") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_contact_surname")
                )

                Spacer(modifier = Modifier.height(2.dp))

                OutlinedTextField(
                    value = company,
                    onValueChange = { company = it },
                    label = { Text("Company") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                // Phone Rows with leading Globe dropdown + trailing red remove circle
                phoneEntries.forEachIndexed { index, entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = entry.number,
                            onValueChange = { newVal ->
                                phoneEntries[index] = entry.copy(number = newVal)
                            },
                            label = { Text("Phone (${entry.label})") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            colors = fieldColors,
                            leadingIcon = {
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { activeLabelDropdownIndex = index }
                                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Language,
                                            contentDescription = "Phone label",
                                            tint = ContactInkPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = ContactInkPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = activeLabelDropdownIndex == index,
                                        onDismissRequest = { activeLabelDropdownIndex = -1 }
                                    ) {
                                        listOf("Mobile", "Home", "Work", "Other").forEach { lbl ->
                                            DropdownMenuItem(
                                                text = { Text(lbl) },
                                                onClick = {
                                                    phoneEntries[index] = entry.copy(label = lbl)
                                                    activeLabelDropdownIndex = -1
                                                }
                                            )
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("edit_contact_phone_$index")
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        IconButton(
                            onClick = {
                                if (phoneEntries.size > 1) {
                                    phoneEntries.removeAt(index)
                                } else {
                                    phoneEntries[0] = entry.copy(number = "")
                                }
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RemoveCircleOutline,
                                contentDescription = "Remove phone number",
                                tint = ContactErrorRed
                            )
                        }
                    }
                }

                Text(
                    text = "Add phone",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = ContactOlivePrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { phoneEntries.add(ContactPhoneEntry("", "Mobile")) }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                )

                // Notes OutlinedTextField
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    minLines = 3,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                // Dynamically added "Add more info" fields when activated
                if (showEmail) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (showBirthday) {
                    OutlinedTextField(
                        value = birthday,
                        onValueChange = { birthday = it },
                        label = { Text("Birthday (e.g. 1998-05-14)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (showAddress) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Address") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (showLabels) {
                    OutlinedTextField(
                        value = labels,
                        onValueChange = { labels = it },
                        label = { Text("Labels") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (showOther) {
                    OutlinedTextField(
                        value = otherField,
                        onValueChange = { otherField = it },
                        label = { Text("Other info") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // "Add more info" yellow capsule grid (Screenshot 2)
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Add more info",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = ContactInkPrimary
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AddMoreInfoYellowPill(
                            icon = Icons.Outlined.Email,
                            label = "Email",
                            modifier = Modifier.weight(1f),
                            onClick = { showEmail = true }
                        )
                        AddMoreInfoYellowPill(
                            icon = Icons.Outlined.Cake,
                            label = "Birthday",
                            modifier = Modifier.weight(1f),
                            onClick = { showBirthday = true }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AddMoreInfoYellowPill(
                            icon = Icons.Outlined.LocationOn,
                            label = "Address",
                            modifier = Modifier.weight(1f),
                            onClick = { showAddress = true }
                        )
                        AddMoreInfoYellowPill(
                            icon = Icons.Outlined.Label,
                            label = "Labels",
                            modifier = Modifier.weight(1f),
                            onClick = { showLabels = true }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AddMoreInfoYellowPill(
                            icon = Icons.Outlined.PostAdd,
                            label = "Other",
                            modifier = Modifier.weight(1f),
                            onClick = { showOther = true }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Footer matching Screenshot 2
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saving to $accountDisplay",
                        fontSize = 13.sp,
                        color = ContactInkSecondary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(ContactOlivePrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = accountDisplay.trim().take(1).uppercase().ifEmpty { "D" },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactInfoCircleAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    showWhatsAppBadge: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(54.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = if (enabled) ContactPillBg else ContactPillMutedBg,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (enabled) ContactInkPrimary else ContactInkSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (showWhatsAppBadge && enabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 2.dp, y = 2.dp)
                ) {
                    WhatsAppIcon(size = 19.dp)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (enabled) ContactInkPrimary else ContactInkSecondary.copy(alpha = 0.6f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InfoDetailRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = subtitle,
            tint = ContactInkSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 15.sp, color = ContactInkPrimary)
            Text(text = subtitle, fontSize = 12.sp, color = ContactInkSecondary)
        }
    }
}

@Composable
private fun ContactSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color = ContactInkPrimary,
    shape: Shape,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ContactCardBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (tint == ContactErrorRed) ContactErrorRed else ContactInkSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                color = tint
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    color = ContactInkSecondary
                )
            }
        }
    }
}

@Composable
private fun AddMoreInfoYellowPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = ContactYellowAccent,
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = ContactInkPrimary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = ContactInkPrimary
            )
        }
    }
}

private fun formatFriendlyPhoneDisplay(raw: String): String {
    val clean = raw.trim()
    val digits = clean.filter(Char::isDigit)
    if (clean.startsWith("01") && digits.length == 11 && !clean.contains("-")) {
        return "${digits.substring(0, 5)}-${digits.substring(5)}"
    }
    return clean
}

private fun formatCallDurationShort(seconds: Int): String {
    if (seconds < 60) return "${seconds}s"
    val mins = seconds / 60
    val rem = seconds % 60
    return if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
}

private val recentDayThreadLocal = ThreadLocal<SimpleDateFormat>()

private fun formatRecentDayLabel(timestampMillis: Long, fallback: String): String {
    if (timestampMillis <= 0L) return fallback
    return runCatching {
        val fmt = recentDayThreadLocal.get() ?: SimpleDateFormat("EEE", Locale.getDefault()).also {
            recentDayThreadLocal.set(it)
        }
        fmt.format(Date(timestampMillis))
    }.getOrDefault(fallback)
}

private fun buildSafetyFingerprint(number: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(number.toByteArray())
    return digest.take(12).joinToString(" ") { b -> "%02X".format(b) }
}
