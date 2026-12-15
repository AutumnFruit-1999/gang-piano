package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.R
import com.gang.piano.domain.AppError
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/**
 * 全工程唯一的错误面板组件。
 *
 * `when` 穷举 [AppError] 8 个子类，编译器保证每种错误都有明确出口。
 * B4 建骨架（标题 + 说明 + 两个按钮），B7 原地扩写（图标 + 按类别区分动作 + compact 模式）。
 */
@Composable
fun GangErrorPane(
    error: AppError,
    onRetry: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val (title, body) = errorMessages(error)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Space.sm))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.xxl),
            )
            Spacer(Modifier.height(Space.xl))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                if (onRetry != null) {
                    GangButton(
                        stringResource(R.string.error_pane_retry),
                        onClick = onRetry,
                    )
                }
                if (secondaryLabel != null && onSecondary != null) {
                    GangOutlinedButton(secondaryLabel, onClick = onSecondary)
                }
            }
        }
    }
}

/** when 穷举：AppError → (标题, 说明) */
@Composable
private fun errorMessages(error: AppError): Pair<String, String> =
    when (error) {
        is AppError.Network ->
            stringResource(R.string.error_pane_network_title) to
                stringResource(R.string.error_pane_network_body)
        is AppError.Server ->
            stringResource(R.string.error_pane_server_title) to
                stringResource(R.string.error_pane_server_body, error.code)
        is AppError.Parse ->
            stringResource(R.string.error_pane_parse_title) to
                stringResource(R.string.error_pane_parse_body)
        AppError.CacheMiss ->
            stringResource(R.string.error_pane_cache_miss_title) to
                stringResource(R.string.error_pane_cache_miss_body)
        is AppError.AudioUnavailable ->
            stringResource(R.string.error_pane_audio_title) to
                stringResource(R.string.error_pane_audio_body)
        AppError.SoundFontUnavailable ->
            stringResource(R.string.error_pane_soundfont_title) to
                stringResource(R.string.error_pane_soundfont_body)
        AppError.ConfigMissing ->
            stringResource(R.string.error_pane_config_title) to
                stringResource(R.string.error_pane_config_body)
        AppError.StorageInsufficient ->
            stringResource(R.string.error_pane_storage_title) to
                stringResource(R.string.error_pane_storage_body)
    }

@Preview(name = "GangErrorPane 明")
@Composable
private fun GangErrorPaneLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangErrorPane(
            error = AppError.Network(RuntimeException("timeout")),
            onRetry = {},
            onSecondary = {},
            secondaryLabel = "去设置",
        )
    }
}

@Preview(name = "GangErrorPane 暗")
@Composable
private fun GangErrorPaneDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangErrorPane(
            error = AppError.ConfigMissing,
            onRetry = {},
        )
    }
}
