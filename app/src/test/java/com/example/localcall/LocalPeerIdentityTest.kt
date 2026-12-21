package com.example.localcall

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalPeerIdentityTest {

    @Test
    fun saveAndGetSelfPhoneNumber_normalizesAndPersistsHash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        assertFalse(LocalPeerIdentity.saveSelfPhoneNumber(context, "123"))
        assertTrue(LocalPeerIdentity.saveSelfPhoneNumber(context, "+91 98765-43210"))
        assertEquals("+91 98765-43210", LocalPeerIdentity.getSelfPhoneNumber(context))
        assertEquals(
            LocalPeerIdentity.hashPhoneDigits("09876543210"),
            LocalPeerIdentity.getSelfPhoneHash(context)
        )
    }

    @Test
    fun matchesTargetPeer_onlyMatchesExactContactNumberHash() {
        val aliceHash = LocalPeerIdentity.hashPhoneDigits("+91 98765-43210")
        val bobHash = LocalPeerIdentity.hashPhoneDigits("9123456789")

        val alice = LocalPeerDevice(
            peerId = "peer_alice",
            displayName = "Alice Phone",
            transport = LocalCallTransport.WIFI_LAN,
            hostAddress = "192.168.1.10",
            port = 45722,
            phoneHash = aliceHash
        )
        val bob = LocalPeerDevice(
            peerId = "peer_bob",
            displayName = "Bob Phone",
            transport = LocalCallTransport.WIFI_LAN,
            hostAddress = "192.168.1.11",
            port = 45722,
            phoneHash = bobHash
        )

        // Exact contact phone hash match (country code / leading zero normalized)
        val queryHash = LocalPeerIdentity.hashPhoneDigits("09876543210")
        assertEquals(aliceHash, queryHash)
        assertTrue(LocalPeerIdentity.matchesTargetPeer(alice, targetPhoneHash = queryHash))
        assertFalse(LocalPeerIdentity.matchesTargetPeer(bob, targetPhoneHash = queryHash))

        // Untargeted call MUST reject everyone on Wi-Fi
        assertFalse(LocalPeerIdentity.matchesTargetPeer(alice, targetPhoneHash = ""))
        assertFalse(LocalPeerIdentity.matchesTargetPeer(bob, targetPhoneHash = ""))
    }

    @Test
    fun isInviteAddressedToMe_rejectsMisdirectedAndUntargetedInvites() {
        val myHash = LocalPeerIdentity.hashPhoneDigits("9876543210")
        val otherHash = LocalPeerIdentity.hashPhoneDigits("9999988888")

        assertTrue(LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash = myHash, selfPhoneHash = myHash))

        // Strangers / wrong number / untargeted invites rejected
        assertFalse(LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash = otherHash, selfPhoneHash = myHash))
        assertFalse(LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash = "", selfPhoneHash = myHash))
        assertFalse(LocalPeerIdentity.isInviteAddressedToMe(targetPhoneHash = myHash, selfPhoneHash = ""))
    }

    @Test
    fun registeredDeviceForNumber_resolvesLiveWifiBoundBtAndPersistedDeviceNames() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        val alicePhone = "+91 9876543210"
        val aliceHash = LocalPeerIdentity.hashPhoneDigits(alicePhone)

        // 1. Live Wi-Fi peer matching contact number
        val liveWifi = LocalPeerDevice(
            peerId = "wifi_alice",
            displayName = "Infinix HOT 30",
            transport = LocalCallTransport.WIFI_LAN,
            hostAddress = "192.168.1.25",
            port = LocalCallEngine.WIFI_FIXED_TCP_PORT,
            phoneHash = aliceHash
        )
        val fromLive = LocalPeerIdentity.getRegisteredDeviceForNumber(
            context = context,
            phoneNumber = "9876543210",
            contactName = "Alice",
            livePeers = listOf(liveWifi)
        )
        assertNotNull(fromLive)
        assertEquals("Infinix HOT 30", fromLive?.deviceName)
        assertEquals(LocalCallTransport.WIFI_LAN, fromLive?.transport)
        assertTrue(fromLive?.isLiveOnline == true)

        // 2. Persisted device name remembered for number hash
        LocalPeerIdentity.rememberRegisteredDeviceForPhoneHash(
            context = context,
            phoneHash = aliceHash,
            deviceName = "realme 6",
            transport = LocalCallTransport.WIFI_LAN,
            addressOrHost = "192.168.1.26"
        )
        val fromPersisted = LocalPeerIdentity.getRegisteredDeviceForNumber(
            context = context,
            phoneNumber = alicePhone,
            contactName = "Alice"
        )
        assertNotNull(fromPersisted)
        assertEquals("realme 6", fromPersisted?.deviceName)
        assertFalse(fromPersisted?.isLiveOnline == true)

        // 3. Bluetooth device binding and clear (10-digit number with +1 country code)
        LocalPeerIdentity.bindContactBluetoothAddress(
            context = context,
            phoneNumber = "+1 555-234-5678",
            contactName = "Ammu 2",
            btAddress = "AA:BB:CC:DD:EE:FF",
            deviceName = "Oppo A78"
        )
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            LocalPeerIdentity.getBoundBluetoothAddress(context, "5552345678", "Ammu 2")
        )
        val fromBt = LocalPeerIdentity.getRegisteredDeviceForNumber(
            context = context,
            phoneNumber = "5552345678",
            contactName = "Ammu 2"
        )
        assertEquals("Oppo A78", fromBt?.deviceName)
        assertEquals(LocalCallTransport.BLUETOOTH, fromBt?.transport)

        LocalPeerIdentity.clearBoundDeviceForContact(context, "5552345678", "Ammu 2")
        assertNull(LocalPeerIdentity.getRegisteredDeviceForNumber(context, "5552345678", "Ammu 2"))
    }

    @Test
    fun dualSimAutoRegistration_mergesBothSimsAndMatchesEitherSim() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(LocalCallIpc.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        val sim1 = RegisteredSimNumber(
            slot = 1,
            carrierName = "Jio",
            phoneNumber = "+91 9876543210",
            phoneHash = LocalPeerIdentity.hashPhoneDigits("+91 9876543210")
        )
        val sim2 = RegisteredSimNumber(
            slot = 2,
            carrierName = "Airtel",
            phoneNumber = "+91 9123456780",
            phoneHash = LocalPeerIdentity.hashPhoneDigits("+91 9123456780")
        )
        val registered = LocalPeerIdentity.mergeAndPersistRegisteredNumbers(
            context = context,
            detectedSims = listOf(sim1, sim2)
        )
        assertEquals(2, registered.size)
        assertEquals(2, LocalPeerIdentity.getSelfPhoneNumbers(context).size)
        assertEquals(2, LocalPeerIdentity.getSelfPhoneHashes(context).size)

        val storedSims = LocalPeerIdentity.getRegisteredSimNumbers(context)
        assertEquals("Jio", storedSims[0].carrierName)
        assertEquals("Airtel", storedSims[1].carrierName)

        // Incoming invite addressed to SIM 1 OR SIM 2 must be accepted; unrelated rejected
        val hashes = LocalPeerIdentity.getSelfPhoneHashes(context)
        assertTrue(LocalPeerIdentity.isInviteAddressedToMe(sim1.phoneHash, hashes))
        assertTrue(LocalPeerIdentity.isInviteAddressedToMe(sim2.phoneHash, hashes))
        assertFalse(LocalPeerIdentity.isInviteAddressedToMe(LocalPeerIdentity.hashPhoneDigits("9999900000"), hashes))

        // Peer broadcasting comma-joined dual-SIM hash resolves against either SIM
        val dualSimPeer = LocalPeerDevice(
            peerId = "peer_dual",
            displayName = "Infinix HOT 30",
            transport = LocalCallTransport.WIFI_LAN,
            hostAddress = "192.168.1.30",
            port = LocalCallEngine.WIFI_FIXED_TCP_PORT,
            phoneHash = "${sim1.phoneHash},${sim2.phoneHash}"
        )
        assertTrue(LocalPeerIdentity.matchesTargetPeer(dualSimPeer, sim1.phoneHash))
        assertTrue(LocalPeerIdentity.matchesTargetPeer(dualSimPeer, sim2.phoneHash))
        assertFalse(LocalPeerIdentity.matchesTargetPeer(dualSimPeer, LocalPeerIdentity.hashPhoneDigits("9999900000")))

        val resolvedFromSim2 = LocalPeerIdentity.getRegisteredDeviceForNumber(
            context = context,
            phoneNumber = "09123456780",
            livePeers = listOf(dualSimPeer)
        )
        assertEquals("Infinix HOT 30", resolvedFromSim2?.deviceName)
    }
}
