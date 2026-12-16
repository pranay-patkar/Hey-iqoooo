package com.heyiq.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heyiq.agent.PillUiState
import com.heyiq.agent.PillVisualMode
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.IqLogoMark
import com.heyiq.ui.theme.IqooYellow
import kotlin.math.max

private val GoldBright = Color(0xFFFFD100)
private val GoldAmber = Color(0xFFFFA800)
private val GoldHighlight = Color(0xFFFFF2A6)
private val ObsidianCapsule = Color(0xFF111114)

/**
 * Full-screen wake UI rendered inside WindowManager (when unlocked) or WakeScreenActivity
 * (when locked/screen off). Draws an animated golden-yellow 4-edge glow around the entire
 * screen perimeter and slides a glowing obsidian capsule smoothly up from the bottom edge.
 */
@Composable
fun WakeOverlayUi(
    state: PillUiState,
    visible: Boolean,
    onCapsuleTap: () -> Unit,
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wakeScreenGlow")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "edgeSweepAngle"
    )
    val auraPulse by infiniteTransition.animateFloat(
        initialValue = 0.74f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "edgeAuraPulse"
    )

    val isAudioActive = state.mode == PillVisualMode.GREETING ||
        state.mode == PillVisualMode.LISTENING ||
        state.mode == PillVisualMode.EXECUTING ||
        state.mode == PillVisualMode.SPEAKING

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        // 1. Full-screen 4-edge animated golden-yellow glow frame
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize()
        ) {
            FullScreenGoldenEdgeGlow(
                sweepAngle = sweepAngle,
                auraPulse = auraPulse
            )
        }

        // 2. Emerging bottom assistant capsule
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                initialOffsetY = { fullHeight -> fullHeight },
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = 340f
                )
            ) + scaleIn(
                initialScale = 0.90f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = 340f
                )
            ) + fadeIn(tween(180)),
            exit = slideOutVertically(
                targetOffsetY = { fullHeight -> fullHeight },
                animationSpec = tween(200)
            ) + fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 22.dp)
        ) {
            EmergingAssistantCapsule(
                state = state,
                sweepAngle = sweepAngle,
                auraPulse = auraPulse,
                isAudioActive = isAudioActive,
                onClick = onCapsuleTap
            )
        }
    }
}

@Composable
private fun FullScreenGoldenEdgeGlow(
    sweepAngle: Float,
    auraPulse: Float
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val featherPx = 32.dp.toPx()
        val bottomFeatherPx = 40.dp.toPx()

        // Top edge inward glow
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    GoldBright.copy(alpha = 0.56f * auraPulse),
                    GoldAmber.copy(alpha = 0.20f * auraPulse),
                    Color.Transparent
                ),
                startY = 0f,
                endY = featherPx
            ),
            topLeft = Offset.Zero,
            size = Size(size.width, featherPx)
        )

        // Bottom edge inward glow
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    GoldAmber.copy(alpha = 0.22f * auraPulse),
                    GoldBright.copy(alpha = 0.64f * auraPulse)
                ),
                startY = size.height - bottomFeatherPx,
                endY = size.height
            ),
            topLeft = Offset(0f, size.height - bottomFeatherPx),
            size = Size(size.width, bottomFeatherPx)
        )

        // Left edge inward glow
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    GoldBright.copy(alpha = 0.48f * auraPulse),
                    GoldAmber.copy(alpha = 0.16f * auraPulse),
                    Color.Transparent
                ),
                startX = 0f,
                endX = featherPx
            ),
            topLeft = Offset.Zero,
            size = Size(featherPx, size.height)
        )

        // Right edge inward glow
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    GoldAmber.copy(alpha = 0.16f * auraPulse),
                    GoldBright.copy(alpha = 0.48f * auraPulse)
                ),
                startX = size.width - featherPx,
                endX = size.width
            ),
            topLeft = Offset(size.width - featherPx, 0f),
            size = Size(featherPx, size.height)
        )

        // Rotating sweep-gradient crisp golden frame around all 4 outer screen edges
        val borderWidth = 5.dp.toPx()
        val innerCut = Path().apply {
            addRect(
                androidx.compose.ui.geometry.Rect(
                    left = borderWidth,
                    top = borderWidth,
                    right = size.width - borderWidth,
                    bottom = size.height - borderWidth
                )
            )
        }
        val framePath = Path().apply {
            op(
                Path().apply {
                    addRect(
                        androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)
                    )
                },
                innerCut,
                androidx.compose.ui.graphics.PathOperation.Difference
            )
        }
        val sweepBrush = Brush.sweepGradient(
            colors = listOf(GoldBright, GoldAmber, GoldHighlight, GoldBright),
            center = Offset(size.width / 2f, size.height / 2f)
        )
        clipPath(framePath) {
            rotate(degrees = sweepAngle, pivot = Offset(size.width / 2f, size.height / 2f)) {
                drawCircle(
                    brush = sweepBrush,
                    radius = max(size.width, size.height),
                    center = Offset(size.width / 2f, size.height / 2f)
                )
            }
        }
    }
}

@Composable
private fun EmergingAssistantCapsule(
    state: PillUiState,
    sweepAngle: Float,
    auraPulse: Float,
    isAudioActive: Boolean,
    onClick: () -> Unit
) {
    val outerShape = RoundedCornerShape(30.dp)
    val innerShape = RoundedCornerShape(28.dp)

    Box(
        modifier = Modifier
            .widthIn(min = 280.dp, max = 380.dp)
            .fillMaxWidth()
            .shadow(
                elevation = 22.dp,
                shape = outerShape,
                ambientColor = GoldBright,
                spotColor = GoldAmber
            )
            .drawBehind {
                val cornerPx = 30.dp.toPx()
                val radius = CornerRadius(cornerPx, cornerPx)

                // Soft outer golden halo rings around the emerging capsule
                drawRoundRect(
                    color = GoldBright.copy(alpha = 0.16f * auraPulse),
                    cornerRadius = CornerRadius(cornerPx + 7.dp.toPx(), cornerPx + 7.dp.toPx()),
                    style = Stroke(width = 10.dp.toPx())
                )
                drawRoundRect(
                    color = GoldAmber.copy(alpha = 0.28f * auraPulse),
                    cornerRadius = CornerRadius(cornerPx + 3.dp.toPx(), cornerPx + 3.dp.toPx()),
                    style = Stroke(width = 5.dp.toPx())
                )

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
                    colors = listOf(GoldBright, GoldAmber, GoldHighlight, GoldBright),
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            IqLogoMark(
                size = 40.dp,
                glowing = true
            )

            Spacer(modifier = Modifier.width(12.dp))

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
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = state.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CrispWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            GoldenAudioWaveform(active = isAudioActive)
        }
    }
}

@Composable
private fun GoldenAudioWaveform(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "wakeWaveform")

    val bar1 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1.00f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 340, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wfBar1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 0.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wfBar2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wfBar3"
    )
    val bar4 by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 460, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wfBar4"
    )

    val levels = if (active) {
        listOf(bar1, bar2, bar3, bar4)
    } else {
        listOf(0.28f, 0.44f, 0.36f, 0.24f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
        modifier = Modifier.height(24.dp)
    ) {
        levels.forEachIndexed { index, level ->
            val color = if (index % 2 == 0) IqooYellow else GoldHighlight
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((22f * level).dp.coerceAtLeast(5.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) color else IqooYellow.copy(alpha = 0.55f))
            )
        }
    }
}
