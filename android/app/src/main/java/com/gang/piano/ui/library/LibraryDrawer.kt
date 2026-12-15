@file:OptIn(ExperimentalFoundationApi::class)

package com.gang.piano.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gang.piano.domain.Difficulty
import com.gang.piano.ui.theme.Radius
import com.gang.piano.ui.theme.Space

private val DRAWER_WIDTH = 248.dp

/**
 * 曲库筛选抽屉：宽屏常驻，窄屏 ModalNavigationDrawer。
 *
 * [wide] 由调用方根据 `BoxWithConstraints` 判断。
 */
@Suppress("LongParameterList") // Compose 筛选面板参数较多
@Composable
internal fun LibraryDrawer(
    wide: Boolean,
    entry: Entry,
    onEntryChange: (Entry) -> Unit,
    difficulties: Set<Difficulty>,
    onToggleDifficulty: (Difficulty) -> Unit,
    allTags: List<String>,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    counts: DrawerCounts,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (wide) {
        Row(modifier) {
            DrawerContent(
                entry = entry,
                onEntryChange = onEntryChange,
                difficulties = difficulties,
                onToggleDifficulty = onToggleDifficulty,
                allTags = allTags,
                selectedTags = selectedTags,
                onToggleTag = onToggleTag,
                counts = counts,
                modifier = Modifier.width(DRAWER_WIDTH),
            )
            content()
        }
    } else {
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(modifier = Modifier.width(DRAWER_WIDTH)) {
                    DrawerContent(
                        entry = entry,
                        onEntryChange = onEntryChange,
                        difficulties = difficulties,
                        onToggleDifficulty = onToggleDifficulty,
                        allTags = allTags,
                        selectedTags = selectedTags,
                        onToggleTag = onToggleTag,
                        counts = counts,
                    )
                }
            },
            modifier = modifier,
        ) {
            content()
        }
    }
}

/** 抽屉内部数据。 */
data class DrawerCounts(
    val totalCount: Int,
    val favoriteCount: Int,
    val practicedCount: Int,
    val userCount: Int,
)

@Suppress("LongMethod", "LongParameterList") // 筛选面板内容展示
@Composable
private fun DrawerContent(
    entry: Entry,
    onEntryChange: (Entry) -> Unit,
    difficulties: Set<Difficulty>,
    onToggleDifficulty: (Difficulty) -> Unit,
    allTags: List<String>,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    counts: DrawerCounts,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .verticalScroll(rememberScrollState())
            .padding(Space.lg),
    ) {
        Text(
            "曲库",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.sm))

        Entry.entries.forEach { e ->
            val count =
                when (e) {
                    Entry.ALL -> counts.totalCount
                    Entry.FAVORITES -> counts.favoriteCount
                    Entry.RECENT -> counts.practicedCount
                    Entry.IMPORTED -> counts.userCount
                }
            val selected = entry == e
            Surface(
                color =
                    if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        Color.Transparent
                    },
                shape = RoundedCornerShape(Radius.md),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = Space.xs)
                        .clip(RoundedCornerShape(Radius.md))
                        .clickable { onEntryChange(e) },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        e.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(Space.xl))
        Text(
            "难度",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.sm))

        Difficulty.entries.filter { it != Difficulty.CUSTOM }.forEach { d ->
            FilterChip(
                selected = d in difficulties,
                onClick = { onToggleDifficulty(d) },
                label = { Text(stringResource(d.labelRes)) },
                modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs),
            )
        }

        if (allTags.isNotEmpty()) {
            Spacer(Modifier.height(Space.xl))
            Text(
                "标签",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.sm))

            allTags.forEach { tag ->
                FilterChip(
                    selected = tag in selectedTags,
                    onClick = { onToggleTag(tag) },
                    label = { Text(tag) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs),
                )
            }
        }
    }
}
