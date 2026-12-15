package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/** 设置页分组标题 + 内容容器。 */
@Composable
fun GangSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.sm),
        )
        content()
        Spacer(Modifier.height(Space.lg))
    }
}

@Preview(name = "GangSection 明")
@Composable
private fun GangSectionLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangSection(title = "音频设置") {
            Text(
                "设置项内容",
                modifier = Modifier.padding(horizontal = Space.lg),
            )
        }
    }
}

@Preview(name = "GangSection 暗")
@Composable
private fun GangSectionDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangSection(title = "显示设置") {
            Text(
                "设置项内容",
                modifier = Modifier.padding(horizontal = Space.lg),
            )
        }
    }
}
