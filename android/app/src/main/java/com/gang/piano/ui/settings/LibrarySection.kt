package com.gang.piano.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.ui.ImportState
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.theme.Space

/**
 * 曲库分组：版本信息、导入状态、手动导入按钮。
 */
@Composable
internal fun LibrarySection(
    libraryVm: LibraryViewModel,
    settingsVm: SettingsViewModel,
    pickZip: () -> Unit,
) {
    val library = libraryVm.library
    val settings = settingsVm.settings

    SettingsSection("曲库") {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    stringResource(R.string.settings_source_label, libraryVm.sourceLabel),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (library != null) {
                    Text(
                        stringResource(
                            R.string.settings_version_label,
                            library.manifest.versionName,
                            library.manifest.versionCode,
                        ),
                    )
                    Text(stringResource(R.string.settings_scores_count, library.catalog.scores.size))
                    Text(
                        stringResource(
                            R.string.settings_verified_files,
                            library.verifiedFiles,
                            library.manifest.fileCount,
                        ),
                    )
                    Text(stringResource(R.string.settings_load_elapsed, library.elapsedMs))
                }
            }
        }

        ImportStateView(settingsVm.importState)

        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Button(onClick = pickZip) { Text("手动导入曲库包") }
            if (settings.importedVersion > 0) {
                OutlinedButton(onClick = { settingsVm.resetToOnlineSource() }) { Text("恢复在线模式") }
            }
        }
        Text(
            stringResource(R.string.settings_import_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ImportStateView(state: ImportState) {
    when (state) {
        ImportState.Running -> {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
            Spacer(Modifier.height(Space.xs))
            Text("正在校验并导入曲库包…", style = MaterialTheme.typography.bodySmall)
        }
        is ImportState.Success ->
            Text(
                stringResource(R.string.settings_import_success, state.version, state.scoreCount),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        is ImportState.Failed ->
            Column {
                Text("导入失败：", color = MaterialTheme.colorScheme.error)
                for (reason in state.reasons) {
                    Text(
                        "· $reason",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        ImportState.Idle -> Unit
    }
}
