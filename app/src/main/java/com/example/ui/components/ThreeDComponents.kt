package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Modern 3D extruded & glass-bordered tactile surface with specular top-left edge
 * and subtle interactive tilt support.
 */
@Composable
fun Tactile3DCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    bevelColor: Color = lerp(containerColor, Color.Black, 0.28f),
    highlightColor: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.42f),
    bevelDepth: Dp = 6.dp,
    enableInteractiveTilt: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    var targetRotX by remember { mutableFloatStateOf(0f) }
    var targetRotY by remember { mutableFloatStateOf(0f) }

    val rotX by animateFloatAsState(
        targetValue = targetRotX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tiltX"
    )
    val rotY by animateFloatAsState(
        targetValue = targetRotY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "tiltY"
    )
    val density = LocalDensity.current.density

    val tiltModifier = if (enableInteractiveTilt) {
        Modifier
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        targetRotX = 0f
                        targetRotY = 0f
                    },
                    onDragCancel = {
                        targetRotX = 0f
                        targetRotY = 0f
                    }
                ) { change, dragAmount ->
                    change.consume()
                    targetRotY = (targetRotY + dragAmount.x * 0.08f).coerceIn(-7f, 7f)
                    targetRotX = (targetRotX - dragAmount.y * 0.08f).coerceIn(-7f, 7f)
                }
            }
            .graphicsLayer {
                rotationX = rotX
                rotationY = rotY
                cameraDistance = 12f * density
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(tiltModifier)
            .padding(bottom = bevelDepth)
    ) {
        // 3D Bottom extrusion lip
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = bevelDepth)
                .shadow(
                    elevation = 10.dp,
                    shape = shape,
                    ambientColor = bevelColor,
                    spotColor = bevelColor
                )
                .clip(shape)
                .background(bevelColor)
        )

        // Elevated top face with specular rim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lerp(containerColor, Color.White, 0.08f),
                            containerColor
                        )
                    )
                )
                .border(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            highlightColor,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        )
                    ),
                    shape = shape
                )
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Physical 3D push-button that depresses into its extruded base on press.
 */
@Composable
fun Tactile3DButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    shape: Shape = RoundedCornerShape(18.dp),
    depth: Dp = 5.dp,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val currentOffsetY by animateDpAsState(
        targetValue = if (isPressed && enabled) depth - 1.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "buttonPressOffset"
    )

    val activeBg = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceVariant
    val activeBevel = if (enabled) lerp(containerColor, Color.Black, 0.35f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val activeFg = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .padding(bottom = depth)
    ) {
        // 3D base
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = depth)
                .clip(shape)
                .background(activeBevel)
        )

        // Interactive top face
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .offset(y = currentOffsetY)
                .clip(shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick
                ),
            shape = shape,
            color = Color.Transparent,
            contentColor = activeFg,
            border = BorderStroke(
                width = 1.dp,
                color = Color.White.copy(alpha = if (enabled) 0.28f else 0.08f)
            )
        ) {
            Box(
                modifier = Modifier
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lerp(activeBg, Color.White, 0.12f),
                                activeBg
                            )
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                content()
            }
        }
    }
}

/**
 * Animated 3D pulsing sphere for Voice Input with live audio RMS feedback.
 */
@Composable
fun Pulsing3DVoiceOrb(
    isListening: Boolean,
    rmsDb: Float,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voiceOrbPulse")
    val idlePulse by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val rmsScale by animateFloatAsState(
        targetValue = if (isListening) 1f + (rmsDb / 14f).coerceIn(0f, 0.45f) else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "rmsScale"
    )

    val orbColor by animateColorAsState(
        targetValue = if (isListening) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.primary
        },
        label = "orbColor"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(64.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isListening) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .graphicsLayer {
                        val s = idlePulse * rmsScale
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(orbColor.copy(alpha = 0.24f))
                    .border(1.5.dp, orbColor.copy(alpha = 0.6f), CircleShape)
            )
        }

        // 3D sphere button
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(54.dp)
                .shadow(
                    elevation = if (isListening) 12.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = orbColor,
                    spotColor = orbColor
                ),
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.4f))
        ) {
            Box(
                modifier = Modifier.background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            lerp(orbColor, Color.White, 0.35f),
                            orbColor,
                            lerp(orbColor, Color.Black, 0.35f)
                        )
                    )
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
fun LanguageSelectorPill3D(
    label: String,
    languageName: String,
    isOfflineReady: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (isOfflineReady) Color(0xFF10B981)
                            else MaterialTheme.colorScheme.tertiary
                        )
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = languageName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun StatusBadge3D(
    text: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
