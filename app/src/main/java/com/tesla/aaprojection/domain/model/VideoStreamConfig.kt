package com.tesla.aaprojection.domain.model

import kotlinx.serialization.Serializable

enum class VideoResolutionPreset(
    val width: Int,
    val height: Int,
    val aapResCode: Long,
    val label: String
) {
    SD_480P(800, 480, 1L, "480p"),
    HD_720P(1280, 720, 2L, "720p HD"),
    FHD_1080P(1920, 1080, 3L, "1080p Full HD")
}

/**
 * Immutable configuration describing the H.264 stream projected to the vehicle browser.
 */
@Serializable
data class VideoStreamConfig(
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 60,
    val bitrateBps: Int = 4_000_000,
    val iFrameIntervalSeconds: Int = 1,
    val codecProfile: String = DEFAULT_CODEC_PROFILE,
    val dpi: Int = DEFAULT_DPI,
    val marginWidth: Int = 0,
    val marginHeight: Int = 0
) {
    val activeWidth: Int
        get() = (width - marginWidth).coerceAtLeast(1)

    val activeHeight: Int
        get() = (height - marginHeight).coerceAtLeast(1)

    companion object {
        const val DEFAULT_CODEC_PROFILE = "avc1.42E01F"
        const val DEFAULT_DPI = 160
        const val MIN_AAP_ACTIVE_WIDTH = 800
        const val MIN_AAP_ACTIVE_HEIGHT = 480

        /**
         * Clamps projection margins to even values while preserving the minimum legal
         * Android Auto active surface (`800×480` and landscape aspect when the codec preset
         * itself is landscape) so Gearhead/CarService never rejects or overrides the viewport.
         */
        fun clampAapMargins(
            codecWidth: Int,
            codecHeight: Int,
            marginWidth: Int,
            marginHeight: Int
        ): Pair<Int, Int> {
            if (codecWidth <= 0 || codecHeight <= 0) return 0 to 0
            val minActiveW = if (codecWidth >= codecHeight) {
                maxOf(MIN_AAP_ACTIVE_WIDTH, (codecHeight * 1.05).toInt()).coerceAtMost(codecWidth)
            } else {
                MIN_AAP_ACTIVE_WIDTH.coerceAtMost(codecWidth)
            }
            val minActiveH = MIN_AAP_ACTIVE_HEIGHT.coerceAtMost(codecHeight)
            val maxMarginW = (codecWidth - minActiveW).coerceAtLeast(0)
            val maxMarginH = (codecHeight - minActiveH).coerceAtLeast(0)
            val evenW = (marginWidth.coerceIn(0, maxMarginW) / 2) * 2
            val evenH = (marginHeight.coerceIn(0, maxMarginH) / 2) * 2
            return evenW to evenH
        }

        /**
         * Computes even `marginWidth` and `marginHeight` values for an AAP `VideoConfiguration`
         * so that Android Auto lays out its active UI (`(codecWidth - marginWidth) × (codecHeight - marginHeight)`)
         * at the exact aspect ratio of the vehicle/browser viewport without black bars or cropping.
         */
        fun computeViewportMargins(
            codecWidth: Int,
            codecHeight: Int,
            viewportWidth: Int,
            viewportHeight: Int
        ): Pair<Int, Int> {
            if (codecWidth <= 0 || codecHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0) {
                return 0 to 0
            }
            val minAspect = if (codecWidth >= codecHeight) 1.05 else 0.75
            val targetAspect = (viewportWidth.toDouble() / viewportHeight.toDouble()).coerceIn(minAspect, 3.2)
            val codecAspect = codecWidth.toDouble() / codecHeight.toDouble()
            val (rawMarginW, rawMarginH) = if (targetAspect < codecAspect) {
                val rawActiveWidth = (codecHeight * targetAspect).toInt()
                (codecWidth - rawActiveWidth).coerceAtLeast(0) to 0
            } else {
                val rawActiveHeight = (codecWidth / targetAspect).toInt()
                0 to (codecHeight - rawActiveHeight).coerceAtLeast(0)
            }
            val (clampedW, clampedH) = clampAapMargins(codecWidth, codecHeight, rawMarginW, rawMarginH)
            return (if (clampedW <= 6) 0 else clampedW) to (if (clampedH <= 6) 0 else clampedH)
        }
    }
}
