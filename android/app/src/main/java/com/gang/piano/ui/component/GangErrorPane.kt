package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.domain.AppError
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/**
 * 全工程唯一的错误面板组件。
 *
 * `when` 穷举 [AppError] 8 个子类，编译器保证每种错误都有明确出口。
 * B4 建骨架（标题 + 说明 + 两个按钮），B7 扩写（图标 + compact 模式）。
 */
@Suppress("LongParameterList")
@Composable
fun GangErrorPane(
    error: AppError,
    onRetry: (() -> Unit)? = null,
    onSecondary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val (title, body) = errorMessages(error)
    val icon = errorIcon(error)

    if (compact) {
        CompactErrorPane(icon, title, body, onRetry, onSecondary, secondaryLabel, modifier)
    } else {
        FullErrorPane(icon, title, body, onRetry, onSecondary, secondaryLabel, modifier)
    }
}

@Suppress("LongParameterList")
@Composable
private fun FullErrorPane(
    icon: ImageVector,
    title: String,
    body: String,
    onRetry: (() -> Unit)?,
    onSecondary: (() -> Unit)?,
    secondaryLabel: String?,
    modifier: Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(Space.md))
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

/** 列表上方 / 迷你播放条里的小尺寸版。 */
@Suppress("LongParameterList")
@Composable
private fun CompactErrorPane(
    icon: ImageVector,
    title: String,
    body: String,
    onRetry: (() -> Unit)?,
    onSecondary: (() -> Unit)?,
    secondaryLabel: String?,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.padding(Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                )
            }
            if (onRetry != null) {
                Spacer(Modifier.width(Space.sm))
                GangTextButton(stringResource(R.string.error_pane_retry), onClick = onRetry)
            }
            if (secondaryLabel != null && onSecondary != null) {
                Spacer(Modifier.width(Space.xs))
                GangTextButton(secondaryLabel, onClick = onSecondary)
            }
        }
    }
}

/** 按错误类别自动选图标。 */
private fun errorIcon(error: AppError): ImageVector =
    when (error) {
        is AppError.Network -> Icons.Filled.CloudOff
        is AppError.Server -> Icons.Filled.CloudOff
        is AppError.Parse -> Icons.Filled.Error
        AppError.CacheMiss -> Icons.Filled.CloudOff
        is AppError.AudioUnavailable -> Icons.Filled.MusicOff
        AppError.SoundFontUnavailable -> Icons.Filled.MusicOff
        AppError.ConfigMissing -> Icons.Filled.Settings
        AppError.StorageInsufficient -> Icons.Filled.Storage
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

@Preview(name = "GangErrorPane 全屏·明")
@Composable
private fun FullLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangErrorPane(
            error = AppError.Network(RuntimeException("timeout")),
            onRetry = {},
            onSecondary = {},
            secondaryLabel = "去设置",
        )
    }
}

@Preview(name = "GangErrorPane 全屏·暗")
@Composable
private fun FullDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangErrorPane(
            error = AppError.ConfigMissing,
            onRetry = {},
        )
    }
}

@Preview(name = "GangErrorPane compact")
@Composable
private fun CompactPreview() {
    GangPianoTheme(darkTheme = false) {
        GangErrorPane(
            error = AppError.CacheMiss,
            onRetry = {},
            compact = true,
        )
    }
}
