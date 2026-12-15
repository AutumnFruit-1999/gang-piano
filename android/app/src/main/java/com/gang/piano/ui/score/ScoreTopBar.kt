package com.gang.piano.ui.score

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
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.ui.theme.Space

/**
 * 五线谱页顶栏：标题 + 缩放控件 + 明暗切换。
 */
@Suppress("LongParameterList")
@Composable
internal fun ScoreTopBar(
    title: String,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    dark: Boolean,
    onToggleDark: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(start = Space.sm),
            )
            IconButton(onClick = onZoomOut) {
                Icon(Icons.Filled.ZoomOut, contentDescription = stringResource(R.string.cd_zoom_out))
            }
            IconButton(onClick = onZoomIn) {
                Icon(Icons.Filled.ZoomIn, contentDescription = stringResource(R.string.cd_zoom_in))
            }
            IconButton(onClick = onToggleDark) {
                Icon(
                    if (dark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    contentDescription = stringResource(R.string.cd_toggle_dark),
                )
            }
        }
    }
}

@Composable
internal fun ScoreErrorPane(
    message: String,
    onBack: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Error,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(Space.md))
            Text("谱面无法渲染", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Space.sm))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Space.md))
            TextButton(onClick = onBack) { Text("返回") }
        }
    }
}
