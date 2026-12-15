package com.gang.piano.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

private val MinTouchTarget = 48.dp

/** 图标 + 标题 + 说明 + 开关。 */
@Composable
fun GangSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = MinTouchTarget)
                .clickable(role = Role.Switch) { onCheckedChange(!checked) }
                .padding(horizontal = Space.lg, vertical = Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Preview(name = "GangSwitchRow 明")
@Composable
private fun GangSwitchRowLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangSwitchRow(
            title = "节拍器",
            description = "跟练时播放节拍器声音",
            checked = true,
            onCheckedChange = {},
        )
    }
}

@Preview(name = "GangSwitchRow 暗")
@Composable
private fun GangSwitchRowDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangSwitchRow(
            title = "预备拍",
            checked = false,
            onCheckedChange = {},
        )
    }
}
