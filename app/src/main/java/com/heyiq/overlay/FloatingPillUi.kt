package com.heyiq.overlay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heyiq.agent.PillUiState
import com.heyiq.agent.PillVisualMode
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.ElevatedDarkCard
import com.heyiq.ui.theme.HairlineBorder
import com.heyiq.ui.theme.IqooYellow
import com.heyiq.ui.theme.MutedGray

/**
 * Origin Island / Dynamic Island glossy black floating pill with animated yellow glow ring
 * when awake or listening, and smooth spring expand/collapse.
 */
@Composable
fun FloatingPillUi(
    state: PillUiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onVoiceTap: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onDismissService: () -> Unit
) {
    val isListening = state.mode == PillVisualMode.LISTENING
    val isExecuting = state.mode == PillVisualMode.EXECUTING
    val isThermalAlert = state.mode == PillVisualMode.THERMAL_ALERT
    val isAwake = isListening || isExecuting || isThermalAlert

    val pulseTransition = rememberInfiniteTransition(label = "pillGlow")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val borderColor by animateColorAsState(
        targetValue = when {
            isListening -> IqooYellow.copy(alpha = pulseAlpha)
            isThermalAlert -> IqooYellow.copy(alpha = pulseAlpha)
            isExecuting -> IqooYellow.copy(alpha = 0.85f)
            else -> HairlineBorder
        },
        animationSpec = tween(durationMillis = 220),
        label = "pillBorder"
    )

    val capsuleShape = RoundedCornerShape(if (expanded) 26.dp else 999.dp)
    val glossyBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF19191E),
            Color(0xFF08080A)
        )
    )

    Surface(
        shape = capsuleShape,
        color = Color.Transparent,
        border = BorderStroke(if (isAwake) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .widthIn(min = 186.dp, max = if (expanded) 316.dp else 258.dp)
            .shadow(
                elevation = if (isAwake) 18.dp else 12.dp,
                shape = capsuleShape,
                ambientColor = if (isAwake) IqooYellow else Color.Black,
                spotColor = if (isAwake) IqooYellow else Color.Black
            )
            .clip(capsuleShape)
            .background(glossyBrush)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .clickable(onClick = onToggleExpand)
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = 14.dp,
                vertical = if (expanded) 13.dp else 10.dp
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isThermalAlert) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Heat warning",
                            tint = IqooYellow,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isListening -> IqooYellow.copy(alpha = pulseAlpha)
                                        isExecuting -> IqooYellow
                                        else -> IqooYellow.copy(alpha = 0.75f)
                                    }
                                )
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column {
                        Text(
                            text = state.headline,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (isAwake) IqooYellow else CrispWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (isListening) IqooYellow else ElevatedDarkCard)
                        .clickable(onClick = onVoiceTap)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Ask Hey iQ",
                        tint = if (isListening) CarbonBlack else IqooYellow,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (expanded) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    QuickPillAction(
                        label = "DND",
                        onClick = { onQuickCommand("turn on DND") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickPillAction(
                        label = "Temp",
                        onClick = { onQuickCommand("check battery temperature") },
                        modifier = Modifier.weight(1f)
                    )
                    QuickPillAction(
                        label = "Vol 50%",
                        onClick = { onQuickCommand("set volume to 50%") },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(
                        text = "Drag anywhere · Tap to collapse",
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedGray
                    )
                    IconButton(
                        onClick = onDismissService,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hide floating pill",
                            tint = MutedGray,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPillAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = ElevatedDarkCard,
            contentColor = CrispWhite
        ),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
