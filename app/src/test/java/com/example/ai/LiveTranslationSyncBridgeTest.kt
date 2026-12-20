package com.example.ai

import com.example.localcall.RemoteTranslationPacket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveTranslationSyncBridgeTest {

    @Test
    fun deriveRoomMaterial_isSymmetricAndNormalizesCountryCodes() {
        val nowMs = 1_750_000_000_000L
        val roomA = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "+91 98765-43210",
            peerNumber = "9123456789",
            nowMs = nowMs
        )
        val roomB = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "09123 456 789",
            peerNumber = "9876543210",
            nowMs = nowMs
        )

        assertNotNull(roomA)
        assertNotNull(roomB)
        assertEquals(roomA!!.topic, roomB!!.topic)
        assertArrayEquals(roomA.keyBytes, roomB.keyBytes)
        assertTrue(roomA.topic.startsWith("sftx_"))
    }

    @Test
    fun deriveRoomMaterial_sharedCodeOverridesMissingPhoneNumbers() {
        val nowMs = 1_750_000_000_000L
        val roomA = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "",
            peerNumber = "",
            pairCode = "  AB12  ",
            nowMs = nowMs
        )
        val roomB = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "+1 555 000 1111",
            peerNumber = "+1 555 000 2222",
            pairCode = "ab12",
            nowMs = nowMs
        )

        assertNotNull(roomA)
        assertNotNull(roomB)
        assertEquals(roomA!!.topic, roomB!!.topic)
        assertArrayEquals(roomA.keyBytes, roomB.keyBytes)
        assertTrue(roomA.label.contains("ab12"))

        // Without valid numbers or >=4 char code, derivation returns null
        assertNull(
            LiveTranslationSyncBridge.deriveRoomMaterial(
                myNumber = "",
                peerNumber = "9876543210",
                pairCode = "12",
                nowMs = nowMs
            )
        )
    }

    @Test
    fun encryptAndDecryptPacket_roundTripsAndRejectsWrongKeyOrTampering() {
        val nowMs = 1_750_000_000_000L
        val room = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "9876543210",
            peerNumber = "9123456789",
            nowMs = nowMs
        )!!
        val otherRoom = LiveTranslationSyncBridge.deriveRoomMaterial(
            myNumber = "9876543210",
            peerNumber = "9999988888",
            nowMs = nowMs
        )!!

        val packet = RemoteTranslationPacket(
            senderId = "peerA12345",
            sourceLang = "English",
            targetLang = "Hindi",
            originalText = "Hello, can you hear me?",
            translatedText = "नमस्ते, क्या आप मुझे सुन पा रहे हैं?",
            isPartial = false,
            timestampMs = nowMs
        )

        val encrypted = LiveTranslationSyncBridge.encryptPacket(packet, room.keyBytes)
        assertNotNull(encrypted)
        assertFalse(encrypted!!.contains("Hello"))

        val decrypted = LiveTranslationSyncBridge.decryptPacket(encrypted, room.keyBytes)
        assertNotNull(decrypted)
        assertEquals(packet, decrypted)

        // Wrong key must fail GCM authentication
        assertNull(LiveTranslationSyncBridge.decryptPacket(encrypted, otherRoom.keyBytes))

        // Tampered payload must fail GCM authentication
        val flippedChar = if (encrypted.last() == 'A') 'B' else 'A'
        val tampered = encrypted.dropLast(1) + flippedChar
        assertNotEquals(encrypted, tampered)
        assertNull(LiveTranslationSyncBridge.decryptPacket(tampered, room.keyBytes))
    }

    @Test
    fun shouldAcceptPacket_filtersEchoStaleAndPreSessionPackets() {
        val nowMs = 1_750_000_100_000L
        val sessionStart = nowMs - 20_000L
        val localSender = "local12345"

        val valid = RemoteTranslationPacket(
            senderId = "remote6789",
            sourceLang = "English",
            targetLang = "Hindi",
            originalText = "Hi",
            translatedText = "नमस्ते",
            timestampMs = nowMs - 1_000L
        )
        assertTrue(LiveTranslationSyncBridge.shouldAcceptPacket(valid, localSender, sessionStart, nowMs))

        // Own echo rejected
        assertFalse(
            LiveTranslationSyncBridge.shouldAcceptPacket(
                valid.copy(senderId = localSender),
                localSender,
                sessionStart,
                nowMs
            )
        )

        // Stale packet (> 120s old) rejected
        assertFalse(
            LiveTranslationSyncBridge.shouldAcceptPacket(
                valid.copy(timestampMs = nowMs - 130_000L),
                localSender,
                0L,
                nowMs
            )
        )

        // Packet from well before session start rejected
        assertFalse(
            LiveTranslationSyncBridge.shouldAcceptPacket(
                valid.copy(timestampMs = sessionStart - 30_000L),
                localSender,
                sessionStart,
                nowMs
            )
        )
    }
}
