package com.heyiq.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.heyiq.R

val LogoDarkBackground = Color(0xFF09090B)

/**
 * Official Hey iQ logo mark (#09090B dark background with metallic-gold iQ + waveform).
 */
@Composable
fun IqLogoMark(
    size: Dp = 40.dp,
    glowing: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = LogoDarkBackground,
        border = BorderStroke(
            width = if (glowing) 1.4.dp else 1.dp,
            color = if (glowing) IqooYellow.copy(alpha = 0.78f) else HairlineBorder
        ),
        modifier = modifier
            .size(size)
            .then(
                if (glowing) {
                    Modifier.shadow(
                        elevation = 12.dp,
                        shape = CircleShape,
                        ambientColor = IqooYellow,
                        spotColor = IqooYellow
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(LogoDarkBackground)
                .padding(2.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.hey_iq_emblem_square),
                contentDescription = "Hey iQ logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
