@file:OptIn(ExperimentalFoundationApi::class)

package com.gang.piano.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.ScoreMeta
import com.gang.piano.ui.AppViewModel
import com.gang.piano.ui.UserImportState
import com.gang.piano.ui.formatDuration
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.RightHandColor

private enum class Entry(val label: String) {
    ALL("全部曲谱"), FAVORITES("我的收藏"), RECENT("最近练习"), IMPORTED("我的导入")
}

private enum class Sort(val label: String) {
    DEFAULT("默认"), TITLE("曲名"), DIFFICULTY("难度"), RECENT("最近添加"), PRACTICE("最近练习")
}

private val DIFFICULTIES = listOf(
    "beginner" to "入门",
    "elementary" to "初级",
    "intermediate" to "中级",
    "advanced" to "高级"
)

@Composable
fun LibraryScreen(
    vm: AppViewModel,
    library: LibraryLoadResult,
    onOpenScore: (ScoreMeta) -> Unit,
    onOpenSettings: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var entry by remember { mutableStateOf(Entry.ALL) }
    var difficulties by remember { mutableStateOf(setOf<String>()) }
    var sort by remember { mutableStateOf(Sort.DEFAULT) }
    var listMode by remember { mutableStateOf(false) }
    val pickScore = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importUserScore(uri)
    }

    val all = library.catalog.scores
    val userCount = all.count { it.id.startsWith("user-") }
    // 最近练过的曲目 id，按时间倒序；读取它会订阅练习记录的变化
    val recentIds = vm.recentScoreIds()
    val filtered = remember(query, entry, difficulties, sort, vm.favorites.toList().size, recentIds) {
        var list = all
        if (entry == Entry.FAVORITES) list = list.filter { vm.isFavorite(it.id) }
        if (entry == Entry.IMPORTED) list = list.filter { it.id.startsWith("user-") }
        if (entry == Entry.RECENT) {
            list = recentIds.mapNotNull { id -> list.firstOrNull { it.id == id } }
        }
        if (difficulties.isNotEmpty()) list = list.filter { it.difficulty in difficulties }
        if (query.isNotBlank()) {
            val q = query.trim()
            list = list.filter {
                it.title.contains(q, ignoreCase = true) || it.composer.contains(q, ignoreCase = true)
            }
        }
        when (sort) {
            Sort.TITLE -> list.sortedBy { it.title }
            Sort.DIFFICULTY -> list.sortedBy { DIFFICULTIES.indexOfFirst { d -> d.first == it.difficulty } }
            Sort.PRACTICE -> list.sortedBy { score ->
                recentIds.indexOf(score.id).let { if (it < 0) Int.MAX_VALUE else it }
            }
            else -> list
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 840.dp

        Column(Modifier.fillMaxSize()) {
            LibraryTopBar(
                query = query,
                onQueryChange = { query = it },
                sort = sort,
                onSortChange = { sort = it },
                listMode = listMode,
                onToggleListMode = { listMode = !listMode },
                onOpenSettings = onOpenSettings,
                onImportScore = { pickScore.launch("*/*") },
                resultCount = filtered.size
            )

            when (val state = vm.userImportState) {
                UserImportState.Running -> Text(
                    "正在导入曲谱…",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                is UserImportState.Success -> Text(
                    "已导入「${state.title}」",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                is UserImportState.Failed -> Text(
                    "导入失败：${state.reason}",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                UserImportState.Idle -> Unit
            }

            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    Sidebar(
                        library = library,
                        entry = entry,
                        onEntryChange = { entry = it },
                        difficulties = difficulties,
                        onToggleDifficulty = { d ->
                            difficulties = if (d in difficulties) difficulties - d else difficulties + d
                        },
                        favoriteCount = vm.favorites.size,
                        practicedCount = vm.practicedCount(),
                        userCount = userCount,
                        modifier = Modifier.width(248.dp)
                    )
                }

                Box(Modifier.weight(1f).fillMaxSize()) {
                    if (filtered.isEmpty()) {
                        EmptyState(
                            hasFilter = query.isNotBlank() || difficulties.isNotEmpty() || entry != Entry.ALL,
                            importedEmpty = entry == Entry.IMPORTED,
                            onClear = {
                                query = ""
                                difficulties = emptySet()
                                entry = Entry.ALL
                            }
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (listMode) 1 else if (wide) 4 else 2),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.id }) { score ->
                                val state = vm.practiceStateOf(score.id)
                                ScoreCard(
                                    score = score,
                                    favorite = vm.isFavorite(score.id),
                                    coverUri = vm.coverUriOf(score),
                                    progress = if (state.hasPracticed) state.lastMeasure + 1 else null,
                                    listMode = listMode,
                                    onClick = { onOpenScore(score) },
                                    onLongClick = {
                                        if (score.id.startsWith("user-")) vm.removeUserScore(score.id)
                                        else vm.toggleFavorite(score.id)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    sort: Sort,
    onSortChange: (Sort) -> Unit,
    listMode: Boolean,
    onToggleListMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportScore: () -> Unit,
    resultCount: Int
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "曲库",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(20.dp))

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("搜曲名或作曲家") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.width(16.dp))

            Text(
                "$resultCount 首",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.width(8.dp))

            SortMenu(sort = sort, onSortChange = onSortChange)

            IconButton(onClick = onToggleListMode) {
                Icon(
                    if (listMode) Icons.Filled.GridView else Icons.Filled.ViewList,
                    contentDescription = if (listMode) "切换到网格" else "切换到列表"
                )
            }

            IconButton(onClick = onImportScore) {
                Icon(Icons.Filled.Add, contentDescription = "导入曲谱")
            }

            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "设置")
            }
        }
    }
}

@Composable
private fun SortMenu(sort: Sort, onSortChange: (Sort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text("排序：${sort.label}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Sort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label) },
                    onClick = {
                        onSortChange(s)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun Sidebar(
    library: LibraryLoadResult,
    entry: Entry,
    onEntryChange: (Entry) -> Unit,
    difficulties: Set<String>,
    onToggleDifficulty: (String) -> Unit,
    favoriteCount: Int,
    practicedCount: Int,
    userCount: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            "曲库",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))

        Entry.entries.forEach { e ->
            val count = when (e) {
                Entry.ALL -> library.catalog.scores.size
                Entry.FAVORITES -> favoriteCount
                Entry.RECENT -> practicedCount
                Entry.IMPORTED -> userCount
                else -> 0
            }
            val selected = entry == e
            Surface(
                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { onEntryChange(e) },
                        onLongClick = {}
                    )
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        e.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "难度",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        DIFFICULTIES.forEach { (key, label) ->
            FilterChip(
                selected = key in difficulties,
                onClick = { onToggleDifficulty(key) },
                label = { Text(label) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            "库版本 v${library.manifest.versionCode} · ${library.manifest.type}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "校验 ${library.verifiedFiles}/${library.manifest.files.size} 个文件",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScoreCard(
    score: ScoreMeta,
    favorite: Boolean,
    coverUri: String?,
    progress: Int?,
    listMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        if (listMode) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(88.dp).clip(RoundedCornerShape(12.dp))) {
                    Cover(coverUri)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(score.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        score.composer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    MetaRow(score, progress)
                }
                FavoriteMark(favorite)
            }
        } else {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1.15f)) {
                    Cover(coverUri)
                    Row(
                        Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        FavoriteMark(favorite)
                    }
                }
                Column(Modifier.padding(14.dp)) {
                    Text(
                        score.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        score.composer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    MetaRow(score, progress)
                }
            }
        }
    }
}

@Composable
private fun MetaRow(score: ScoreMeta, progress: Int?) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(score.difficultyLabel, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                "${score.bpm} BPM · ${formatDuration(score.durationSec)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "上次练到第 $progress 小节",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun FavoriteMark(favorite: Boolean) {
    Icon(
        imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
        contentDescription = if (favorite) "取消收藏" else "收藏",
        tint = if (favorite) Color(0xFFE23B3B) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.size(22.dp)
    )
}

@Composable
private fun Cover(uri: String?) {
    if (uri != null) {
        AsyncImage(
            model = uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(RightHandColor.copy(alpha = 0.35f), LeftHandColor.copy(alpha = 0.28f))
                    )
                )
        )
    }
}

@Composable
private fun EmptyState(hasFilter: Boolean, importedEmpty: Boolean, onClear: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    importedEmpty -> "还没有导入的曲谱"
                    hasFilter -> "没有符合条件的曲目"
                    else -> "曲库还没有曲目"
                },
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    importedEmpty -> "点右上角的 + 选择 MusicXML 文件，长按曲目可删除"
                    hasFilter -> "试试放宽筛选条件"
                    else -> "在后台导入曲谱后重新打包"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hasFilter && !importedEmpty) {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onClear) { Text("清除筛选") }
            }
        }
    }
}
