package com.tesla.aaprojection.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadUnitAutomationMatcherTest {

    @Test
    fun normalizeUiText_stripsSpanishDiacriticsAndCollapsesSpaces() {
        assertEquals(
            "mas opciones",
            HeadUnitAutomationMatcher.normalizeUiText("  Más   opciones ")
        )
        assertEquals(
            "iniciar servidor de la unidad principal",
            HeadUnitAutomationMatcher.normalizeUiText("Iniciar servidor de la unidad principal")
        )
        assertEquals("", HeadUnitAutomationMatcher.normalizeUiText(null))
    }

    @Test
    fun startAndStopLabels_matchSpanishAndEnglishVariantsWithoutFalsePositives() {
        assertTrue(HeadUnitAutomationMatcher.isStartHeadUnitLabel("Iniciar servidor de la unidad principal"))
        assertTrue(HeadUnitAutomationMatcher.isStartHeadUnitLabel("Start head unit server"))
        assertTrue(HeadUnitAutomationMatcher.isStartHeadUnitLabel("Start headunit server"))

        assertTrue(HeadUnitAutomationMatcher.isStopHeadUnitLabel("Detener servidor de la unidad principal"))
        assertTrue(HeadUnitAutomationMatcher.isStopHeadUnitLabel("Parar servidor unidad principal"))
        assertTrue(HeadUnitAutomationMatcher.isStopHeadUnitLabel("Stop head unit server"))

        assertFalse(HeadUnitAutomationMatcher.isStartHeadUnitLabel("Detener servidor de la unidad principal"))
        assertFalse(HeadUnitAutomationMatcher.isStopHeadUnitLabel("Start head unit server"))
        assertFalse(HeadUnitAutomationMatcher.isStartHeadUnitLabel("Ajustes de desarrollador"))
        assertFalse(HeadUnitAutomationMatcher.isStopHeadUnitLabel("Ayuda y comentarios"))
    }

    @Test
    fun overflowMenuMatcher_recognizesContentDescriptionsAndViewIds() {
        assertTrue(HeadUnitAutomationMatcher.isOverflowMenuNode("Más opciones", null, null))
        assertTrue(HeadUnitAutomationMatcher.isOverflowMenuNode("More options", null, null))
        assertTrue(
            HeadUnitAutomationMatcher.isOverflowMenuNode(
                null,
                null,
                "com.google.android.projection.gearhead:id/overflow_button"
            )
        )
        assertFalse(HeadUnitAutomationMatcher.isOverflowMenuNode("Conectar coche", null, "connect_btn"))
    }

    @Test
    fun classifyVisibleMenuLabels_detectsTargetAlreadyActiveAndNotFound() {
        val menuWhenStopped = listOf(
            "Ayuda y comentarios",
            "Iniciar servidor de la unidad principal",
            "Ajustes de desarrollador"
        )
        assertEquals(
            MenuMatchResult.TARGET_FOUND,
            HeadUnitAutomationMatcher.classifyVisibleMenuLabels(menuWhenStopped, HeadUnitAction.START)
        )
        assertEquals(
            MenuMatchResult.ALREADY_IN_TARGET_STATE,
            HeadUnitAutomationMatcher.classifyVisibleMenuLabels(menuWhenStopped, HeadUnitAction.STOP)
        )

        val menuWhenRunning = listOf(
            "Help & feedback",
            "Stop head unit server",
            "Developer settings"
        )
        assertEquals(
            MenuMatchResult.ALREADY_IN_TARGET_STATE,
            HeadUnitAutomationMatcher.classifyVisibleMenuLabels(menuWhenRunning, HeadUnitAction.START)
        )
        assertEquals(
            MenuMatchResult.TARGET_FOUND,
            HeadUnitAutomationMatcher.classifyVisibleMenuLabels(menuWhenRunning, HeadUnitAction.STOP)
        )

        val menuWithoutDevMode = listOf("Versión", "Ayuda y comentarios")
        assertEquals(
            MenuMatchResult.NOT_FOUND,
            HeadUnitAutomationMatcher.classifyVisibleMenuLabels(menuWithoutDevMode, HeadUnitAction.START)
        )
    }

    @Test
    fun hotspotMatchers_acceptMainToggleAndRejectSecondaryOrNonWifiOptions() {
        assertTrue(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Usar Zona Wi-Fi", null))
        assertTrue(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Use Wi-Fi hotspot", null))
        assertTrue(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Punto de acceso Wi-Fi", null))
        assertTrue(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Mobile Hotspot", null))
        assertTrue(
            HeadUnitAutomationMatcher.isHotspotMainToggleNode(
                "",
                "com.android.settings:id/main_switch_bar"
            )
        )

        assertFalse(
            HeadUnitAutomationMatcher.isHotspotMainToggleNode(
                "Desactivar la zona Wi-Fi automáticamente",
                null
            )
        )
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Turn off hotspot automatically", null))
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Maximizar compatibilidad", null))
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Extend compatibility", null))
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Conexión mediante USB", null))
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Compartir conexión por Bluetooth", null))
        assertFalse(HeadUnitAutomationMatcher.isHotspotMainToggleNode("Seguridad WPA3", null))

        assertTrue(HeadUnitAutomationMatcher.isHotspotEntryRowLabel("Zona Wi-Fi"))
        assertTrue(HeadUnitAutomationMatcher.isHotspotEntryRowLabel("Wi-Fi hotspot"))
        assertFalse(HeadUnitAutomationMatcher.isHotspotEntryRowLabel("Conexión mediante USB"))
    }
}
