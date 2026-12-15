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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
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
                    GangButton("重试", onClick = onRetry)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    GangOutlinedButton(secondaryLabel, onClick = onSecondary)
                }
            }
        }
    }
}

/** when 穷举：AppError → (标题, 说明) */
@Suppress("MaxLineLength")
private fun errorMessages(error: AppError): Pair<String, String> =
    when (error) {
        is AppError.Network -> "网络连接失败" to "请检查网络连接后重试"
        is AppError.Server -> "服务器错误" to "服务器返回了错误（${error.code}），请稍后重试"
        is AppError.Parse -> "内容解析失败" to "文件格式不正确或已损坏"
        AppError.CacheMiss -> "没有本地缓存" to "网络不可用时无法加载，请连接网络后重试"
        is AppError.AudioUnavailable -> "音频输出不可用" to "设备音频被占用或引擎初始化失败"
        AppError.SoundFontUnavailable -> "音色库不可用" to "音色文件缺失、损坏或加载失败"
        AppError.ConfigMissing -> "尚未配置" to "请先在设置页配置服务器地址"
        AppError.StorageInsufficient -> "存储空间不足" to "请清理设备存储后重试"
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
