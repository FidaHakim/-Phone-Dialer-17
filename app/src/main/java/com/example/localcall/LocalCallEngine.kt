package com.example.localcall

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.example.audio.NoiseSuppressionLevel
import com.example.audio.PureVoiceDspProcessor
import com.example.data.preferences.VoiceExtrasPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "LocalCallEngine"

enum class LocalCallTransport {
    WIFI_LAN,
    BLUETOOTH
}

enum class LocalCallDirection {
    OUTGOING,
    INCOMING
}

enum class LocalCallPhase {
    DISCOVERING,
    RINGING,
    CONNECTED
}

@Immutable
data class LocalPeerDevice(
    val peerId: String,
    val displayName: String,
    val transport: LocalCallTransport,
    val hostAddress: String? = null,
    val port: Int = 0,
    val bluetoothAddress: String? = null,
    val phoneHash: String = ""
)

@Immutable
data class LocalCallSessionState(
    val callId: String,
    val peerName: String,
    val phoneNumber: String,
    val transport: LocalCallTransport,
    val direction: LocalCallDirection,
    val phase: LocalCallPhase,
    val durationSeconds: Int = 0,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isVideoCall: Boolean = false,
    val isLocalVideoEnabled: Boolean = false,
    val isRemoteVideoEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isRecording: Boolean = false,
    val recordingSeconds: Int = 0,
    val statusDetail: String = ""
)

@Immutable
data class LocalCallSetupPrompt(
    val contactName: String,
    val phoneNumber: String,
    val wifiConnected: Boolean,
    val bluetoothEnabled: Boolean,
    val bluetoothPermissionGranted: Boolean,
    val micPermissionGranted: Boolean,
    val message: String,
    val pairedDevices: List<LocalPeerDevice> = emptyList(),
    val selfPhoneNumber: String = "",
    val requiresNumberSetup: Boolean = false,
    val nearbyWifiDevices: List<LocalPeerDevice> = emptyList()
)

interface LocalCallEnvironment {
    fun isWifiConnected(): Boolean
    fun isBluetoothEnabled(): Boolean
    fun hasBluetoothConnectPermission(): Boolean
    fun hasRecordAudioPermission(): Boolean
    fun localDeviceLabel(): String
    fun getBondedBluetoothPeers(): List<LocalPeerDevice>
}

internal class AndroidLocalCallEnvironment(private val context: Context) : LocalCallEnvironment {

    override fun isWifiConnected(): Boolean {
        val cmHasWifi = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            @Suppress("DEPRECATION")
            val active = cm.activeNetwork
            val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
            if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                return@runCatching true
            }
            @Suppress("DEPRECATION")
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrDefault(false)
        if (cmHasWifi) return true

        val wifiHotspotUp = runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val hasInterfaceIp = getLocalWifiLanAddresses().isNotEmpty()
            (wm?.isWifiEnabled == true && hasInterfaceIp) || hasHotspotInterfaceUp()
        }.getOrDefault(false)
        return wifiHotspotUp
    }

    override fun isBluetoothEnabled(): Boolean = runCatching {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bm?.adapter?.isEnabled == true
    }.getOrDefault(false)

    override fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    override fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("HardwareIds")
    override fun localDeviceLabel(): String {
        val btName = if (hasBluetoothConnectPermission()) {
            runCatching {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                bm?.adapter?.name
            }.getOrNull()
        } else null
        return btName?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim()
    }

    @SuppressLint("MissingPermission")
    override fun getBondedBluetoothPeers(): List<LocalPeerDevice> {
        if (!hasBluetoothConnectPermission() || !isBluetoothEnabled()) return emptyList()
        return runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
            bm.adapter?.bondedDevices.orEmpty()
                .filter { dev ->
                    val major = dev.bluetoothClass?.majorDeviceClass
                    major == null ||
                        major == BluetoothClass.Device.Major.PHONE ||
                        major == BluetoothClass.Device.Major.MISC ||
                        major == BluetoothClass.Device.Major.UNCATEGORIZED ||
                        major == BluetoothClass.Device.Major.COMPUTER
                }
                .sortedByDescending { dev ->
                    if (dev.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE) 1 else 0
                }
                .map { dev ->
                    LocalPeerDevice(
                        peerId = dev.address ?: UUID.randomUUID().toString(),
                        displayName = dev.name?.takeIf { it.isNotBlank() } ?: dev.address.orEmpty(),
                        transport = LocalCallTransport.BLUETOOTH,
                        bluetoothAddress = dev.address
                    )
                }
        }.getOrDefault(emptyList())
    }

    private fun hasHotspotInterfaceUp(): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { ni ->
            ni.isUp && !ni.isLoopback &&
                (ni.name.startsWith("ap", ignoreCase = true) ||
                    ni.name.startsWith("swlan", ignoreCase = true) ||
                    ni.name.startsWith("wlan", ignoreCase = true)) &&
                ni.inetAddresses.toList().any { it is Inet4Address && !it.isLoopbackAddress }
        }
    }.getOrDefault(false)

    companion object {
        internal fun getLocalWifiLanAddresses(): List<Inet4Address> = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { ni ->
                    ni.isUp && !ni.isLoopback &&
                        !ni.name.contains("p2p", ignoreCase = true) && // Explicit: never pick Wi-Fi Direct interfaces
                        !ni.name.startsWith("rmnet", ignoreCase = true) &&
                        !ni.name.startsWith("ccmni", ignoreCase = true) &&
                        !ni.name.startsWith("tun", ignoreCase = true)
                }
                .flatMap { ni ->
                    ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { !it.isLoopbackAddress }
                }
        }.getOrDefault(emptyList())
    }
}

sealed interface AutoLocalCallPlan {
    data class DialViaWifi(val pairedFallbackAvailable: Boolean) : AutoLocalCallPlan
    data class DialViaBluetooth(val peers: List<LocalPeerDevice>) : AutoLocalCallPlan
    data class RequiresSetup(val prompt: LocalCallSetupPrompt) : AutoLocalCallPlan
}

class LocalCallEngine internal constructor(
    private val context: Context,
    private val env: LocalCallEnvironment
) {
    constructor(context: Context) : this(context.applicationContext, AndroidLocalCallEnvironment(context.applicationContext))

    private val workerPool = ThreadPoolExecutor(
        0,
        2,
        15L,
        TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue<Runnable>(),
        ThreadFactory { runnable ->
            Thread(null, runnable, "SuferLocal-W", 0L).apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        },
        ThreadPoolExecutor.CallerRunsPolicy()
    )

    private val localDispatcher = workerPool.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + localDispatcher)

    private val _session = MutableStateFlow<LocalCallSessionState?>(null)
    val session: StateFlow<LocalCallSessionState?> = _session.asStateFlow()

    private val _setupPrompt = MutableStateFlow<LocalCallSetupPrompt?>(null)
    val setupPrompt: StateFlow<LocalCallSetupPrompt?> = _setupPrompt.asStateFlow()

    private val _registeredPeers = MutableStateFlow<List<LocalPeerDevice>>(emptyList())
    val registeredPeers: StateFlow<List<LocalPeerDevice>> = _registeredPeers.asStateFlow()

    private val selfPeerId: String = UUID.randomUUID().toString().take(8)
    @Volatile
    private var selfPhoneNumber: String = LocalPeerIdentity.getSelfPhoneNumber(context)
    @Volatile
    private var selfPhoneNumbers: List<String> = LocalPeerIdentity.getSelfPhoneNumbers(context)
    @Volatile
    private var selfPhoneHashes: List<String> = LocalPeerIdentity.getSelfPhoneHashes(context)
    @Volatile
    private var selfPhoneHashWire: String = selfPhoneHashes.joinToString(",")
    private val nsdServiceName = "SuferLocal-$selfPeerId"
    private val discoveredWifiPeers = ConcurrentHashMap<String, LocalPeerDevice>()

    fun syncDetectedSimNumbersIfAvailable(): List<RegisteredSimNumber> {
        val registered = LocalPeerIdentity.autoRegisterDeviceSimNumbers(context)
        if (registered.isNotEmpty()) {
            val prevWire = selfPhoneHashWire
            val nums = registered.map { it.phoneNumber }
            val hashes = registered.map { it.phoneHash }.distinct()
            selfPhoneNumbers = nums
            selfPhoneHashes = hashes
            selfPhoneHashWire = hashes.joinToString(",")
            selfPhoneNumber = nums.firstOrNull().orEmpty()
            val port = wifiTcpServer?.localPort ?: 0
            if (selfPhoneHashWire != prevWire && passiveStarted.get() && port > 0 && env.isWifiConnected()) {
                registerNsdService(port)
            }
        }
        return registered
    }

    fun setSelfPhoneNumber(rawPhone: String) {
        val hash = LocalPeerIdentity.hashPhoneDigits(rawPhone)
        if (hash.isNotEmpty()) {
            val trimmed = rawPhone.trim()
            LocalPeerIdentity.saveSelfPhoneNumber(context, trimmed)
            val simDetected = LocalPeerIdentity.detectDeviceSimNumbers(context)
            val combinedNums = buildList {
                add(trimmed)
                simDetected.forEach { sim ->
                    if (LocalPeerIdentity.normalizePhoneDigits(sim.phoneNumber) != LocalPeerIdentity.normalizePhoneDigits(trimmed)) {
                        add(sim.phoneNumber)
                    }
                }
            }
            val combinedHashes = combinedNums.mapNotNull {
                LocalPeerIdentity.hashPhoneDigits(it).takeIf { h -> h.isNotEmpty() }
            }.distinct()
            val nextWire = combinedHashes.joinToString(",")
            val changed = nextWire != selfPhoneHashWire
            selfPhoneNumber = trimmed
            selfPhoneNumbers = combinedNums
            selfPhoneHashes = combinedHashes
            selfPhoneHashWire = nextWire
            val port = wifiTcpServer?.localPort ?: 0
            if (changed && passiveStarted.get() && port > 0 && env.isWifiConnected()) {
                registerNsdService(port)
            }
        }
    }

    fun setSelfPhoneNumbers(rawPhones: List<String>) {
        val cleanNums = ArrayList<String>(rawPhones.size)
        val hashes = ArrayList<String>(rawPhones.size)
        val seen = HashSet<String>(rawPhones.size)
        rawPhones.forEach { raw ->
            val trimmed = raw.trim()
            val norm = LocalPeerIdentity.normalizePhoneDigits(trimmed)
            val hash = LocalPeerIdentity.hashPhoneDigits(trimmed)
            if (norm.isNotEmpty() && hash.isNotEmpty() && seen.add(norm)) {
                cleanNums.add(trimmed)
                hashes.add(hash)
            }
        }
        if (cleanNums.isEmpty()) return
        LocalPeerIdentity.saveRegisteredNumbersList(context, cleanNums)
        val nextWire = hashes.joinToString(",")
        val changed = nextWire != selfPhoneHashWire
        selfPhoneNumbers = cleanNums
        selfPhoneHashes = hashes
        selfPhoneHashWire = nextWire
        selfPhoneNumber = cleanNums.first()
        val port = wifiTcpServer?.localPort ?: 0
        if (changed && passiveStarted.get() && port > 0 && env.isWifiConnected()) {
            registerNsdService(port)
        }
    }

    fun bindContactDevice(
        phoneNumber: String,
        contactName: String,
        bluetoothAddress: String,
        deviceName: String
    ) {
        LocalPeerIdentity.bindContactBluetoothAddress(
            context = context,
            phoneNumber = phoneNumber,
            contactName = contactName,
            btAddress = bluetoothAddress,
            deviceName = deviceName
        )
        publishRegisteredPeers()
    }

    fun refreshDiscoveredPeers() {
        publishRegisteredPeers()
        if (!env.isWifiConnected()) return
        scope.launch {
            val localIps = AndroidLocalCallEnvironment.getLocalWifiLanAddresses()
                .mapNotNull { it.hostAddress }
                .toSet()
            discoverWifiPeersOnLan(localIps)
            publishRegisteredPeers()
        }
    }

    @Volatile
    private var aiNoiseEnabled: Boolean = true
    @Volatile
    private var aiNoiseLevel: NoiseSuppressionLevel = NoiseSuppressionLevel.STRONG
    @Volatile
    private var aiVoicePreset: VoiceExtrasPreset = VoiceExtrasPreset.NATURAL

    fun updateNoiseCancellation(
        enabled: Boolean,
        level: NoiseSuppressionLevel,
        preset: VoiceExtrasPreset = aiVoicePreset
    ) {
        aiNoiseEnabled = enabled
        aiNoiseLevel = level
        aiVoicePreset = preset
    }

    private var wifiServerThread: Thread? = null
    private var udpResponderThread: Thread? = null
    private var btOpenThread: Thread? = null
    private var btSecureThread: Thread? = null

    private var passiveStarted = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val wifiListenerActive = AtomicBoolean(false)
    private val btListenerActive = AtomicBoolean(false)
    private val activeSocketCallId = AtomicReference<String?>(null)
    private val pendingConnectBtSocket = AtomicReference<BluetoothSocket?>(null)
    private val retryHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var wifiRetryBackoffMs: Long = 1_500L
    @Volatile
    private var udpRetryBackoffMs: Long = 1_500L
    @Volatile
    private var btRetryBackoffMs: Long = 2_000L
    private val wifiRetryRunnable = Runnable { refreshPassiveListeners() }
    private val udpRetryRunnable = Runnable {
        if (passiveStarted.get() && !released.get()) {
            val port = wifiTcpServer?.takeIf { !it.isClosed }?.localPort
            if (port != null && (wifiUdpSocket == null || wifiUdpSocket?.isClosed == true)) {
                startUdpResponder(port)
            } else {
                refreshPassiveListeners()
            }
        }
    }
    private val btRetryRunnable = Runnable { syncBluetoothAcceptors() }

    private var wifiTcpServer: ServerSocket? = null
    private var wifiUdpSocket: DatagramSocket? = null
    private var btSecureServerSocket: BluetoothServerSocket? = null
    private var btInsecureServerSocket: BluetoothServerSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var callWakeLock: PowerManager.WakeLock? = null
    private var briefWakeLock: PowerManager.WakeLock? = null
    private var nsdManager: NsdManager? = null
    private var nsdRegListener: NsdManager.RegistrationListener? = null
    private var nsdDiscoveryListener: NsdManager.DiscoveryListener? = null

    private var activeDialJob: Job? = null
    private var activeRingTimeoutJob: Job? = null
    private var activeRingKeepAliveJob: Job? = null
    private var activeTimerJob: Job? = null
    @Volatile
    internal var ringTimeoutMs: Long = DEFAULT_RING_TIMEOUT_MS
    private var activeReadThread: Thread? = null
    private var activeAudioThread: Thread? = null
    private var activeVideoTxThread: Thread? = null
    private val micYieldedForTranslator = AtomicBoolean(false)
    private val latestOutgoingVideoFrame = AtomicReference<ByteArray?>(null)
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val videoTxLock = Object()
    private val callRecLock = Any()
    private var activeCallWavWriter: com.example.audio.StreamingWavWriter? = null
    private var pendingRecRxBytes: ByteArray? = null
    private var pendingRecRxLen: Int = 0
    @Volatile
    private var lastRecRxTimeMs: Long = 0L
    @Volatile
    private var lastRecTxTimeMs: Long = 0L

    private var activeTcpSocket: Socket? = null
    private var activeBtSocket: BluetoothSocket? = null
    private var activeOutputStream: DataOutputStream? = null
    private var activeInputStream: DataInputStream? = null

    private val audioManager: AudioManager? by lazy {
        runCatching { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()
    }
    private val powerManager: PowerManager? by lazy {
        runCatching { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
    }
    private val knownPeersPrefs by lazy {
        context.getSharedPreferences(LocalCallIpc.PEERS_PREFS_NAME, Context.MODE_PRIVATE)
    }

    var onIncomingLocalRing: ((LocalCallSessionState) -> Unit)? = null
    var onLocalStatusMessage: ((String) -> Unit)? = null
    var onSessionChanged: ((LocalCallSessionState?) -> Unit)? = null
    var onSetupPromptChanged: ((LocalCallSetupPrompt?) -> Unit)? = null
    var onRemoteVideoFrame: ((ByteArray) -> Unit)? = null
    var onRemoteTranslation: ((RemoteTranslationPacket) -> Unit)? = null
    var onRegisteredPeersChanged: ((List<LocalPeerDevice>) -> Unit)? = null

    private fun updateSession(next: LocalCallSessionState?) {
        _session.value = next
        onSessionChanged?.invoke(next)
    }

    private fun updateSetupPrompt(next: LocalCallSetupPrompt?) {
        _setupPrompt.value = next
        onSetupPromptChanged?.invoke(next)
    }

    internal fun publishRegisteredPeers() {
        val merged = linkedMapOf<String, LocalPeerDevice>()
        discoveredWifiPeers.values.forEach { peer ->
            val key = peer.phoneHash.ifEmpty { peer.peerId }
            merged[key] = peer
        }
        loadKnownWifiPeers().forEach { peer ->
            val key = peer.phoneHash.ifEmpty { peer.peerId }
            if (!merged.containsKey(key)) {
                merged[key] = peer.copy(hostAddress = peer.hostAddress, port = 0)
            }
        }
        val snapshot = merged.values.toList()
        _registeredPeers.value = snapshot
        onRegisteredPeersChanged?.invoke(snapshot)
    }

    /**
     * Pure automatic transport planner:
     * 1. Use Wi-Fi LAN (NOT Wi-Fi Direct) whenever Wi-Fi/Hotspot is connected.
     * 2. If Wi-Fi is not connected, automatically use Bluetooth RFCOMM (Oppo/Infinix style).
     * 3. Surface setup guidance only when permissions or Bluetooth radio aren't ready.
     */
    fun resolveAutoCallPlan(
        contactName: String,
        phoneNumber: String,
        requireMicPermission: Boolean = true
    ): AutoLocalCallPlan {
        val micGranted = !requireMicPermission || env.hasRecordAudioPermission()
        val wifiConnected = env.isWifiConnected()
        val btEnabled = env.isBluetoothEnabled()
        val btPermGranted = env.hasBluetoothConnectPermission()
        val bondedPeers = if (btEnabled && btPermGranted) env.getBondedBluetoothPeers() else emptyList()

        if (!micGranted) {
            return AutoLocalCallPlan.RequiresSetup(
                LocalCallSetupPrompt(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    wifiConnected = wifiConnected,
                    bluetoothEnabled = btEnabled,
                    bluetoothPermissionGranted = btPermGranted,
                    micPermissionGranted = false,
                    message = "Microphone permission is required for local voice calls.",
                    pairedDevices = bondedPeers
                )
            )
        }

        if (wifiConnected) {
            return AutoLocalCallPlan.DialViaWifi(
                pairedFallbackAvailable = btEnabled && btPermGranted && bondedPeers.isNotEmpty()
            )
        }

        if (!btPermGranted) {
            return AutoLocalCallPlan.RequiresSetup(
                LocalCallSetupPrompt(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    wifiConnected = false,
                    bluetoothEnabled = btEnabled,
                    bluetoothPermissionGranted = false,
                    micPermissionGranted = true,
                    message = "Wi-Fi is not connected. Grant Bluetooth permission to auto-call via Bluetooth."
                )
            )
        }

        if (!btEnabled) {
            return AutoLocalCallPlan.RequiresSetup(
                LocalCallSetupPrompt(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    wifiConnected = false,
                    bluetoothEnabled = false,
                    bluetoothPermissionGranted = true,
                    micPermissionGranted = true,
                    message = "Wi-Fi is disconnected. Turn on Bluetooth to automatically call nearby devices."
                )
            )
        }

        if (bondedPeers.isEmpty()) {
            return AutoLocalCallPlan.RequiresSetup(
                LocalCallSetupPrompt(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    wifiConnected = false,
                    bluetoothEnabled = true,
                    bluetoothPermissionGranted = true,
                    micPermissionGranted = true,
                    message = "Wi-Fi is disconnected and no paired Bluetooth phone was found. Pair the other phone in Bluetooth settings first."
                )
            )
        }

        return AutoLocalCallPlan.DialViaBluetooth(bondedPeers)
    }

    fun dismissSetupPrompt() {
        updateSetupPrompt(null)
    }

    fun startPassiveListeners() {
        if (released.get()) return
        passiveStarted.set(true)
        syncDetectedSimNumbersIfAvailable()
        val tcpDead = wifiTcpServer == null || wifiTcpServer?.isClosed == true || wifiServerThread?.isAlive != true
        if (tcpDead) {
            if (wifiTcpServer?.isClosed == false && wifiServerThread?.isAlive != true) {
                runCatching { wifiTcpServer?.close() }
                wifiTcpServer = null
                wifiListenerActive.set(false)
            }
            if (wifiListenerActive.compareAndSet(false, true)) {
                wifiServerThread = startCompactDaemonThread("SuferLocal-Wifi") { startWifiLanServer() }
            }
        } else {
            wifiTcpServer?.takeIf { !it.isClosed }?.let { server ->
                if (env.isWifiConnected()) {
                    acquireWifiLocks()
                }
                if (wifiUdpSocket == null || wifiUdpSocket?.isClosed == true || udpResponderThread?.isAlive != true) {
                    startUdpResponder(server.localPort)
                }
            }
        }
        syncBluetoothAcceptors()
    }

    fun refreshPassiveListeners() {
        if (!passiveStarted.get() || released.get()) return
        syncDetectedSimNumbersIfAvailable()
        val tcpDead = wifiTcpServer == null || wifiTcpServer?.isClosed == true || wifiServerThread?.isAlive != true
        if (tcpDead) {
            if (wifiTcpServer?.isClosed == false && wifiServerThread?.isAlive != true) {
                runCatching { wifiTcpServer?.close() }
                wifiTcpServer = null
                wifiListenerActive.set(false)
            }
            if (wifiListenerActive.compareAndSet(false, true)) {
                wifiServerThread = startCompactDaemonThread("SuferLocal-Wifi") { startWifiLanServer() }
            }
        } else {
            val port = wifiTcpServer?.localPort ?: 0
            if (env.isWifiConnected()) {
                acquireWifiLocks()
                if (port > 0) {
                    registerNsdService(port)
                }
            }
            if (port > 0 && (wifiUdpSocket == null || wifiUdpSocket?.isClosed == true || udpResponderThread?.isAlive != true)) {
                startUdpResponder(port)
            }
        }
        syncBluetoothAcceptors()
    }

    private fun syncBluetoothAcceptors() {
        if (released.get()) return
        val btReady = passiveStarted.get() && env.isBluetoothEnabled() && env.hasBluetoothConnectPermission()
        if (btReady) {
            val openDead = btOpenThread?.isAlive != true
            val secDead = btSecureThread?.isAlive != true
            if (btListenerActive.compareAndSet(false, true)) {
                btOpenThread = startCompactDaemonThread("SuferLocal-BtOpen") { startBluetoothAcceptLoop(secure = false) }
                btSecureThread = startCompactDaemonThread("SuferLocal-BtSec") { startBluetoothAcceptLoop(secure = true) }
            } else if (openDead || secDead) {
                if (openDead) {
                    runCatching { btInsecureServerSocket?.close() }
                    btInsecureServerSocket = null
                    btOpenThread = startCompactDaemonThread("SuferLocal-BtOpen") { startBluetoothAcceptLoop(secure = false) }
                }
                if (secDead) {
                    runCatching { btSecureServerSocket?.close() }
                    btSecureServerSocket = null
                    btSecureThread = startCompactDaemonThread("SuferLocal-BtSec") { startBluetoothAcceptLoop(secure = true) }
                }
            }
        } else if (btListenerActive.compareAndSet(true, false)) {
            stopBluetoothAcceptors()
        }
    }

    private fun stopBluetoothAcceptors() {
        btListenerActive.set(false)
        btOpenThread?.interrupt()
        btSecureThread?.interrupt()
        btOpenThread = null
        btSecureThread = null
        runCatching { btSecureServerSocket?.close() }
        runCatching { btInsecureServerSocket?.close() }
        btSecureServerSocket = null
        btInsecureServerSocket = null
    }

    private fun startCompactDaemonThread(
        name: String,
        priority: Int = Thread.NORM_PRIORITY - 1,
        block: () -> Unit
    ): Thread {
        return Thread(null, block, name, 0L).apply {
            isDaemon = true
            this.priority = priority
            start()
        }
    }

    fun startAutomaticLocalCall(
        contactName: String,
        phoneNumber: String,
        isVideo: Boolean = false
    ) {
        startPassiveListeners()
        if (_session.value != null) {
            onLocalStatusMessage?.invoke("Local call is already in progress")
            return
        }

        val targetPhoneHash = LocalPeerIdentity.hashPhoneDigits(phoneNumber)

        when (val plan = resolveAutoCallPlan(contactName, phoneNumber)) {
            is AutoLocalCallPlan.RequiresSetup -> {
                updateSetupPrompt(
                    plan.prompt.copy(
                        selfPhoneNumber = selfPhoneNumbers.joinToString(", ").ifBlank { selfPhoneNumber },
                        requiresNumberSetup = selfPhoneHashes.isEmpty() || targetPhoneHash.isEmpty(),
                        nearbyWifiDevices = discoveredWifiPeers.values.toList()
                    )
                )
            }
            is AutoLocalCallPlan.DialViaWifi -> {
                if (targetPhoneHash.isEmpty()) {
                    val btPeers = if (env.isBluetoothEnabled() && env.hasBluetoothConnectPermission()) {
                        env.getBondedBluetoothPeers()
                    } else emptyList()
                    updateSetupPrompt(
                        LocalCallSetupPrompt(
                            contactName = contactName,
                            phoneNumber = phoneNumber,
                            wifiConnected = true,
                            bluetoothEnabled = env.isBluetoothEnabled(),
                            bluetoothPermissionGranted = env.hasBluetoothConnectPermission(),
                            micPermissionGranted = env.hasRecordAudioPermission(),
                            message = "Save a valid phone number for $contactName so Wi-Fi calls only reach their phone.",
                            pairedDevices = btPeers,
                            selfPhoneNumber = selfPhoneNumber,
                            requiresNumberSetup = true,
                            nearbyWifiDevices = discoveredWifiPeers.values.toList()
                        )
                    )
                    return
                }
                updateSetupPrompt(null)
                dialAutomatically(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    startTransport = LocalCallTransport.WIFI_LAN,
                    allowBtFallback = plan.pairedFallbackAvailable,
                    specificBluetoothAddress = null,
                    isVideo = isVideo
                )
            }
            is AutoLocalCallPlan.DialViaBluetooth -> {
                val boundBt = LocalPeerIdentity.getBoundBluetoothAddress(context, phoneNumber, contactName)
                if (boundBt.isBlank()) {
                    // Never blindly dial an arbitrary paired Bluetooth phone — ask user to match this number's Bluetooth device.
                    updateSetupPrompt(
                        LocalCallSetupPrompt(
                            contactName = contactName,
                            phoneNumber = phoneNumber,
                            wifiConnected = false,
                            bluetoothEnabled = true,
                            bluetoothPermissionGranted = true,
                            micPermissionGranted = true,
                            message = "Select the Bluetooth device registered for $contactName (${phoneNumber.ifBlank { "no number" }}).",
                            pairedDevices = plan.peers,
                            selfPhoneNumber = selfPhoneNumbers.joinToString(", ").ifBlank { selfPhoneNumber },
                            requiresNumberSetup = selfPhoneHashes.isEmpty()
                        )
                    )
                } else {
                    updateSetupPrompt(null)
                    dialAutomatically(
                        contactName = contactName,
                        phoneNumber = phoneNumber,
                        startTransport = LocalCallTransport.BLUETOOTH,
                        allowBtFallback = false,
                        specificBluetoothAddress = boundBt,
                        isVideo = isVideo
                    )
                }
            }
        }
    }

    fun startBluetoothCallToDevice(
        contactName: String,
        phoneNumber: String,
        bluetoothAddress: String,
        isVideo: Boolean = false
    ) {
        startPassiveListeners()
        val matchedName = env.getBondedBluetoothPeers()
            .firstOrNull { it.bluetoothAddress.equals(bluetoothAddress, ignoreCase = true) }
            ?.displayName
            .orEmpty()
        LocalPeerIdentity.bindContactBluetoothAddress(
            context = context,
            phoneNumber = phoneNumber,
            contactName = contactName,
            btAddress = bluetoothAddress,
            deviceName = matchedName
        )
        publishRegisteredPeers()
        updateSetupPrompt(null)
        dialAutomatically(
            contactName = contactName,
            phoneNumber = phoneNumber,
            startTransport = LocalCallTransport.BLUETOOTH,
            allowBtFallback = false,
            specificBluetoothAddress = bluetoothAddress,
            isVideo = isVideo
        )
    }

    private fun dialAutomatically(
        contactName: String,
        phoneNumber: String,
        startTransport: LocalCallTransport,
        allowBtFallback: Boolean,
        specificBluetoothAddress: String?,
        isVideo: Boolean = false
    ) {
        activeDialJob?.cancel()
        acquireCallWakeLock()
        val callId = UUID.randomUUID().toString().take(8)
        val targetPhoneHash = LocalPeerIdentity.hashPhoneDigits(phoneNumber)
        val displayTarget = phoneNumber.ifBlank { contactName }
        updateSession(
            LocalCallSessionState(
                callId = callId,
                peerName = contactName,
                phoneNumber = phoneNumber,
                transport = startTransport,
                direction = LocalCallDirection.OUTGOING,
                phase = LocalCallPhase.DISCOVERING,
                isSpeakerOn = isVideo,
                isVideoCall = isVideo,
                isLocalVideoEnabled = isVideo,
                statusDetail = if (startTransport == LocalCallTransport.WIFI_LAN) {
                    "Verifying $displayTarget on Wi-Fi..."
                } else {
                    if (isVideo) "Connecting Bluetooth video..." else "Calling Bluetooth peer..."
                }
            )
        )
        startRingTimeoutWatchdog(
            callId = callId,
            direction = LocalCallDirection.OUTGOING,
            includeSocketKeepAlive = false
        )

        activeDialJob = scope.launch {
            if (startTransport == LocalCallTransport.WIFI_LAN) {
                val wifiResult = tryDialWifiLan(
                    callId = callId,
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    targetPhoneHash = targetPhoneHash,
                    isVideo = isVideo
                )
                if (wifiResult.connected) return@launch

                val boundBt = LocalPeerIdentity.getBoundBluetoothAddress(context, phoneNumber, contactName)
                val btPeers = if (env.isBluetoothEnabled() && env.hasBluetoothConnectPermission()) {
                    env.getBondedBluetoothPeers()
                } else emptyList()

                if (allowBtFallback && boundBt.isNotBlank() && btPeers.any { it.bluetoothAddress.equals(boundBt, true) } &&
                    isActive && _session.value?.callId == callId
                ) {
                    updateSession(
                        _session.value?.copy(
                            transport = LocalCallTransport.BLUETOOTH,
                            phase = LocalCallPhase.DISCOVERING,
                            statusDetail = "Switching to Bluetooth peer..."
                        )
                    )
                    val btOk = tryDialBluetooth(
                        callId = callId,
                        contactName = contactName,
                        phoneNumber = phoneNumber,
                        peers = btPeers,
                        specificAddress = boundBt,
                        targetPhoneHash = targetPhoneHash,
                        isVideo = isVideo
                    )
                    if (btOk) return@launch
                }

                // Never dial an unverified device on Wi-Fi — show number-registration setup instead!
                if (isActive && _session.value?.callId == callId) {
                    if (wifiResult.needsNumberMatch) {
                        val nearbyList = wifiResult.unmatchedPeers
                        val selfRegistered = selfPhoneHashes.isNotEmpty()
                        val message = when {
                            targetPhoneHash.isEmpty() ->
                                "Save a valid phone number for $contactName to reach them over Wi-Fi."
                            !selfRegistered ->
                                "Save your own phone number below, and ensure $contactName has registered ${phoneNumber.ifBlank { "their number" }} on this Wi-Fi."
                            nearbyList.isNotEmpty() ->
                                "No device on this Wi-Fi is registered with $phoneNumber. Confirm ${contactName}'s number is registered in their dialer, or select their Bluetooth device below."
                            else ->
                                "No device registered with $phoneNumber responded on Wi-Fi. Make sure both phones are on the same Wi-Fi with their phone numbers set."
                        }
                        updateSetupPrompt(
                            LocalCallSetupPrompt(
                                contactName = contactName,
                                phoneNumber = phoneNumber,
                                wifiConnected = true,
                                bluetoothEnabled = env.isBluetoothEnabled(),
                                bluetoothPermissionGranted = env.hasBluetoothConnectPermission(),
                                micPermissionGranted = env.hasRecordAudioPermission(),
                                message = message,
                                pairedDevices = btPeers,
                                selfPhoneNumber = selfPhoneNumbers.joinToString(", ").ifBlank { selfPhoneNumber },
                                requiresNumberSetup = !selfRegistered || targetPhoneHash.isEmpty(),
                                nearbyWifiDevices = nearbyList
                            )
                        )
                        endLocalCall(reason = "No Wi-Fi device registered with ${phoneNumber.ifBlank { contactName }}")
                    } else {
                        endLocalCall(reason = "$contactName didn't answer on Wi-Fi. Make sure their dialer is open on the same Wi-Fi.")
                    }
                }
            } else {
                val btPeers = env.getBondedBluetoothPeers()
                val btOk = tryDialBluetooth(
                    callId = callId,
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    peers = btPeers,
                    specificAddress = specificBluetoothAddress,
                    targetPhoneHash = targetPhoneHash,
                    isVideo = isVideo
                )
                if (btOk) return@launch
                if (isActive && _session.value?.callId == callId) {
                    endLocalCall(reason = "Bluetooth peer didn't answer. Ensure this dialer is open on their phone.")
                }
            }
        }
    }

    private data class WifiDialAttemptResult(
        val connected: Boolean,
        val needsNumberMatch: Boolean = false,
        val unmatchedPeers: List<LocalPeerDevice> = emptyList()
    )

    private suspend fun tryDialWifiLan(
        callId: String,
        contactName: String,
        phoneNumber: String,
        targetPhoneHash: String,
        isVideo: Boolean = false
    ): WifiDialAttemptResult {
        val localIps = AndroidLocalCallEnvironment.getLocalWifiLanAddresses()
            .mapNotNull { it.hostAddress }
            .toSet()

        // Strict contact-number lookup: refuse to dial arbitrary Wi-Fi devices if number is invalid.
        if (targetPhoneHash.isEmpty()) {
            discoverWifiPeersOnLan(localIps)
            delay(900L)
            publishRegisteredPeers()
            val nearby = discoveredWifiPeers.values.filter { peer ->
                val host = peer.hostAddress
                !host.isNullOrBlank() && host !in localIps && peer.port > 0
            }
            return WifiDialAttemptResult(
                connected = false,
                needsNumberMatch = true,
                unmatchedPeers = nearby
            )
        }

        discoverWifiPeersOnLan(localIps)
        val deadline = System.currentTimeMillis() + 4500L
        var lastPingAt = System.currentTimeMillis()
        while (System.currentTimeMillis() < deadline && _session.value?.callId == callId && activeSocketCallId.get() == null) {
            val exactPeers = discoveredWifiPeers.values.filter { peer ->
                val host = peer.hostAddress
                !host.isNullOrBlank() && host !in localIps && peer.port > 0 &&
                    LocalPeerIdentity.matchesTargetPeer(peer, targetPhoneHash)
            }
            if (exactPeers.isNotEmpty()) break
            if (System.currentTimeMillis() - lastPingAt >= 700L) {
                lastPingAt = System.currentTimeMillis()
                discoverWifiPeersOnLan(localIps)
            } else {
                delay(150L)
            }
        }
        publishRegisteredPeers()

        if (_session.value?.callId != callId || activeSocketCallId.get() != null) {
            return WifiDialAttemptResult(connected = false)
        }

        val freshExact = discoveredWifiPeers.values.filter { peer ->
            val host = peer.hostAddress
            !host.isNullOrBlank() && host !in localIps && peer.port > 0 &&
                LocalPeerIdentity.matchesTargetPeer(peer, targetPhoneHash)
        }

        val freshHosts = freshExact.mapNotNull { it.hostAddress }.toSet()
        // Only try cached peers that EXACTLY match this contact's phone hash!
        val cachedExact = loadKnownWifiPeers().filter { peer ->
            val host = peer.hostAddress
            !host.isNullOrBlank() && host !in localIps && host !in freshHosts &&
                LocalPeerIdentity.matchesTargetPeer(peer, targetPhoneHash)
        }

        val exactCandidates = freshExact + cachedExact
        if (exactCandidates.isEmpty()) {
            val unmatchedNearby = discoveredWifiPeers.values.filter { peer ->
                val host = peer.hostAddress
                !host.isNullOrBlank() && host !in localIps && peer.port > 0
            }
            return WifiDialAttemptResult(
                connected = false,
                needsNumberMatch = true,
                unmatchedPeers = unmatchedNearby
            )
        }

        for (peer in exactCandidates) {
            if (_session.value?.callId != callId || activeSocketCallId.get() != null) {
                return WifiDialAttemptResult(connected = false)
            }
            val host = peer.hostAddress ?: continue
            val portsToTry = linkedSetOf<Int>().apply {
                if (peer.port > 0) add(peer.port)
                add(WIFI_FIXED_TCP_PORT)
            }
            for (port in portsToTry) {
                if (_session.value?.callId != callId || activeSocketCallId.get() != null) {
                    return WifiDialAttemptResult(connected = false)
                }
                val connected = connectWifiPeerWithVerification(
                    callId = callId,
                    host = host,
                    port = port,
                    peerId = peer.peerId,
                    displayName = peer.displayName.ifBlank { contactName },
                    peerPhoneHash = peer.phoneHash,
                    contactDisplayName = contactName,
                    phoneNumber = phoneNumber,
                    targetPhoneHash = targetPhoneHash,
                    isVideo = isVideo
                )
                if (connected) return WifiDialAttemptResult(connected = true)
            }
            discoveredWifiPeers.remove(peer.peerId)
        }
        return WifiDialAttemptResult(connected = false)
    }

    private fun connectWifiPeerWithVerification(
        callId: String,
        host: String,
        port: Int,
        peerId: String,
        displayName: String,
        peerPhoneHash: String,
        contactDisplayName: String,
        phoneNumber: String,
        targetPhoneHash: String,
        isVideo: Boolean
    ): Boolean {
        return runCatching {
            val socket = Socket()
            socket.connect(InetSocketAddress(host, port), 2000)
            socket.tcpNoDelay = true
            runCatching { socket.sendBufferSize = 256 * 1024 }
            runCatching { socket.receiveBufferSize = 256 * 1024 }
            runCatching { socket.trafficClass = 0x10 }
            rememberKnownWifiPeer(peerId, host, port, displayName, peerPhoneHash)
            attachConnectedSocket(
                callId = callId,
                transport = LocalCallTransport.WIFI_LAN,
                tcpSocket = socket,
                btSocket = null,
                peerName = contactDisplayName.ifBlank { displayName },
                phoneNumber = phoneNumber,
                outgoing = true,
                isVideo = isVideo,
                targetPhoneHash = targetPhoneHash
            )
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun tryDialBluetooth(
        callId: String,
        contactName: String,
        phoneNumber: String,
        peers: List<LocalPeerDevice>,
        specificAddress: String?,
        targetPhoneHash: String = "",
        isVideo: Boolean = false
    ): Boolean {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return false
        if (!env.hasBluetoothConnectPermission() || !adapter.isEnabled) return false

        // Strictly require an explicit verified Bluetooth address — never dial strangers.
        val addr = specificAddress?.takeIf { it.isNotBlank() } ?: return false
        val targetPeer = peers.firstOrNull { it.bluetoothAddress.equals(addr, ignoreCase = true) } ?: return false

        runCatching { adapter.cancelDiscovery() }
        val btDevice: BluetoothDevice = runCatching { adapter.getRemoteDevice(addr) }.getOrNull() ?: return false

        for (attempt in 0 until 2) {
            if (attempt > 0) {
                if (_session.value?.callId != callId || activeSocketCallId.get() != null) return false
                runCatching { Thread.sleep(500L) }
            }
            if (_session.value?.callId != callId || activeSocketCallId.get() != null) return false

            updateSession(
                _session.value?.copy(
                    phase = LocalCallPhase.DISCOVERING,
                    statusDetail = "Calling ${targetPeer.displayName} over Bluetooth..."
                )
            )

            val socket = tryConnectBtSocket(btDevice, callId)
            if (socket != null) {
                val attached = attachConnectedSocket(
                    callId = callId,
                    transport = LocalCallTransport.BLUETOOTH,
                    tcpSocket = null,
                    btSocket = socket,
                    peerName = contactName.ifBlank { targetPeer.displayName },
                    phoneNumber = phoneNumber,
                    outgoing = true,
                    isVideo = isVideo,
                    targetPhoneHash = targetPhoneHash
                )
                if (attached) return true
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun tryConnectBtSocket(device: BluetoothDevice, callId: String): BluetoothSocket? {
        val builders = listOf(
            { device.createInsecureRfcommSocketToServiceRecord(LOCAL_CALL_INSECURE_UUID) },
            { device.createRfcommSocketToServiceRecord(LOCAL_CALL_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(LOCAL_CALL_UUID) }
        )
        for (builder in builders) {
            if (_session.value?.callId != callId || activeSocketCallId.get() != null) return null
            val socket = runCatching { builder() }.getOrNull() ?: continue
            pendingConnectBtSocket.set(socket)
            val ok = runCatching {
                socket.connect()
                true
            }.getOrDefault(false)
            pendingConnectBtSocket.compareAndSet(socket, null)
            if (ok && _session.value?.callId == callId) {
                return socket
            }
            runCatching { socket.close() }
        }
        return null
    }

    internal fun attachConnectedSocket(
        callId: String,
        transport: LocalCallTransport,
        tcpSocket: Socket?,
        btSocket: BluetoothSocket?,
        peerName: String,
        phoneNumber: String,
        outgoing: Boolean,
        isVideo: Boolean = false,
        targetPhoneHash: String = ""
    ): Boolean {
        if (!activeSocketCallId.compareAndSet(null, callId)) {
            runCatching { tcpSocket?.close() }
            runCatching { btSocket?.close() }
            return false
        }

        if (!outgoing) {
            acquireBriefCpuWakeLock(15_000L)
            // If an outgoing discovery dial had not connected a socket yet, let the incoming call win.
            activeDialJob?.cancel()
            activeDialJob = null
            runCatching { tcpSocket?.soTimeout = 6000 }
        }

        activeTcpSocket = tcpSocket
        activeBtSocket = btSocket

        val rawIn: InputStream
        val rawOut: OutputStream
        try {
            val chosenIn = tcpSocket?.getInputStream() ?: btSocket?.inputStream
            val chosenOut = tcpSocket?.getOutputStream() ?: btSocket?.outputStream
            if (chosenIn == null || chosenOut == null) {
                throw java.io.IOException("Socket stream unavailable")
            }
            rawIn = chosenIn
            rawOut = chosenOut
        } catch (e: Exception) {
            activeSocketCallId.compareAndSet(callId, null)
            runCatching { tcpSocket?.close() }
            runCatching { btSocket?.close() }
            activeTcpSocket = null
            activeBtSocket = null
            return false
        }

        val dataIn = DataInputStream(BufferedInputStream(rawIn, STREAM_BUFFER_BYTES))
        val dataOut = DataOutputStream(BufferedOutputStream(rawOut, STREAM_BUFFER_BYTES))
        activeInputStream = dataIn
        activeOutputStream = dataOut

        if (outgoing) {
            runCatching { tcpSocket?.soTimeout = RING_SOCKET_READ_TIMEOUT_MS }
            updateSession(
                LocalCallSessionState(
                    callId = callId,
                    peerName = peerName,
                    phoneNumber = phoneNumber,
                    transport = transport,
                    direction = LocalCallDirection.OUTGOING,
                    phase = LocalCallPhase.DISCOVERING,
                    isSpeakerOn = isVideo,
                    isVideoCall = isVideo,
                    isLocalVideoEnabled = isVideo,
                    statusDetail = if (transport == LocalCallTransport.WIFI_LAN) {
                        if (isVideo) "Connecting Video via Wi-Fi LAN..." else "Connecting via Wi-Fi LAN..."
                    } else {
                        if (isVideo) "Connecting Video via Bluetooth..." else "Connecting via Bluetooth..."
                    }
                )
            )
            val effectiveTargetHash = targetPhoneHash.ifBlank { LocalPeerIdentity.hashPhoneDigits(phoneNumber) }
            sendInviteV2Packet(
                out = dataOut,
                callerName = env.localDeviceLabel(),
                callerPhone = selfPhoneNumber,
                senderPhoneHash = selfPhoneHashWire,
                protocolTag = "NUM_V3",
                targetPhoneHash = effectiveTargetHash
            )
            if (isVideo) {
                sendVideoStatePacket(dataOut, isVideoCall = true, isCameraOn = true)
            }
            startRingTimeoutWatchdog(
                callId = callId,
                direction = LocalCallDirection.OUTGOING,
                includeSocketKeepAlive = true
            )
        }

        startPacketReadLoop(callId, transport, outgoing, dataIn, dataOut)
        return true
    }

    private fun startPacketReadLoop(
        callId: String,
        transport: LocalCallTransport,
        outgoing: Boolean,
        dataIn: DataInputStream,
        dataOut: DataOutputStream
    ) {
        activeReadThread?.interrupt()
        activeReadThread = startCompactDaemonThread("SuferLocal-Rx", priority = Thread.NORM_PRIORITY + 1) {
            var audioTrack: AudioTrack? = null
            val rxPcmBuf = ByteArray(16384)
            try {
                while (!Thread.currentThread().isInterrupted && activeSocketCallId.get() == callId) {
                    val packetType = dataIn.readByte()
                    when (packetType) {
                        PACKET_INVITE -> {
                            // Reject legacy untargeted invites so strangers on Wi-Fi cannot ring this phone.
                            sendPacket(dataOut, PACKET_REJECT_ID_MISMATCH)
                            endLocalCall()
                            break
                        }

                        PACKET_INVITE_V2 -> {
                            val callerName = dataIn.readUTF().ifBlank { "Nearby Caller" }
                            val callerPhone = dataIn.readUTF()
                            val senderPhoneHash = dataIn.readUTF()
                            val protocolTag = dataIn.readUTF()
                            val targetPhoneHash = dataIn.readUTF()

                            val isForMe = if (transport == LocalCallTransport.BLUETOOTH) {
                                // Bluetooth sockets are explicitly bound per device; if targetPhoneHash & selfPhoneHashes are set, verify match against any SIM.
                                targetPhoneHash.isBlank() || selfPhoneHashes.isEmpty() ||
                                    LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash, selfPhoneHashes)
                            } else {
                                protocolTag == "NUM_V3" &&
                                    LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash, selfPhoneHashes)
                            }
                            if (!isForMe) {
                                sendPacket(dataOut, PACKET_REJECT_ID_MISMATCH)
                                endLocalCall()
                                break
                            }

                            acquireCallWakeLock()
                            runCatching { activeTcpSocket?.soTimeout = RING_SOCKET_READ_TIMEOUT_MS }
                            val resolvedSenderHash = senderPhoneHash.ifBlank { LocalPeerIdentity.hashPhoneDigits(callerPhone) }
                            val remoteHostOrBt = if (transport == LocalCallTransport.WIFI_LAN) {
                                activeTcpSocket?.inetAddress?.hostAddress.orEmpty()
                            } else {
                                activeBtSocket?.remoteDevice?.address.orEmpty()
                            }
                            if (resolvedSenderHash.isNotBlank()) {
                                LocalPeerIdentity.rememberRegisteredDeviceForPhoneHash(
                                    context = context,
                                    phoneHash = resolvedSenderHash,
                                    deviceName = callerName,
                                    transport = transport,
                                    addressOrHost = remoteHostOrBt
                                )
                                if (transport == LocalCallTransport.WIFI_LAN && remoteHostOrBt.isNotBlank()) {
                                    rememberKnownWifiPeer(
                                        peerId = "ph_$resolvedSenderHash",
                                        host = remoteHostOrBt,
                                        port = WIFI_FIXED_TCP_PORT,
                                        displayName = callerName,
                                        phoneHash = resolvedSenderHash
                                    )
                                    publishRegisteredPeers()
                                }
                            }
                            sendPacket(dataOut, PACKET_RINGING)
                            val incoming = LocalCallSessionState(
                                callId = callId,
                                peerName = callerName,
                                phoneNumber = callerPhone.ifBlank { callerName },
                                transport = transport,
                                direction = LocalCallDirection.INCOMING,
                                phase = LocalCallPhase.RINGING,
                                statusDetail = if (transport == LocalCallTransport.WIFI_LAN) {
                                    "Number Verified · Wi-Fi"
                                } else {
                                    "Verified Bluetooth · $callerName"
                                }
                            )
                            updateSession(incoming)
                            startRingTimeoutWatchdog(
                                callId = callId,
                                direction = LocalCallDirection.INCOMING,
                                includeSocketKeepAlive = true
                            )
                            onIncomingLocalRing?.invoke(incoming)
                        }

                        PACKET_RINGING -> {
                            val cur = _session.value
                            if (cur != null && cur.callId == callId && outgoing && cur.phase == LocalCallPhase.DISCOVERING) {
                                updateSession(
                                    cur.copy(
                                        phase = LocalCallPhase.RINGING,
                                        statusDetail = if (transport == LocalCallTransport.WIFI_LAN) {
                                            "Ringing exact peer over Wi-Fi..."
                                        } else {
                                            "Ringing over Bluetooth..."
                                        }
                                    )
                                )
                            }
                        }

                        PACKET_ACCEPT -> {
                            transitionToConnected(callId)
                        }

                        PACKET_REJECT -> {
                            endLocalCall(reason = "Call declined by peer")
                            break
                        }

                        PACKET_REJECT_ID_MISMATCH -> {
                            endLocalCall(reason = "Target phone rejected: Phone number mismatch")
                            break
                        }

                        PACKET_HANGUP -> {
                            endLocalCall(reason = "Local call ended")
                            break
                        }

                        PACKET_AUDIO_PCM -> {
                            val len = dataIn.readInt()
                            if (len in 1..rxPcmBuf.size) {
                                dataIn.readFully(rxPcmBuf, 0, len)
                                recordLocalCallRxFrame(rxPcmBuf, len)
                                val track = audioTrack ?: createVoiceAudioTrack().also { audioTrack = it }
                                track?.write(rxPcmBuf, 0, len)
                            }
                        }

                        PACKET_VIDEO_STATE -> {
                            val remoteVideoCall = dataIn.readBoolean()
                            val remoteCameraOn = dataIn.readBoolean()
                            val cur = _session.value
                            if (cur != null && cur.callId == callId) {
                                val upgradedToVideo = !cur.isVideoCall && (remoteVideoCall || remoteCameraOn)
                                val nextSpeaker = if (upgradedToVideo) true else cur.isSpeakerOn
                                if (upgradedToVideo) {
                                    runCatching { audioManager?.isSpeakerphoneOn = true }
                                }
                                val nextSession = cur.copy(
                                    isVideoCall = cur.isVideoCall || remoteVideoCall || remoteCameraOn,
                                    isRemoteVideoEnabled = remoteCameraOn,
                                    isSpeakerOn = nextSpeaker,
                                    statusDetail = if (remoteVideoCall || cur.isVideoCall) {
                                        if (transport == LocalCallTransport.WIFI_LAN) "Local Video · Wi-Fi" else "Local Video · Bluetooth"
                                    } else cur.statusDetail
                                )
                                updateSession(nextSession)
                                if (!remoteCameraOn) {
                                    onRemoteVideoFrame?.invoke(ByteArray(0))
                                }
                            }
                        }

                        PACKET_VIDEO_FRAME -> {
                            val len = dataIn.readInt()
                            if (len in 1..MAX_VIDEO_FRAME_BYTES) {
                                val frame = ByteArray(len)
                                dataIn.readFully(frame)
                                onRemoteVideoFrame?.invoke(frame)
                            } else if (len > MAX_VIDEO_FRAME_BYTES || len < 0) {
                                break
                            }
                        }

                        PACKET_TRANSLATION -> {
                            val senderId = dataIn.readUTF()
                            val sourceLang = dataIn.readUTF()
                            val targetLang = dataIn.readUTF()
                            val originalText = dataIn.readUTF()
                            val translatedText = dataIn.readUTF()
                            val isPartial = dataIn.readBoolean()
                            val timestampMs = dataIn.readLong()
                            if (originalText.isNotBlank() || translatedText.isNotBlank()) {
                                onRemoteTranslation?.invoke(
                                    RemoteTranslationPacket(
                                        senderId = senderId,
                                        sourceLang = sourceLang,
                                        targetLang = targetLang,
                                        originalText = originalText,
                                        translatedText = translatedText,
                                        isPartial = isPartial,
                                        timestampMs = timestampMs
                                    )
                                )
                            }
                        }

                        PACKET_KEEPALIVE -> Unit
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Local call stream ended: ${e.message}")
                if (activeSocketCallId.get() == callId || _session.value?.callId == callId) {
                    endLocalCall()
                }
            } finally {
                runCatching {
                    audioTrack?.stop()
                    audioTrack?.release()
                }
            }
        }
    }

    fun answerIncomingLocalCall() {
        val cur = _session.value ?: return
        if (cur.direction != LocalCallDirection.INCOMING || cur.phase != LocalCallPhase.RINGING) return
        val out = activeOutputStream ?: return
        val acceptWithVideo = cur.isVideoCall
        scope.launch {
            sendPacket(out, PACKET_ACCEPT)
            if (acceptWithVideo) {
                updateSession(cur.copy(isLocalVideoEnabled = true, isSpeakerOn = true))
                sendVideoStatePacket(out, isVideoCall = true, isCameraOn = true)
            }
            transitionToConnected(cur.callId)
        }
    }

    fun declineIncomingLocalCall() {
        val out = activeOutputStream
        scope.launch {
            if (out != null) {
                sendPacket(out, PACKET_REJECT)
            }
            endLocalCall()
        }
    }

    fun toggleMute() {
        val cur = _session.value ?: return
        updateSession(cur.copy(isMuted = !cur.isMuted))
    }

    fun toggleSpeaker() {
        val cur = _session.value ?: return
        val next = !cur.isSpeakerOn
        updateSession(cur.copy(isSpeakerOn = next))
        runCatching { audioManager?.isSpeakerphoneOn = next }
    }

    fun setLocalVideoEnabled(enabled: Boolean? = null) {
        val cur = _session.value ?: return
        val nextLocal = enabled ?: !cur.isLocalVideoEnabled
        val nextVideoCall = cur.isVideoCall || nextLocal
        val nextSpeaker = if (nextLocal && !cur.isSpeakerOn) true else cur.isSpeakerOn
        if (nextSpeaker != cur.isSpeakerOn) {
            runCatching { audioManager?.isSpeakerphoneOn = nextSpeaker }
        }
        updateSession(
            cur.copy(
                isVideoCall = nextVideoCall,
                isLocalVideoEnabled = nextLocal,
                isSpeakerOn = nextSpeaker
            )
        )
        if (!nextLocal) {
            latestOutgoingVideoFrame.set(null)
            activeVideoTxThread?.interrupt()
            activeVideoTxThread = null
        } else if (cur.phase == LocalCallPhase.CONNECTED) {
            startVideoSendLoop(cur.callId)
        }
        val out = activeOutputStream
        if (out != null && !workerPool.isShutdown) {
            scope.launch {
                sendVideoStatePacket(out, isVideoCall = nextVideoCall, isCameraOn = nextLocal)
            }
        }
    }

    fun switchCamera() {
        val cur = _session.value ?: return
        updateSession(cur.copy(isFrontCamera = !cur.isFrontCamera))
    }

    fun queueOutgoingTranslation(packet: RemoteTranslationPacket) {
        val out = activeOutputStream ?: return
        if (packet.originalText.isBlank() && packet.translatedText.isBlank()) return
        runCatching {
            workerPool.execute {
                sendTranslationPacket(out, packet)
            }
        }
    }

    fun queueOutgoingVideoFrame(jpegBytes: ByteArray) {
        val cur = _session.value ?: return
        if (cur.phase != LocalCallPhase.CONNECTED || !cur.isLocalVideoEnabled) return
        if (jpegBytes.isEmpty() || jpegBytes.size > MAX_VIDEO_FRAME_BYTES) return
        latestOutgoingVideoFrame.set(jpegBytes)
        synchronized(videoTxLock) {
            videoTxLock.notifyAll()
        }
    }

    fun setMicYieldedForExternalSpeech(yielded: Boolean) {
        val prev = micYieldedForTranslator.getAndSet(yielded)
        if (prev == yielded) return
        if (yielded) {
            activeAudioThread?.interrupt()
            activeAudioThread = null
        } else {
            val cur = _session.value
            if (cur != null && cur.phase == LocalCallPhase.CONNECTED && activeSocketCallId.get() == cur.callId) {
                startMicCaptureLoop(cur.callId)
            }
        }
    }

    fun toggleRecording(): Boolean {
        val cur = _session.value ?: return false
        return setRecordingEnabled(!cur.isRecording)
    }

    fun setRecordingEnabled(enabled: Boolean): Boolean {
        val cur = _session.value ?: return false
        if (cur.phase != LocalCallPhase.CONNECTED) return false
        if (enabled) {
            synchronized(callRecLock) {
                if (activeCallWavWriter != null) return true
                val file = com.example.audio.CallAudioRecorder.createRecordingFile(context, cur.peerName)
                val writer = runCatching {
                    com.example.audio.StreamingWavWriter(file, SAMPLE_RATE)
                }.getOrNull()
                if (writer == null) {
                    onLocalStatusMessage?.invoke("Unable to start recording file")
                    return false
                }
                activeCallWavWriter = writer
                pendingRecRxBytes = ByteArray(FRAME_BYTES * 4)
                pendingRecRxLen = 0
                lastRecRxTimeMs = 0L
                lastRecTxTimeMs = 0L
            }
            updateSession(cur.copy(isRecording = true, recordingSeconds = 0))
            onLocalStatusMessage?.invoke("Recording both sides of call")
            return true
        } else {
            val saved = finishActiveLocalRecording()
            updateSession(cur.copy(isRecording = false))
            if (saved != null) {
                onLocalStatusMessage?.invoke("Saved recording: ${saved.name}")
            }
            return false
        }
    }

    private fun recordLocalCallRxFrame(rxBytes: ByteArray, length: Int) {
        synchronized(callRecLock) {
            val writer = activeCallWavWriter ?: return
            val now = System.currentTimeMillis()
            lastRecRxTimeMs = now
            // If mic TX is muted or yielded to translator, write RX directly so we still capture the caller.
            if (micYieldedForTranslator.get() || _session.value?.isMuted == true || now - lastRecTxTimeMs > 180L) {
                writer.writePcmBytes(rxBytes, length)
                pendingRecRxLen = 0
                return
            }
            val buf = pendingRecRxBytes ?: ByteArray(FRAME_BYTES * 4).also { pendingRecRxBytes = it }
            val copyLen = length.coerceAtMost(buf.size)
            System.arraycopy(rxBytes, 0, buf, 0, copyLen)
            pendingRecRxLen = copyLen
        }
    }

    private fun recordLocalCallTxFrame(txBytes: ByteArray, length: Int) {
        synchronized(callRecLock) {
            val writer = activeCallWavWriter ?: return
            lastRecTxTimeMs = System.currentTimeMillis()
            val rxBuf = pendingRecRxBytes
            val rxLen = pendingRecRxLen
            if (rxBuf != null && rxLen > 0) {
                val mixLen = length.coerceAtMost(rxLen) and 0x7FFFFFFE
                val mixed = ByteArray(mixLen)
                var i = 0
                while (i + 1 < mixLen) {
                    val txSample = ((txBytes[i + 1].toInt() shl 8) or (txBytes[i].toInt() and 0xFF)).toShort().toInt()
                    val rxSample = ((rxBuf[i + 1].toInt() shl 8) or (rxBuf[i].toInt() and 0xFF)).toShort().toInt()
                    val sum = (txSample + rxSample).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    mixed[i] = (sum and 0xFF).toByte()
                    mixed[i + 1] = ((sum shr 8) and 0xFF).toByte()
                    i += 2
                }
                writer.writePcmBytes(mixed, mixLen)
                pendingRecRxLen = 0
            } else {
                writer.writePcmBytes(txBytes, length)
            }
        }
    }

    private fun finishActiveLocalRecording(): java.io.File? {
        val writer = synchronized(callRecLock) {
            val w = activeCallWavWriter
            activeCallWavWriter = null
            pendingRecRxBytes = null
            pendingRecRxLen = 0
            w
        } ?: return null
        return writer.finish(discardIfEmpty = true)
    }

    fun endLocalCall(reason: String? = null) {
        val cur = _session.value
        val out = activeOutputStream
        val sockTcp = activeTcpSocket
        val sockBt = activeBtSocket
        val pendingBt = pendingConnectBtSocket.getAndSet(null)

        activeSocketCallId.set(null)
        micYieldedForTranslator.set(false)
        latestOutgoingVideoFrame.set(null)
        activeDialJob?.cancel()
        activeDialJob = null
        activeRingTimeoutJob?.cancel()
        activeRingTimeoutJob = null
        activeRingKeepAliveJob?.cancel()
        activeRingKeepAliveJob = null
        activeTimerJob?.cancel()
        activeTimerJob = null
        activeReadThread?.interrupt()
        activeReadThread = null
        activeAudioThread?.interrupt()
        activeAudioThread = null
        activeVideoTxThread?.interrupt()
        synchronized(videoTxLock) {
            videoTxLock.notifyAll()
        }
        activeVideoTxThread = null

        val savedLocalRec = finishActiveLocalRecording()
        updateSession(null)
        if (savedLocalRec != null) {
            onLocalStatusMessage?.invoke("Saved recording: ${savedLocalRec.name}")
        }
        onRemoteVideoFrame?.invoke(ByteArray(0))
        activeOutputStream = null
        activeInputStream = null
        activeTcpSocket = null
        activeBtSocket = null
        releaseCallWakeLock()

        if (!workerPool.isShutdown) {
            scope.launch {
                runCatching { pendingBt?.close() }
                if (out != null) {
                    sendPacket(out, PACKET_HANGUP)
                }
                runCatching { sockTcp?.close() }
                runCatching { sockBt?.close() }
            }
        } else {
            runCatching { pendingBt?.close() }
            runCatching { sockTcp?.close() }
            runCatching { sockBt?.close() }
        }

        runCatching {
            audioManager?.let { am ->
                am.isSpeakerphoneOn = false
                am.mode = AudioManager.MODE_NORMAL
            }
        }

        if (!reason.isNullOrBlank()) {
            onLocalStatusMessage?.invoke(reason)
        } else if (cur != null && cur.phase == LocalCallPhase.CONNECTED) {
            val mins = cur.durationSeconds / 60
            val secs = cur.durationSeconds % 60
            onLocalStatusMessage?.invoke("Local call ended · %02d:%02d".format(mins, secs))
        }
        enforceMemoryBudget(aggressive = false)
    }

    fun currentManagedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    }

    fun currentTotalTrackedMemoryBytes(): Long {
        return currentManagedHeapBytes() + Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)
    }

    internal fun cachedWifiPeerCount(): Int = discoveredWifiPeers.size

    fun enforceMemoryBudget(aggressive: Boolean = false): Long {
        if (aggressive || _session.value == null) {
            if (discoveredWifiPeers.size > MAX_CACHED_PEERS) {
                trimPeerCache(MAX_CACHED_PEERS)
            } else if (aggressive) {
                discoveredWifiPeers.clear()
            }
        }
        val used = currentTotalTrackedMemoryBytes()
        if (aggressive || used > SOFT_GC_THRESHOLD_BYTES) {
            if (_session.value == null) {
                discoveredWifiPeers.clear()
                updateSetupPrompt(null)
            }
            System.gc()
        }
        return currentManagedHeapBytes()
    }

    private fun trimPeerCache(maxEntries: Int) {
        if (discoveredWifiPeers.size <= maxEntries) return
        val keys = discoveredWifiPeers.keys.toList()
        val excess = keys.size - maxEntries
        for (i in 0 until excess) {
            discoveredWifiPeers.remove(keys[i])
        }
    }

    private fun startRingTimeoutWatchdog(
        callId: String,
        direction: LocalCallDirection,
        includeSocketKeepAlive: Boolean
    ) {
        activeRingTimeoutJob?.cancel()
        activeRingTimeoutJob = scope.launch {
            delay(ringTimeoutMs)
            val cur = _session.value
            if (isActive && cur != null && cur.callId == callId && cur.phase != LocalCallPhase.CONNECTED) {
                endLocalCall(
                    reason = if (direction == LocalCallDirection.INCOMING) "Missed local call" else "No answer"
                )
            }
        }
        activeRingKeepAliveJob?.cancel()
        if (includeSocketKeepAlive) {
            activeRingKeepAliveJob = scope.launch {
                while (isActive) {
                    delay(RING_KEEPALIVE_INTERVAL_MS)
                    val cur = _session.value ?: break
                    if (cur.callId != callId || cur.phase == LocalCallPhase.CONNECTED) break
                    val out = activeOutputStream ?: break
                    sendPacket(out, PACKET_KEEPALIVE)
                }
            }
        }
    }

    private fun transitionToConnected(callId: String) {
        val cur = _session.value ?: return
        if (cur.callId != callId || cur.phase == LocalCallPhase.CONNECTED) return
        activeRingTimeoutJob?.cancel()
        activeRingTimeoutJob = null
        activeRingKeepAliveJob?.cancel()
        activeRingKeepAliveJob = null
        runCatching { activeTcpSocket?.soTimeout = 0 }
        acquireCallWakeLock()
        updateSession(
            cur.copy(
                phase = LocalCallPhase.CONNECTED,
                statusDetail = if (cur.transport == LocalCallTransport.WIFI_LAN) {
                    "Connected · Wi-Fi Local"
                } else {
                    "Connected · Bluetooth Local"
                }
            )
        )

        runCatching {
            audioManager?.let { am ->
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.isSpeakerphoneOn = cur.isSpeakerOn
            }
        }

        startCallDurationTimer(callId)
        if (!micYieldedForTranslator.get()) {
            startMicCaptureLoop(callId)
        }
        if (cur.isLocalVideoEnabled) {
            startVideoSendLoop(callId)
        }
    }

    private fun startVideoSendLoop(callId: String) {
        activeVideoTxThread?.interrupt()
        activeVideoTxThread = startCompactDaemonThread("SuferLocal-VidTx", priority = Thread.NORM_PRIORITY) {
            try {
                while (!Thread.currentThread().isInterrupted && activeSocketCallId.get() == callId) {
                    val cur = _session.value ?: break
                    if (cur.callId != callId || cur.phase != LocalCallPhase.CONNECTED || !cur.isLocalVideoEnabled) {
                        break
                    }
                    var frame = latestOutgoingVideoFrame.getAndSet(null)
                    if (frame == null) {
                        synchronized(videoTxLock) {
                            frame = latestOutgoingVideoFrame.getAndSet(null)
                            if (frame == null && !Thread.currentThread().isInterrupted && activeSocketCallId.get() == callId) {
                                videoTxLock.wait(200L)
                                frame = latestOutgoingVideoFrame.getAndSet(null)
                            }
                        }
                    }
                    val nonNullFrame = frame
                    if (nonNullFrame != null && nonNullFrame.isNotEmpty()) {
                        val out = activeOutputStream ?: break
                        sendVideoFrame(out, nonNullFrame)
                        if (cur.transport != LocalCallTransport.WIFI_LAN) {
                            Thread.sleep(85L)
                        }
                    }
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                Log.d(TAG, "Local call video TX stopped: ${e.message}")
            }
        }
    }

    private fun startCallDurationTimer(callId: String) {
        activeTimerJob?.cancel()
        activeTimerJob = scope.launch {
            while (isActive && _session.value?.callId == callId) {
                delay(1000L)
                val cur = _session.value ?: break
                if (cur.callId == callId && cur.phase == LocalCallPhase.CONNECTED) {
                    updateSession(
                        cur.copy(
                            durationSeconds = cur.durationSeconds + 1,
                            recordingSeconds = if (cur.isRecording) cur.recordingSeconds + 1 else cur.recordingSeconds
                        )
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCaptureLoop(callId: String) {
        activeAudioThread?.interrupt()
        if (!env.hasRecordAudioPermission() || micYieldedForTranslator.get()) return

        activeAudioThread = startCompactDaemonThread("SuferLocal-Mic", priority = Thread.NORM_PRIORITY + 1) {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_BYTES * 2)

            var recorder: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null

            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    return@startCompactDaemonThread
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                // Let our 24-band Offline Neural AI + MMSE-LSA DSP handle noise suppression cleanly;
                // only fall back to hardware NoiseSuppressor if AI DSP is toggled off.
                if (!aiNoiseEnabled && NoiseSuppressor.isAvailable()) {
                    ns = runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }

                val dsp = PureVoiceDspProcessor(sampleRate = SAMPLE_RATE, fftSize = 512, hopSize = 256).apply {
                    reset()
                }
                val hopSamples = dsp.hopSize
                val hopBytes = hopSamples * 2
                val readShorts = ShortArray(hopSamples)
                val cleanShorts = ShortArray(hopSamples)
                val pcmOutBytes = ByteArray(hopBytes)
                val silentBuffer = ByteArray(hopBytes)

                recorder.startRecording()

                while (!Thread.currentThread().isInterrupted &&
                    !micYieldedForTranslator.get() &&
                    _session.value?.callId == callId
                ) {
                    val read = recorder.read(readShorts, 0, hopSamples)
                    if (read > 0) {
                        val out = activeOutputStream ?: break
                        val curMuted = _session.value?.isMuted == true
                        if (curMuted) {
                            sendAudioFrame(out, silentBuffer, read * 2)
                        } else {
                            val sourceShorts = if (aiNoiseEnabled) {
                                dsp.processFrame(
                                    inputPcm = readShorts,
                                    sampleCount = read,
                                    outputPcm = cleanShorts,
                                    enableNoiseReduction = true,
                                    level = aiNoiseLevel,
                                    voicePreset = aiVoicePreset
                                )
                                cleanShorts
                            } else {
                                readShorts
                            }
                            for (i in 0 until read) {
                                val s = sourceShorts[i].toInt()
                                pcmOutBytes[i * 2] = (s and 0xFF).toByte()
                                pcmOutBytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                            }
                            recordLocalCallTxFrame(pcmOutBytes, read * 2)
                            sendAudioFrame(out, pcmOutBytes, read * 2)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Local call mic capture stopped: ${e.message}")
            } finally {
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching {
                    recorder?.stop()
                    recorder?.release()
                }
                activeAudioThread = null
            }
        }
    }

    private fun createVoiceAudioTrack(): AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 2)

        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { play() }
    }.getOrNull()

    private fun acquireWifiLocks() {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        if (multicastLock == null) {
            multicastLock = runCatching {
                wm.createMulticastLock("SuferLocalCallMdns").apply {
                    setReferenceCounted(false)
                }
            }.getOrNull()
        }
        runCatching {
            if (multicastLock?.isHeld == false) multicastLock?.acquire()
        }

        if (wifiLock == null) {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = runCatching {
                wm.createWifiLock(mode, "SuferLocalCallWifi").apply {
                    setReferenceCounted(false)
                }
            }.getOrNull()
        }
        runCatching {
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
    }

    private fun releaseWifiLocks() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    private fun acquireBriefCpuWakeLock(durationMs: Long = 10_000L) {
        val pm = powerManager ?: return
        val lock = briefWakeLock ?: runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SuferLocal:IncomingWake").apply {
                setReferenceCounted(false)
            }
        }.getOrNull().also { briefWakeLock = it } ?: return
        runCatching { lock.acquire(durationMs) }
    }

    private fun acquireCallWakeLock() {
        val pm = powerManager ?: return
        val lock = callWakeLock ?: runCatching {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SuferLocal:ActiveCallWake").apply {
                setReferenceCounted(false)
            }
        }.getOrNull().also { callWakeLock = it } ?: return
        runCatching {
            if (!lock.isHeld) lock.acquire(4L * 60L * 60L * 1000L)
        }
    }

    private fun releaseCallWakeLock() {
        runCatching {
            if (callWakeLock?.isHeld == true) callWakeLock?.release()
        }
        runCatching {
            if (briefWakeLock?.isHeld == true) briefWakeLock?.release()
        }
    }

    private fun scheduleWifiServerRetry() {
        if (!passiveStarted.get() || released.get()) return
        val delayMs = wifiRetryBackoffMs
        wifiRetryBackoffMs = (wifiRetryBackoffMs * 2L).coerceAtMost(12_000L)
        retryHandler.removeCallbacks(wifiRetryRunnable)
        retryHandler.postDelayed(wifiRetryRunnable, delayMs)
    }

    private fun scheduleUdpResponderRetry() {
        if (!passiveStarted.get() || released.get()) return
        val delayMs = udpRetryBackoffMs
        udpRetryBackoffMs = (udpRetryBackoffMs * 2L).coerceAtMost(12_000L)
        retryHandler.removeCallbacks(udpRetryRunnable)
        retryHandler.postDelayed(udpRetryRunnable, delayMs)
    }

    private fun scheduleBluetoothRetry() {
        if (!passiveStarted.get() || released.get()) return
        val delayMs = btRetryBackoffMs
        btRetryBackoffMs = (btRetryBackoffMs * 2L).coerceAtMost(12_000L)
        retryHandler.removeCallbacks(btRetryRunnable)
        retryHandler.postDelayed(btRetryRunnable, delayMs)
    }

    private fun startWifiLanServer() {
        try {
            if (env.isWifiConnected()) {
                acquireWifiLocks()
            }

            val server = runCatching { ServerSocket(WIFI_FIXED_TCP_PORT) }.getOrElse { ServerSocket(0) }
            wifiTcpServer = server
            wifiRetryBackoffMs = 1_500L
            val listenPort = server.localPort
            if (env.isWifiConnected()) {
                registerNsdService(listenPort)
            }
            startUdpResponder(listenPort)

            while (passiveStarted.get() && !released.get() && !server.isClosed && !Thread.currentThread().isInterrupted) {
                val client = server.accept()
                acquireBriefCpuWakeLock(15_000L)
                val isBusy = activeSocketCallId.get() != null ||
                    (_session.value != null && _session.value?.phase != LocalCallPhase.DISCOVERING)
                if (isBusy) {
                    runCatching {
                        val out = DataOutputStream(client.getOutputStream())
                        sendPacket(out, PACKET_REJECT)
                        client.close()
                    }
                    continue
                }
                client.tcpNoDelay = true
                runCatching { client.sendBufferSize = 256 * 1024 }
                runCatching { client.receiveBufferSize = 256 * 1024 }
                runCatching { client.trafficClass = 0x10 }
                val incomingCallId = UUID.randomUUID().toString().take(8)
                attachConnectedSocket(
                    callId = incomingCallId,
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = client,
                    btSocket = null,
                    peerName = "Local Wi-Fi Caller",
                    phoneNumber = client.inetAddress?.hostAddress.orEmpty(),
                    outgoing = false
                )
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Wi-Fi LAN listener interrupted/failed, scheduling restart: ${e.message}")
        } finally {
            runCatching { wifiTcpServer?.close() }
            wifiTcpServer = null
            wifiListenerActive.set(false)
            if (passiveStarted.get() && !released.get() && !Thread.currentThread().isInterrupted) {
                scheduleWifiServerRetry()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothAcceptLoop(secure: Boolean) {
        try {
            while (passiveStarted.get() && btListenerActive.get() && !released.get() && !Thread.currentThread().isInterrupted) {
                try {
                    if (!env.isBluetoothEnabled() || !env.hasBluetoothConnectPermission()) {
                        Thread.sleep(2500L)
                        continue
                    }
                    val adapter: BluetoothAdapter =
                        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                            ?: run {
                                Thread.sleep(2500L)
                                continue
                            }
                    val server = runCatching {
                        if (secure) {
                            adapter.listenUsingRfcommWithServiceRecord("SuferLocalCall", LOCAL_CALL_UUID)
                        } else {
                            adapter.listenUsingInsecureRfcommWithServiceRecord("SuferLocalCallOpen", LOCAL_CALL_INSECURE_UUID)
                        }
                    }.getOrNull()

                    if (server == null) {
                        Thread.sleep(2500L)
                        continue
                    }
                    btRetryBackoffMs = 2_000L
                    if (secure) btSecureServerSocket = server else btInsecureServerSocket = server
                    val accepted = server.accept()
                    acquireBriefCpuWakeLock(15_000L)
                    runCatching { server.close() }
                    if (secure) btSecureServerSocket = null else btInsecureServerSocket = null

                    if (accepted != null) {
                        val isBusy = activeSocketCallId.get() != null ||
                            (_session.value != null && _session.value?.phase != LocalCallPhase.DISCOVERING)
                        if (isBusy) {
                            runCatching {
                                val out = DataOutputStream(accepted.outputStream)
                                sendPacket(out, PACKET_REJECT)
                                accepted.close()
                            }
                        } else {
                            val incomingCallId = UUID.randomUUID().toString().take(8)
                            val btLabel = accepted.remoteDevice?.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Peer"
                            attachConnectedSocket(
                                callId = incomingCallId,
                                transport = LocalCallTransport.BLUETOOTH,
                                tcpSocket = null,
                                btSocket = accepted,
                                peerName = btLabel,
                                phoneNumber = accepted.remoteDevice?.address.orEmpty(),
                                outgoing = false
                            )
                        }
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {
                    runCatching { Thread.sleep(2000L) }
                }
            }
        } finally {
            if (passiveStarted.get() && !released.get() && env.isBluetoothEnabled() && env.hasBluetoothConnectPermission() && !Thread.currentThread().isInterrupted) {
                scheduleBluetoothRetry()
            }
        }
    }

    private fun registerNsdService(port: Int) {
        runCatching {
            val mgr = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = mgr
            nsdRegListener?.let { prev ->
                runCatching { mgr.unregisterService(prev) }
            }
            val info = NsdServiceInfo().apply {
                serviceName = nsdServiceName
                serviceType = NSD_SERVICE_TYPE
                setPort(port)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    runCatching { setAttribute("name", env.localDeviceLabel()) }
                    runCatching { setAttribute("pid", selfPeerId) }
                    if (selfPhoneHashWire.isNotEmpty()) {
                        runCatching { setAttribute("ph", selfPhoneHashWire) }
                    }
                }
            }
            val reg = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
            nsdRegListener = reg
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg)
        }
    }

    private fun startUdpResponder(tcpPort: Int) {
        if (released.get()) return
        udpResponderThread?.interrupt()
        runCatching { wifiUdpSocket?.close() }
        wifiUdpSocket = null
        udpResponderThread = startCompactDaemonThread("SuferLocal-Udp") {
            var exitedCleanly = false
            try {
                val udp = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(UDP_DISCOVERY_PORT))
                }
                wifiUdpSocket = udp
                udpRetryBackoffMs = 1_500L
                val buf = ByteArray(512)
                while (passiveStarted.get() && !released.get() && !udp.isClosed && !Thread.currentThread().isInterrupted) {
                    val packet = DatagramPacket(buf, buf.size)
                    udp.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val senderHost = packet.address?.hostAddress
                    val isPingFromPeer = handleDiscoveryMessage(msg, senderHost)
                    if (isPingFromPeer && packet.address != null) {
                        acquireBriefCpuWakeLock(4_000L)
                        val reply = "SUFER_PONG|$selfPeerId|${env.localDeviceLabel()}|$tcpPort|$selfPhoneHashWire"
                            .toByteArray(Charsets.UTF_8)
                        runCatching {
                            udp.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                        }
                        if (packet.port != UDP_DISCOVERY_PORT) {
                            runCatching {
                                udp.send(DatagramPacket(reply, reply.size, packet.address, UDP_DISCOVERY_PORT))
                            }
                        }
                    }
                }
                exitedCleanly = true
            } catch (e: Throwable) {
                Log.d(TAG, "UDP discovery responder inactive, scheduling retry: ${e.message}")
            } finally {
                runCatching { wifiUdpSocket?.close() }
                wifiUdpSocket = null
                if (!exitedCleanly || (passiveStarted.get() && !released.get() && !Thread.currentThread().isInterrupted)) {
                    scheduleUdpResponderRetry()
                }
            }
        }
    }

    internal fun rememberKnownWifiPeer(
        peerId: String,
        host: String,
        port: Int,
        displayName: String,
        phoneHash: String = ""
    ) {
        if (peerId.isBlank() || host.isBlank() || port <= 0) return
        val safeHash = phoneHash.replace("|", "")
        runCatching {
            val prefs = knownPeersPrefs
            val editor = prefs.edit()
            val all = prefs.all
            if (!all.containsKey(peerId) && all.size >= MAX_PERSISTED_PEERS) {
                val oldestKey = all.keys.firstOrNull { it != peerId }
                if (oldestKey != null) editor.remove(oldestKey)
            }
            editor.putString(peerId, "$host|$port|${displayName.replace("|", " ")}|$safeHash")
            editor.apply()
        }
    }

    internal fun loadKnownWifiPeers(): List<LocalPeerDevice> {
        return runCatching {
            knownPeersPrefs.all.entries.mapNotNull { (peerId, raw) ->
                val str = raw as? String ?: return@mapNotNull null
                val parts = str.split("|")
                val host = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val port = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: WIFI_FIXED_TCP_PORT
                val name = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "Wi-Fi Peer"
                val field3 = parts.getOrNull(3).orEmpty()
                val phoneHash = if (field3.startsWith("SF-", ignoreCase = true)) {
                    parts.getOrNull(4).orEmpty()
                } else {
                    field3
                }
                LocalPeerDevice(
                    peerId = peerId,
                    displayName = name,
                    transport = LocalCallTransport.WIFI_LAN,
                    hostAddress = host,
                    port = port,
                    phoneHash = phoneHash
                )
            }
        }.getOrDefault(emptyList())
    }

    internal fun handleDiscoveryMessage(msg: String, senderHost: String?): Boolean {
        val parts = msg.split("|")
        val type = parts.firstOrNull().orEmpty()
        if (type != "SUFER_PING" && type != "SUFER_PONG") return false
        val senderId = parts.getOrNull(1).orEmpty()
        if (senderId.isBlank() || senderId == selfPeerId) return false
        val senderName = parts.getOrNull(2).orEmpty().ifBlank { "Nearby Phone" }
        val senderPort = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val field4 = parts.getOrNull(4).orEmpty()
        val senderPhoneHash = if (field4.startsWith("SF-", ignoreCase = true)) {
            parts.getOrNull(5).orEmpty()
        } else {
            field4
        }
        val senderTokens = senderPhoneHash.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (selfPhoneHashes.isNotEmpty() && senderTokens.any { it in selfPhoneHashes }) return false
        if (!senderHost.isNullOrBlank() && senderPort > 0) {
            val mapKey = senderPhoneHash.ifEmpty { senderId }
            if (!discoveredWifiPeers.containsKey(mapKey) && discoveredWifiPeers.size >= MAX_CACHED_PEERS) {
                trimPeerCache(MAX_CACHED_PEERS - 1)
            }
            discoveredWifiPeers[mapKey] = LocalPeerDevice(
                peerId = mapKey,
                displayName = senderName,
                transport = LocalCallTransport.WIFI_LAN,
                hostAddress = senderHost,
                port = senderPort,
                phoneHash = senderPhoneHash
            )
            if (senderPhoneHash.isNotEmpty()) {
                rememberKnownWifiPeer(mapKey, senderHost, senderPort, senderName, senderPhoneHash)
                LocalPeerIdentity.rememberRegisteredDeviceForPhoneHash(
                    context = context,
                    phoneHash = senderPhoneHash,
                    deviceName = senderName,
                    transport = LocalCallTransport.WIFI_LAN,
                    addressOrHost = senderHost
                )
            }
            publishRegisteredPeers()
        }
        return type == "SUFER_PING"
    }

    private suspend fun discoverWifiPeersOnLan(localIps: Set<String>) = withContext(localDispatcher) {
        // Trigger NSD browse alongside UDP LAN broadcast + unicast wake pings for locked phones
        startNsdDiscoveryOnce(localIps)
        val listenPort = wifiTcpServer?.localPort ?: WIFI_FIXED_TCP_PORT
        val payload = "SUFER_PING|$selfPeerId|${env.localDeviceLabel()}|$listenPort|$selfPhoneHashWire"
            .toByteArray(Charsets.UTF_8)
        runCatching {
            val targets = buildList {
                add(InetAddress.getByName("255.255.255.255"))
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().forEach { ni ->
                    if (ni.isUp && !ni.isLoopback && !ni.name.contains("p2p", ignoreCase = true)) {
                        ni.interfaceAddresses.forEach { ia ->
                            ia.broadcast?.let { add(it) }
                        }
                    }
                }
                loadKnownWifiPeers().forEach { peer ->
                    val host = peer.hostAddress
                    if (!host.isNullOrBlank() && host !in localIps) {
                        runCatching { InetAddress.getByName(host) }.getOrNull()?.let { add(it) }
                    }
                }
            }.distinct()

            DatagramSocket().use { probeSocket ->
                probeSocket.broadcast = true
                probeSocket.soTimeout = 350
                repeat(2) {
                    targets.forEach { addr ->
                        runCatching {
                            probeSocket.send(DatagramPacket(payload, payload.size, addr, UDP_DISCOVERY_PORT))
                        }
                    }
                    delay(80L)
                }

                // Directly collect SUFER_PONG replies sent back to probeSocket's ephemeral port!
                val replyBuf = ByteArray(512)
                val collectEnd = System.currentTimeMillis() + 900L
                while (System.currentTimeMillis() < collectEnd && isActive) {
                    val replyPacket = DatagramPacket(replyBuf, replyBuf.size)
                    val gotPacket = runCatching {
                        probeSocket.receive(replyPacket)
                        true
                    }.getOrDefault(false)
                    if (!gotPacket) continue
                    val host = replyPacket.address?.hostAddress
                    if (host.isNullOrBlank() || host in localIps) continue
                    val replyMsg = String(replyPacket.data, 0, replyPacket.length, Charsets.UTF_8)
                    handleDiscoveryMessage(replyMsg, host)
                }
            }
        }
    }

    private fun startNsdDiscoveryOnce(localIps: Set<String>) {
        val mgr = nsdManager ?: (context.getSystemService(Context.NSD_SERVICE) as? NsdManager)?.also { nsdManager = it }
            ?: return
        if (nsdDiscoveryListener != null) return

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_sufercall._tcp", ignoreCase = true) &&
                    service.serviceName != nsdServiceName
                ) {
                    @Suppress("DEPRECATION")
                    mgr.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val host = serviceInfo.host?.hostAddress ?: return
                            if (host in localIps) return
                            val port = serviceInfo.port
                            if (port > 0) {
                                val attrName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                    serviceInfo.attributes["name"]?.let { String(it, Charsets.UTF_8) }
                                } else null
                                val attrPh = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                    serviceInfo.attributes["ph"]?.let { String(it, Charsets.UTF_8) }
                                } else null
                                val cleanPh = attrPh.orEmpty()
                                val cleanTokens = cleanPh.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                if (selfPhoneHashes.isNotEmpty() && cleanTokens.any { it in selfPhoneHashes }) return
                                val displayName = attrName?.takeIf { it.isNotBlank() }
                                    ?: serviceInfo.serviceName.removePrefix("SuferLocal-").ifBlank { "Wi-Fi Peer" }
                                val mapKey = cleanPh.ifEmpty { serviceInfo.serviceName }
                                discoveredWifiPeers[mapKey] = LocalPeerDevice(
                                    peerId = mapKey,
                                    displayName = displayName,
                                    transport = LocalCallTransport.WIFI_LAN,
                                    hostAddress = host,
                                    port = port,
                                    phoneHash = cleanPh
                                )
                                if (cleanPh.isNotEmpty()) {
                                    rememberKnownWifiPeer(mapKey, host, port, displayName, cleanPh)
                                    LocalPeerIdentity.rememberRegisteredDeviceForPhoneHash(
                                        context = context,
                                        phoneHash = cleanPh,
                                        deviceName = displayName,
                                        transport = LocalCallTransport.WIFI_LAN,
                                        addressOrHost = host
                                    )
                                }
                                publishRegisteredPeers()
                            }
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                discoveredWifiPeers.remove(service.serviceName)
                publishRegisteredPeers()
            }
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { mgr.stopServiceDiscovery(this) }
                nsdDiscoveryListener = null
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                nsdDiscoveryListener = null
            }
        }
        nsdDiscoveryListener = listener
        runCatching { mgr.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    @Synchronized
    private fun sendPacket(out: DataOutputStream, type: Byte, s1: String? = null, s2: String? = null) {
        runCatching {
            out.writeByte(type.toInt())
            if (s1 != null) out.writeUTF(s1)
            if (s2 != null) out.writeUTF(s2)
            out.flush()
        }
    }

    @Synchronized
    private fun sendInviteV2Packet(
        out: DataOutputStream,
        callerName: String,
        callerPhone: String,
        senderPhoneHash: String,
        protocolTag: String,
        targetPhoneHash: String
    ) {
        runCatching {
            out.writeByte(PACKET_INVITE_V2.toInt())
            out.writeUTF(callerName.take(80))
            out.writeUTF(callerPhone.take(40))
            out.writeUTF(senderPhoneHash.take(32))
            out.writeUTF(protocolTag.take(20))
            out.writeUTF(targetPhoneHash.take(32))
            out.flush()
        }
    }

    @Synchronized
    private fun sendAudioFrame(out: DataOutputStream, bytes: ByteArray, length: Int) {
        runCatching {
            out.writeByte(PACKET_AUDIO_PCM.toInt())
            out.writeInt(length)
            out.write(bytes, 0, length)
            out.flush()
        }
    }

    @Synchronized
    private fun sendVideoStatePacket(out: DataOutputStream, isVideoCall: Boolean, isCameraOn: Boolean) {
        runCatching {
            out.writeByte(PACKET_VIDEO_STATE.toInt())
            out.writeBoolean(isVideoCall)
            out.writeBoolean(isCameraOn)
            out.flush()
        }
    }

    @Synchronized
    private fun sendVideoFrame(out: DataOutputStream, jpegBytes: ByteArray) {
        runCatching {
            out.writeByte(PACKET_VIDEO_FRAME.toInt())
            out.writeInt(jpegBytes.size)
            out.write(jpegBytes)
            out.flush()
        }
    }

    @Synchronized
    private fun sendTranslationPacket(out: DataOutputStream, packet: RemoteTranslationPacket) {
        runCatching {
            out.writeByte(PACKET_TRANSLATION.toInt())
            out.writeUTF(packet.senderId.take(32))
            out.writeUTF(packet.sourceLang.take(40))
            out.writeUTF(packet.targetLang.take(40))
            out.writeUTF(packet.originalText.take(2000))
            out.writeUTF(packet.translatedText.take(2000))
            out.writeBoolean(packet.isPartial)
            out.writeLong(packet.timestampMs)
            out.flush()
        }
    }

    fun release() {
        released.set(true)
        passiveStarted.set(false)
        retryHandler.removeCallbacksAndMessages(null)
        endLocalCall()
        stopBluetoothAcceptors()
        wifiListenerActive.set(false)
        wifiServerThread?.interrupt()
        udpResponderThread?.interrupt()
        wifiServerThread = null
        udpResponderThread = null
        nsdDiscoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        nsdDiscoveryListener = null
        nsdRegListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        nsdRegListener = null
        releaseWifiLocks()
        releaseCallWakeLock()
        runCatching { wifiUdpSocket?.close() }
        runCatching { wifiTcpServer?.close() }
        wifiUdpSocket = null
        wifiTcpServer = null
        discoveredWifiPeers.clear()
        runCatching { workerPool.shutdownNow() }
    }

    companion object {
        const val TARGET_MIN_RAM_BYTES: Long = 20L * 1024L * 1024L
        const val MAX_SERVICE_RAM_BYTES: Long = 40L * 1024L * 1024L
        private const val SOFT_GC_THRESHOLD_BYTES: Long = 24L * 1024L * 1024L
        private const val STREAM_BUFFER_BYTES: Int = 32 * 1024
        internal const val MAX_CACHED_PEERS: Int = 16
        internal const val MAX_PERSISTED_PEERS: Int = 12
        internal const val MAX_VIDEO_FRAME_BYTES: Int = 520_000

        private const val NSD_SERVICE_TYPE = "_sufercall._tcp."
        internal const val UDP_DISCOVERY_PORT = 45721
        internal const val WIFI_FIXED_TCP_PORT = 45722
        internal const val DEFAULT_RING_TIMEOUT_MS = 40_000L
        private const val RING_KEEPALIVE_INTERVAL_MS = 3_500L
        private const val RING_SOCKET_READ_TIMEOUT_MS = 14_000
        private const val SAMPLE_RATE = 16000
        private const val FRAME_BYTES = 640 // 20ms @ 16kHz 16-bit mono
        val LOCAL_CALL_UUID: UUID = UUID.fromString("8A4D2C10-9F4E-4B3A-A12C-7E5C8D9F0123")
        val LOCAL_CALL_INSECURE_UUID: UUID = UUID.fromString("8A4D2C10-9F4E-4B3A-A12C-7E5C8D9F0124")

        private const val PACKET_INVITE: Byte = 1
        private const val PACKET_RINGING: Byte = 2
        private const val PACKET_ACCEPT: Byte = 3
        private const val PACKET_REJECT: Byte = 4
        private const val PACKET_HANGUP: Byte = 5
        private const val PACKET_AUDIO_PCM: Byte = 6
        private const val PACKET_KEEPALIVE: Byte = 7
        private const val PACKET_VIDEO_STATE: Byte = 8
        private const val PACKET_VIDEO_FRAME: Byte = 9
        private const val PACKET_TRANSLATION: Byte = 10
        private const val PACKET_INVITE_V2: Byte = 11
        private const val PACKET_REJECT_ID_MISMATCH: Byte = 12
    }
}
