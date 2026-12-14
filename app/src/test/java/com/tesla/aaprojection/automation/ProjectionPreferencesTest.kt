package com.tesla.aaprojection.automation

import com.tesla.aaprojection.domain.model.ConnectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionPreferencesTest {

    @Test
    fun freshInstallWithBakedToken_autoSelectsHybridLocalFirstAndMarksFingerprint() {
        val result = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 37,
            savedMode = null,
            savedRelayUrl = "",
            savedRelayToken = "",
            savedRelayPin = "",
            savedFingerprint = "",
            buildRelayUrl = "https://tesla.example.com",
            buildRelayToken = "baked-secret-token-2026",
            buildRelayPin = "1234"
        )

        assertTrue(result.didApplyPreconfig)
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, result.connectionMode)
        assertEquals("https://tesla.example.com", result.relayServerUrl)
        assertEquals("baked-secret-token-2026", result.relayAuthToken)
        assertEquals("1234", result.relayViewerPin)
        assertEquals("local.example.com", result.localDomain)
        assertTrue(result.appliedFingerprint.isNotEmpty())
    }

    @Test
    fun upgradeFromV120WithoutFingerprint_autoMigratesOnceToHybridLocalFirst() {
        val result = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 37,
            savedMode = ConnectionMode.CLOUDFLARE_DDNS_LOCAL,
            savedRelayUrl = "https://tesla.example.com",
            savedRelayToken = "",
            savedRelayPin = "",
            savedFingerprint = "",
            buildRelayUrl = "https://tesla.example.com",
            buildRelayToken = "baked-secret-token-2026",
            buildRelayPin = ""
        )

        assertTrue(result.didApplyPreconfig)
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, result.connectionMode)
        assertEquals("baked-secret-token-2026", result.relayAuthToken)
        assertEquals("local.example.com", result.localDomain)
    }

    @Test
    fun hybridModeWithCollidingSavedDomain_resolvesToBuildLocalDomain() {
        val fp = ProjectionPreferences.computePreconfigFingerprint(
            url = "https://tesla.example.com",
            token = "baked-secret-token-2026",
            pin = "",
            localDomain = "local.example.com"
        )

        val result = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 37,
            savedMode = ConnectionMode.HYBRID_LOCAL_FIRST,
            savedRelayUrl = "https://tesla.example.com",
            savedRelayToken = "baked-secret-token-2026",
            savedRelayPin = "",
            savedFingerprint = fp,
            buildRelayUrl = "https://tesla.example.com",
            buildRelayToken = "baked-secret-token-2026",
            buildRelayPin = "",
            savedLocalDomain = "tesla.example.com",
            buildLocalDomain = "local.example.com"
        )

        assertFalse(result.didApplyPreconfig)
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, result.connectionMode)
        assertEquals("local.example.com", result.localDomain)
    }

    @Test
    fun subsequentLaunchAfterManualSwitch_preservesUserChoiceWhenFingerprintMatches() {
        val fp = ProjectionPreferences.computePreconfigFingerprint(
            url = "https://tesla.example.com",
            token = "baked-secret-token-2026",
            pin = ""
        )

        val result = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 37,
            savedMode = ConnectionMode.CLOUDFLARE_DDNS_LOCAL,
            savedRelayUrl = "https://tesla.example.com",
            savedRelayToken = "baked-secret-token-2026",
            savedRelayPin = "9999",
            savedFingerprint = fp,
            buildRelayUrl = "https://tesla.example.com",
            buildRelayToken = "baked-secret-token-2026",
            buildRelayPin = ""
        )

        assertFalse(result.didApplyPreconfig)
        assertEquals(ConnectionMode.CLOUDFLARE_DDNS_LOCAL, result.connectionMode)
        assertEquals("9999", result.relayViewerPin)
        assertEquals(fp, result.appliedFingerprint)
    }

    @Test
    fun freshInstallWithoutBakedToken_defaultsToHybridLocalFirstWithBlankUrl() {
        val result = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 37,
            savedMode = null,
            savedRelayUrl = "",
            savedRelayToken = "",
            savedRelayPin = "",
            savedFingerprint = "",
            buildRelayUrl = "",
            buildRelayToken = "",
            buildRelayPin = ""
        )
        assertFalse(result.didApplyPreconfig)
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, result.connectionMode)
        assertEquals("", result.relayServerUrl)
        assertEquals("", result.relayAuthToken)

        val api34 = ProjectionPreferences.resolvePreconfiguredConnection(
            sdkInt = 34,
            savedMode = null,
            savedRelayUrl = "",
            savedRelayToken = "",
            savedRelayPin = "",
            savedFingerprint = "",
            buildRelayUrl = "",
            buildRelayToken = "",
            buildRelayPin = ""
        )
        assertFalse(api34.didApplyPreconfig)
        assertEquals(ConnectionMode.HYBRID_LOCAL_FIRST, api34.connectionMode)
        assertEquals("", api34.relayServerUrl)
    }
}
