package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/** 线性进度条，统一品牌色。 */
@Composable
fun GangLinearProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

/** 不定量线性进度（加载中）。 */
@Composable
fun GangLinearProgressIndeterminate(modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

/** 环形加载指示器。 */
@Composable
fun GangCircularProgress(modifier: Modifier = Modifier) {
    CircularProgressIndicator(
        modifier = modifier.size(SPINNER_SIZE),
        color = MaterialTheme.colorScheme.primary,
    )
}

private val SPINNER_SIZE = 40.dp

@Preview(name = "GangProgress 明")
@Composable
private fun GangProgressLightPreview() {
    GangPianoTheme(darkTheme = false) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GangLinearProgress(progress = { 0.6f })
            Spacer(Modifier.height(Space.lg))
            GangLinearProgressIndeterminate()
            Spacer(Modifier.height(Space.lg))
            GangCircularProgress()
        }
    }
}

@Preview(name = "GangProgress 暗")
@Composable
private fun GangProgressDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GangLinearProgress(progress = { 0.3f })
            Spacer(Modifier.height(Space.lg))
            GangCircularProgress()
        }
    }
}
