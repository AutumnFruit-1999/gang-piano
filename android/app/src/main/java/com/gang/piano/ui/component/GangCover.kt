package com.gang.piano.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import coil3.compose.AsyncImage
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Radius

private val CoverShape =
    androidx.compose.foundation.shape
        .RoundedCornerShape(Radius.sm)

/** 封面图：8dp 圆角 + 占位 + 加载失败态。 */
@Composable
fun GangCover(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    if (imageUrl.isNullOrBlank()) {
        CoverPlaceholder(modifier)
    } else {
        AsyncImage(
            model = imageUrl,
            contentDescription = contentDescription,
            modifier =
                modifier
                    .clip(CoverShape)
                    .aspectRatio(1f),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun CoverPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .clip(CoverShape)
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "🎹",
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}

@Preview(name = "GangCover 明（占位）")
@Composable
private fun GangCoverLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangCover(
            imageUrl = null,
            contentDescription = "封面",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Preview(name = "GangCover 暗（占位）")
@Composable
private fun GangCoverDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangCover(
            imageUrl = null,
            contentDescription = "封面",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
