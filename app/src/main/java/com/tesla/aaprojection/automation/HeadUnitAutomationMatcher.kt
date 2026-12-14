package com.tesla.aaprojection.automation

import java.text.Normalizer

enum class HeadUnitAction {
    START,
    STOP
}

enum class AutomationTaskType {
    ENABLE_HOTSPOT,
    DISABLE_HOTSPOT,
    START_AA_HEAD_UNIT,
    STOP_AA_HEAD_UNIT
}

enum class MenuMatchResult {
    TARGET_FOUND,
    ALREADY_IN_TARGET_STATE,
    NOT_FOUND
}

/**
 * Pure matching logic for Android Auto's developer Head Unit Server menu controls across
 * Spanish and English locales without framework dependencies.
 */
object HeadUnitAutomationMatcher {

    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val whitespaceRegex = Regex("\\s+")

    private val headUnitPhrases = listOf(
        "servidor de la unidad principal",
        "servidor unidad principal",
        "head unit server",
        "headunit server"
    )

    private val startVerbs = listOf(
        "iniciar",
        "start",
        "activar",
        "encender"
    )

    private val stopVerbs = listOf(
        "detener",
        "parar",
        "stop",
        "desactivar",
        "apagar"
    )

    private val overflowLabels = setOf(
        "mas opciones",
        "more options",
        "otras opciones",
        "menu de opciones",
        "opciones",
        "overflow"
    )

    private val excludedHotspotKeywords = listOf(
        "automatic",
        "compatib",
        "usb",
        "bluetooth",
        "ethernet",
        "ocultar",
        "hide",
        "turn off",
        "apagar",
        "cliente",
        "client",
        "dispositivo",
        "device",
        "seguridad",
        "security",
        "banda",
        "band",
        "contrasena",
        "password",
        "qr"
    )

    private val hotspotMainPhrases = listOf(
        "usar zona wi-fi",
        "usar zona wifi",
        "use wi-fi hotspot",
        "use wifi hotspot",
        "zona wi-fi",
        "zona wifi",
        "punto de acceso wi-fi",
        "punto de acceso wifi",
        "punto de acceso portatil",
        "wi-fi hotspot",
        "wifi hotspot",
        "mobile hotspot",
        "personal hotspot",
        "hotspot portatil",
        "compartir internet"
    )

    private val hotspotEntryRowPhrases = listOf(
        "zona wi-fi",
        "zona wifi",
        "wi-fi hotspot",
        "wifi hotspot",
        "punto de acceso wi-fi",
        "punto de acceso wifi",
        "punto de acceso portatil",
        "mobile hotspot",
        "personal hotspot",
        "hotspot portatil"
    )

    fun normalizeUiText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        val withoutAccents = combiningMarksRegex.replace(decomposed, "")
        return whitespaceRegex.replace(withoutAccents.lowercase(), " ").trim()
    }

    fun isStartHeadUnitLabel(raw: String?): Boolean {
        val norm = normalizeUiText(raw)
        if (norm.isEmpty()) return false
        return headUnitPhrases.any { norm.contains(it) } &&
            startVerbs.any { hasWordOrPrefix(norm, it) }
    }

    fun isStopHeadUnitLabel(raw: String?): Boolean {
        val norm = normalizeUiText(raw)
        if (norm.isEmpty()) return false
        return headUnitPhrases.any { norm.contains(it) } &&
            stopVerbs.any { hasWordOrPrefix(norm, it) }
    }

    fun isOverflowMenuNode(
        contentDescription: String?,
        text: String?,
        viewId: String?
    ): Boolean {
        val descNorm = normalizeUiText(contentDescription)
        val textNorm = normalizeUiText(text)
        if (descNorm in overflowLabels || textNorm in overflowLabels) return true
        val idLower = viewId?.trim()?.lowercase().orEmpty()
        return idLower.contains("overflow") || idLower.contains("more_options")
    }

    fun classifyVisibleMenuLabels(
        labels: List<String>,
        action: HeadUnitAction
    ): MenuMatchResult {
        var foundOpposite = false
        for (label in labels) {
            val isStart = isStartHeadUnitLabel(label)
            val isStop = isStopHeadUnitLabel(label)
            when (action) {
                HeadUnitAction.START -> {
                    if (isStart) return MenuMatchResult.TARGET_FOUND
                    if (isStop) foundOpposite = true
                }

                HeadUnitAction.STOP -> {
                    if (isStop) return MenuMatchResult.TARGET_FOUND
                    if (isStart) foundOpposite = true
                }
            }
        }
        return if (foundOpposite) MenuMatchResult.ALREADY_IN_TARGET_STATE else MenuMatchResult.NOT_FOUND
    }

    private fun hasWordOrPrefix(normalizedText: String, verb: String): Boolean {
        val tokens = normalizedText.split(' ')
        return tokens.any { it == verb || it.startsWith(verb) }
    }

    fun isExcludedHotspotLabel(raw: String?): Boolean {
        val norm = normalizeUiText(raw)
        if (norm.isEmpty()) return false
        return excludedHotspotKeywords.any { norm.contains(it) }
    }

    fun isHotspotMainToggleNode(label: String?, viewId: String?): Boolean {
        if (isExcludedHotspotLabel(label)) return false
        val norm = normalizeUiText(label)
        val idLower = viewId?.trim()?.lowercase().orEmpty()
        if (idLower.contains("main_switch") || idLower.contains("switch_bar")) {
            return true
        }
        return norm.isNotEmpty() && hotspotMainPhrases.any { norm.contains(it) }
    }

    fun isHotspotEntryRowLabel(raw: String?): Boolean {
        if (isExcludedHotspotLabel(raw)) return false
        val norm = normalizeUiText(raw)
        if (norm.isEmpty()) return false
        return hotspotEntryRowPhrases.any { norm.contains(it) }
    }
}
