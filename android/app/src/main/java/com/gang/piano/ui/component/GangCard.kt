package com.gang.piano.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.ui.theme.Elevation
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/**
 * 12dp 圆角标准卡片，可选点击。
 *
 * 统一替代 ScoreCard / EntryCard 等散落的卡片实现。
 */
@Composable
fun GangCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val cardModifier =
        modifier
            .semantics(mergeDescendants = true) {}
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    Card(
        modifier = cardModifier,
        shape = MaterialTheme.shapes.medium,
        elevation = CardDefaults.cardElevation(defaultElevation = Elevation.sm),
    ) {
        Box(Modifier.padding(Space.lg)) { content() }
    }
}

@Preview(name = "GangCard 明")
@Composable
private fun GangCardLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("卡片标题", style = MaterialTheme.typography.titleMedium)
                Text("卡片内容描述", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Preview(name = "GangCard 暗")
@Composable
private fun GangCardDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("卡片标题", style = MaterialTheme.typography.titleMedium)
                Text("卡片内容描述", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
