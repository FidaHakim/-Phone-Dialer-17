package com.example.ai

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Base64
import android.util.Log
import com.example.localcall.RemoteTranslationPacket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val TAG = "LiveTxSyncBridge"
private const val RELAY_BASE_URL = "https://ntfy.sh"
private const val LAN_SYNC_PORT = 45724
private const val HOUR_BUCKET_MS = 60L * 60L * 1000L
private const val MAX_PACKET_AGE_MS = 120_000L

data class TranslationRoomMaterial(
    val topic: String,
    val keyBytes: ByteArray,
    val label: String
)

/**
 * End-to-end encrypted (AES-256-GCM) live translation sync bridge for normal carrier calls when
 * both caller and callee have this app installed.
 *
 * Uses two zero-login, zero-API-key transports in parallel:
 * 1. Encrypted UDP broadcast on same Wi-Fi LAN (sub-10ms, works without internet)
 * 2. Encrypted HTTPS SSE/POST relay over an opaque SHA-256 topic (works across 4G/5G/any network)
 *
 * Only ciphertext and an opaque topic hash ever leave the device — raw phone numbers and
 * translated text are never sent in plaintext.
 */
class LiveTranslationSyncBridge {

    val localSenderId: String = UUID.randomUUID().toString().replace("-", "").take(10)

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // SSE long-lived stream
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    private val postClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .build()

    private val _incomingTranslations = MutableSharedFlow<RemoteTranslationPacket>(extraBufferCapacity = 32)
    val incomingTranslations: SharedFlow<RemoteTranslationPacket> = _incomingTranslations.asSharedFlow()

    private val _statusLabel = MutableStateFlow("")
    val statusLabel: StateFlow<String> = _statusLabel.asStateFlow()

    @Volatile
    private var activeRoom: TranslationRoomMaterial? = null

    @Volatile
    private var sessionStartedAtMs: Long = 0L

    private var bridgeScope: CoroutineScope? = null
    private var sseCall: Call? = null
    private var lanSocket: DatagramSocket? = null
    private var activeRoomKeySignature: String = ""

    private val seenIds = Collections.synchronizedSet(LinkedHashSet<String>())

    fun start(myNumber: String, peerNumber: String, pairCode: String = "") {
        val room = deriveRoomMaterial(myNumber = myNumber, peerNumber = peerNumber, pairCode = pairCode)
        if (room == null) {
            stop()
            _statusLabel.value = "Set My Number to sync"
            return
        }
        val sig = "${room.topic}:${room.label}"
        if (activeRoomKeySignature == sig && bridgeScope != null) {
            return
        }
        stop()
        activeRoomKeySignature = sig
        activeRoom = room
        sessionStartedAtMs = System.currentTimeMillis()
        _statusLabel.value = room.label

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        bridgeScope = scope

        scope.launch { listenLanUdp(room) }
        scope.launch { listenSseRelay(room) }
    }

    fun isActive(): Boolean = activeRoom != null && bridgeScope != null

    fun publish(packet: RemoteTranslationPacket) {
        val room = activeRoom ?: return
        val scope = bridgeScope ?: return
        val stamped = packet.copy(
            senderId = localSenderId,
            timestampMs = System.currentTimeMillis()
        )
        val encrypted = encryptPacket(stamped, room.keyBytes) ?: return
        val dedupeKey = packetDedupeKey(stamped)
        rememberSeen(dedupeKey)

        scope.launch {
            sendLanUdpBroadcast(room.topic, encrypted)
        }
        scope.launch {
            postToRelay(room.topic, encrypted)
        }
    }

    fun stop() {
        activeRoomKeySignature = ""
        activeRoom = null
        sessionStartedAtMs = 0L
        runCatching { sseCall?.cancel() }
        sseCall = null
        runCatching { lanSocket?.close() }
        lanSocket = null
        bridgeScope?.cancel()
        bridgeScope = null
        seenIds.clear()
        _statusLabel.value = ""
    }

    private suspend fun listenLanUdp(room: TranslationRoomMaterial) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(LAN_SYNC_PORT).apply {
                reuseAddress = true
                broadcast = true
                soTimeout = 0
            }
            lanSocket = socket
            val buf = ByteArray(8192)
            while (bridgeScope?.isActive == true && activeRoom?.topic == room.topic) {
                val dp = DatagramPacket(buf, buf.size)
                socket.receive(dp)
                val raw = String(dp.data, dp.offset, dp.length, StandardCharsets.UTF_8)
                val prefix = "${room.topic}|"
                if (!raw.startsWith(prefix)) continue
                handleEncryptedPayload(raw.removePrefix(prefix), room)
            }
        } catch (_: CancellationException) {
            // Normal shutdown
        } catch (e: Exception) {
            Log.d(TAG, "LAN translation sync closed: ${e.message}")
        } finally {
            runCatching { socket?.close() }
            if (lanSocket === socket) lanSocket = null
        }
    }

    private fun sendLanUdpBroadcast(topic: String, encryptedPayload: String) {
        runCatching {
            val payload = "$topic|$encryptedPayload".toByteArray(StandardCharsets.UTF_8)
            DatagramSocket().use { sock ->
                sock.broadcast = true
                val target = InetAddress.getByName("255.255.255.255")
                sock.send(DatagramPacket(payload, payload.size, target, LAN_SYNC_PORT))
            }
        }
    }

    private suspend fun listenSseRelay(room: TranslationRoomMaterial) {
        var backoffMs = 800L
        while (bridgeScope?.isActive == true && activeRoom?.topic == room.topic) {
            try {
                val url = "$RELAY_BASE_URL/${room.topic}/sse"
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "text/event-stream")
                    .build()
                val call = client.newCall(req)
                sseCall = call
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("SSE HTTP ${resp.code}")
                    }
                    backoffMs = 800L
                    val source = resp.body?.source() ?: return@use
                    while (bridgeScope?.isActive == true && activeRoom?.topic == room.topic) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val dataJson = line.removePrefix("data:").trim()
                        if (dataJson.isEmpty()) continue
                        val message = runCatching {
                            val obj = JSONObject(dataJson)
                            if (obj.optString("event") != "message") return@runCatching null
                            obj.optString("message").takeIf { it.isNotBlank() }
                        }.getOrNull() ?: continue
                        handleEncryptedPayload(message, room)
                    }
                }
            } catch (_: CancellationException) {
                break
            } catch (e: Exception) {
                Log.d(TAG, "Relay SSE reconnecting: ${e.message}")
            }
            if (bridgeScope?.isActive != true || activeRoom?.topic != room.topic) break
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(6_000L)
        }
    }

    private fun postToRelay(topic: String, encryptedPayload: String) {
        runCatching {
            val req = Request.Builder()
                .url("$RELAY_BASE_URL/$topic")
                .post(encryptedPayload.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .header("Title", "tx")
                .build()
            postClient.newCall(req).execute().use { /* fire and release */ }
        }.onFailure { e ->
            Log.d(TAG, "Relay publish failed: ${e.message}")
        }
    }

    private fun handleEncryptedPayload(base64Payload: String, room: TranslationRoomMaterial) {
        val packet = decryptPacket(base64Payload, room.keyBytes) ?: return
        if (!shouldAcceptPacket(packet, localSenderId, sessionStartedAtMs)) return
        val dedupeKey = packetDedupeKey(packet)
        if (!rememberSeen(dedupeKey)) return
        _incomingTranslations.tryEmit(packet)
    }

    private fun rememberSeen(key: String): Boolean {
        synchronized(seenIds) {
            if (!seenIds.add(key)) return false
            if (seenIds.size > 128) {
                val it = seenIds.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            return true
        }
    }

    companion object {
        private val secureRandom = SecureRandom()

        internal fun normalizeDigitsForPairing(raw: String): String {
            val digits = raw.filter { it.isDigit() }
            return if (digits.length > 10) digits.takeLast(10) else digits
        }

        internal fun deriveRoomMaterial(
            myNumber: String,
            peerNumber: String,
            pairCode: String = "",
            nowMs: Long = System.currentTimeMillis()
        ): TranslationRoomMaterial? {
            val bucket = nowMs / HOUR_BUCKET_MS
            val cleanCode = pairCode.trim().lowercase()
            val secretSeed: String
            val label: String
            if (cleanCode.length >= 4) {
                secretSeed = "code|$cleanCode|$bucket"
                label = "Synced · Code $cleanCode"
            } else {
                val a = normalizeDigitsForPairing(myNumber)
                val b = normalizeDigitsForPairing(peerNumber)
                if (a.length < 7 || b.length < 7) return null
                val (low, high) = if (a <= b) a to b else b to a
                secretSeed = "pair|$low|$high|$bucket"
                label = "Synced · E2EE Call"
            }
            val topicHash = sha256Hex("sufer-tx-topic-v1|$secretSeed").take(28)
            val keyBytes = sha256Bytes("sufer-tx-aes-v1|$secretSeed")
            return TranslationRoomMaterial(
                topic = "sftx_$topicHash",
                keyBytes = keyBytes,
                label = label
            )
        }

        internal fun encryptPacket(packet: RemoteTranslationPacket, keyBytes: ByteArray): String? {
            return runCatching {
                val json = JSONObject().apply {
                    put("s", packet.senderId)
                    put("sl", packet.sourceLang.take(40))
                    put("tl", packet.targetLang.take(40))
                    put("o", packet.originalText.take(1500))
                    put("t", packet.translatedText.take(1500))
                    put("p", packet.isPartial)
                    put("ts", packet.timestampMs)
                }.toString().toByteArray(StandardCharsets.UTF_8)
                val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                val ct = cipher.doFinal(json)
                val combined = ByteArray(iv.size + ct.size)
                System.arraycopy(iv, 0, combined, 0, iv.size)
                System.arraycopy(ct, 0, combined, iv.size, ct.size)
                Base64.encodeToString(combined, Base64.NO_WRAP)
            }.getOrNull()
        }

        internal fun decryptPacket(base64Payload: String, keyBytes: ByteArray): RemoteTranslationPacket? {
            return runCatching {
                val combined = Base64.decode(base64Payload.trim(), Base64.NO_WRAP)
                if (combined.size <= 12) return null
                val iv = combined.copyOfRange(0, 12)
                val ct = combined.copyOfRange(12, combined.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                val plain = String(cipher.doFinal(ct), StandardCharsets.UTF_8)
                val obj = JSONObject(plain)
                val orig = obj.optString("o").trim()
                val tx = obj.optString("t").trim()
                if (orig.isEmpty() && tx.isEmpty()) return null
                RemoteTranslationPacket(
                    senderId = obj.optString("s"),
                    sourceLang = obj.optString("sl"),
                    targetLang = obj.optString("tl"),
                    originalText = orig,
                    translatedText = tx,
                    isPartial = obj.optBoolean("p", false),
                    timestampMs = obj.optLong("ts", 0L)
                )
            }.getOrNull()
        }

        internal fun shouldAcceptPacket(
            packet: RemoteTranslationPacket,
            localSenderId: String,
            sessionStartedAtMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            if (packet.senderId.isNotBlank() && packet.senderId == localSenderId) return false
            if (packet.originalText.isBlank() && packet.translatedText.isBlank()) return false
            if (packet.timestampMs <= 0L) return false
            if (nowMs - packet.timestampMs > MAX_PACKET_AGE_MS) return false
            if (sessionStartedAtMs > 0L && packet.timestampMs < sessionStartedAtMs - 15_000L) return false
            return true
        }

        private fun packetDedupeKey(packet: RemoteTranslationPacket): String {
            return "${packet.senderId}:${packet.timestampMs}:${packet.originalText.hashCode()}:${packet.translatedText.hashCode()}"
        }

        private fun sha256Bytes(input: String): ByteArray {
            return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
        }

        private fun sha256Hex(input: String): String {
            return sha256Bytes(input).joinToString("") { "%02x".format(it) }
        }

        @SuppressLint("MissingPermission", "HardwareIds")
        fun resolveLocalSimNumber(context: Context): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                    val subs = sm?.activeSubscriptionInfoList.orEmpty()
                    for (sub in subs) {
                        val num = sm?.getPhoneNumber(sub.subscriptionId).orEmpty().trim()
                        if (normalizeDigitsForPairing(num).length >= 7) return num
                    }
                }
            }
            return runCatching {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                val line = tm?.line1Number.orEmpty().trim()
                if (normalizeDigitsForPairing(line).length >= 7) line else ""
            }.getOrDefault("")
        }
    }
}
