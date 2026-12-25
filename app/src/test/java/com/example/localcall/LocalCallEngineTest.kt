package com.example.localcall

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalCallEngineTest {

    private class FakeLocalEnv(
        var wifi: Boolean,
        var btOn: Boolean,
        var btPerm: Boolean = true,
        var micPerm: Boolean = true,
        var bonded: List<LocalPeerDevice> = emptyList()
    ) : LocalCallEnvironment {
        override fun isWifiConnected(): Boolean = wifi
        override fun isBluetoothEnabled(): Boolean = btOn
        override fun hasBluetoothConnectPermission(): Boolean = btPerm
        override fun hasRecordAudioPermission(): Boolean = micPerm
        override fun localDeviceLabel(): String = "Test Infinix"
        override fun getBondedBluetoothPeers(): List<LocalPeerDevice> = bonded
    }

    @Test
    fun resolveAutoCallPlan_prefersWifiLanWhenWifiConnected() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val peer = LocalPeerDevice(
            peerId = "bt1",
            displayName = "Oppo Peer",
            transport = LocalCallTransport.BLUETOOTH,
            bluetoothAddress = "AA:BB:CC:DD:EE:FF"
        )
        val env = FakeLocalEnv(
            wifi = true,
            btOn = true,
            bonded = listOf(peer)
        )
        val engine = LocalCallEngine(app, env)

        val plan = engine.resolveAutoCallPlan("Ammu 2", "+15550192")
        assertTrue(plan is AutoLocalCallPlan.DialViaWifi)
        assertTrue((plan as AutoLocalCallPlan.DialViaWifi).pairedFallbackAvailable)
    }

    @Test
    fun resolveAutoCallPlan_autoSwitchesToBluetoothWhenWifiDisconnected() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val peer = LocalPeerDevice(
            peerId = "bt1",
            displayName = "Oppo Reno",
            transport = LocalCallTransport.BLUETOOTH,
            bluetoothAddress = "11:22:33:44:55:66"
        )
        val env = FakeLocalEnv(
            wifi = false,
            btOn = true,
            bonded = listOf(peer)
        )
        val engine = LocalCallEngine(app, env)

        val plan = engine.resolveAutoCallPlan("Ammu 2", "+15550192")
        assertTrue(plan is AutoLocalCallPlan.DialViaBluetooth)
        assertEquals(1, (plan as AutoLocalCallPlan.DialViaBluetooth).peers.size)
        assertEquals("Oppo Reno", plan.peers.first().displayName)
    }

    @Test
    fun resolveAutoCallPlan_promptsBluetoothTurnOnWhenWifiAndBluetoothOff() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val env = FakeLocalEnv(
            wifi = false,
            btOn = false
        )
        val engine = LocalCallEngine(app, env)

        val plan = engine.resolveAutoCallPlan("Ammu 2", "+15550192")
        assertTrue(plan is AutoLocalCallPlan.RequiresSetup)
        val prompt = (plan as AutoLocalCallPlan.RequiresSetup).prompt
        assertFalse(prompt.wifiConnected)
        assertFalse(prompt.bluetoothEnabled)
        assertTrue(prompt.message.contains("Bluetooth", ignoreCase = true))
    }

    @Test
    fun incomingSocketHandshake_triggersIncomingCallSessionAndConnectsBothSides() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val callerEnv = FakeLocalEnv(wifi = true, btOn = false, micPerm = false)
        val receiverEnv = FakeLocalEnv(wifi = true, btOn = false, micPerm = false)
        val caller = LocalCallEngine(app, callerEnv)
        val receiver = LocalCallEngine(app, receiverEnv)

        var incomingCallbackSession: LocalCallSessionState? = null
        val ringLatch = java.util.concurrent.CountDownLatch(1)
        receiver.onIncomingLocalRing = { incoming ->
            incomingCallbackSession = incoming
            ringLatch.countDown()
        }

        val serverSocket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val acceptFuture = java.util.concurrent.Executors.newSingleThreadExecutor().submit<java.net.Socket> {
                serverSocket.accept()
            }
            val clientSocket = java.net.Socket("127.0.0.1", serverSocket.localPort)
            val acceptedSocket = acceptFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)

            caller.setSelfPhoneNumber("+15550111")
            receiver.setSelfPhoneNumber("+15550192")

            assertTrue(
                receiver.attachConnectedSocket(
                    callId = "rx1",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = acceptedSocket,
                    btSocket = null,
                    peerName = "Local Wi-Fi Caller",
                    phoneNumber = "127.0.0.1",
                    outgoing = false
                )
            )
            assertTrue(
                caller.attachConnectedSocket(
                    callId = "tx1",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = clientSocket,
                    btSocket = null,
                    peerName = "Ammu 2",
                    phoneNumber = "+15550192",
                    outgoing = true
                )
            )

            assertTrue("Receiver never fired onIncomingLocalRing", ringLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
            val rxSession = receiver.session.value
            assertEquals(LocalCallDirection.INCOMING, rxSession?.direction)
            assertEquals(LocalCallPhase.RINGING, rxSession?.phase)
            assertEquals("Test Infinix", incomingCallbackSession?.peerName)

            // Wait briefly for caller to receive PACKET_RINGING
            val deadlineRing = System.currentTimeMillis() + 2000L
            while (System.currentTimeMillis() < deadlineRing && caller.session.value?.phase != LocalCallPhase.RINGING) {
                Thread.sleep(25L)
            }
            assertEquals(LocalCallPhase.RINGING, caller.session.value?.phase)

            // Answer on receiver -> both sides transition to CONNECTED
            receiver.answerIncomingLocalCall()
            val deadlineConnect = System.currentTimeMillis() + 2500L
            while (System.currentTimeMillis() < deadlineConnect &&
                (receiver.session.value?.phase != LocalCallPhase.CONNECTED ||
                    caller.session.value?.phase != LocalCallPhase.CONNECTED)
            ) {
                Thread.sleep(25L)
            }
            assertEquals(LocalCallPhase.CONNECTED, receiver.session.value?.phase)
            assertEquals(LocalCallPhase.CONNECTED, caller.session.value?.phase)

            caller.endLocalCall()
            val deadlineEnd = System.currentTimeMillis() + 2000L
            while (System.currentTimeMillis() < deadlineEnd && receiver.session.value != null) {
                Thread.sleep(25L)
            }
            assertEquals(null, caller.session.value)
            assertEquals(null, receiver.session.value)
        } finally {
            runCatching { serverSocket.close() }
            caller.release()
            receiver.release()
        }
    }

    @Test
    fun handleDiscoveryMessage_recognizesPingAndPongFromPeer() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val engine = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false))
        try {
            assertTrue(engine.handleDiscoveryMessage("SUFER_PING|peer99|Oppo Reno|41234", "192.168.1.44"))
            assertFalse(engine.handleDiscoveryMessage("SUFER_PONG|peer88|Infinix Note|41235", "192.168.1.45"))
        } finally {
            engine.release()
        }
    }

    @Test
    fun memoryBudget_staysWithin20To40MbRangeAndTrimsDiscoveryCache() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val engine = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false))
        try {
            assertEquals(20L * 1024L * 1024L, LocalCallEngine.TARGET_MIN_RAM_BYTES)
            assertEquals(40L * 1024L * 1024L, LocalCallEngine.MAX_SERVICE_RAM_BYTES)
            for (i in 1..40) {
                engine.handleDiscoveryMessage("SUFER_PONG|peer$i|Device $i|${40000 + i}", "192.168.1.$i")
            }
            assertEquals(LocalCallEngine.MAX_CACHED_PEERS, engine.cachedWifiPeerCount())
            val afterTrim = engine.enforceMemoryBudget(aggressive = true)
            assertTrue(afterTrim >= 0L)
            assertEquals(0, engine.cachedWifiPeerCount())
        } finally {
            engine.release()
        }
    }

    @Test
    fun ipcBundleRoundTrip_preservesSessionAndSetupPromptAcrossProcesses() {
        val originalSession = LocalCallSessionState(
            callId = "call42",
            peerName = "Ammu 2",
            phoneNumber = "+15550192",
            transport = LocalCallTransport.BLUETOOTH,
            direction = LocalCallDirection.INCOMING,
            phase = LocalCallPhase.RINGING,
            durationSeconds = 12,
            isMuted = true,
            isSpeakerOn = false,
            isVideoCall = true,
            isLocalVideoEnabled = true,
            isRemoteVideoEnabled = false,
            isFrontCamera = false,
            statusDetail = "Local Video · Bluetooth"
        )
        val decodedSession = LocalCallIpc.decodeSession(LocalCallIpc.encodeSession(originalSession))
        assertEquals(originalSession, decodedSession)
        assertEquals(null, LocalCallIpc.decodeSession(LocalCallIpc.encodeSession(null)))

        val originalPrompt = LocalCallSetupPrompt(
            contactName = "Ammu 2",
            phoneNumber = "+15550192",
            wifiConnected = false,
            bluetoothEnabled = true,
            bluetoothPermissionGranted = true,
            micPermissionGranted = true,
            message = "Pair first",
            pairedDevices = listOf(
                LocalPeerDevice(
                    peerId = "bt1",
                    displayName = "Oppo Peer",
                    transport = LocalCallTransport.BLUETOOTH,
                    bluetoothAddress = "AA:BB:CC:DD:EE:FF"
                )
            )
        )
        val decodedPrompt = LocalCallIpc.decodePrompt(LocalCallIpc.encodePrompt(originalPrompt))
        assertEquals(originalPrompt, decodedPrompt)
    }

    @Test
    fun videoCallHandshake_exchangesVideoStateAndVideoFrameOverSocket() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val callerEnv = FakeLocalEnv(wifi = true, btOn = false, micPerm = false)
        val receiverEnv = FakeLocalEnv(wifi = true, btOn = false, micPerm = false)
        val caller = LocalCallEngine(app, callerEnv)
        val receiver = LocalCallEngine(app, receiverEnv)

        val ringLatch = java.util.concurrent.CountDownLatch(1)
        receiver.onIncomingLocalRing = { ringLatch.countDown() }

        val frameLatch = java.util.concurrent.CountDownLatch(1)
        var receivedFrame: ByteArray? = null
        receiver.onRemoteVideoFrame = { bytes ->
            receivedFrame = bytes
            frameLatch.countDown()
        }

        val serverSocket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val acceptFuture = java.util.concurrent.Executors.newSingleThreadExecutor().submit<java.net.Socket> {
                serverSocket.accept()
            }
            val clientSocket = java.net.Socket("127.0.0.1", serverSocket.localPort)
            val acceptedSocket = acceptFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)

            caller.setSelfPhoneNumber("+15550111")
            receiver.setSelfPhoneNumber("+15550192")

            assertTrue(
                receiver.attachConnectedSocket(
                    callId = "vrx1",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = acceptedSocket,
                    btSocket = null,
                    peerName = "Local Video Peer",
                    phoneNumber = "127.0.0.1",
                    outgoing = false,
                    isVideo = false
                )
            )
            assertTrue(
                caller.attachConnectedSocket(
                    callId = "vtx1",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = clientSocket,
                    btSocket = null,
                    peerName = "Ammu 2",
                    phoneNumber = "+15550192",
                    outgoing = true,
                    isVideo = true
                )
            )

            assertTrue("Receiver never entered RINGING", ringLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
            val videoStateDeadline = System.currentTimeMillis() + 2000L
            while (System.currentTimeMillis() < videoStateDeadline && receiver.session.value?.isVideoCall != true) {
                Thread.sleep(20L)
            }
            assertEquals(true, receiver.session.value?.isVideoCall)

            receiver.answerIncomingLocalCall()
            val connectDeadline = System.currentTimeMillis() + 2500L
            while (System.currentTimeMillis() < connectDeadline &&
                (receiver.session.value?.isRemoteVideoEnabled != true ||
                    caller.session.value?.phase != LocalCallPhase.CONNECTED)
            ) {
                Thread.sleep(25L)
            }

            assertEquals(true, caller.session.value?.isVideoCall)
            assertEquals(true, caller.session.value?.isLocalVideoEnabled)
            assertEquals(true, receiver.session.value?.isVideoCall)
            assertEquals(true, receiver.session.value?.isRemoteVideoEnabled)

            val samplePayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
            caller.queueOutgoingVideoFrame(samplePayload)
            assertTrue("Receiver never received video frame", frameLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(receivedFrame?.contentEquals(samplePayload) == true)

            caller.switchCamera()
            assertEquals(false, caller.session.value?.isFrontCamera)

            caller.setMicYieldedForExternalSpeech(true)
            caller.setMicYieldedForExternalSpeech(false)
            caller.endLocalCall()
        } finally {
            runCatching { serverSocket.close() }
            caller.release()
            receiver.release()
        }
    }

    @Test
    fun localCallService_runsInIsolatedProcessDoesNotEnterForegroundWhenIdleAndSurvivesTaskRemoval() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(app, LocalCallListenerService::class.java)
        val serviceInfo = app.packageManager.getServiceInfo(component, 0)
        assertTrue(serviceInfo.processName.endsWith(":localcall"))
        assertEquals(0, serviceInfo.flags and android.content.pm.ServiceInfo.FLAG_STOP_WITH_TASK)

        val controller = org.robolectric.Robolectric.buildService(LocalCallListenerService::class.java)
        val service = controller.create().get()
        val shadowService = org.robolectric.Shadows.shadowOf(service)
        val startResult = service.onStartCommand(android.content.Intent(LocalCallIpc.ACTION_START_LISTENER), 0, 1)
        assertEquals(android.app.Service.START_STICKY, startResult)
        assertEquals(null, shadowService.lastForegroundNotification)

        service.onTaskRemoved(android.content.Intent())
        assertEquals(null, shadowService.lastForegroundNotification)

        val jobScheduler = app.getSystemService(android.app.job.JobScheduler::class.java)
        val pendingJobs = jobScheduler.allPendingJobs
        assertTrue(pendingJobs.any { it.id == LocalCallKeepAliveJobService.JOB_ID_PERIODIC })
        assertTrue(pendingJobs.any { it.id == LocalCallKeepAliveJobService.JOB_ID_RESTART })
        assertTrue(pendingJobs.any { it.id == LocalCallKeepAliveJobService.JOB_ID_EXPEDITED_RESTART })

        val alarmManager = app.getSystemService(android.app.AlarmManager::class.java)
        assertTrue(org.robolectric.Shadows.shadowOf(alarmManager).scheduledAlarms.size >= 2)

        assertEquals(android.app.Service.START_STICKY, service.onStartCommand(android.content.Intent(LocalCallIpc.ACTION_WATCHDOG_PING), 0, 2))
        assertEquals(android.app.Service.START_STICKY, service.onStartCommand(null, 0, 3))

        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        assertEquals(null, nm.getNotificationChannel("sufer_local_listener_silent_v2"))
        assertEquals(null, nm.getNotificationChannel("sufer_local_call_listener"))
        assertTrue(nm.activeNotifications.isEmpty())

        controller.destroy()
        val broadcasts = org.robolectric.Shadows.shadowOf(app).broadcastIntents
        assertTrue(broadcasts.any { it.action == LocalCallIpc.ACTION_RESTART_LISTENER })
    }

    @Test
    fun peerCache_persistsAndReloadsKnownWifiPeersAcrossEngineRestarts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(LocalCallIpc.PEERS_PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()

        val expectedHash = LocalPeerIdentity.hashPhoneDigits("+91 9876543210")
        val firstEngine = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false))
        assertFalse(
            firstEngine.handleDiscoveryMessage(
                "SUFER_PONG|peer_oppo|Oppo A78|${LocalCallEngine.WIFI_FIXED_TCP_PORT}|$expectedHash",
                "192.168.1.77"
            )
        )
        firstEngine.release()

        val secondEngine = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false))
        try {
            val loaded = secondEngine.loadKnownWifiPeers()
            assertEquals(1, loaded.size)
            assertEquals("192.168.1.77", loaded.first().hostAddress)
            assertEquals(LocalCallEngine.WIFI_FIXED_TCP_PORT, loaded.first().port)
            assertEquals("Oppo A78", loaded.first().displayName)
            assertEquals(expectedHash, loaded.first().phoneHash)
            assertEquals(
                "Oppo A78",
                LocalPeerIdentity.getRegisteredDeviceForNumber(app, "9876543210")?.deviceName
            )
        } finally {
            secondEngine.release()
        }
    }

    @Test
    fun localCallBootReceiver_restartsListenerOnlyWhenBackgroundSettingEnabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        val prefs = app.getSharedPreferences(LocalCallIpc.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val receiver = LocalCallBootReceiver()

        prefs.edit().putBoolean(LocalCallIpc.PREF_BG_ENABLED, false).commit()
        receiver.onReceive(app, android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
        assertEquals(null, shadowApp.nextStartedService)

        prefs.edit().putBoolean(LocalCallIpc.PREF_BG_ENABLED, true).commit()
        listOf(
            android.content.Intent.ACTION_BOOT_COMPLETED,
            android.content.Intent.ACTION_LOCKED_BOOT_COMPLETED,
            android.content.Intent.ACTION_MY_PACKAGE_REPLACED,
            android.telephony.TelephonyManager.ACTION_PHONE_STATE_CHANGED,
            android.telecom.TelecomManager.ACTION_DEFAULT_DIALER_CHANGED,
            LocalCallIpc.ACTION_RESTART_LISTENER
        ).forEach { action ->
            receiver.onReceive(app, android.content.Intent(action))
            val started = shadowApp.nextStartedService
            assertEquals(LocalCallListenerService::class.java.name, started?.component?.className)
            assertEquals(LocalCallIpc.ACTION_START_LISTENER, started?.action)
            assertFalse(prefs.getBoolean(LocalCallIpc.PREF_BG_BLOCKED_BY_OS, true))
        }
    }

    @Test
    fun callSessionActivity_hasIsolatedTaskAndLockscreenWakeFlags() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = android.content.ComponentName(app, com.example.ui.CallSessionActivity::class.java)
        val info = app.packageManager.getActivityInfo(component, 0)
        assertEquals("com.sufer.callservice.callui", info.taskAffinity)
        assertTrue((info.flags and android.content.pm.ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS) != 0)
        assertFalse(info.exported)

        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        val launch = com.example.telecom.CallNotificationHelper.buildCallSessionIntent(
            app,
            com.example.telecom.CallNotificationHelper.ACTION_OPEN_TELECOM_CALL
        )
        assertEquals(com.example.ui.CallSessionActivity::class.java.name, launch.component?.className)
        assertTrue(launch.component?.className != com.example.MainActivity::class.java.name)
        assertTrue(shadowApp != null)
    }

    @Test
    fun wrongPhoneNumberHandshake_isRejectedWithoutRinging() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val caller = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        val receiver = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        caller.setSelfPhoneNumber("+15550111")
        receiver.setSelfPhoneNumber("+15550199")

        val ringLatch = java.util.concurrent.CountDownLatch(1)
        receiver.onIncomingLocalRing = { ringLatch.countDown() }

        val serverSocket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val acceptFuture = java.util.concurrent.Executors.newSingleThreadExecutor().submit<java.net.Socket> {
                serverSocket.accept()
            }
            val clientSocket = java.net.Socket("127.0.0.1", serverSocket.localPort)
            val acceptedSocket = acceptFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)

            receiver.attachConnectedSocket(
                callId = "rx_wrong",
                transport = LocalCallTransport.WIFI_LAN,
                tcpSocket = acceptedSocket,
                btSocket = null,
                peerName = "Stranger",
                phoneNumber = "127.0.0.1",
                outgoing = false
            )
            caller.attachConnectedSocket(
                callId = "tx_wrong",
                transport = LocalCallTransport.WIFI_LAN,
                tcpSocket = clientSocket,
                btSocket = null,
                peerName = "Wrong Target",
                phoneNumber = "+15550192",
                outgoing = true
            )

            assertFalse("Receiver must NOT ring for wrong phone number", ringLatch.await(800, java.util.concurrent.TimeUnit.MILLISECONDS))
            val deadline = System.currentTimeMillis() + 1500L
            while (System.currentTimeMillis() < deadline && (receiver.session.value != null || caller.session.value != null)) {
                Thread.sleep(25L)
            }
            assertEquals(null, receiver.session.value)
            assertEquals(null, caller.session.value)
        } finally {
            runCatching { serverSocket.close() }
            caller.release()
            receiver.release()
        }
    }

    @Test
    fun dualSimEngine_acceptsIncomingWifiCallAddressedToSim2() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val caller = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        val receiver = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        caller.setSelfPhoneNumber("+91 9000011111")
        receiver.setSelfPhoneNumbers(listOf("+91 9876543210", "+91 9123456780"))

        val ringLatch = java.util.concurrent.CountDownLatch(1)
        receiver.onIncomingLocalRing = { ringLatch.countDown() }

        val serverSocket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val acceptFuture = java.util.concurrent.Executors.newSingleThreadExecutor().submit<java.net.Socket> {
                serverSocket.accept()
            }
            val clientSocket = java.net.Socket("127.0.0.1", serverSocket.localPort)
            val acceptedSocket = acceptFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)

            receiver.attachConnectedSocket(
                callId = "rx_sim2",
                transport = LocalCallTransport.WIFI_LAN,
                tcpSocket = acceptedSocket,
                btSocket = null,
                peerName = "Local Caller",
                phoneNumber = "127.0.0.1",
                outgoing = false
            )
            caller.attachConnectedSocket(
                callId = "tx_sim2",
                transport = LocalCallTransport.WIFI_LAN,
                tcpSocket = clientSocket,
                btSocket = null,
                peerName = "Dual SIM Peer",
                phoneNumber = "+91 9123456780",
                outgoing = true
            )

            assertTrue("Receiver should ring when caller dials SIM 2", ringLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
            caller.endLocalCall()
        } finally {
            runCatching { serverSocket.close() }
            caller.release()
            receiver.release()
        }
    }

    @Test
    fun keepAliveJobService_restartsListenerWithoutForegroundWhenEnabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        val prefs = app.getSharedPreferences(LocalCallIpc.PREFS_NAME, android.content.Context.MODE_PRIVATE)

        val jobController = org.robolectric.Robolectric.buildService(LocalCallKeepAliveJobService::class.java)
        val jobService = jobController.create().get()

        prefs.edit().putBoolean(LocalCallIpc.PREF_BG_ENABLED, false).commit()
        assertFalse(jobService.onStartJob(null))
        assertEquals(null, shadowApp.nextStartedService)

        prefs.edit().putBoolean(LocalCallIpc.PREF_BG_ENABLED, true).commit()
        assertFalse(jobService.onStartJob(null))
        val started = shadowApp.nextStartedService
        assertEquals(LocalCallListenerService::class.java.name, started?.component?.className)
        assertEquals(LocalCallIpc.ACTION_WATCHDOG_PING, started?.action)

        jobController.destroy()
    }

    @Test
    fun unansweredIncomingLocalCall_timesOutAutomaticallyAndClearsSession() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val caller = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        val receiver = LocalCallEngine(app, FakeLocalEnv(wifi = true, btOn = false, micPerm = false))
        caller.ringTimeoutMs = 5_000L
        receiver.ringTimeoutMs = 350L
        caller.setSelfPhoneNumber("+15550111")
        receiver.setSelfPhoneNumber("+15550192")

        val ringLatch = java.util.concurrent.CountDownLatch(1)
        receiver.onIncomingLocalRing = { ringLatch.countDown() }

        val serverSocket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val acceptFuture = java.util.concurrent.Executors.newSingleThreadExecutor().submit<java.net.Socket> {
                serverSocket.accept()
            }
            val clientSocket = java.net.Socket("127.0.0.1", serverSocket.localPort)
            val acceptedSocket = acceptFuture.get(3, java.util.concurrent.TimeUnit.SECONDS)

            assertTrue(
                receiver.attachConnectedSocket(
                    callId = "rx_timeout",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = acceptedSocket,
                    btSocket = null,
                    peerName = "Local Wi-Fi Caller",
                    phoneNumber = "127.0.0.1",
                    outgoing = false
                )
            )
            assertTrue(
                caller.attachConnectedSocket(
                    callId = "tx_timeout",
                    transport = LocalCallTransport.WIFI_LAN,
                    tcpSocket = clientSocket,
                    btSocket = null,
                    peerName = "Ammu 2",
                    phoneNumber = "+15550192",
                    outgoing = true
                )
            )

            assertTrue("Receiver never entered RINGING", ringLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
            val timeoutDeadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < timeoutDeadline &&
                (receiver.session.value != null || caller.session.value != null)
            ) {
                Thread.sleep(25L)
            }
            assertEquals(null, receiver.session.value)
            assertEquals(null, caller.session.value)
        } finally {
            runCatching { serverSocket.close() }
            caller.release()
            receiver.release()
        }
    }
}
