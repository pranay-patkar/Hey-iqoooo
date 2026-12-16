package com.heyiq.overlay

import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.heyiq.agent.PillUiState
import com.heyiq.agent.PillVisualMode
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.IqLogoMark
import com.heyiq.ui.theme.IqooYellow

private val AuroraGold = Color(0xFFFFD100)
private val RichAmber = Color(0xFFFF7A00)
private val HotWhiteGold = Color(0xFFFFF5C0)
private val DeepGold = Color(0xFFD98200)
private val ObsidianGlass = Color(0xEE101014)

private val AURORA_GOLD_COLORS = intArrayOf(
    AuroraGold.toArgb(),
    HotWhiteGold.toArgb(),
    RichAmber.toArgb(),
    Color.Transparent.toArgb(),
    DeepGold.toArgb(),
    AuroraGold.toArgb(),
    HotWhiteGold.toArgb(),
    Color.Transparent.toArgb(),
    AuroraGold.toArgb()
)

private val AURORA_GOLD_STOPS = floatArrayOf(
    0.00f,
    0.10f,
    0.22f,
    0.36f,
    0.50f,
    0.64f,
    0.76f,
    0.88f,
    1.00f
)

/**
 * Flagship full-screen wake UI with diffused Gaussian-blurred liquid-gold screen edge glow,
 * smooth 550ms ignition entrance, and emerging obsidian-glass bottom assistant capsule.
 */
@Composable
fun WakeOverlayUi(
    state: PillUiState,
    visible: Boolean,
    onCapsuleTap: () -> Unit,
    onDismiss: () -> Unit
) {
    // Guarantees the ignition entrance and spring capsule rise play even when mounted with visible=true
    var hasEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        hasEntered = true
    }
    val effectiveVisible = visible && hasEntered

    val infiniteTransition = rememberInfiniteTransition(label = "liquidGoldWake")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auroraSweepAngle"
    )
    val auraPulse by infiniteTransition.animateFloat(
        initialValue = 0.80f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auroraBreathPulse"
    )

    // Ignition & exit envelope (0ms -> 520ms smooth bloom; 240ms clean fade-out)
    val ignitionProgress by animateFloatAsState(
        targetValue = if (effectiveVisible) 1f else 0f,
        animationSpec = if (effectiveVisible) {
            tween(durationMillis = 520, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 240, easing = FastOutSlowInEasing)
        },
        label = "ignitionEnvelope"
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
        // 1. Two-pass Gaussian-blurred Aurora Gold screen edge glow (no hard boxy borders)
        if (ignitionProgress > 0.01f) {
            LiquidGoldEdgeGlow(
                sweepAngle = sweepAngle,
                auraPulse = auraPulse,
                ignitionProgress = ignitionProgress
            )
        }

        // 2. Flagship emerging obsidian-glass bottom assistant capsule
        AnimatedVisibility(
            visible = effectiveVisible,
            enter = slideInVertically(
                initialOffsetY = { fullHeight -> fullHeight + (fullHeight / 3) },
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = 320f
                )
            ) + scaleIn(
                initialScale = 0.86f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = 320f
                )
            ) + fadeIn(tween(durationMillis = 260, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(
                targetOffsetY = { fullHeight -> fullHeight },
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            ) + scaleOut(
                targetScale = 0.90f,
                animationSpec = tween(durationMillis = 220)
            ) + fadeOut(tween(durationMillis = 220)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 22.dp)
        ) {
            EmergingAssistantCapsule(
                state = state,
                sweepAngle = sweepAngle,
                auraPulse = auraPulse,
                ignitionProgress = ignitionProgress,
                isAudioActive = isAudioActive,
                onClick = onCapsuleTap
            )
        }
    }
}

@Composable
private fun LiquidGoldEdgeGlow(
    sweepAngle: Float,
    auraPulse: Float,
    ignitionProgress: Float
) {
    val density = LocalDensity.current
    val ambientBlur = remember(density) {
        BlurMaskFilter(with(density) { 32.dp.toPx() }.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val rimBlur = remember(density) {
        BlurMaskFilter(with(density) { 10.dp.toPx() }.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val flareBlur = remember(density) {
        BlurMaskFilter(with(density) { 24.dp.toPx() }.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }

    val ambientPaint = remember(ambientBlur) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = ambientBlur
        }
    }
    val rimPaint = remember(rimBlur) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = rimBlur
        }
    }
    val bottomFlarePaint = remember(flareBlur) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            maskFilter = flareBlur
        }
    }

    val matrix = remember { Matrix() }
    val perimeterRect = remember { RectF() }
    var cachedAmbientSize by remember { mutableStateOf(Pair(-1f, -1f)) }
    var cachedAmbientShader by remember { mutableStateOf<SweepGradient?>(null) }
    var cachedRimSize by remember { mutableStateOf(Pair(-1f, -1f)) }
    var cachedRimShader by remember { mutableStateOf<SweepGradient?>(null) }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 8.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val scale = 0.97f + (0.03f * ignitionProgress)
                scaleX = scale
                scaleY = scale
                alpha = ignitionProgress
            }
    ) {
        // Pass 1: Wide, ultra-soft outer ambient aurora glow (stroke = 28dp, blur = 32dp, alpha = 0.55f)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier)
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas

            val cx = size.width / 2f
            val cy = size.height / 2f
            val cornerPx = 36.dp.toPx()
            val strokePx = 28.dp.toPx()

            val shader = if (cachedAmbientSize.first == size.width &&
                cachedAmbientSize.second == size.height &&
                cachedAmbientShader != null
            ) {
                cachedAmbientShader!!
            } else {
                SweepGradient(cx, cy, AURORA_GOLD_COLORS, AURORA_GOLD_STOPS).also {
                    cachedAmbientSize = size.width to size.height
                    cachedAmbientShader = it
                }
            }
            matrix.reset()
            matrix.setRotate(sweepAngle, cx, cy)
            shader.setLocalMatrix(matrix)

            ambientPaint.shader = shader
            ambientPaint.strokeWidth = strokePx
            ambientPaint.alpha = (0.55f * auraPulse * ignitionProgress * 255f)
                .toInt()
                .coerceIn(0, 255)

            // Slightly bleed off the outer screen bezel so corners are silky and never sharp
            val inset = -2.dp.toPx()
            perimeterRect.set(inset, inset, size.width - inset, size.height - inset)

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRoundRect(perimeterRect, cornerPx, cornerPx, ambientPaint)

                // Soft bottom-center ignition bloom that settles into a gentle base aura
                val flareStrength = ((1f - (ignitionProgress * 0.55f)) * auraPulse).coerceIn(0f, 1f)
                val flareRadius = (size.width * 0.62f).coerceAtLeast(1f)
                bottomFlarePaint.shader = android.graphics.RadialGradient(
                    cx,
                    size.height + 12.dp.toPx(),
                    flareRadius,
                    intArrayOf(
                        HotWhiteGold.copy(alpha = 0.42f * flareStrength).toArgb(),
                        AuroraGold.copy(alpha = 0.24f * flareStrength).toArgb(),
                        Color.Transparent.toArgb()
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.nativeCanvas.drawCircle(cx, size.height + 12.dp.toPx(), flareRadius, bottomFlarePaint)
            }
        }

        // Pass 2: Tighter, brighter inner rim shimmer (stroke = 6dp, blur = 10dp, alpha = 0.85f)
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas

            val cx = size.width / 2f
            val cy = size.height / 2f
            val cornerPx = 36.dp.toPx()
            val strokePx = 6.dp.toPx()

            val shader = if (cachedRimSize.first == size.width &&
                cachedRimSize.second == size.height &&
                cachedRimShader != null
            ) {
                cachedRimShader!!
            } else {
                SweepGradient(cx, cy, AURORA_GOLD_COLORS, AURORA_GOLD_STOPS).also {
                    cachedRimSize = size.width to size.height
                    cachedRimShader = it
                }
            }
            matrix.reset()
            matrix.setRotate((sweepAngle * 1.18f + 52f) % 360f, cx, cy)
            shader.setLocalMatrix(matrix)

            rimPaint.shader = shader
            rimPaint.strokeWidth = strokePx
            rimPaint.alpha = (0.85f * auraPulse * ignitionProgress * 255f)
                .toInt()
                .coerceIn(0, 255)

            val inset = 1.dp.toPx()
            perimeterRect.set(inset, inset, size.width - inset, size.height - inset)

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRoundRect(perimeterRect, cornerPx, cornerPx, rimPaint)
            }
        }
    }
}

@Composable
private fun EmergingAssistantCapsule(
    state: PillUiState,
    sweepAngle: Float,
    auraPulse: Float,
    ignitionProgress: Float,
    isAudioActive: Boolean,
    onClick: () -> Unit
) {
    val density = LocalDensity.current
    val capsuleShape = RoundedCornerShape(30.dp)
    val haloBlur = remember(density) {
        BlurMaskFilter(with(density) { 18.dp.toPx() }.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val rimGlowBlur = remember(density) {
        BlurMaskFilter(with(density) { 5.dp.toPx() }.coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    val haloPaint = remember(haloBlur) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = haloBlur
        }
    }
    val rimGlowPaint = remember(rimGlowBlur) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            maskFilter = rimGlowBlur
        }
    }
    val matrix = remember { Matrix() }
    val capsuleRect = remember { RectF() }
    var cachedCapsuleSize by remember { mutableStateOf(Pair(-1f, -1f)) }
    var cachedCapsuleShader by remember { mutableStateOf<SweepGradient?>(null) }

    val logoScale by animateFloatAsState(
        targetValue = if (isAudioActive) 1.0f else 0.96f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 360f),
        label = "capsuleLogoPulse"
    )

    Box(
        modifier = Modifier
            .widthIn(min = 280.dp, max = 380.dp)
            .fillMaxWidth()
            .drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind

                val cx = size.width / 2f
                val cy = size.height / 2f
                val cornerPx = 30.dp.toPx()
                capsuleRect.set(0f, 0f, size.width, size.height)

                val shader = if (cachedCapsuleSize.first == size.width &&
                    cachedCapsuleSize.second == size.height &&
                    cachedCapsuleShader != null
                ) {
                    cachedCapsuleShader!!
                } else {
                    SweepGradient(cx, cy, AURORA_GOLD_COLORS, AURORA_GOLD_STOPS).also {
                        cachedCapsuleSize = size.width to size.height
                        cachedCapsuleShader = it
                    }
                }
                matrix.reset()
                matrix.setRotate(sweepAngle, cx, cy)
                shader.setLocalMatrix(matrix)

                // Diffused golden outer bloom around capsule (zero hard boxy edges)
                haloPaint.shader = shader
                haloPaint.strokeWidth = 12.dp.toPx()
                haloPaint.alpha = (0.48f * auraPulse * ignitionProgress * 255f)
                    .toInt()
                    .coerceIn(0, 255)

                rimGlowPaint.shader = shader
                rimGlowPaint.strokeWidth = 3.dp.toPx()
                rimGlowPaint.alpha = (0.90f * auraPulse * ignitionProgress * 255f)
                    .toInt()
                    .coerceIn(0, 255)

                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRoundRect(capsuleRect, cornerPx, cornerPx, haloPaint)
                    canvas.nativeCanvas.drawRoundRect(capsuleRect, cornerPx, cornerPx, rimGlowPaint)
                }
            }
            .clip(capsuleShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xF217171C),
                        ObsidianGlass
                    )
                )
            )
            .border(
                width = 0.8.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        HotWhiteGold.copy(alpha = 0.36f),
                        AuroraGold.copy(alpha = 0.14f),
                        RichAmber.copy(alpha = 0.28f)
                    )
                ),
                shape = capsuleShape
            )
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
                size = 42.dp,
                glowing = true,
                modifier = Modifier.graphicsLayer {
                    scaleX = logoScale
                    scaleY = logoScale
                }
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.headline,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = HotWhiteGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                AnimatedContent(
                    targetState = state.detail,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "capsuleDetailCrossfade"
                ) { detailText ->
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrispWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
            val color = if (index % 2 == 0) IqooYellow else HotWhiteGold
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
