package com.example.localcall

import android.os.Bundle

internal object LocalCallIpc {
    const val ACTION_START_LISTENER = "com.sufer.callservice.action.START_LOCAL_LISTENER"
    const val ACTION_STOP_LISTENER = "com.sufer.callservice.action.STOP_LOCAL_LISTENER"
    const val ACTION_ANSWER_LOCAL_CALL = "com.sufer.callservice.action.ANSWER_LOCAL_CALL"
    const val ACTION_DECLINE_LOCAL_CALL = "com.sufer.callservice.action.DECLINE_LOCAL_CALL"
    const val ACTION_END_LOCAL_CALL = "com.sufer.callservice.action.END_LOCAL_CALL"
    const val ACTION_OPEN_LOCAL_CALL = "com.sufer.callservice.action.OPEN_LOCAL_CALL"
    const val ACTION_WATCHDOG_PING = "com.sufer.callservice.action.WATCHDOG_PING"
    const val ACTION_RESTART_LISTENER = "com.sufer.callservice.action.RESTART_LOCAL_LISTENER"

    const val PREFS_NAME = "sufer_local_call_prefs"
    const val PREF_BG_ENABLED = "bg_listener_enabled"
    const val PREF_BG_BLOCKED_BY_OS = "bg_listener_blocked_by_os"
    const val PREF_FLASH_ENABLED = "flash_for_calls"
    const val PREF_FULLSCREEN_CALLER_ID = "fullscreen_caller_id"
    const val PREF_AI_NOISE_ENABLED = "ai_noise_enabled"
    const val PREF_AI_NOISE_LEVEL = "ai_noise_level"
    const val PREF_AI_VOICE_PRESET = "ai_voice_preset"
    const val PEERS_PREFS_NAME = "sufer_local_call_peers"

    // Client -> Service (:localcall)
    const val MSG_REGISTER_CLIENT = 1
    const val MSG_UNREGISTER_CLIENT = 2
    const val MSG_START_PASSIVE = 3
    const val MSG_START_AUTO_CALL = 4
    const val MSG_START_BT_CALL = 5
    const val MSG_DISMISS_PROMPT = 6
    const val MSG_ANSWER_CALL = 7
    const val MSG_DECLINE_CALL = 8
    const val MSG_TOGGLE_MUTE = 9
    const val MSG_TOGGLE_SPEAKER = 10
    const val MSG_END_CALL = 11
    const val MSG_SILENCE_RINGER = 12
    const val MSG_UPDATE_PREFS = 13
    const val MSG_TOGGLE_LOCAL_VIDEO = 14
    const val MSG_SWITCH_CAMERA = 15
    const val MSG_SEND_VIDEO_FRAME = 16
    const val MSG_SET_MIC_YIELD = 17
    const val MSG_SEND_TRANSLATION = 18
    const val MSG_SET_SELF_PHONE_NUMBER = 19
    const val MSG_BIND_CONTACT_DEVICE = 20
    const val MSG_REFRESH_PEERS = 21
    const val MSG_TOGGLE_RECORDING = 22
    const val MSG_SET_RECORDING = 23

    // Service (:localcall) -> Client
    const val EVENT_SESSION_STATE = 101
    const val EVENT_SETUP_PROMPT = 102
    const val EVENT_STATUS_MESSAGE = 103
    const val EVENT_REMOTE_VIDEO_FRAME = 104
    const val EVENT_REMOTE_TRANSLATION = 105
    const val EVENT_REGISTERED_PEERS = 106

    const val KEY_HAS_VALUE = "has_value"
    const val KEY_CALL_ID = "call_id"
    const val KEY_PEER_NAME = "peer_name"
    const val KEY_CONTACT_NAME = "contact_name"
    const val KEY_PHONE_NUMBER = "phone_number"
    const val KEY_PHONE_NUMBERS = "phone_numbers"
    const val KEY_TRANSPORT = "transport"
    const val KEY_DIRECTION = "direction"
    const val KEY_PHASE = "phase"
    const val KEY_DURATION_SECONDS = "duration_seconds"
    const val KEY_IS_MUTED = "is_muted"
    const val KEY_IS_SPEAKER_ON = "is_speaker_on"
    const val KEY_IS_VIDEO = "is_video"
    const val KEY_IS_LOCAL_VIDEO = "is_local_video"
    const val KEY_IS_REMOTE_VIDEO = "is_remote_video"
    const val KEY_IS_FRONT_CAMERA = "is_front_camera"
    const val KEY_IS_RECORDING = "is_recording"
    const val KEY_RECORDING_SECONDS = "recording_seconds"
    const val KEY_AUTO_RECORD_CALLS = "auto_record_calls"
    const val KEY_VIDEO_FRAME = "video_frame"
    const val KEY_MIC_YIELDED = "mic_yielded"
    const val KEY_STATUS_DETAIL = "status_detail"
    const val KEY_BT_ADDRESS = "bt_address"
    const val KEY_DEVICE_NAME = "device_name"
    const val KEY_REASON = "reason"
    const val KEY_MESSAGE = "message"
    const val KEY_FLASH_FOR_CALLS = "flash_for_calls"
    const val KEY_FULLSCREEN_CALLER_ID = "fullscreen_caller_id"
    const val KEY_AI_NOISE_ENABLED = "ai_noise_enabled"
    const val KEY_AI_NOISE_LEVEL = "ai_noise_level"
    const val KEY_AI_VOICE_PRESET = "ai_voice_preset"

    const val KEY_WIFI_CONNECTED = "wifi_connected"
    const val KEY_BT_ENABLED = "bt_enabled"
    const val KEY_BT_PERM_GRANTED = "bt_perm_granted"
    const val KEY_MIC_PERM_GRANTED = "mic_perm_granted"
    const val KEY_PEER_IDS = "peer_ids"
    const val KEY_PEER_NAMES = "peer_names"
    const val KEY_PEER_ADDRESSES = "peer_addresses"

    const val KEY_SELF_PHONE_NUMBER = "self_phone_number"
    const val KEY_REQUIRES_NUMBER_SETUP = "requires_number_setup"
    const val KEY_WIFI_PEER_IDS = "wifi_peer_ids"
    const val KEY_WIFI_PEER_NAMES = "wifi_peer_names"
    const val KEY_WIFI_PEER_PHONE_HASHES = "wifi_peer_phone_hashes"
    const val KEY_WIFI_PEER_HOSTS = "wifi_peer_hosts"
    const val KEY_WIFI_PEER_PORTS = "wifi_peer_ports"

    const val KEY_PEER_LIST_TRANSPORTS = "peer_list_transports"
    const val KEY_PEER_LIST_BT_ADDRESSES = "peer_list_bt_addresses"

    const val KEY_TX_SENDER_ID = "tx_sender_id"
    const val KEY_TX_SOURCE_LANG = "tx_source_lang"
    const val KEY_TX_TARGET_LANG = "tx_target_lang"
    const val KEY_TX_ORIGINAL_TEXT = "tx_original_text"
    const val KEY_TX_TRANSLATED_TEXT = "tx_translated_text"
    const val KEY_TX_IS_PARTIAL = "tx_is_partial"
    const val KEY_TX_TIMESTAMP_MS = "tx_timestamp_ms"

    fun encodeSession(session: LocalCallSessionState?): Bundle = Bundle().apply {
        if (session == null) {
            putBoolean(KEY_HAS_VALUE, false)
            return@apply
        }
        putBoolean(KEY_HAS_VALUE, true)
        putString(KEY_CALL_ID, session.callId)
        putString(KEY_PEER_NAME, session.peerName)
        putString(KEY_PHONE_NUMBER, session.phoneNumber)
        putString(KEY_TRANSPORT, session.transport.name)
        putString(KEY_DIRECTION, session.direction.name)
        putString(KEY_PHASE, session.phase.name)
        putInt(KEY_DURATION_SECONDS, session.durationSeconds)
        putBoolean(KEY_IS_MUTED, session.isMuted)
        putBoolean(KEY_IS_SPEAKER_ON, session.isSpeakerOn)
        putBoolean(KEY_IS_VIDEO, session.isVideoCall)
        putBoolean(KEY_IS_LOCAL_VIDEO, session.isLocalVideoEnabled)
        putBoolean(KEY_IS_REMOTE_VIDEO, session.isRemoteVideoEnabled)
        putBoolean(KEY_IS_FRONT_CAMERA, session.isFrontCamera)
        putBoolean(KEY_IS_RECORDING, session.isRecording)
        putInt(KEY_RECORDING_SECONDS, session.recordingSeconds)
        putString(KEY_STATUS_DETAIL, session.statusDetail)
    }

    fun decodeSession(bundle: Bundle): LocalCallSessionState? {
        if (!bundle.getBoolean(KEY_HAS_VALUE, false)) return null
        val transport = runCatching {
            LocalCallTransport.valueOf(bundle.getString(KEY_TRANSPORT).orEmpty())
        }.getOrDefault(LocalCallTransport.WIFI_LAN)
        val direction = runCatching {
            LocalCallDirection.valueOf(bundle.getString(KEY_DIRECTION).orEmpty())
        }.getOrDefault(LocalCallDirection.OUTGOING)
        val phase = runCatching {
            LocalCallPhase.valueOf(bundle.getString(KEY_PHASE).orEmpty())
        }.getOrDefault(LocalCallPhase.DISCOVERING)
        return LocalCallSessionState(
            callId = bundle.getString(KEY_CALL_ID).orEmpty(),
            peerName = bundle.getString(KEY_PEER_NAME).orEmpty(),
            phoneNumber = bundle.getString(KEY_PHONE_NUMBER).orEmpty(),
            transport = transport,
            direction = direction,
            phase = phase,
            durationSeconds = bundle.getInt(KEY_DURATION_SECONDS, 0),
            isMuted = bundle.getBoolean(KEY_IS_MUTED, false),
            isSpeakerOn = bundle.getBoolean(KEY_IS_SPEAKER_ON, false),
            isVideoCall = bundle.getBoolean(KEY_IS_VIDEO, false),
            isLocalVideoEnabled = bundle.getBoolean(KEY_IS_LOCAL_VIDEO, false),
            isRemoteVideoEnabled = bundle.getBoolean(KEY_IS_REMOTE_VIDEO, false),
            isFrontCamera = bundle.getBoolean(KEY_IS_FRONT_CAMERA, true),
            isRecording = bundle.getBoolean(KEY_IS_RECORDING, false),
            recordingSeconds = bundle.getInt(KEY_RECORDING_SECONDS, 0),
            statusDetail = bundle.getString(KEY_STATUS_DETAIL).orEmpty()
        )
    }

    fun encodePrompt(prompt: LocalCallSetupPrompt?): Bundle = Bundle().apply {
        if (prompt == null) {
            putBoolean(KEY_HAS_VALUE, false)
            return@apply
        }
        putBoolean(KEY_HAS_VALUE, true)
        putString(KEY_CONTACT_NAME, prompt.contactName)
        putString(KEY_PHONE_NUMBER, prompt.phoneNumber)
        putBoolean(KEY_WIFI_CONNECTED, prompt.wifiConnected)
        putBoolean(KEY_BT_ENABLED, prompt.bluetoothEnabled)
        putBoolean(KEY_BT_PERM_GRANTED, prompt.bluetoothPermissionGranted)
        putBoolean(KEY_MIC_PERM_GRANTED, prompt.micPermissionGranted)
        putString(KEY_MESSAGE, prompt.message)
        putStringArrayList(KEY_PEER_IDS, ArrayList(prompt.pairedDevices.map { it.peerId }))
        putStringArrayList(KEY_PEER_NAMES, ArrayList(prompt.pairedDevices.map { it.displayName }))
        putStringArrayList(
            KEY_PEER_ADDRESSES,
            ArrayList(prompt.pairedDevices.map { it.bluetoothAddress.orEmpty() })
        )
        putString(KEY_SELF_PHONE_NUMBER, prompt.selfPhoneNumber)
        putBoolean(KEY_REQUIRES_NUMBER_SETUP, prompt.requiresNumberSetup)
        putStringArrayList(KEY_WIFI_PEER_IDS, ArrayList(prompt.nearbyWifiDevices.map { it.peerId }))
        putStringArrayList(KEY_WIFI_PEER_NAMES, ArrayList(prompt.nearbyWifiDevices.map { it.displayName }))
        putStringArrayList(KEY_WIFI_PEER_PHONE_HASHES, ArrayList(prompt.nearbyWifiDevices.map { it.phoneHash }))
        putStringArrayList(KEY_WIFI_PEER_HOSTS, ArrayList(prompt.nearbyWifiDevices.map { it.hostAddress.orEmpty() }))
        putIntegerArrayList(KEY_WIFI_PEER_PORTS, ArrayList(prompt.nearbyWifiDevices.map { it.port }))
    }

    fun decodePrompt(bundle: Bundle): LocalCallSetupPrompt? {
        if (!bundle.getBoolean(KEY_HAS_VALUE, false)) return null
        val ids = bundle.getStringArrayList(KEY_PEER_IDS).orEmpty()
        val names = bundle.getStringArrayList(KEY_PEER_NAMES).orEmpty()
        val addrs = bundle.getStringArrayList(KEY_PEER_ADDRESSES).orEmpty()
        val peers = ids.indices.map { i ->
            LocalPeerDevice(
                peerId = ids[i],
                displayName = names.getOrElse(i) { "Bluetooth Peer" },
                transport = LocalCallTransport.BLUETOOTH,
                bluetoothAddress = addrs.getOrNull(i)?.takeIf { it.isNotBlank() }
            )
        }
        val wifiIds = bundle.getStringArrayList(KEY_WIFI_PEER_IDS).orEmpty()
        val wifiNames = bundle.getStringArrayList(KEY_WIFI_PEER_NAMES).orEmpty()
        val wifiPhoneHashes = bundle.getStringArrayList(KEY_WIFI_PEER_PHONE_HASHES).orEmpty()
        val wifiHosts = bundle.getStringArrayList(KEY_WIFI_PEER_HOSTS).orEmpty()
        val wifiPorts = bundle.getIntegerArrayList(KEY_WIFI_PEER_PORTS).orEmpty()
        val wifiPeers = wifiIds.indices.map { i ->
            LocalPeerDevice(
                peerId = wifiIds[i],
                displayName = wifiNames.getOrElse(i) { "Wi-Fi Phone" },
                transport = LocalCallTransport.WIFI_LAN,
                hostAddress = wifiHosts.getOrNull(i)?.takeIf { it.isNotBlank() },
                port = wifiPorts.getOrElse(i) { 0 },
                phoneHash = wifiPhoneHashes.getOrElse(i) { "" }
            )
        }
        return LocalCallSetupPrompt(
            contactName = bundle.getString(KEY_CONTACT_NAME).orEmpty(),
            phoneNumber = bundle.getString(KEY_PHONE_NUMBER).orEmpty(),
            wifiConnected = bundle.getBoolean(KEY_WIFI_CONNECTED, false),
            bluetoothEnabled = bundle.getBoolean(KEY_BT_ENABLED, false),
            bluetoothPermissionGranted = bundle.getBoolean(KEY_BT_PERM_GRANTED, false),
            micPermissionGranted = bundle.getBoolean(KEY_MIC_PERM_GRANTED, false),
            message = bundle.getString(KEY_MESSAGE).orEmpty(),
            pairedDevices = peers,
            selfPhoneNumber = bundle.getString(KEY_SELF_PHONE_NUMBER).orEmpty(),
            requiresNumberSetup = bundle.getBoolean(KEY_REQUIRES_NUMBER_SETUP, false),
            nearbyWifiDevices = wifiPeers
        )
    }

    fun encodePeerList(peers: List<LocalPeerDevice>): Bundle = Bundle().apply {
        putStringArrayList(KEY_WIFI_PEER_IDS, ArrayList(peers.map { it.peerId }))
        putStringArrayList(KEY_WIFI_PEER_NAMES, ArrayList(peers.map { it.displayName }))
        putStringArrayList(KEY_PEER_LIST_TRANSPORTS, ArrayList(peers.map { it.transport.name }))
        putStringArrayList(KEY_WIFI_PEER_HOSTS, ArrayList(peers.map { it.hostAddress.orEmpty() }))
        putIntegerArrayList(KEY_WIFI_PEER_PORTS, ArrayList(peers.map { it.port }))
        putStringArrayList(KEY_PEER_LIST_BT_ADDRESSES, ArrayList(peers.map { it.bluetoothAddress.orEmpty() }))
        putStringArrayList(KEY_WIFI_PEER_PHONE_HASHES, ArrayList(peers.map { it.phoneHash }))
    }

    fun decodePeerList(bundle: Bundle): List<LocalPeerDevice> {
        val ids = bundle.getStringArrayList(KEY_WIFI_PEER_IDS).orEmpty()
        val names = bundle.getStringArrayList(KEY_WIFI_PEER_NAMES).orEmpty()
        val transports = bundle.getStringArrayList(KEY_PEER_LIST_TRANSPORTS).orEmpty()
        val hosts = bundle.getStringArrayList(KEY_WIFI_PEER_HOSTS).orEmpty()
        val ports = bundle.getIntegerArrayList(KEY_WIFI_PEER_PORTS).orEmpty()
        val btAddrs = bundle.getStringArrayList(KEY_PEER_LIST_BT_ADDRESSES).orEmpty()
        val hashes = bundle.getStringArrayList(KEY_WIFI_PEER_PHONE_HASHES).orEmpty()
        return ids.indices.map { i ->
            val t = runCatching {
                LocalCallTransport.valueOf(transports.getOrElse(i) { LocalCallTransport.WIFI_LAN.name })
            }.getOrDefault(LocalCallTransport.WIFI_LAN)
            LocalPeerDevice(
                peerId = ids[i],
                displayName = names.getOrElse(i) { "Nearby Device" },
                transport = t,
                hostAddress = hosts.getOrNull(i)?.takeIf { it.isNotBlank() },
                port = ports.getOrElse(i) { 0 },
                bluetoothAddress = btAddrs.getOrNull(i)?.takeIf { it.isNotBlank() },
                phoneHash = hashes.getOrElse(i) { "" }
            )
        }
    }

    fun encodeTranslation(packet: RemoteTranslationPacket): Bundle = Bundle().apply {
        putString(KEY_TX_SENDER_ID, packet.senderId)
        putString(KEY_TX_SOURCE_LANG, packet.sourceLang)
        putString(KEY_TX_TARGET_LANG, packet.targetLang)
        putString(KEY_TX_ORIGINAL_TEXT, packet.originalText)
        putString(KEY_TX_TRANSLATED_TEXT, packet.translatedText)
        putBoolean(KEY_TX_IS_PARTIAL, packet.isPartial)
        putLong(KEY_TX_TIMESTAMP_MS, packet.timestampMs)
    }

    fun decodeTranslation(bundle: Bundle): RemoteTranslationPacket? {
        val translated = bundle.getString(KEY_TX_TRANSLATED_TEXT).orEmpty().trim()
        val original = bundle.getString(KEY_TX_ORIGINAL_TEXT).orEmpty().trim()
        if (translated.isEmpty() && original.isEmpty()) return null
        return RemoteTranslationPacket(
            senderId = bundle.getString(KEY_TX_SENDER_ID).orEmpty(),
            sourceLang = bundle.getString(KEY_TX_SOURCE_LANG).orEmpty(),
            targetLang = bundle.getString(KEY_TX_TARGET_LANG).orEmpty(),
            originalText = original,
            translatedText = translated,
            isPartial = bundle.getBoolean(KEY_TX_IS_PARTIAL, false),
            timestampMs = bundle.getLong(KEY_TX_TIMESTAMP_MS, System.currentTimeMillis())
        )
    }
}

data class RemoteTranslationPacket(
    val senderId: String = "",
    val sourceLang: String,
    val targetLang: String,
    val originalText: String,
    val translatedText: String,
    val isPartial: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)
