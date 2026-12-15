package com.heyiq.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heyiq.agent.PillUiState
import com.heyiq.agent.PillVisualMode
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.DarkCard
import com.heyiq.ui.theme.IqooYellow
import com.heyiq.ui.theme.MutedGray
import com.heyiq.ui.theme.ObsidianSurface

/**
 * Compact zero-interrupt Origin-style floating pill HUD supporting
 * Idle, Listening, Executing, and Thermal Alert states.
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
    val isThermalAlert = state.mode == PillVisualMode.THERMAL_ALERT
    val borderColor = when (state.mode) {
        PillVisualMode.THERMAL_ALERT -> IqooYellow
        PillVisualMode.LISTENING -> IqooYellow
        PillVisualMode.EXECUTING -> IqooYellow.copy(alpha = 0.85f)
        PillVisualMode.IDLE -> IqooYellow.copy(alpha = 0.5f)
    }
    val containerColor = if (isThermalAlert) {
        IqooYellow
    } else {
        ObsidianSurface.copy(alpha = 0.96f)
    }
    val headlineColor = if (isThermalAlert) CarbonBlack else IqooYellow
    val detailColor = if (isThermalAlert) CarbonBlack.copy(alpha = 0.85f) else CrispWhite

    Surface(
        shape = RoundedCornerShape(if (expanded) 20.dp else 999.dp),
        color = containerColor,
        border = BorderStroke(1.5.dp, borderColor),
        shadowElevation = 10.dp,
        modifier = Modifier
            .widthIn(min = 172.dp, max = if (expanded) 310.dp else 248.dp)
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
                vertical = if (expanded) 12.dp else 9.dp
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
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Thermal Alert",
                            tint = CarbonBlack,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Column {
                        Text(
                            text = state.headline,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = headlineColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = detailColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onVoiceTap,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Voice Command",
                        tint = if (isThermalAlert) CarbonBlack else IqooYellow,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (expanded) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    QuickPillAction(
                        label = "DND ON",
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
                        text = "Drag pill anywhere · Tap to collapse",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isThermalAlert) CarbonBlack.copy(alpha = 0.75f) else MutedGray
                    )
                    IconButton(
                        onClick = onDismissService,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Hide Overlay",
                            tint = if (isThermalAlert) CarbonBlack else MutedGray,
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
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = DarkCard,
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
