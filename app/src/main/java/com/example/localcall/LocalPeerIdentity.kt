package com.example.localcall

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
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

@Immutable
data class RegisteredSimNumber(
    val slot: Int,
    val carrierName: String,
    val phoneNumber: String,
    val phoneHash: String,
    val isManualFallback: Boolean = false
)

/**
 * Contact-number-based identification system for Local Calls (Wi-Fi LAN & Bluetooth RFCOMM).
 *
 * Prevents accidentally calling random devices connected to the same Wi-Fi network:
 * - Automatically reads and registers this device's active SIM numbers (SIM 1 & SIM 2 when dual-SIM)
 *   so users never need to enter numbers manually before direct calling.
 * - Phone numbers are converted to a 16-hex-char SHA-256 hash (`ph`) before LAN broadcast so raw
 *   numbers are never exposed in plaintext on public/shared Wi-Fi.
 * - Outgoing Wi-Fi calls only ring a peer whose `phoneHash` matches the dialed contact's number
 *   (matching any SIM registered on that device).
 * - Incoming `PACKET_INVITE_V2` handshakes are verified against all registered SIM hashes on this device.
 * - Discovered or bound device names (e.g. "Infinix HOT 30") are tracked per phone number hash so
 *   Contact Info can show the available device registered with that number.
 */
object LocalPeerIdentity {
    private const val PREF_SELF_PHONE_NUMBER = "self_phone_number"
    private const val PREF_SELF_PHONE_HASH = "self_phone_hash"
    private const val PREF_SELF_PHONE_NUMBERS = "self_phone_numbers"
    private const val PREF_SELF_PHONE_HASHES = "self_phone_hashes"
    private const val PREF_REGISTERED_SIM_RECORDS = "self_registered_sim_records"
    private const val PREF_MANUAL_PHONE_NUMBER = "self_manual_phone_number"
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

    /**
     * Automatically detects active SIM card phone numbers on this device (both SIM 1 and SIM 2
     * if dual-SIM and carrier/OS exposes the SIM MSISDN).
     */
    @SuppressLint("MissingPermission", "HardwareIds")
    fun detectDeviceSimNumbers(context: Context): List<RegisteredSimNumber> {
        val hasPhoneNumbersPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_NUMBERS
        ) == PackageManager.PERMISSION_GRANTED
        val hasPhoneStatePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneNumbersPerm && !hasPhoneStatePerm) return emptyList()

        val result = ArrayList<RegisteredSimNumber>(2)
        val seenDigits = HashSet<String>(4)
        val telephony = runCatching {
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        }.getOrNull()

        runCatching {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            val subs = sm?.activeSubscriptionInfoList
                .orEmpty()
                .sortedBy { it.simSlotIndex }
                .take(2)
            subs.forEachIndexed { idx, sub ->
                val slot = (sub.simSlotIndex + 1).coerceIn(1, 2).let { s ->
                    if (result.any { it.slot == s }) (idx + 1).coerceIn(1, 2) else s
                }
                val carrier = sub.carrierName?.toString()?.trim()?.takeIf { it.isNotBlank() }
                    ?: sub.displayName?.toString()?.trim()?.takeIf { it.isNotBlank() }
                    ?: "SIM $slot"
                var candidate = ""
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    candidate = runCatching { sm?.getPhoneNumber(sub.subscriptionId).orEmpty().trim() }
                        .getOrDefault("")
                }
                if (normalizePhoneDigits(candidate).isEmpty()) {
                    @Suppress("DEPRECATION")
                    candidate = runCatching { sub.number.orEmpty().trim() }.getOrDefault("")
                }
                if (normalizePhoneDigits(candidate).isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    candidate = runCatching {
                        telephony?.createForSubscriptionId(sub.subscriptionId)?.line1Number.orEmpty().trim()
                    }.getOrDefault("")
                }
                val norm = normalizePhoneDigits(candidate)
                if (norm.isNotEmpty() && seenDigits.add(norm)) {
                    val hash = hashPhoneDigits(candidate)
                    if (hash.isNotEmpty()) {
                        result.add(
                            RegisteredSimNumber(
                                slot = slot,
                                carrierName = carrier,
                                phoneNumber = candidate,
                                phoneHash = hash,
                                isManualFallback = false
                            )
                        )
                    }
                }
            }
        }

        if (result.isEmpty()) {
            val line1 = runCatching { telephony?.line1Number.orEmpty().trim() }.getOrDefault("")
            val norm = normalizePhoneDigits(line1)
            val hash = hashPhoneDigits(line1)
            if (norm.isNotEmpty() && hash.isNotEmpty() && seenDigits.add(norm)) {
                val carrier = runCatching {
                    telephony?.simOperatorName?.trim()?.takeIf { it.isNotBlank() }
                        ?: telephony?.networkOperatorName?.trim()?.takeIf { it.isNotBlank() }
                }.getOrNull() ?: "SIM 1"
                result.add(
                    RegisteredSimNumber(
                        slot = 1,
                        carrierName = carrier,
                        phoneNumber = line1,
                        phoneHash = hash,
                        isManualFallback = false
                    )
                )
            }
        }
        return result
    }

    /**
     * Automatically registers all detected active SIM numbers (SIM 1 & SIM 2 when dual-SIM),
     * preserving an optional manual fallback number if needed, and returns the registered list.
     */
    fun autoRegisterDeviceSimNumbers(
        context: Context,
        manualOverride: String = ""
    ): List<RegisteredSimNumber> {
        val detected = detectDeviceSimNumbers(context)
        return mergeAndPersistRegisteredNumbers(
            context = context,
            detectedSims = detected,
            manualNumber = manualOverride.ifBlank {
                prefs(context).getString(PREF_MANUAL_PHONE_NUMBER, null).orEmpty()
            }.ifBlank {
                if (detected.isEmpty()) getSelfPhoneNumber(context) else ""
            }
        )
    }

    internal fun mergeAndPersistRegisteredNumbers(
        context: Context,
        detectedSims: List<RegisteredSimNumber>,
        manualNumber: String = ""
    ): List<RegisteredSimNumber> {
        val merged = ArrayList<RegisteredSimNumber>(3)
        val seenDigits = HashSet<String>(4)

        detectedSims.forEach { sim ->
            val norm = normalizePhoneDigits(sim.phoneNumber)
            val hash = sim.phoneHash.ifBlank { hashPhoneDigits(sim.phoneNumber) }
            if (norm.isNotEmpty() && hash.isNotEmpty() && seenDigits.add(norm)) {
                merged.add(sim.copy(phoneNumber = sim.phoneNumber.trim(), phoneHash = hash, isManualFallback = false))
            }
        }

        val cleanManual = manualNumber.trim()
        val manualNorm = normalizePhoneDigits(cleanManual)
        val manualHash = hashPhoneDigits(cleanManual)
        if (manualNorm.isNotEmpty() && manualHash.isNotEmpty() && seenDigits.add(manualNorm)) {
            val nextSlot = (merged.maxOfOrNull { it.slot } ?: 0) + 1
            merged.add(
                RegisteredSimNumber(
                    slot = nextSlot,
                    carrierName = if (merged.isEmpty()) "Saved Number" else "Backup Number",
                    phoneNumber = cleanManual,
                    phoneHash = manualHash,
                    isManualFallback = true
                )
            )
        }

        if (merged.isEmpty()) {
            return getRegisteredSimNumbers(context)
        }

        persistRegisteredRecords(context, merged)
        return merged
    }

    fun saveSelfPhoneNumber(context: Context, rawPhone: String): Boolean {
        val clean = rawPhone.trim()
        val hash = hashPhoneDigits(clean)
        if (hash.isEmpty()) return false
        prefs(context).edit()
            .putString(PREF_MANUAL_PHONE_NUMBER, clean)
            .apply()
        val detected = detectDeviceSimNumbers(context)
        val merged = mergeAndPersistRegisteredNumbers(context, detected, clean)
        if (merged.none { normalizePhoneDigits(it.phoneNumber) == normalizePhoneDigits(clean) }) {
            persistRegisteredRecords(
                context,
                listOf(
                    RegisteredSimNumber(
                        slot = 1,
                        carrierName = "Saved Number",
                        phoneNumber = clean,
                        phoneHash = hash,
                        isManualFallback = true
                    )
                )
            )
        }
        return true
    }

    fun saveRegisteredNumbersList(context: Context, rawPhones: List<String>) {
        val entries = ArrayList<RegisteredSimNumber>(rawPhones.size)
        val seen = HashSet<String>(rawPhones.size)
        rawPhones.forEachIndexed { idx, raw ->
            val clean = raw.trim()
            val norm = normalizePhoneDigits(clean)
            val hash = hashPhoneDigits(clean)
            if (norm.isNotEmpty() && hash.isNotEmpty() && seen.add(norm)) {
                entries.add(
                    RegisteredSimNumber(
                        slot = idx + 1,
                        carrierName = "SIM ${idx + 1}",
                        phoneNumber = clean,
                        phoneHash = hash,
                        isManualFallback = false
                    )
                )
            }
        }
        if (entries.isNotEmpty()) {
            persistRegisteredRecords(context, entries)
        }
    }

    fun getSelfPhoneNumber(context: Context): String {
        val list = getSelfPhoneNumbers(context)
        if (list.isNotEmpty()) return list.first()
        return prefs(context).getString(PREF_SELF_PHONE_NUMBER, null).orEmpty()
    }

    fun getSelfPhoneHash(context: Context): String {
        val hashes = getSelfPhoneHashes(context)
        if (hashes.isNotEmpty()) return hashes.first()
        return prefs(context).getString(PREF_SELF_PHONE_HASH, null).orEmpty()
    }

    fun getSelfPhoneNumbers(context: Context): List<String> {
        val raw = prefs(context).getString(PREF_SELF_PHONE_NUMBERS, null).orEmpty()
        if (raw.isNotBlank()) {
            val split = raw.split("|").map { it.trim() }.filter { hashPhoneDigits(it).isNotEmpty() }
            if (split.isNotEmpty()) return split
        }
        val single = prefs(context).getString(PREF_SELF_PHONE_NUMBER, null).orEmpty().trim()
        return if (hashPhoneDigits(single).isNotEmpty()) listOf(single) else emptyList()
    }

    fun getSelfPhoneHashes(context: Context): List<String> {
        val raw = prefs(context).getString(PREF_SELF_PHONE_HASHES, null).orEmpty()
        if (raw.isNotBlank()) {
            val split = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (split.isNotEmpty()) return split
        }
        val single = prefs(context).getString(PREF_SELF_PHONE_HASH, null).orEmpty().trim()
        return if (single.isNotEmpty()) listOf(single) else emptyList()
    }

    fun getRegisteredSimNumbers(context: Context): List<RegisteredSimNumber> {
        val rawJson = prefs(context).getString(PREF_REGISTERED_SIM_RECORDS, null).orEmpty()
        if (rawJson.isNotBlank()) {
            val parsed = runCatching {
                val arr = JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val num = obj.optString("number").trim()
                        val hash = obj.optString("hash").trim().ifBlank { hashPhoneDigits(num) }
                        if (num.isNotEmpty() && hash.isNotEmpty()) {
                            add(
                                RegisteredSimNumber(
                                    slot = obj.optInt("slot", i + 1),
                                    carrierName = obj.optString("carrier", "SIM ${i + 1}").ifBlank { "SIM ${i + 1}" },
                                    phoneNumber = num,
                                    phoneHash = hash,
                                    isManualFallback = obj.optBoolean("manual", false)
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return getSelfPhoneNumbers(context).mapIndexed { idx, num ->
            RegisteredSimNumber(
                slot = idx + 1,
                carrierName = "SIM ${idx + 1}",
                phoneNumber = num,
                phoneHash = hashPhoneDigits(num),
                isManualFallback = true
            )
        }
    }

    private fun persistRegisteredRecords(context: Context, records: List<RegisteredSimNumber>) {
        if (records.isEmpty()) return
        val primary = records.first()
        val numbersJoined = records.joinToString("|") { it.phoneNumber.replace("|", "").trim() }
        val hashesJoined = records.joinToString(",") { it.phoneHash }
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("slot", rec.slot)
                    put("carrier", rec.carrierName)
                    put("number", rec.phoneNumber)
                    put("hash", rec.phoneHash)
                    put("manual", rec.isManualFallback)
                }
            )
        }
        prefs(context).edit()
            .putString(PREF_SELF_PHONE_NUMBER, primary.phoneNumber)
            .putString(PREF_SELF_PHONE_HASH, primary.phoneHash)
            .putString(PREF_SELF_PHONE_NUMBERS, numbersJoined)
            .putString(PREF_SELF_PHONE_HASHES, hashesJoined)
            .putString(PREF_REGISTERED_SIM_RECORDS, arr.toString())
            .apply()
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
        val cleanName = deviceName.trim().replace("|", " ")
        if (cleanName.isEmpty()) return
        phoneHash.split(",").forEach { token ->
            val cleanHash = token.trim().replace("|", "")
            if (cleanHash.isNotEmpty()) {
                saveDeviceRecord(
                    context = context,
                    storageKey = "${PREF_NUMBER_DEVICE_PREFIX}h_$cleanHash",
                    deviceName = cleanName,
                    transport = transport,
                    addressOrHost = addressOrHost
                )
            }
        }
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
                    matchesTargetPeer(peer, phoneHash) &&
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
     * Strictly matches by normalized phone hash (supports single or comma-separated dual-SIM peer hashes)
     * — never picks random devices on the same Wi-Fi.
     */
    fun matchesTargetPeer(
        peer: LocalPeerDevice,
        targetPhoneHash: String
    ): Boolean {
        val cleanTarget = targetPhoneHash.trim()
        if (cleanTarget.isEmpty() || peer.phoneHash.isBlank()) return false
        return peer.phoneHash.split(",").any { it.trim() == cleanTarget }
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
        val target = targetPhoneHash.trim()
        return selfPhoneHash.split(",").any { it.trim() == target }
    }

    fun isInviteAddressedToMe(
        targetPhoneHash: String,
        selfPhoneHashes: Collection<String>
    ): Boolean {
        val target = targetPhoneHash.trim()
        if (target.isEmpty() || selfPhoneHashes.isEmpty()) return false
        return selfPhoneHashes.any { it.isNotBlank() && it.trim() == target }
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
