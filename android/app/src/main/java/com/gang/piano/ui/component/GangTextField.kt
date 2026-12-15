package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.ui.theme.GangPianoTheme

/** 带标签/错误态的输入框。 */
@Suppress("LongParameterList") // Compose 组件需要透传 TextField 参数
@Composable
fun GangTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    isError: Boolean = false,
    errorMessage: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
) {
    Column(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            label = if (label != null) ({ Text(label) }) else null,
            placeholder = if (placeholder != null) ({ Text(placeholder) }) else null,
            isError = isError,
            singleLine = singleLine,
            enabled = enabled,
            shape = MaterialTheme.shapes.medium,
        )
        if (isError && errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Preview(name = "GangTextField 明")
@Composable
private fun GangTextFieldLightPreview() {
    GangPianoTheme(darkTheme = false) {
        var text by remember { mutableStateOf("http://192.168.1.100") }
        GangTextField(
            value = text,
            onValueChange = { text = it },
            label = "服务器地址",
            placeholder = "http://...",
        )
    }
}

@Preview(name = "GangTextField 暗（错误态）")
@Composable
private fun GangTextFieldDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangTextField(
            value = "invalid-url",
            onValueChange = {},
            label = "服务器地址",
            isError = true,
            errorMessage = "请输入合法的 HTTP 地址",
        )
    }
}
