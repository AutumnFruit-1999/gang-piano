package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space

/**
 * 空状态占位：图标 + 标题 + 说明 + 可选操作按钮。
 *
 * 统一替代 LibraryScreen.EmptyState 和 AppRoot.MessagePane（无错误时）。
 */
@Composable
fun GangEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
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
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(Space.xl))
                GangButton(actionLabel, onClick = onAction)
            }
        }
    }
}

@Preview(name = "GangEmptyState 明")
@Composable
private fun GangEmptyStateLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangEmptyState(
            title = "曲库为空",
            body = "安装包里没有找到曲库包",
            actionLabel = "重试",
            onAction = {},
        )
    }
}

@Preview(name = "GangEmptyState 暗")
@Composable
private fun GangEmptyStateDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangEmptyState(
            title = "没有搜索结果",
            body = "换个关键词试试？",
        )
    }
}
