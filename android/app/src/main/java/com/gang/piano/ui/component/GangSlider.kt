package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.ui.theme.GangPianoTheme

/**
 * 带标签的滑块。
 *
 * 内部使用 Material3 Slider，全工程唯一使用点，
 * 使外部调用者不再直接依赖 Slider 旧/新重载。
 */
@Suppress("LongParameterList") // Compose 组件需要透传 Slider 参数
@Composable
fun GangSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors =
        SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
        )

    Column(modifier = modifier) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        @Suppress("DEPRECATION")
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
            colors = colors,
        )
    }
}

@Preview(name = "GangSlider 明")
@Composable
private fun GangSliderLightPreview() {
    GangPianoTheme(darkTheme = false) {
        var v by remember { mutableFloatStateOf(0.5f) }
        GangSlider(value = v, onValueChange = { v = it }, label = "音量")
    }
}

@Preview(name = "GangSlider 暗")
@Composable
private fun GangSliderDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        var v by remember { mutableFloatStateOf(0.75f) }
        GangSlider(value = v, onValueChange = { v = it }, label = "变速 0.75x")
    }
}
