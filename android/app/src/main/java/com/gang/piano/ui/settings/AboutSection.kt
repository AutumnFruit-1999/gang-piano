package com.gang.piano.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gang.piano.BuildConfig
import com.gang.piano.R
import com.gang.piano.ui.theme.Space

/**
 * 关于分组：版本号 + 许可署名。
 *
 * 版本号从 BuildConfig 读取，不硬编码。
 * Salamander Grand Piano CC-BY 3.0 署名是许可条件，非可选项。
 */
@Composable
internal fun AboutSection() {
    SettingsSection("关于") {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(
                "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "钢琴音色：Salamander Grand Piano by Alexander Holm，CC-BY 3.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "曲谱版权归原作者所有，导入的曲库包与曲谱请自行确认版权，仅限个人使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.settings_about),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                buildString {
                    appendLine("第三方库许可：")
                    appendLine("• Jetpack Compose — Apache 2.0")
                    appendLine("• OkHttp — Apache 2.0")
                    appendLine("• Oboe — Apache 2.0")
                    appendLine("• FluidSynth — LGPL 2.1")
                    appendLine("• Coil — Apache 2.0")
                    appendLine("• Sentry — MIT")
                    appendLine("• kotlinx.serialization — Apache 2.0")
                    append("• Hilt / Dagger — Apache 2.0")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
