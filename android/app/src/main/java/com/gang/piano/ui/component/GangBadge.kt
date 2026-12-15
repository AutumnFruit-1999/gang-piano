package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/** 小标签（难度/来源/已导入/云端），统一替代两份 Badge 实现。 */
@Composable
fun GangBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
        )
    }
}

@Preview(name = "GangBadge 明")
@Composable
private fun GangBadgeLightPreview() {
    GangPianoTheme(darkTheme = false) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangBadge("入门")
            GangBadge("云端")
            GangBadge("已导入")
        }
    }
}

@Preview(name = "GangBadge 暗")
@Composable
private fun GangBadgeDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangBadge("进阶")
            GangBadge("本地")
        }
    }
}
