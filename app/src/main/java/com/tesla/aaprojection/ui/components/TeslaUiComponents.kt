package com.tesla.aaprojection.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tesla.aaprojection.automation.PermissionAction
import com.tesla.aaprojection.automation.PermissionCheckItem
import com.tesla.aaprojection.automation.PermissionSeverity
import com.tesla.aaprojection.ui.theme.TeslaSemanticColors

/**
 * Reactive OLED cockpit background with subtle ambient horizon halo and precision instrument arcs.
 * Zero bitmap assets — adapts seamlessly to every resolution and orientation.
 */
@Composable
fun TeslaCockpitBackground(
    isRunning: Boolean,
    isConnectedToCar: Boolean,
    modifier: Modifier = Modifier
) {
    val haloColor by animateColorAsState(
        targetValue = when {
            isConnectedToCar -> TeslaSemanticColors.signalGreen
            isRunning -> Color(0xFF4F7CFF)
            else -> TeslaSemanticColors.accentCobalt
        },
        animationSpec = tween(durationMillis = 600),
        label = "CockpitHaloColor"
    )
    val haloAlpha by animateFloatAsState(
        targetValue = when {
            isConnectedToCar -> 0.21f
            isRunning -> 0.23f
            else -> 0.16f
        },
        animationSpec = tween(durationMillis = 600),
        label = "CockpitHaloAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TeslaSemanticColors.canvas)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Top atmospheric ambient light reflecting state (Cobalt -> Bright Cobalt -> Emerald)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = haloAlpha),
                        haloColor.copy(alpha = haloAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.14f),
                    radius = maxOf(w, h) * 0.62f
                )
            )

            // Subtle lower ground depth glow
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        TeslaSemanticColors.accentCobalt.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.96f),
                    radius = w * 0.85f
                )
            )

            // Two concentric automotive horizon arcs
            val outerR = w * 0.92f
            val innerR = w * 0.68f
            val arcCenterY = h * 0.44f
            drawCircle(
                color = haloColor.copy(alpha = 0.06f),
                radius = outerR,
                center = Offset(w * 0.5f, arcCenterY + outerR * 0.62f),
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.04f),
                radius = innerR,
                center = Offset(w * 0.5f, arcCenterY + innerR * 0.62f),
                style = Stroke(width = 1.dp.toPx())
            )

            // Subtle top-center instrument horizon ticks
            val tickCenterY = h * 0.095f
            val tickSpacing = 22.dp.toPx()
            for (i in -4..4) {
                val tx = w * 0.5f + i * tickSpacing
                val fade = 1f - kotlin.math.abs(i) / 5f
                val tickH = if (i == 0) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    color = haloColor.copy(alpha = 0.10f * fade),
                    start = Offset(tx, tickCenterY),
                    end = Offset(tx, tickCenterY + tickH),
                    strokeWidth = 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * Compact top-bar pill that shows the active connection mode and opens a dropdown to switch modes.
 */
@Composable
fun ModeDropdownPill(
    isDirectVpnMode: Boolean,
    onSelectDirectMode: () -> Unit,
    onSelectHubMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 450f),
        label = "ModeChevronRotation"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "ModePillScale"
    )

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            interactionSource = interactionSource,
            shape = RoundedCornerShape(999.dp),
            color = TeslaSemanticColors.surfaceElevated,
            border = BorderStroke(
                1.dp,
                if (expanded) TeslaSemanticColors.accentCobaltLight.copy(alpha = 0.5f)
                else TeslaSemanticColors.strongBorder
            ),
            modifier = Modifier
                .defaultMinSize(minHeight = 38.dp)
                .scale(scale)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isDirectVpnMode) Icons.Default.WifiTethering else Icons.Default.Hub,
                    contentDescription = null,
                    tint = TeslaSemanticColors.accentCobaltLight,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = if (isDirectVpnMode) "Directo" else "Hub Docker",
                    style = MaterialTheme.typography.labelLarge,
                    color = TeslaSemanticColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Cambiar modo",
                    tint = TeslaSemanticColors.textSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevronRotation)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = TeslaSemanticColors.surfaceElevated,
            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder)
        ) {
            ModeDropdownOption(
                icon = Icons.Default.WifiTethering,
                title = "Directo",
                subtitle = "Sin servidor · 0 MB",
                selected = isDirectVpnMode,
                onClick = {
                    expanded = false
                    if (!isDirectVpnMode) onSelectDirectMode()
                }
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = TeslaSemanticColors.borderSubtle
            )
            ModeDropdownOption(
                icon = Icons.Default.Hub,
                title = "Hub Docker",
                subtitle = "HTTPS + Relay",
                selected = !isDirectVpnMode,
                onClick = {
                    expanded = false
                    if (isDirectVpnMode) onSelectHubMode()
                }
            )
        }
    }
}

@Composable
private fun ModeDropdownOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) TeslaSemanticColors.textPrimary else TeslaSemanticColors.textSecondary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TeslaSemanticColors.textMuted
                )
            }
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) TeslaSemanticColors.accentCobaltLight else TeslaSemanticColors.textMuted,
                modifier = Modifier.size(18.dp)
            )
        },
        trailingIcon = {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Activo",
                    tint = TeslaSemanticColors.accentCobaltLight,
                    modifier = Modifier.size(18.dp)
                )
            }
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    )
}

/**
 * Minimal automotive LED indicator replacing bulky text status pills.
 */
@Composable
fun LiveLedDot(
    isRunning: Boolean,
    isConnectedToCar: Boolean,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when {
            isConnectedToCar -> TeslaSemanticColors.signalGreen
            isRunning -> TeslaSemanticColors.accentCobaltLight
            else -> TeslaSemanticColors.textMuted.copy(alpha = 0.6f)
        },
        animationSpec = tween(350),
        label = "LedDotColor"
    )

    val haloScale: Float
    val haloAlpha: Float
    if (isRunning) {
        val pulse = rememberInfiniteTransition(label = "LedPulse")
        val progress by pulse.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing)
            ),
            label = "LedPulseFraction"
        )
        haloScale = 1f + progress * 1.4f
        haloAlpha = (1f - progress) * 0.55f
    } else {
        haloScale = 1f
        haloAlpha = 0f
    }

    Box(
        modifier = modifier.size(18.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isRunning) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

/**
 * Precision automotive ignition dial button for starting/stopping projection.
 */
@Composable
fun IgnitionDialButton(
    isRunning: Boolean,
    isStarting: Boolean,
    isConnectedToCar: Boolean,
    statusLabel: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = when {
            isConnectedToCar -> TeslaSemanticColors.signalGreen
            isRunning || isStarting -> TeslaSemanticColors.accentCobaltLight
            else -> TeslaSemanticColors.accentCobalt
        },
        animationSpec = tween(350),
        label = "DialAccent"
    )

    val ringBorderColor by animateColorAsState(
        targetValue = when {
            isConnectedToCar -> TeslaSemanticColors.signalGreen.copy(alpha = 0.65f)
            isRunning -> TeslaSemanticColors.accentCobaltLight.copy(alpha = 0.55f)
            else -> TeslaSemanticColors.strongBorder
        },
        animationSpec = tween(350),
        label = "DialBorder"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "DialOrbit")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing)
        ),
        label = "DialOrbitAngle"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "DialPressScale"
    )

    Box(
        modifier = modifier.size(196.dp),
        contentAlignment = Alignment.Center
    ) {
        // Subtle radial ambient glow
        Box(
            modifier = Modifier
                .size(192.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isRunning || isStarting) 0.24f else 0.10f),
                            accentColor.copy(alpha = 0.04f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        // Precision machined outer bezel ring & active orbit arc
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
        ) {
            val ringDiameter = 178.dp.toPx()
            val ringTopLeft = Offset(
                (size.width - ringDiameter) / 2f,
                (size.height - ringDiameter) / 2f
            )
            drawCircle(
                color = TeslaSemanticColors.hairlineBorder,
                radius = ringDiameter / 2f,
                style = Stroke(width = 1.dp.toPx())
            )
            if (isRunning || isStarting) {
                rotate(degrees = orbitAngle) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.60f to Color.Transparent,
                            0.85f to accentColor.copy(alpha = 0.55f),
                            0.97f to accentColor,
                            1.0f to Color.Transparent
                        ),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = ringTopLeft,
                        size = Size(ringDiameter, ringDiameter),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Brushed obsidian inner dial
        Surface(
            onClick = {
                if (isRunning) onStop() else if (!isStarting) onStart()
            },
            enabled = !isStarting || isRunning,
            interactionSource = interactionSource,
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, ringBorderColor),
            modifier = Modifier
                .size(164.dp)
                .scale(pressScale)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF1A1A20), Color(0xFF111115))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedContent(
                        targetState = isRunning,
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = tween(180)))
                                .togetherWith(fadeOut(tween(140)) + scaleOut(targetScale = 0.85f, animationSpec = tween(140)))
                        },
                        label = "DialIcon"
                    ) { activeNow ->
                        Icon(
                            imageVector = if (activeNow) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (activeNow) "Detener proyección" else "Iniciar proyección",
                            tint = if (activeNow) TeslaSemanticColors.crimson else TeslaSemanticColors.accentCobaltLight,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isRunning) "DETENER" else "INICIAR",
                        style = MaterialTheme.typography.titleMedium.copy(
                            letterSpacing = 1.6.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = TeslaSemanticColors.textPrimary,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            isConnectedToCar -> TeslaSemanticColors.signalGreen
                            isRunning || isStarting -> TeslaSemanticColors.accentCobaltLight
                            else -> TeslaSemanticColors.textMuted
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Clean horizontal cockpit dock presenting the Tesla browser URL with 1-tap copy and optional pairing action.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CockpitUrlDock(
    url: String,
    statusText: String,
    statusColor: Color,
    canPairCar: Boolean,
    onCopyUrl: (String) -> Unit,
    onOpenPairWindow: () -> Unit,
    quickActionLabel: String? = null,
    onQuickAction: (() -> Unit)? = null,
    previewLabel: String? = null,
    onOpenPreview: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    TeslaGroupedCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = url.isNotBlank()) { onCopyUrl(url) }
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (url.isNotBlank()) "URL EN TESLA" else "CONFIGURAR HUB",
                    style = MaterialTheme.typography.labelSmall,
                    color = TeslaSemanticColors.textMuted,
                    modifier = Modifier.weight(1f)
                )
                if (url.isNotBlank()) {
                    IconButton(
                        onClick = { onCopyUrl(url) },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copiar URL",
                            tint = TeslaSemanticColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (url.isNotBlank()) {
                Text(
                    text = url,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = TeslaSemanticColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = TeslaSemanticColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            if (canPairCar || (previewLabel != null && onOpenPreview != null) || (quickActionLabel != null && onQuickAction != null)) {
                FlowRow(
                    modifier = Modifier.padding(top = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (previewLabel != null && onOpenPreview != null) {
                        OutlinedButton(
                            onClick = onOpenPreview,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInBrowser,
                                contentDescription = null,
                                tint = TeslaSemanticColors.accentCobaltLight,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = previewLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = TeslaSemanticColors.textPrimary
                            )
                        }
                    }
                    if (canPairCar) {
                        OutlinedButton(
                            onClick = onOpenPairWindow,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaSemanticColors.strongBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = TeslaSemanticColors.accentCobaltLight,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "+ Vincular coche",
                                style = MaterialTheme.typography.labelLarge,
                                color = TeslaSemanticColors.textPrimary
                            )
                        }
                    }
                    if (quickActionLabel != null && onQuickAction != null) {
                        TextButton(
                            onClick = onQuickAction,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = TeslaSemanticColors.accentCobaltLight
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Text(
                                text = quickActionLabel,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact side-by-side quick shortcut tile for the home screen.
 */
@Composable
fun QuickActionTile(
    icon: ImageVector,
    title: String,
    value: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = TeslaSemanticColors.accentCobaltLight
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "TileScale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(16.dp),
        color = TeslaSemanticColors.surfaceCardFrosted,
        border = BorderStroke(1.dp, TeslaSemanticColors.hairlineBorder),
        modifier = modifier
            .defaultMinSize(minHeight = 68.dp)
            .scale(scale)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isActive) accentColor.copy(alpha = 0.16f)
                        else TeslaSemanticColors.surfaceElevatedFrosted
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isActive) accentColor else TeslaSemanticColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TeslaSemanticColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isActive) accentColor else TeslaSemanticColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Quiet uppercase instrument section header.
 */
@Composable
fun TeslaSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = TeslaSemanticColors.textMuted,
        modifier = modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp)
    )
}

/**
 * Flat OLED card with crisp 1dp hairline border.
 */
@Composable
fun TeslaGroupedCard(
    modifier: Modifier = Modifier,
    borderColor: Color = TeslaSemanticColors.hairlineBorder,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f)),
        shape = RoundedCornerShape(18.dp),
        color = TeslaSemanticColors.surfaceCardFrosted,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(content = content)
    }
}

/**
 * Recessed cockpit segmented control for 2-3 mutually exclusive choices.
 */
@Composable
fun <T> TeslaSegmentedSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = TeslaSemanticColors.surfaceTrack,
        border = BorderStroke(1.dp, TeslaSemanticColors.hairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) TeslaSemanticColors.surfaceElevated else Color.Transparent,
                    animationSpec = tween(180),
                    label = "SegmentBg"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) TeslaSemanticColors.strongBorder else Color.Transparent,
                    animationSpec = tween(180),
                    label = "SegmentBorder"
                )
                Surface(
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(9.dp),
                    color = bgColor,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) TeslaSemanticColors.textPrimary else TeslaSemanticColors.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean switch row for grouped settings cards.
 */
@Composable
fun TeslaSettingSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TeslaSemanticColors.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TeslaSemanticColors.textSecondary
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TeslaSemanticColors.textPrimary,
                checkedTrackColor = TeslaSemanticColors.accentCobalt,
                uncheckedThumbColor = TeslaSemanticColors.textSecondary,
                uncheckedTrackColor = TeslaSemanticColors.surfaceElevated,
                uncheckedBorderColor = TeslaSemanticColors.strongBorder
            )
        )
    }
}

/**
 * Minimal flat chip for compact multi-option grids (resolution, DPI, Bluetooth devices).
 */
@Composable
fun TeslaCompactChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) TeslaSemanticColors.accentCobaltContainer else TeslaSemanticColors.surfaceTrack,
        border = BorderStroke(
            1.dp,
            if (selected) TeslaSemanticColors.accentCobaltLight.copy(alpha = 0.65f)
            else TeslaSemanticColors.hairlineBorder
        ),
        modifier = modifier.defaultMinSize(minHeight = 38.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) TeslaSemanticColors.textPrimary else TeslaSemanticColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact live permissions health strip.
 * On Home (`showOnlyMissing = true`) it disappears entirely once all checks pass.
 * On Settings (`showOnlyMissing = false`) it collapses to one green row when all checks pass.
 */
@Composable
fun PermissionsStripCard(
    items: List<PermissionCheckItem>,
    showOnlyMissing: Boolean,
    onAction: (PermissionAction) -> Unit,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = !showOnlyMissing
) {
    val missingItems = remember(items) { items.filter { !it.isGranted } }
    val allGranted = missingItems.isEmpty()
    val hasRequiredMissing = missingItems.any { it.severity == PermissionSeverity.REQUIRED }
    val grantedCount = items.size - missingItems.size
    var expanded by rememberSaveable(allGranted, showOnlyMissing) {
        mutableStateOf(if (allGranted) false else initiallyExpanded)
    }
    val displayedItems = if (showOnlyMissing) missingItems else items

    if (showOnlyMissing && allGranted) return

    val statusColor = when {
        allGranted -> TeslaSemanticColors.signalGreen
        hasRequiredMissing -> TeslaSemanticColors.crimson
        else -> TeslaSemanticColors.warning
    }

    val borderColor = when {
        allGranted -> TeslaSemanticColors.signalGreen.copy(alpha = 0.35f)
        hasRequiredMissing -> TeslaSemanticColors.crimson.copy(alpha = 0.45f)
        else -> TeslaSemanticColors.warning.copy(alpha = 0.45f)
    }

    TeslaGroupedCard(
        modifier = modifier,
        borderColor = borderColor
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (allGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (allGranted) {
                        "Permisos · $grantedCount/${items.size} activos"
                    } else {
                        "${missingItems.size} ${if (missingItems.size == 1) "permiso pendiente" else "permisos pendientes"}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = TeslaSemanticColors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Contraer" else "Expandir",
                    tint = TeslaSemanticColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    displayedItems.forEach { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = TeslaSemanticColors.surfaceTrack
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                item.isGranted -> TeslaSemanticColors.signalGreen
                                                item.severity == PermissionSeverity.REQUIRED -> TeslaSemanticColors.crimson
                                                else -> TeslaSemanticColors.warning
                                            }
                                        )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TeslaSemanticColors.textPrimary
                                    )
                                    Text(
                                        text = item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TeslaSemanticColors.textSecondary
                                    )
                                }
                                if (!item.isGranted) {
                                    Surface(
                                        onClick = { onAction(item.action) },
                                        shape = RoundedCornerShape(999.dp),
                                        color = TeslaSemanticColors.accentCobalt,
                                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = item.actionLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = TeslaSemanticColors.textPrimary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Minimal bottom navigation bar with a subtle top cobalt bar indicator.
 */
@Composable
fun TeslaBottomBar(
    selectedIndex: Int,
    items: List<Pair<String, ImageVector>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = TeslaSemanticColors.navBar
    ) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = TeslaSemanticColors.hairlineBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .defaultMinSize(minHeight = 62.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, (label, icon) ->
                    val isSelected = index == selectedIndex
                    val tint by animateColorAsState(
                        targetValue = if (isSelected) TeslaSemanticColors.textPrimary else TeslaSemanticColors.textMuted,
                        animationSpec = tween(180),
                        label = "BottomTabTint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(index) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(
                                    if (isSelected) TeslaSemanticColors.accentCobaltLight else Color.Transparent
                                )
                        )
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(21.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
