package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

private val MinTouchTarget = 48.dp

/** 品牌红填充按钮。 */
@Composable
fun GangButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(text)
    }
}

/** 品牌红描边按钮。 */
@Composable
fun GangOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(text)
    }
}

/** 纯文字按钮。 */
@Composable
fun GangTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget),
    ) {
        Text(text)
    }
}

@Preview(name = "GangButtons 明")
@Composable
private fun GangButtonsLightPreview() {
    GangPianoTheme(darkTheme = false) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangButton("主按钮", onClick = {})
            GangOutlinedButton("描边按钮", onClick = {})
            GangTextButton("文字按钮", onClick = {})
        }
    }
}

@Preview(name = "GangButtons 暗")
@Composable
private fun GangButtonsDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            GangButton("主按钮", onClick = {})
            GangOutlinedButton("描边按钮", onClick = {})
            GangTextButton("文字按钮", onClick = {})
        }
    }
}
