@file:OptIn(ExperimentalMaterial3Api::class)
@file:Suppress("UnnecessaryBracesAroundTrailingLambda") // Explicit callback arguments in Compose.

package com.gang.piano.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.Difficulty
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.search.PinyinIndex
import com.gang.piano.domain.search.SearchMatcher
import com.gang.piano.ui.UserImportState
import com.gang.piano.ui.component.QuietScoreCover
import com.gang.piano.ui.formatDuration
import com.gang.piano.ui.theme.Space

@Suppress("LongMethod", "CyclomaticComplexMethod") // Compose list composition; data filtering is separate.
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    library: LibraryLoadResult,
    onOpenScore: (ScoreMeta) -> Unit,
    onOpenSettings: () -> Unit,
    section: String = "library",
) {
    val prefs = vm.initialLibraryPrefs
    var query by remember { mutableStateOf("") }
    var entry by remember(section) { mutableStateOf(if (section == "favorites") Entry.FAVORITES else Entry.ALL) }
    var difficulties by remember {
        mutableStateOf(
            prefs.libraryDifficulties
                .mapNotNull { key ->
                    Difficulty.entries.firstOrNull {
                        it.key ==
                            key
                    }
                }.toSet(),
        )
    }
    var sort by remember { mutableStateOf(Sort.ofKey(prefs.librarySort)) }
    var listMode by remember { mutableStateOf(prefs.libraryListMode) }
    var pendingDelete by remember { mutableStateOf<ScoreMeta?>(null) }
    val pickScore =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) vm.importUserScore(uri)
        }
    val filtered = filterScores(library.catalog.scores, vm, LibraryFilter(query, entry, difficulties, sort, section))
    LaunchedEffect(entry, difficulties, sort, listMode) { vm.saveLibraryPrefs(entry, difficulties, sort, listMode) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns =
            when {
                listMode -> 1
                maxWidth >= 1000.dp -> 4
                maxWidth >= 680.dp -> 3
                else -> 2
            }
        Column(Modifier.fillMaxSize().padding(horizontal = Space.xl)) {
            Row(Modifier.fillMaxWidth().padding(vertical = Space.xl), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "WELCOME TO YOUR PIANO ROOM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        when (section) {
                            "favorites" -> "喜欢的，都在这里。"
                            "downloads" -> "音乐，也可以离线。"
                            else -> "回到音乐里。"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "设置") }
                OutlinedButton(onClick = { pickScore.launch("*/*") }) {
                    Icon(Icons.Filled.Add, null)
                    Text("导入")
                }
            }
            if (vm.onlineSource?.lastError !=
                null
            ) {
                Text("正在使用离线目录，已下载的曲谱仍可练习。", color = MaterialTheme.colorScheme.primary)
            }
            ImportStatus(vm.userImportState)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query,
                    { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("搜索曲名、作曲家") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                )
                IconButton(onClick = { listMode = !listMode }) {
                    Icon(if (listMode) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList, "切换曲库视图")
                }
                SortMenu(sort, { sort = it })
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                item { FilterChip(difficulties.isEmpty(), { difficulties = emptySet() }, label = { Text("全部难度") }) }
                items(Difficulty.entries.size) { index ->
                    val difficulty = Difficulty.entries[index]
                    FilterChip(
                        difficulty in difficulties,
                        {
                            difficulties =
                                if (difficulty in difficulties) difficulties - difficulty else difficulties + difficulty
                        },
                        label = { Text(stringResource(difficulty.labelRes)) },
                    )
                }
                item {
                    FilterChip(entry == Entry.RECENT, {
                        entry =
                            if (entry ==
                                Entry.RECENT
                            ) {
                                Entry.ALL
                            } else {
                                Entry.RECENT
                            }
                    }, label = { Text("最近练习") })
                }
                item {
                    FilterChip(entry == Entry.IMPORTED, {
                        entry =
                            if (entry == Entry.IMPORTED) Entry.ALL else Entry.IMPORTED
                    }, label = { Text("我的导入") })
                }
            }
            PullToRefreshBox(isRefreshing = vm.loading, onRefresh = { vm.reload() }, modifier = Modifier.weight(1f)) {
                LazyVerticalGrid(
                    GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(Space.lg),
                    verticalArrangement = Arrangement.spacedBy(Space.xl),
                ) {
                    if (section == "library" && query.isBlank() && entry == Entry.ALL) {
                        val resume =
                            vm.recentScoreIds().firstNotNullOfOrNull { id ->
                                library.catalog.scores.firstOrNull {
                                    it.id ==
                                        id
                                }
                            }
                                ?: library.catalog.scores.firstOrNull()
                        if (resume != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                LibraryHero(resume, vm.practiceStateOf(resume.id), onOpen = { onOpenScore(resume) })
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.padding(vertical = Space.xxl)) {
                                Text("这里还没有曲谱", style = MaterialTheme.typography.headlineSmall)
                                Text("试试更换筛选条件，或者导入一首喜欢的曲子。")
                                TextButton(onClick = {
                                    query = ""
                                    difficulties = emptySet()
                                    entry =
                                        if (section == "favorites") Entry.FAVORITES else Entry.ALL
                                }) { Text("清除筛选") }
                            }
                        }
                    }
                    items(filtered, key = { it.id }) { score ->
                        ScoreCard(score, vm, listMode, { onOpenScore(score) }, { pendingDelete = score })
                    }
                }
            }
        }
    }
    pendingDelete?.let { score ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除导入曲谱") },
            text = { Text("将删除「${score.title}」及其练习记录。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeUserScore(score.id)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

private data class LibraryFilter(
    val query: String,
    val entry: Entry,
    val difficulties: Set<Difficulty>,
    val sort: Sort,
    val section: String,
)

@Suppress("CyclomaticComplexMethod") // Independent user selected filters and five sorting options.
private fun filterScores(
    scores: List<ScoreMeta>,
    vm: LibraryViewModel,
    filter: LibraryFilter,
): List<ScoreMeta> {
    val keywords = SearchMatcher.parseKeywords(filter.query)
    val recent = vm.recentScoreIds()
    val selected =
        scores.filter { score ->
            val entryMatches =
                when (filter.entry) {
                    Entry.ALL -> true
                    Entry.FAVORITES -> vm.isFavorite(score.id)
                    Entry.RECENT -> score.id in recent
                    Entry.IMPORTED -> score.id.startsWith("user-")
                }
            val cached = filter.section != "downloads" || vm.isScoreCached(score.id)
            val difficulty = filter.difficulties.isEmpty() || score.difficulty in filter.difficulties
            entryMatches &&
                cached &&
                difficulty &&
                SearchMatcher.matches(score, keywords, PinyinIndex.initials(score.title))
        }
    return when (filter.sort) {
        Sort.TITLE -> selected.sortedBy { it.title }
        Sort.DIFFICULTY -> selected.sortedBy { it.difficulty.ordinal }
        Sort.RECENT -> selected.sortedByDescending { vm.practiceStateOf(it.id).updatedAt }
        Sort.PRACTICE -> selected.sortedBy { vm.practiceStateOf(it.id).practicedMs }
        Sort.DEFAULT -> selected
    }
}

@Composable
private fun ImportStatus(state: UserImportState) {
    when (state) {
        UserImportState.Running -> Text("正在整理你的新曲谱…")
        is UserImportState.Failed -> Text(state.reason, color = MaterialTheme.colorScheme.error)
        is UserImportState.Success ->
            Text(
                "已导入「${state.title}」" + if (state.droppedNotes > 0) "，${state.droppedNotes} 个音符未能导入" else "",
            )
        UserImportState.Idle -> Unit
    }
}

@Composable
private fun LibraryHero(
    score: ScoreMeta,
    practice: PracticeState,
    onOpen: () -> Unit,
) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = Space.xl), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "给自己一段不被打扰的时间",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("慢慢来，\n每一个音都算数。", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(Space.md))
                Text(
                    if (practice.hasPracticed) {
                        "上次练到第 ${practice.lastMeasure + 1} 小节 · ${score.title}"
                    } else {
                        "从一首喜欢的曲子开始"
                    },
                )
            }
            Button(onClick = onOpen) { Text(if (practice.hasPracticed) "继续练习" else "开始练习") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Suppress("LongParameterList", "MagicNumber") // Stateless card callbacks and cover proportions.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScoreCard(
    score: ScoreMeta,
    vm: LibraryViewModel,
    listMode: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier.combinedClickable(onClick = onOpen, onLongClick = { if (score.id.startsWith("user-")) onDelete() }),
    ) {
        Box {
            QuietScoreCover(
                vm.coverUriOf(score),
                score.id,
                score.title,
                Modifier.fillMaxWidth().aspectRatio(if (listMode) 3f else 1.25f),
            )
            IconButton(onClick = { vm.toggleFavorite(score.id) }, modifier = Modifier.align(Alignment.TopEnd)) {
                Surface(shape = MaterialTheme.shapes.small) {
                    Icon(
                        if (vm.isFavorite(score.id)) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        "收藏曲目",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(Space.sm),
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
        Text(score.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            score.composer,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            "${score.bpm} BPM · ${formatDuration(score.durationSec)} · ${stringResource(score.difficulty.labelRes)}",
            style = MaterialTheme.typography.labelSmall,
        )
        if (vm
                .practiceStateOf(
                    score.id,
                ).hasPracticed
        ) {
            Text(
                "上次练到第 ${vm.practiceStateOf(score.id).lastMeasure + 1} 小节",
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (score.id.startsWith("user-")) TextButton(onClick = onDelete) { Text("删除导入") }
    }
}

@Composable
private fun SortMenu(
    sort: Sort,
    onChange: (Sort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(sort.label) }
        DropdownMenu(expanded, { expanded = false }) {
            Sort.entries.forEach { value ->
                DropdownMenuItem(text = { Text(value.label) }, onClick = {
                    onChange(value)
                    expanded =
                        false
                })
            }
        }
    }
}

@Composable
fun SkeletonGrid(
    columns: Int,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        modifier = modifier.padding(Space.xl),
        horizontalArrangement = Arrangement.spacedBy(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.lg),
    ) {
        items(columns * 2) {
            Surface(Modifier.fillMaxWidth().aspectRatio(1f), color = MaterialTheme.colorScheme.surfaceVariant) {}
        }
    }
}

internal enum class Entry(
    val label: String,
    val key: String,
) {
    ALL("全部曲目", "all"),
    FAVORITES("我的收藏", "favorites"),
    RECENT("最近练习", "recent"),
    IMPORTED("我的导入", "imported"),
    ;

    companion object {
        fun ofKey(key: String): Entry = entries.firstOrNull { it.key == key } ?: ALL
    }
}

internal enum class Sort(
    val label: String,
    val key: String,
) {
    DEFAULT("默认", "default"),
    TITLE("曲名", "title"),
    DIFFICULTY("难度", "difficulty"),
    RECENT("最近练习", "recent"),
    PRACTICE("较少练习", "practice"),
    ;

    companion object {
        fun ofKey(key: String): Sort = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
