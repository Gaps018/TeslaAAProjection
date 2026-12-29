package com.tesla.aaprojection.server

import com.tesla.aaprojection.automation.TeslaBluetoothReceiver
import com.tesla.aaprojection.domain.model.ActiveCarTransport
import com.tesla.aaprojection.domain.model.AudioStreamType
import com.tesla.aaprojection.domain.model.CertificateMetadata
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.EndpointCategory
import com.tesla.aaprojection.domain.model.H264NalUnit
import com.tesla.aaprojection.domain.model.NalUnitType
import com.tesla.aaprojection.domain.model.NetworkEndpoint
import com.tesla.aaprojection.domain.model.NightModeSetting
import com.tesla.aaprojection.domain.model.PcmAudioFrame
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.TouchAction
import com.tesla.aaprojection.domain.model.TouchPointer
import com.tesla.aaprojection.domain.model.VideoStreamConfig
import com.tesla.aaprojection.vpn.TeslaDnsVpnService
import com.tesla.aaprojection.vpn.VirtualIpSafety
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WireProtocolTest {

    @Test
    fun encodeVideoFrame_writesExact9ByteHeaderAndPayload() {
        val nal = H264NalUnit(
            type = NalUnitType.IDR,
            timestampUs = 9_876_543L,
            data = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x65, 0x11, 0x22)
        )

        val encoded = WireProtocol.encodeVideoFrame(nal)
        assertEquals(WireProtocol.VIDEO_HEADER_BYTES + nal.data.size, encoded.size)

        val buf = ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN)
        assertEquals(H264NalUnit.FLAG_KEYFRAME.toByte(), buf.get())
        assertEquals(9_876_543L, buf.long)
        val payload = ByteArray(nal.data.size)
        buf.get(payload)
        assertArrayEquals(nal.data, payload)
    }

    @Test
    fun decodeTouchBinaryFrame_parsesMultiTouchNormalizedCoordinates() {
        val packet = ByteBuffer.allocate(4 + 2 * 6).order(ByteOrder.BIG_ENDIAN).apply {
            put(TouchAction.MOVE.wireCode.toByte())
            put(2.toByte())
            put(1.toByte())
            put(0.toByte())
            putShort(0.toShort())
            putShort((65535 / 2).toShort())
            putShort((65535 / 4).toShort())
            putShort(7.toShort())
            putShort(65535.toShort())
            putShort(65535.toShort())
        }.array()

        val decoded = WireProtocol.decodeTouchBinaryFrame(packet)
        assertNotNull(decoded)
        decoded!!
        assertEquals(TouchAction.MOVE, decoded.action)
        assertEquals(1, decoded.actionIndex)
        assertEquals(2, decoded.pointers.size)
        assertEquals(0, decoded.pointers[0].pointerId)
        assertEquals(0.5f, decoded.pointers[0].normalizedX, 0.001f)
        assertEquals(0.25f, decoded.pointers[0].normalizedY, 0.001f)
        assertEquals(7, decoded.pointers[1].pointerId)
        assertEquals(1279, decoded.pointers[1].toPixelX(1280))
        assertEquals(719, decoded.pointers[1].toPixelY(720))
    }

    @Test
    fun classifyVirtualIp_andIsUsableTunnelIp_enforceTeslaAndSafetyRules() {
        assertEquals(VirtualIpSafety.IANA_UNROUTABLE_SAFE, TeslaDnsVpnService.classifyVirtualIp("169.254.88.1"))
        assertEquals(VirtualIpSafety.IANA_UNROUTABLE_SAFE, TeslaDnsVpnService.classifyVirtualIp("169.254.77.1"))
        assertTrue(TeslaDnsVpnService.isUsableTunnelIp("169.254.88.1"))
        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp("169.254.0.0"))
        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp("169.254.255.255"))

        assertEquals(VirtualIpSafety.IANA_UNROUTABLE_SAFE, TeslaDnsVpnService.classifyVirtualIp("198.18.0.1"))
        assertEquals(VirtualIpSafety.IANA_UNROUTABLE_SAFE, TeslaDnsVpnService.classifyVirtualIp("203.0.113.1"))
        assertEquals(VirtualIpSafety.IANA_UNROUTABLE_SAFE, TeslaDnsVpnService.classifyVirtualIp("100.127.254.1"))
        assertTrue(TeslaDnsVpnService.isUsableTunnelIp("198.18.0.1"))
        assertTrue(TeslaDnsVpnService.isUsableTunnelIp("203.0.113.1"))
        assertTrue(TeslaDnsVpnService.isUsableTunnelIp("100.127.254.1"))

        assertEquals(VirtualIpSafety.PUBLIC_ROUTABLE_EXTERNAL, TeslaDnsVpnService.classifyVirtualIp("9.9.0.1"))
        assertTrue(TeslaDnsVpnService.isUsableTunnelIp("9.9.0.1"))

        assertEquals(VirtualIpSafety.PRIVATE_BLOCKED_BY_TESLA, TeslaDnsVpnService.classifyVirtualIp("10.40.67.222"))
        assertEquals(VirtualIpSafety.PRIVATE_BLOCKED_BY_TESLA, TeslaDnsVpnService.classifyVirtualIp("192.168.43.1"))
        assertEquals(VirtualIpSafety.PRIVATE_BLOCKED_BY_TESLA, TeslaDnsVpnService.classifyVirtualIp("172.16.0.1"))
        assertFalse(TeslaDnsVpnService.isUsableTunnelIp("10.40.67.222"))

        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp("127.0.0.1"))
        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp("240.3.3.3"))
        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp("999.1.1.1"))
        assertEquals(VirtualIpSafety.INVALID, TeslaDnsVpnService.classifyVirtualIp(""))
        assertFalse(TeslaDnsVpnService.isUsableTunnelIp("240.3.3.3"))
    }

    @Test
    fun networkAddressResolver_classifiesInterfacesAndFiltersLocalClients() {
        assertEquals(EndpointCategory.VIRTUAL_TUNNEL, NetworkAddressResolver.classifyIpv4("tun0", "169.254.88.1"))
        assertEquals(EndpointCategory.VIRTUAL_TUNNEL, NetworkAddressResolver.classifyIpv4("tun0", "198.18.0.1"))
        assertEquals(EndpointCategory.CARRIER_PUBLIC, NetworkAddressResolver.classifyIpv4("rmnet17", "5.78.216.216"))
        assertEquals(EndpointCategory.PRIVATE_LAN, NetworkAddressResolver.classifyIpv4("ap_br_wlan2", "10.40.67.222"))

        assertTrue(NetworkAddressResolver.isAllowedLocalClient("10.40.67.55"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("::ffff:10.40.67.55"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("192.168.43.20"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("127.0.0.1"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("::1"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("198.18.0.1"))
        assertTrue(NetworkAddressResolver.isAllowedLocalClient("5.78.216.216", ownDeviceIps = setOf("5.78.216.216")))

        assertFalse(NetworkAddressResolver.isAllowedLocalClient("5.78.216.216"))
        assertFalse(NetworkAddressResolver.isAllowedLocalClient("185.220.101.5"))
        assertFalse(NetworkAddressResolver.isAllowedLocalClient("8.8.8.8"))

        assertFalse(NetworkAddressResolver.isAndroidVpnIngressFiltered(34))
        assertTrue(NetworkAddressResolver.isAndroidVpnIngressFiltered(35))
        assertTrue(NetworkAddressResolver.isAndroidVpnIngressFiltered(37))

        val sampleEndpoints = listOf(
            NetworkEndpoint("tun0", "198.18.0.1", "http://198.18.0.1:8080", false, EndpointCategory.VIRTUAL_TUNNEL),
            NetworkEndpoint("wlan2", "10.108.70.111", "http://10.108.70.111:8080", true, EndpointCategory.PRIVATE_LAN),
            NetworkEndpoint("eth0", "9.9.0.2", "http://9.9.0.2:8080", false, EndpointCategory.CARRIER_PUBLIC),
            NetworkEndpoint("rmnet17", "5.78.216.216", "http://5.78.216.216:8080", false, EndpointCategory.CARRIER_PUBLIC)
        )
        val bestCarrier = NetworkAddressResolver.findBestCarrierPublicEndpoint(sampleEndpoints)
        assertNotNull(bestCarrier)
        assertEquals("rmnet17", bestCarrier!!.interfaceName)

        val bestHotspot = NetworkAddressResolver.findBestHotspotEndpoint(sampleEndpoints)
        assertNotNull(bestHotspot)
        assertEquals("wlan2", bestHotspot!!.interfaceName)

        val sortedApi37 = NetworkAddressResolver.sortEndpoints(sampleEndpoints, vpnIngressFiltered = true)
        assertEquals("rmnet17", sortedApi37.first().interfaceName)
        assertEquals("tun0", sortedApi37.last().interfaceName)

        val sortedApi34 = NetworkAddressResolver.sortEndpoints(sampleEndpoints, vpnIngressFiltered = false)
        assertEquals("tun0", sortedApi34.first().interfaceName)

        val linkLocalEndpoints = sampleEndpoints + NetworkEndpoint(
            "tun1",
            "169.254.88.1",
            "http://169.254.88.1:8080",
            false,
            EndpointCategory.VIRTUAL_TUNNEL
        )
        val sortedWithLinkLocal = NetworkAddressResolver.sortEndpoints(linkLocalEndpoints, vpnIngressFiltered = true)
        assertEquals("tun1", sortedWithLinkLocal.first().interfaceName)
        assertEquals("169.254.88.1", sortedWithLinkLocal.first().ipAddress)
    }

    @Test
    fun encodeAudioFrame_writesExact12ByteHeaderAndPcmPayload() {
        val pcm = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06)
        val frame = PcmAudioFrame(
            streamType = AudioStreamType.MEDIA,
            sampleRate = 48000,
            channelCount = 2,
            timestampUs = 1_234_567L,
            pcmData = pcm
        )

        val encoded = WireProtocol.encodeAudioFrame(frame)
        assertEquals(WireProtocol.AUDIO_HEADER_BYTES + pcm.size, encoded.size)

        val buf = ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN)
        assertEquals(AudioStreamType.MEDIA.wireId.toByte(), buf.get())
        assertEquals(2.toByte(), buf.get())
        assertEquals(48000, buf.short.toInt() and 0xFFFF)
        assertEquals(1_234_567L, buf.long)
        val decodedPcm = ByteArray(pcm.size)
        buf.get(decodedPcm)
        assertArrayEquals(pcm, decodedPcm)
    }

    @Test
    fun resolveMediaKeyCode_andBluetoothDeviceMatcher_behaveCorrectly() {
        assertEquals(85, WireProtocol.resolveMediaKeyCode("play_pause"))
        assertEquals(87, WireProtocol.resolveMediaKeyCode("next"))
        assertEquals(88, WireProtocol.resolveMediaKeyCode("prev"))
        assertEquals(null, WireProtocol.resolveMediaKeyCode("unknown_key"))

        assertTrue(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Tesla Model Y",
                deviceAddress = "AA:BB:CC:11:22:33",
                isCarOrAudioClass = false,
                configuredFilter = ""
            )
        )
        assertTrue(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "My Custom Stereo",
                deviceAddress = "AA:BB:CC:11:22:33",
                isCarOrAudioClass = false,
                configuredFilter = "Custom"
            )
        )
        assertFalse(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Mi Band Watch",
                deviceAddress = "AA:BB:CC:11:22:33",
                isCarOrAudioClass = false,
                configuredFilter = "Model 3"
            )
        )
    }

    @Test
    fun resolveNightModeSetting_andWireNames_mapCorrectly() {
        assertEquals(NightModeSetting.AUTO_TESLA, WireProtocol.resolveNightModeSetting("auto"))
        assertEquals(NightModeSetting.AUTO_TESLA, WireProtocol.resolveNightModeSetting("AUTO_TESLA"))
        assertEquals(NightModeSetting.DAY, WireProtocol.resolveNightModeSetting("day"))
        assertEquals(NightModeSetting.DAY, WireProtocol.resolveNightModeSetting("light"))
        assertEquals(NightModeSetting.NIGHT, WireProtocol.resolveNightModeSetting("night"))
        assertEquals(NightModeSetting.NIGHT, WireProtocol.resolveNightModeSetting("dark"))
        assertEquals(null, WireProtocol.resolveNightModeSetting("invalid"))

        assertEquals("auto", WireProtocol.nightModeWireName(NightModeSetting.AUTO_TESLA))
        assertEquals("day", WireProtocol.nightModeWireName(NightModeSetting.DAY))
        assertEquals("night", WireProtocol.nightModeWireName(NightModeSetting.NIGHT))
    }

    @Test
    fun computeViewportMargins_andTouchMapping_adaptToArbitraryBrowserAspectRatios() {
        // 16:9 viewport on 1280x720 -> zero margins
        assertEquals(0 to 0, VideoStreamConfig.computeViewportMargins(1280, 720, 1920, 1080))

        // Taller Tesla browser window (e.g. 1180x860, ~1.372:1) on 1280x720 -> even horizontal margin, zero vertical margin
        val (mwTall, mhTall) = VideoStreamConfig.computeViewportMargins(1280, 720, 1180, 860)
        assertTrue(mwTall > 0 && mwTall % 2 == 0)
        assertEquals(0, mhTall)
        val activeWTall = 1280 - mwTall
        assertEquals(1180.0 / 860.0, activeWTall.toDouble() / 720.0, 0.01)

        // Wider window (e.g. 1600x750, 2.133:1) on 1280x720 -> zero horizontal margin, even vertical margin
        val (mwWide, mhWide) = VideoStreamConfig.computeViewportMargins(1280, 720, 1600, 750)
        assertEquals(0, mwWide)
        assertEquals(120, mhWide)

        // Touch mapping with horizontal margin 280 -> active canvas [0..999] x [0..719]
        val topLeft = TouchPointer(pointerId = 0, normalizedX = 0f, normalizedY = 0f)
        val midpoint = TouchPointer(pointerId = 0, normalizedX = 0.5f, normalizedY = 0.5f)
        val bottomRight = TouchPointer(pointerId = 0, normalizedX = 1f, normalizedY = 1f)
        assertEquals(0, topLeft.toPixelX(1280, marginWidth = 280))
        assertEquals(0, topLeft.toPixelY(720, marginHeight = 0))
        assertEquals(500, midpoint.toPixelX(1280, marginWidth = 280))
        assertEquals(360, midpoint.toPixelY(720, marginHeight = 0))
        assertEquals(999, bottomRight.toPixelX(1280, marginWidth = 280))
        assertEquals(719, bottomRight.toPixelY(720, marginHeight = 0))

        // Legal AAP floor limits: 480p stays at 800x480; 720p never drops below 800x480
        assertEquals(0 to 0, VideoStreamConfig.computeViewportMargins(800, 480, 1180, 860))

        val (mwVert, mhVert) = VideoStreamConfig.computeViewportMargins(1280, 720, 500, 900)
        assertEquals(0, mhVert)
        assertTrue(mwVert <= 480 && (1280 - mwVert) >= 800)

        val (mwUltra, mhUltra) = VideoStreamConfig.computeViewportMargins(1280, 720, 2560, 600)
        assertEquals(0, mwUltra)
        assertTrue(mhUltra <= 240 && (720 - mhUltra) >= 480)
    }

    @Test
    fun certificateMetadata_coversHost_handlesExactWildcardAndRejectsMismatches() {
        val exactCert = CertificateMetadata(
            subjectCn = "tesla.example.com",
            issuer = "Let's Encrypt",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 90,
            isUserImported = false,
            isBundledAsset = true,
            dnsNames = listOf("tesla.example.com")
        )
        assertTrue(exactCert.isTrustedPublicCert)
        assertTrue(exactCert.coversHost("tesla.example.com"))
        assertTrue(exactCert.coversHost("TESLA.EXAMPLE.COM."))
        assertFalse(exactCert.coversHost("local.example.com"))

        val wildcardCert = CertificateMetadata(
            subjectCn = "*.example.com",
            issuer = "Let's Encrypt",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 90,
            isUserImported = true,
            isBundledAsset = false,
            dnsNames = listOf("*.example.com", "example.com")
        )
        assertTrue(wildcardCert.isTrustedPublicCert)
        assertTrue(wildcardCert.coversHost("local.example.com"))
        assertTrue(wildcardCert.coversHost("tesla.example.com"))
        assertTrue(wildcardCert.coversHost("example.com"))
        assertFalse(wildcardCert.coversHost("a.b.example.com"))

        val cnFallbackCert = CertificateMetadata(
            subjectCn = "local.example.com",
            issuer = "Self",
            expiresAtMs = 2_000_000_000_000L,
            daysRemaining = 90,
            isUserImported = false,
            isBundledAsset = false,
            dnsNames = emptyList()
        )
        assertFalse(cnFallbackCert.isTrustedPublicCert)
        assertTrue(cnFallbackCert.coversHost("local.example.com"))
        assertFalse(cnFallbackCert.coversHost("tesla.example.com"))
    }

    @Test
    fun projectionState_resolvesMethodTogglesAndActiveCarTransport() {
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, ProjectionState.resolveModeFromToggles(true, true))
        assertEquals(ConnectionMode.CLOUDFLARE_DDNS_LOCAL, ProjectionState.resolveModeFromToggles(true, false))
        assertEquals(ConnectionMode.REVERSE_RELAY, ProjectionState.resolveModeFromToggles(false, true))
        assertEquals(ConnectionMode.REVERSE_RELAY, ProjectionState.resolveModeFromToggles(false, false))

        assertEquals(ActiveCarTransport.DISCONNECTED, ProjectionState().activeCarTransport)
        assertEquals(ActiveCarTransport.LOCAL_WIFI_ZERO_DATA, ProjectionState(localVideoClients = 1).activeCarTransport)
        assertEquals(ActiveCarTransport.RELAY_MOBILE_DATA, ProjectionState(relayVideoClients = 1).activeCarTransport)
        assertEquals(
            ActiveCarTransport.BOTH,
            ProjectionState(localVideoClients = 1, relayVideoClients = 1).activeCarTransport
        )
    }
}
