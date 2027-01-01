package com.tesla.aaprojection.media

import com.tesla.aaprojection.domain.model.H264NalUnit
import com.tesla.aaprojection.domain.model.NalUnitType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class H264NalParserAndHubTest {

    @Test
    fun splitAnnexBAndExtractCodecProfile_handlesCombinedSpsPpsBuffer() {
        // SPS (avc1.42E01F: profile=0x42, constraints=0xE0, level=0x1F) + 3-byte start code PPS
        val annexB = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0xE0.toByte(), 0x1F, 0x8D.toByte(),
            0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte()
        )

        val units = H264NalParser.splitAnnexBNalUnits(annexB, timestampUs = 123_456L)

        assertEquals(2, units.size)
        assertEquals(NalUnitType.SPS, units[0].type)
        assertEquals(NalUnitType.PPS, units[1].type)
        assertEquals("avc1.42E01F", H264NalParser.extractCodecStringFromSps(units[0].data))
        // 3-byte start code on PPS should be normalized to 4-byte start code (00 00 00 01)
        assertEquals(0x00.toByte(), units[1].data[0])
        assertEquals(0x00.toByte(), units[1].data[1])
        assertEquals(0x00.toByte(), units[1].data[2])
        assertEquals(0x01.toByte(), units[1].data[3])
    }

    @Test
    fun streamHub_cachesSpsPpsAndLatestIdrForLateJoiners() {
        val hub = H264StreamHub()
        val configPacket = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x28,
            0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C, 0xB0.toByte()
        )
        val idrPacket = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), 0x21
        )

        hub.publishAnnexBBuffer(configPacket, 1000L)
        hub.publishAnnexBBuffer(idrPacket, 16_666L)

        val bootstrap = hub.getBootstrapUnits()
        assertEquals(2, bootstrap.size)
        assertTrue(bootstrap[0].isConfig)
        assertTrue(bootstrap[1].isKeyFrame)
        assertEquals("avc1.640028", hub.streamConfig.value.codecProfile)
    }

    @Test
    fun streamHub_invalidatesCachedIdrAfterDeltaFramesAndRestoresOnFreshIdr() {
        val hub = H264StreamHub()
        val configPacket = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x28,
            0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C, 0xB0.toByte()
        )
        val firstIdr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), 0x21)
        val deltaFrame = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x22, 0x11)
        val freshIdr = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x99.toByte(), 0x44)

        hub.publishAnnexBBuffer(configPacket, 1_000L)
        hub.publishAnnexBBuffer(firstIdr, 2_000L)

        val initialSnapshot = hub.getBootstrapSnapshot()
        assertNotNull(initialSnapshot.configUnit)
        assertNotNull(initialSnapshot.currentIdrUnit)
        assertFalse(initialSnapshot.needsFreshIdr)

        hub.publishAnnexBBuffer(deltaFrame, 18_666L)
        val staleSnapshot = hub.getBootstrapSnapshot()
        assertNotNull(staleSnapshot.configUnit)
        assertNull(staleSnapshot.currentIdrUnit)
        assertTrue(staleSnapshot.needsFreshIdr)
        assertEquals(1, hub.getBootstrapUnits().size)
        assertTrue(hub.getBootstrapUnits()[0].isConfig)

        hub.publishAnnexBBuffer(freshIdr, 35_332L)
        val restoredSnapshot = hub.getBootstrapSnapshot()
        assertNotNull(restoredSnapshot.currentIdrUnit)
        assertFalse(restoredSnapshot.needsFreshIdr)
        assertEquals(35_332L, restoredSnapshot.currentIdrUnit?.timestampUs)
        assertEquals(2, hub.getBootstrapUnits().size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun streamHub_assignsStrictlyIncreasingSequenceIdsToVideoFrames() = runTest {
        val hub = H264StreamHub()
        val configPacket = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0xE0.toByte(), 0x1F,
            0x00, 0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte()
        )
        val idr1 = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte(), 0x21)
        val p1 = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x22, 0x11)
        val p2 = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x33, 0x22)

        val collected = mutableListOf<H264NalUnit>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            hub.nalFlow.collect { collected.add(it) }
        }

        hub.publishAnnexBBuffer(configPacket, 1_000L)
        hub.publishAnnexBBuffer(idr1, 2_000L)
        hub.publishAnnexBBuffer(p1, 35_333L)
        hub.publishAnnexBBuffer(p2, 68_666L)
        collectJob.cancel()

        assertEquals(4, collected.size)
        assertEquals(0L, collected[0].sequenceId)
        assertEquals(1L, collected[1].sequenceId)
        assertEquals(2L, collected[2].sequenceId)
        assertEquals(3L, collected[3].sequenceId)
    }

    @Test
    fun streamHub_pacingWaitsOnlyWhenPacedClientConnectedAndUnblocksOnAck() {
        val hub = H264StreamHub()

        // No paced clients: immediate return
        val unpacedStart = System.currentTimeMillis()
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        assertTrue(System.currentTimeMillis() - unpacedStart < 50L)

        // One paced client: first 2 frames pass immediately, 3rd blocks until ACK
        hub.registerPacedClient()
        val fastStart = System.currentTimeMillis()
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        assertTrue(System.currentTimeMillis() - fastStart < 50L)

        val ackThread = Thread {
            Thread.sleep(40L)
            hub.onPacedClientDecodedFrame()
        }
        val waitStart = System.currentTimeMillis()
        ackThread.start()
        hub.awaitVideoAckSlot(timeoutMs = 200L)
        val waitedMs = System.currentTimeMillis() - waitStart
        ackThread.join()
        assertTrue("Expected wait >= 25ms, got $waitedMs", waitedMs >= 25L)
        assertTrue("Expected wake before timeout (200ms), got $waitedMs", waitedMs < 180L)

        // Without ACK, timeout bounds the wait cleanly
        val timeoutStart = System.currentTimeMillis()
        hub.awaitVideoAckSlot(timeoutMs = 60L)
        val timeoutElapsed = System.currentTimeMillis() - timeoutStart
        assertTrue("Expected timeout wait >= 45ms, got $timeoutElapsed", timeoutElapsed >= 45L)
        assertTrue("Expected timeout wait < 200ms, got $timeoutElapsed", timeoutElapsed < 200L)

        hub.unregisterPacedClient()
        val afterUnregStart = System.currentTimeMillis()
        hub.awaitVideoAckSlot(timeoutMs = 150L)
        assertTrue(System.currentTimeMillis() - afterUnregStart < 50L)
    }
}
