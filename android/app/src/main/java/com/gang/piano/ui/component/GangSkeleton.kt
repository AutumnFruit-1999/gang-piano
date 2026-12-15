package com.gang.piano.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/** 骨架屏占位条，带 alpha 脉冲动画。 */
@Composable
fun GangSkeleton(
    modifier: Modifier = Modifier,
    width: Dp = Dp.Unspecified,
    height: Dp = 16.dp,
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.7f,
        animationSpec =
            infiniteRepeatable(
                tween(durationMillis = PULSE_DURATION_MS, easing = LinearEasing),
                RepeatMode.Reverse,
            ),
        label = "skeletonAlpha",
    )

    val widthModifier = if (width != Dp.Unspecified) Modifier.width(width) else Modifier.fillMaxWidth()

    Box(
        modifier =
            modifier
                .then(widthModifier)
                .height(height)
                .clip(MaterialTheme.shapes.small)
                .graphicsLayer { this.alpha = alpha }
                .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

private const val PULSE_DURATION_MS = 800

@Preview(name = "GangSkeleton 明")
@Composable
private fun GangSkeletonLightPreview() {
    GangPianoTheme(darkTheme = false) {
        Column {
            GangSkeleton(height = 20.dp)
            Spacer(Modifier.height(Space.sm))
            GangSkeleton(width = 200.dp, height = 14.dp)
            Spacer(Modifier.height(Space.sm))
            GangSkeleton(width = 150.dp, height = 14.dp)
        }
    }
}

@Preview(name = "GangSkeleton 暗")
@Composable
private fun GangSkeletonDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        Column {
            GangSkeleton(height = 20.dp)
            Spacer(Modifier.height(Space.sm))
            GangSkeleton(width = 200.dp, height = 14.dp)
        }
    }
}
