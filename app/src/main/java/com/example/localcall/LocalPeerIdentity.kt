package com.example.localcall

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@Immutable
data class RegisteredNumberDevice(
    val deviceName: String,
    val phoneNumber: String = "",
    val phoneHash: String = "",
    val transport: LocalCallTransport = LocalCallTransport.WIFI_LAN,
    val addressOrHost: String = "",
    val isLiveOnline: Boolean = false
)

/**
 * Contact-number-based identification system for Local Calls (Wi-Fi LAN & Bluetooth RFCOMM).
 *
 * Prevents accidentally calling random devices connected to the same Wi-Fi network:
 * - Each device registers its own phone number (auto-read from SIM when available or saved in Settings).
 * - Phone numbers are converted to a 16-hex-char SHA-256 hash (`ph`) before LAN broadcast so raw
 *   numbers are never exposed in plaintext on public/shared Wi-Fi.
 * - Outgoing Wi-Fi calls only ring a peer whose `phoneHash` matches the dialed contact's number.
 * - Incoming `PACKET_INVITE_V2` handshakes are checked against this device's `selfPhoneHash`.
 * - Discovered or bound device names (e.g. "Infinix HOT 30") are tracked per phone number hash so
 *   Contact Info can show the available device registered with that number.
 */
object LocalPeerIdentity {
    private const val PREF_SELF_PHONE_NUMBER = "self_phone_number"
    private const val PREF_SELF_PHONE_HASH = "self_phone_hash"
    private const val PREF_BT_BINDINGS_PREFIX = "btbind_"
    private const val PREF_NUMBER_DEVICE_PREFIX = "numdev_"

    /**
     * Normalizes a phone number to its last 10 digits (minimum 7 digits required for safe matching).
     */
    fun normalizePhoneDigits(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length > 10 -> digits.takeLast(10)
            digits.length >= 7 -> digits
            else -> ""
        }
    }

    /**
     * Opaque 16-hex-char SHA-256 hash of normalized phone digits for LAN discovery without
     * broadcasting raw phone numbers in plaintext.
     */
    fun hashPhoneDigits(rawPhone: String): String {
        val normalized = normalizePhoneDigits(rawPhone)
        if (normalized.isEmpty()) return ""
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("sufer-local-id-v1|$normalized".toByteArray(StandardCharsets.UTF_8))
            val sb = StringBuilder(16)
            for (i in 0 until 8) {
                sb.append("%02x".format(digest[i]))
            }
            sb.toString()
        }.getOrDefault("")
    }

    fun saveSelfPhoneNumber(context: Context, rawPhone: String): Boolean {
        val clean = rawPhone.trim()
        val hash = hashPhoneDigits(clean)
        if (hash.isEmpty()) return false
        prefs(context).edit()
            .putString(PREF_SELF_PHONE_NUMBER, clean)
            .putString(PREF_SELF_PHONE_HASH, hash)
            .apply()
        return true
    }

    fun getSelfPhoneNumber(context: Context): String {
        return prefs(context).getString(PREF_SELF_PHONE_NUMBER, null).orEmpty()
    }

    fun getSelfPhoneHash(context: Context): String {
        return prefs(context).getString(PREF_SELF_PHONE_HASH, null).orEmpty()
    }

    /**
     * Persist a Bluetooth MAC address and optional device name bound to a contact's number/name.
     */
    fun bindContactBluetoothAddress(
        context: Context,
        phoneNumber: String,
        contactName: String,
        btAddress: String,
        deviceName: String = ""
    ) {
        val addr = btAddress.trim().uppercase()
        if (addr.isEmpty()) return
        val key = bindingKey(phoneNumber, contactName) ?: return
        prefs(context).edit().putString("$PREF_BT_BINDINGS_PREFIX$key", addr).apply()
        if (deviceName.isNotBlank()) {
            val phoneHash = hashPhoneDigits(phoneNumber)
            if (phoneHash.isNotEmpty()) {
                rememberRegisteredDeviceForPhoneHash(
                    context = context,
                    phoneHash = phoneHash,
                    deviceName = deviceName,
                    transport = LocalCallTransport.BLUETOOTH,
                    addressOrHost = addr
                )
            }
            val normDigits = normalizePhoneDigits(phoneNumber)
            val fallbackKey = if (normDigits.isNotEmpty()) normDigits else "n_${contactName.trim().lowercase().replace(Regex("\\s+"), "_")}"
            saveDeviceRecord(
                context = context,
                storageKey = "$PREF_NUMBER_DEVICE_PREFIX$fallbackKey",
                deviceName = deviceName,
                transport = LocalCallTransport.BLUETOOTH,
                addressOrHost = addr
            )
        }
    }

    fun getBoundBluetoothAddress(context: Context, phoneNumber: String, contactName: String): String {
        val p = prefs(context)
        val phoneKey = normalizePhoneDigits(phoneNumber)
        if (phoneKey.isNotEmpty()) {
            p.getString("$PREF_BT_BINDINGS_PREFIX$phoneKey", null)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val nameKey = contactName.trim().lowercase().replace(Regex("\\s+"), "_")
        if (nameKey.isNotEmpty()) {
            p.getString("${PREF_BT_BINDINGS_PREFIX}n_$nameKey", null)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    fun rememberRegisteredDeviceForPhoneHash(
        context: Context,
        phoneHash: String,
        deviceName: String,
        transport: LocalCallTransport,
        addressOrHost: String = ""
    ) {
        val cleanHash = phoneHash.trim().replace("|", "")
        val cleanName = deviceName.trim().replace("|", " ")
        if (cleanHash.isEmpty() || cleanName.isEmpty()) return
        saveDeviceRecord(
            context = context,
            storageKey = "${PREF_NUMBER_DEVICE_PREFIX}h_$cleanHash",
            deviceName = cleanName,
            transport = transport,
            addressOrHost = addressOrHost
        )
    }

    fun clearBoundDeviceForContact(context: Context, phoneNumber: String, contactName: String) {
        val p = prefs(context)
        val editor = p.edit()
        val phoneKey = normalizePhoneDigits(phoneNumber)
        if (phoneKey.isNotEmpty()) {
            editor.remove("$PREF_BT_BINDINGS_PREFIX$phoneKey")
            editor.remove("$PREF_NUMBER_DEVICE_PREFIX$phoneKey")
        }
        val hash = hashPhoneDigits(phoneNumber)
        if (hash.isNotEmpty()) {
            editor.remove("${PREF_NUMBER_DEVICE_PREFIX}h_$hash")
        }
        val nameKey = contactName.trim().lowercase().replace(Regex("\\s+"), "_")
        if (nameKey.isNotEmpty()) {
            editor.remove("${PREF_BT_BINDINGS_PREFIX}n_$nameKey")
            editor.remove("${PREF_NUMBER_DEVICE_PREFIX}n_$nameKey")
        }
        editor.apply()
    }

    /**
     * Resolves the available/registered device name for a contact's phone number.
     * Checks live discovered Wi-Fi peers first, then paired Bluetooth bindings, then persisted records.
     */
    fun getRegisteredDeviceForNumber(
        context: Context,
        phoneNumber: String,
        contactName: String = "",
        livePeers: List<LocalPeerDevice> = emptyList(),
        bondedBtPeers: List<LocalPeerDevice> = emptyList()
    ): RegisteredNumberDevice? {
        val phoneHash = hashPhoneDigits(phoneNumber)
        if (phoneHash.isNotEmpty()) {
            val matchedWifi = livePeers.firstOrNull { peer ->
                peer.transport == LocalCallTransport.WIFI_LAN &&
                    peer.phoneHash.isNotBlank() &&
                    peer.phoneHash == phoneHash &&
                    peer.displayName.isNotBlank()
            }
            if (matchedWifi != null) {
                return RegisteredNumberDevice(
                    deviceName = matchedWifi.displayName,
                    phoneNumber = phoneNumber,
                    phoneHash = phoneHash,
                    transport = LocalCallTransport.WIFI_LAN,
                    addressOrHost = matchedWifi.hostAddress.orEmpty(),
                    isLiveOnline = !matchedWifi.hostAddress.isNullOrBlank() && matchedWifi.port > 0
                )
            }
        }

        val boundBtAddr = getBoundBluetoothAddress(context, phoneNumber, contactName)
        if (boundBtAddr.isNotEmpty()) {
            val liveBt = bondedBtPeers.firstOrNull { it.bluetoothAddress.equals(boundBtAddr, ignoreCase = true) }
            val saved = readDeviceRecord(context, phoneNumber, contactName)
            val name = liveBt?.displayName?.takeIf { it.isNotBlank() }
                ?: saved?.deviceName?.takeIf { it.isNotBlank() }
                ?: boundBtAddr
            return RegisteredNumberDevice(
                deviceName = name,
                phoneNumber = phoneNumber,
                phoneHash = phoneHash,
                transport = LocalCallTransport.BLUETOOTH,
                addressOrHost = boundBtAddr,
                isLiveOnline = liveBt != null
            )
        }

        val persisted = readDeviceRecord(context, phoneNumber, contactName)
        if (persisted != null) {
            return persisted.copy(phoneNumber = phoneNumber, phoneHash = phoneHash)
        }
        return null
    }

    /**
     * Exact-person filter for discovered Wi-Fi peers.
     * Strictly matches by normalized phone hash — never picks random devices on the same Wi-Fi.
     */
    fun matchesTargetPeer(
        peer: LocalPeerDevice,
        targetPhoneHash: String
    ): Boolean {
        if (targetPhoneHash.isBlank() || peer.phoneHash.isBlank()) return false
        return peer.phoneHash == targetPhoneHash
    }

    /**
     * Receiver-side check on `PACKET_INVITE_V2`.
     * Rejects calls meant for a different phone number or untargeted Wi-Fi invites.
     */
    fun isInviteAddressedToMe(
        targetPhoneHash: String,
        selfPhoneHash: String
    ): Boolean {
        if (targetPhoneHash.isBlank() || selfPhoneHash.isBlank()) return false
        return targetPhoneHash == selfPhoneHash
    }

    private fun saveDeviceRecord(
        context: Context,
        storageKey: String,
        deviceName: String,
        transport: LocalCallTransport,
        addressOrHost: String
    ) {
        val cleanName = deviceName.trim().replace("|", " ")
        if (cleanName.isEmpty()) return
        val cleanAddr = addressOrHost.trim().replace("|", "")
        prefs(context).edit()
            .putString(storageKey, "$cleanName|${transport.name}|$cleanAddr|${System.currentTimeMillis()}")
            .apply()
    }

    private fun readDeviceRecord(
        context: Context,
        phoneNumber: String,
        contactName: String
    ): RegisteredNumberDevice? {
        val p = prefs(context)
        val keys = buildList {
            val hash = hashPhoneDigits(phoneNumber)
            if (hash.isNotEmpty()) add("${PREF_NUMBER_DEVICE_PREFIX}h_$hash")
            val norm = normalizePhoneDigits(phoneNumber)
            if (norm.isNotEmpty()) add("$PREF_NUMBER_DEVICE_PREFIX$norm")
            val nameKey = contactName.trim().lowercase().replace(Regex("\\s+"), "_")
            if (nameKey.isNotEmpty()) add("${PREF_NUMBER_DEVICE_PREFIX}n_$nameKey")
        }
        for (key in keys) {
            val raw = p.getString(key, null) ?: continue
            val parts = raw.split("|")
            val name = parts.getOrNull(0)?.trim().orEmpty()
            if (name.isEmpty()) continue
            val transport = runCatching {
                LocalCallTransport.valueOf(parts.getOrNull(1).orEmpty())
            }.getOrDefault(LocalCallTransport.WIFI_LAN)
            val addr = parts.getOrNull(2).orEmpty()
            return RegisteredNumberDevice(
                deviceName = name,
                phoneNumber = phoneNumber,
                phoneHash = hashPhoneDigits(phoneNumber),
                transport = transport,
                addressOrHost = addr,
                isLiveOnline = false
            )
        }
        return null
    }

    private fun bindingKey(phoneNumber: String, contactName: String): String? {
        val phoneKey = normalizePhoneDigits(phoneNumber)
        if (phoneKey.isNotEmpty()) return phoneKey
        val nameKey = contactName.trim().lowercase().replace(Regex("\\s+"), "_")
        return if (nameKey.isNotEmpty()) "n_$nameKey" else null
    }

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE)
    }
}
