package com.gang.piano.ui.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.gang.piano.R
import com.gang.piano.ui.theme.GangPianoTheme

/** 标准顶部栏：标题 + 返回 + 右侧动作。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GangTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        modifier = modifier,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
            }
        },
        actions = actions,
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
    )
}

@Preview(name = "GangTopBar 明")
@Composable
private fun GangTopBarLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangTopBar(title = "曲库", onBack = {})
    }
}

@Preview(name = "GangTopBar 暗")
@Composable
private fun GangTopBarDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangTopBar(title = "设置")
    }
}
