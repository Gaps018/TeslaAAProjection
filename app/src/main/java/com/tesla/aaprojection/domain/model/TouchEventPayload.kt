package com.tesla.aaprojection.domain.model

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class TouchAction(val wireCode: Int) {
    DOWN(0),
    MOVE(1),
    UP(2),
    CANCEL(3);

    companion object {
        fun fromWireCode(code: Int): TouchAction? = entries.firstOrNull { it.wireCode == code }
    }
}

@Serializable
data class TouchPointer(
    val pointerId: Int,
    val normalizedX: Float,
    val normalizedY: Float
) {
    fun toPixelX(videoWidth: Int, marginWidth: Int = 0): Int {
        val cleanMargin = marginWidth.coerceIn(0, (videoWidth - 1).coerceAtLeast(0))
        val activeWidth = (videoWidth - cleanMargin).coerceAtLeast(1)
        return (normalizedX.coerceIn(0f, 1f) * (activeWidth - 1).coerceAtLeast(0)).roundToInt()
    }

    fun toPixelY(videoHeight: Int, marginHeight: Int = 0): Int {
        val cleanMargin = marginHeight.coerceIn(0, (videoHeight - 1).coerceAtLeast(0))
        val activeHeight = (videoHeight - cleanMargin).coerceAtLeast(1)
        return (normalizedY.coerceIn(0f, 1f) * (activeHeight - 1).coerceAtLeast(0)).roundToInt()
    }
}

@Serializable
data class TouchEventPayload(
    val action: TouchAction,
    val actionIndex: Int = 0,
    val pointers: List<TouchPointer>,
    val timestampMs: Long = System.currentTimeMillis()
)
