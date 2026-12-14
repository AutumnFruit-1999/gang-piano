@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.gang.piano.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.gang.piano.ui.UpdateState
import com.gang.piano.ui.UpdateStatusText
import com.gang.piano.ui.UserImportState
import com.gang.piano.ui.formatDuration
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.RightHandColor
import com.gang.piano.ui.theme.Space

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
    var selectedTags by remember { mutableStateOf(setOf<String>()) }
    var sort by remember { mutableStateOf(Sort.DEFAULT) }
    var listMode by remember { mutableStateOf(false) }
    // 长按导入曲谱不直接删，先弹确认——误触代价是整首曲子连同练习记录
    var pendingDelete by remember { mutableStateOf<ScoreMeta?>(null) }
    val pickScore = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importUserScore(uri)
    }

    val all = library.catalog.scores
    val userCount = all.count { it.id.startsWith("user-") }
    // 收集所有不重复的标签，给侧栏筛选用
    val allTags = remember(all) { all.flatMap { it.tags }.distinct().sorted() }
    // 最近练过的曲目 id，按时间倒序；读取它会订阅练习记录的变化
    val recentIds = vm.recentScoreIds()
    // 收藏和练习记录里会留下已经不在曲库的 id（删掉的导入曲、换过 id 的旧版本曲），
    // 侧栏计数只数"当前曲库里真能打开的那几首"，否则会出现"收藏 1、点进去 0 首"
    val libraryIds = remember(all) { all.mapTo(HashSet()) { it.id } }
    val favIds = vm.favorites.toList()
    val favoriteCount = countInLibrary(favIds, libraryIds)
    val recentCount = countInLibrary(recentIds, libraryIds)
    val filtered = remember(query, entry, difficulties, selectedTags, sort, favIds, recentIds) {
        var list = all
        if (entry == Entry.FAVORITES) list = list.filter { vm.isFavorite(it.id) }
        if (entry == Entry.IMPORTED) list = list.filter { it.id.startsWith("user-") }
        if (entry == Entry.RECENT) {
            list = recentIds.mapNotNull { id -> list.firstOrNull { it.id == id } }
        }
        if (difficulties.isNotEmpty()) list = list.filter { it.difficulty in difficulties }
        if (selectedTags.isNotEmpty()) list = list.filter { score ->
            selectedTags.all { tag -> tag in score.tags }
        }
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
        val wide = maxWidth > com.gang.piano.ui.theme.WindowSize.MediumMax
        val medium = maxWidth > com.gang.piano.ui.theme.WindowSize.CompactMax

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
                    modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                is UserImportState.Success -> Text(
                    "已导入「${state.title}」",
                    modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                is UserImportState.Failed -> Text(
                    "导入失败：${state.reason}",
                    modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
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
                        allTags = allTags,
                        selectedTags = selectedTags,
                        onToggleTag = { t ->
                            selectedTags = if (t in selectedTags) selectedTags - t else selectedTags + t
                        },
                        favoriteCount = favoriteCount,
                        practicedCount = recentCount,
                        userCount = userCount,
                        updateState = vm.updateState,
                        onCheckUpdate = { vm.checkUpdate(manual = true) },
                        isOnlineMode = vm.isOnlineMode,
                        modifier = Modifier.width(248.dp)
                    )
                }

                PullToRefreshBox(
                    isRefreshing = vm.loading,
                    onRefresh = { vm.reload() },
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    // 显示连接错误
                    val errMsg = vm.error
                    if (errMsg != null) {
                        Column(
                            Modifier.fillMaxSize().padding(Space.xl),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("⚠️ 加载失败", style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(Space.md))
                            Text(errMsg, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(Space.lg))
                            OutlinedButton(onClick = { vm.reload() }) {
                                Text("重试")
                            }
                        }
                    } else if (filtered.isEmpty()) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                EmptyState(
                                    hasFilter = query.isNotBlank() ||
                                        difficulties.isNotEmpty() ||
                                        selectedTags.isNotEmpty() ||
                                        entry != Entry.ALL,
                                    importedEmpty = entry == Entry.IMPORTED,
                                    onClear = {
                                        query = ""
                                        difficulties = emptySet()
                                        selectedTags = emptySet()
                                        entry = Entry.ALL
                                    }
                                )
                            }
                            // 窄屏没有侧栏，空库时也要能在这里拉更新（在线模式不显示）
                            if (!wide && !vm.isOnlineMode) {
                                UpdateEntry(
                                    library = library,
                                    updateState = vm.updateState,
                                    onCheckUpdate = { vm.checkUpdate(manual = true) },
                                    modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.md),
                                    compact = true
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(
                                when {
                                    listMode -> 1
                                    wide -> 4
                                    medium -> 3
                                    else -> 2
                                }
                            ),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(Space.xl),
                            horizontalArrangement = Arrangement.spacedBy(Space.lg),
                            verticalArrangement = Arrangement.spacedBy(Space.lg),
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
                                    cached = vm.isScoreCached(score.id),
                                    isOnline = vm.isOnlineMode,
                                    onClick = { onOpenScore(score) },
                                    onLongClick = {
                                        if (score.id.startsWith("user-")) pendingDelete = score
                                        else vm.toggleFavorite(score.id)
                                    }
                                )
                            }
                            if (!wide && !vm.isOnlineMode) {
                                // 窄屏把状态条放在列表末尾，跟着内容一起滚
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    UpdateEntry(
                                        library = library,
                                        updateState = vm.updateState,
                                        onCheckUpdate = { vm.checkUpdate(manual = true) },
                                        modifier = Modifier.fillMaxWidth().padding(top = Space.xs),
                                        compact = true
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除导入曲谱") },
            text = {
                Text("「${target.title}」会从曲库移除，练习记录一并清空。内置曲谱不受影响。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.removeUserScore(target.id)
                        pendingDelete = null
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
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
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "曲库",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(Space.xl))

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

            Spacer(Modifier.width(Space.lg))

            Text(
                "$resultCount 首",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.width(Space.sm))

            SortMenu(sort = sort, onSortChange = onSortChange)

            IconButton(onClick = onToggleListMode) {
                Icon(
                    @Suppress("DEPRECATION")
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
    allTags: List<String>,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    favoriteCount: Int,
    practicedCount: Int,
    userCount: Int,
    updateState: UpdateState,
    onCheckUpdate: () -> Unit,
    isOnlineMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .verticalScroll(rememberScrollState())
            .padding(Space.lg)
    ) {
        Text(
            "曲库",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.sm))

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
                    .padding(vertical = Space.xs)
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { onEntryChange(e) },
                        onLongClick = {}
                    )
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.md),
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

        Spacer(Modifier.height(Space.xl))
        Text(
            "难度",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.sm))

        DIFFICULTIES.forEach { (key, label) ->
            FilterChip(
                selected = key in difficulties,
                onClick = { onToggleDifficulty(key) },
                label = { Text(label) },
                modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs)
            )
        }

        if (allTags.isNotEmpty()) {
            Spacer(Modifier.height(Space.xl))
            Text(
                "标签",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(Space.sm))

            allTags.forEach { tag ->
                FilterChip(
                    selected = tag in selectedTags,
                    onClick = { onToggleTag(tag) },
                    label = { Text(tag) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs)
                )
            }
        }

        Spacer(Modifier.height(Space.xl))
        if (!isOnlineMode) {
            UpdateEntry(
                library = library,
                updateState = updateState,
                onCheckUpdate = onCheckUpdate
            )
        }
    }
}

/**
 * 库版本 + 校验数 + 检查更新入口。
 * [compact] 用于窄屏曲库页底部横条；不传则用于侧栏纵向排列。
 */
@Composable
private fun UpdateEntry(
    library: LibraryLoadResult,
    updateState: UpdateState,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val busy = updateState is UpdateState.Checking || updateState is UpdateState.Downloading
    val versionText = "库版本 v${library.manifest.versionCode} · ${library.manifest.type}"
    val verifyText = "校验 ${library.verifiedFiles}/${library.manifest.files.size} 个文件"
    val textStyle = if (compact) {
        MaterialTheme.typography.bodySmall
    } else {
        MaterialTheme.typography.bodyMedium
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val button: @Composable () -> Unit = {
        TextButton(onClick = onCheckUpdate, enabled = !busy) {
            Text(if (busy) "更新中…" else "检查更新")
        }
    }

    Column(modifier) {
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(versionText, style = textStyle, color = muted)
                    Text(verifyText, style = textStyle, color = muted)
                }
                button()
            }
        } else {
            Text(versionText, style = textStyle, color = muted)
            Text(verifyText, style = textStyle, color = muted)
            button()
        }
        UpdateStatusText(updateState, idleHint = null)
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
    cached: Boolean = true,
    isOnline: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val isImported = score.id.startsWith("user-")
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        label = "cardPress"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        if (listMode) {
            Row(Modifier.padding(Space.md), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(88.dp).clip(RoundedCornerShape(12.dp))) {
                    Cover(coverUri)
                    Column(Modifier.align(Alignment.TopStart).padding(Space.xs)) {
                        if (isImported) ImportedBadge()
                        if (isOnline && !cached) CloudBadge()
                    }
                }
                Spacer(Modifier.width(Space.lg))
                Column(Modifier.weight(1f)) {
                    Text(
                        score.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        score.composer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(Space.sm))
                    MetaRow(score, progress)
                }
                FavoriteMark(favorite)
            }
        } else {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1.15f)) {
                    Cover(coverUri)
                    Row(
                        Modifier.fillMaxWidth().padding(Space.sm),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            if (isImported) ImportedBadge()
                            if (isOnline && !cached) CloudBadge()
                        }
                        FavoriteMark(favorite)
                    }
                }
                // 卡片内容用 12 而不是 16：4 列布局下多 4dp 内边距就会把「小星星（MIDI 测试）」这类长标题挤成省略号
                Column(Modifier.padding(Space.md)) {
                    Text(
                        score.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        score.composer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(Space.sm))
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
            Spacer(Modifier.width(Space.sm))
            Text(
                "${score.bpm} BPM · ${formatDuration(score.durationSec)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (progress != null) {
            Spacer(Modifier.height(Space.sm))
            Text(
                "上次练到第 $progress 小节",
                style = MaterialTheme.typography.labelMedium,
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
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs)
        )
    }
}

@Composable
private fun ImportedBadge(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Text(
            "导入",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiary,
            modifier = Modifier.padding(horizontal = Space.sm, vertical = 2.dp)
        )
    }
}

@Composable
private fun CloudBadge(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Space.sm, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onPrimary
            )
            Text(
                "云端",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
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
            Spacer(Modifier.height(Space.sm))
            Text(
                when {
                    importedEmpty -> "点右上角的 + 选择 MusicXML 或 MIDI 文件，长按可删除"
                    hasFilter -> "试试放宽筛选条件"
                    else -> "在后台导入曲谱后重新打包"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hasFilter && !importedEmpty) {
                Spacer(Modifier.height(Space.lg))
                TextButton(onClick = onClear) { Text("清除筛选") }
            }
        }
    }
}

/** 加载骨架：用 shimmer 动画模拟卡片占位，给用户"正在加载"的视觉反馈。 */
@Composable
fun SkeletonGrid(columns: Int, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(Space.xl),
        horizontalArrangement = Arrangement.spacedBy(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.lg),
        modifier = modifier
    ) {
        items(columns * 2) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                modifier = Modifier.fillMaxWidth().aspectRatio(0.82f)
            ) {}
        }
    }
}
