package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.BrandRedContainer
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.OnBrandRedContainer
import com.gang.piano.ui.theme.Space

private val MinTouchTarget = 48.dp

/** 筛选/标签 chip，选中态走品牌红底色。 */
@Composable
fun GangChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget),
        shape = MaterialTheme.shapes.small,
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = BrandRedContainer,
                selectedLabelColor = OnBrandRedContainer,
            ),
    )
}

@Preview(name = "GangChip 明")
@Composable
private fun GangChipLightPreview() {
    GangPianoTheme(darkTheme = false) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangChip("全部", selected = true, onClick = {})
            GangChip("古典", selected = false, onClick = {})
            GangChip("流行", selected = false, onClick = {})
        }
    }
}

@Preview(name = "GangChip 暗")
@Composable
private fun GangChipDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangChip("全部", selected = true, onClick = {})
            GangChip("古典", selected = false, onClick = {})
        }
    }
}
