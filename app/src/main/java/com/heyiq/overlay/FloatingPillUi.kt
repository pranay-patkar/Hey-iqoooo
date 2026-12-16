package com.heyiq.overlay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.heyiq.agent.PillUiState
import com.heyiq.agent.PillVisualMode
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.HairlineBorder
import com.heyiq.ui.theme.IqooYellow
import com.heyiq.ui.theme.MutedGray
import kotlin.math.max

private val GoldAmber = Color(0xFFFF9900)
private val GoldHighlight = Color(0xFFFFF2A6)
private val ObsidianCapsule = Color(0xFF111114)

/**
 * Notch-style animated golden-yellow glow floating pill overlay:
 * - Standby: unobtrusive dark top capsule with a breathing yellow dot.
 * - Awake / Greeting / Listening / Speaking: smooth spring-expanded obsidian capsule
 *   with multi-layered rotating golden-yellow aura border, iQ badge, live text, and
 *   4-bar audio waveform visualizer.
 */
@Composable
fun FloatingPillUi(
    state: PillUiState,
    onToggleExpandAndListen: () -> Unit,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onVoiceTap: () -> Unit,
    onDismissActiveBar: () -> Unit
) {
    val showActiveBar = state.isAwakeBarVisible

    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        AnimatedContent(
            targetState = showActiveBar,
            transitionSpec = {
                (fadeIn(animationSpec = tween(200)) + scaleIn(
                    initialScale = 0.88f,
                    animationSpec = spring(
                        dampingRatio = 0.72f,
                        stiffness = 350f
                    )
                )) togetherWith (fadeOut(animationSpec = tween(160)) + scaleOut(
                    targetScale = 0.92f,
                    animationSpec = tween(160)
                ))
            },
            label = "notchPillTransition"
        ) { expanded ->
            if (expanded) {
                ActiveGoldenGlowNotchBar(
                    state = state,
                    onVoiceTap = onVoiceTap,
                    onDismissActiveBar = onDismissActiveBar
                )
            } else {
                StandbyNotchPill(
                    onClick = onToggleExpandAndListen
                )
            }
        }
    }
}

@Composable
private fun StandbyNotchPill(
    onClick: () -> Unit
) {
    val breatheTransition = rememberInfiniteTransition(label = "standbyDot")
    val dotAlpha by breatheTransition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "standbyAlpha"
    )

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = ObsidianCapsule.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .shadow(elevation = 10.dp, shape = RoundedCornerShape(32.dp))
            .clip(RoundedCornerShape(32.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(IqooYellow.copy(alpha = dotAlpha))
            )
            Text(
                text = "Hey iQ",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = CrispWhite
            )
        }
    }
}

@Composable
private fun ActiveGoldenGlowNotchBar(
    state: PillUiState,
    onVoiceTap: () -> Unit,
    onDismissActiveBar: () -> Unit
) {
    val isAudioActive = state.mode == PillVisualMode.GREETING ||
        state.mode == PillVisualMode.LISTENING ||
        state.mode == PillVisualMode.SPEAKING ||
        state.mode == PillVisualMode.EXECUTING

    val isThermalAlert = state.mode == PillVisualMode.THERMAL_ALERT

    val infiniteTransition = rememberInfiniteTransition(label = "goldNotchGlow")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "goldSweepAngle"
    )

    val auraPulse by infiniteTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "goldAuraPulse"
    )

    val outerShape = RoundedCornerShape(32.dp)
    val innerShape = RoundedCornerShape(30.dp)

    Box(
        modifier = Modifier
            .widthIn(min = 264.dp, max = 336.dp)
            .shadow(
                elevation = 20.dp,
                shape = outerShape,
                ambientColor = IqooYellow,
                spotColor = GoldAmber
            )
            .drawBehind {
                val cornerPx = 32.dp.toPx()
                val radius = CornerRadius(cornerPx, cornerPx)

                // Soft multi-layered outer golden-yellow halo rings
                drawRoundRect(
                    color = IqooYellow.copy(alpha = 0.14f * auraPulse),
                    cornerRadius = CornerRadius(cornerPx + 8.dp.toPx(), cornerPx + 8.dp.toPx()),
                    style = Stroke(width = 10.dp.toPx())
                )
                drawRoundRect(
                    color = GoldAmber.copy(alpha = 0.24f * auraPulse),
                    cornerRadius = CornerRadius(cornerPx + 4.dp.toPx(), cornerPx + 4.dp.toPx()),
                    style = Stroke(width = 5.dp.toPx())
                )

                // Rotating golden-yellow sweep border clipped cleanly to the rounded capsule
                val clip = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            cornerRadius = radius
                        )
                    )
                }
                val sweepBrush = Brush.sweepGradient(
                    colors = listOf(
                        IqooYellow,
                        GoldAmber,
                        GoldHighlight,
                        IqooYellow
                    ),
                    center = Offset(size.width / 2f, size.height / 2f)
                )
                clipPath(clip) {
                    rotate(degrees = sweepAngle, pivot = Offset(size.width / 2f, size.height / 2f)) {
                        drawCircle(
                            brush = sweepBrush,
                            radius = max(size.width, size.height),
                            center = Offset(size.width / 2f, size.height / 2f)
                        )
                    }
                }
            }
            .padding(2.dp)
            .clip(innerShape)
            .background(ObsidianCapsule)
            .clickable(onClick = onVoiceTap)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Left: Sleek glowing golden-yellow iQ orb/badge (tap to ask again)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .shadow(elevation = 8.dp, shape = CircleShape, spotColor = IqooYellow)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(GoldHighlight, IqooYellow, GoldAmber)
                        )
                    )
                    .clickable(onClick = onVoiceTap)
            ) {
                if (isThermalAlert) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "Heat warning",
                        tint = CarbonBlack,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = "iQ",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CarbonBlack
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Center: Live greeting, listening transcript, or spoken reply
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.headline,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = GoldHighlight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = state.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrispWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Right: Animated 4-bar golden-yellow audio waveform + subtle dismiss
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GoldenAudioWaveform(active = isAudioActive)

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismissActiveBar)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = MutedGray,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GoldenAudioWaveform(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "waveform")

    val bar1 by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.00f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 440, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar3"
    )
    val bar4 by transition.animateFloat(
        initialValue = 0.70f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar4"
    )

    val levels = if (active) {
        listOf(bar1, bar2, bar3, bar4)
    } else {
        listOf(0.28f, 0.45f, 0.36f, 0.24f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.height(22.dp)
    ) {
        levels.forEachIndexed { index, level ->
            val barColor = if (index % 2 == 0) IqooYellow else GoldHighlight
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((20f * level).dp.coerceAtLeast(5.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) barColor else IqooYellow.copy(alpha = 0.55f))
            )
        }
    }
}
