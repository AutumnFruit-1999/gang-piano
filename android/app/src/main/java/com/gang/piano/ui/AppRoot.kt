package com.gang.piano.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gang.piano.ui.detail.ScoreDetailScreen
import com.gang.piano.ui.library.LibraryScreen
import com.gang.piano.ui.library.SkeletonGrid
import com.gang.piano.ui.practice.PracticeScreen
import com.gang.piano.ui.score.ScoreScreen
import com.gang.piano.ui.settings.SettingsScreen
import com.gang.piano.ui.theme.Space
import kotlinx.coroutines.launch

sealed interface Route {
    data object Library : Route

    data class Detail(
        val scoreId: String,
    ) : Route

    data class Score(
        val scoreId: String,
    ) : Route

    data class Practice(
        val scoreId: String,
    ) : Route

    data object Settings : Route
}

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    var route by remember { mutableStateOf<Route>(Route.Library) }

    BackHandler(enabled = route != Route.Library) {
        route =
            when (val r = route) {
                is Route.Detail -> Route.Library
                is Route.Score -> Route.Detail(r.scoreId)
                is Route.Practice -> Route.Detail(r.scoreId)
                Route.Settings -> Route.Library
                Route.Library -> Route.Library
            }
    }

    when {
        vm.loading ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols =
                    when {
                        maxWidth > com.gang.piano.ui.theme.WindowSize.MediumMax -> 4
                        maxWidth > com.gang.piano.ui.theme.WindowSize.CompactMax -> 3
                        else -> 2
                    }
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(Space.xxl))
                    Text(
                        "正在读取曲库…",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = Space.xl),
                    )
                    SkeletonGrid(columns = cols, modifier = Modifier.fillMaxSize())
                }
            }

        vm.error != null ->
            MessagePane(
                title = "曲库读取失败",
                body = vm.error ?: "",
                actionLabel = "重试",
                onAction = { vm.reload() },
                secondaryLabel = "去设置页修改地址",
                onSecondary = { route = Route.Settings },
            )

        else -> {
            val library = vm.library
            if (library == null) {
                MessagePane("曲库为空", "安装包里没有找到曲库包", "重试", { vm.reload() })
                return
            }

            when (val r = route) {
                Route.Library ->
                    LibraryScreen(
                        vm = vm,
                        library = library,
                        onOpenScore = { route = Route.Detail(it.id) },
                        onOpenSettings = { route = Route.Settings },
                    )

                Route.Settings ->
                    SettingsScreen(
                        vm = vm,
                        onBack = {
                            // 返回曲库时强制刷新（配置了新 URL 后需要重新加载）
                            vm.refreshOnlineLibrary()
                            route = Route.Library
                        },
                    )

                is Route.Detail -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        // 在线模式：进入详情时按需下载谱面
                        ScoreLoadingGate(vm, score) {
                            ScoreDetailScreen(
                                vm = vm,
                                score = score,
                                onBack = { route = Route.Library },
                                onPractice = { route = Route.Practice(score.id) },
                                onScore = { route = Route.Score(score.id) },
                            )
                        }
                    }
                }

                is Route.Score -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        ScoreLoadingGate(vm, score) {
                            ScoreScreen(
                                vm = vm,
                                score = score,
                                onBack = { route = Route.Detail(score.id) },
                            )
                        }
                    }
                }

                is Route.Practice -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        ScoreLoadingGate(vm, score) {
                            PracticeScreen(
                                vm = vm,
                                score = score,
                                onBack = { route = Route.Detail(score.id) },
                                onOpenScore = { route = Route.Score(score.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun MessagePane(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    footer: @Composable () -> Unit = {},
) {
    Centered {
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
            Button(onClick = onAction) { Text(actionLabel) }
            if (secondaryLabel != null && onSecondary != null) {
                OutlinedButton(onClick = onSecondary) { Text(secondaryLabel) }
            }
        }
        Spacer(Modifier.height(Space.md))
        Box(Modifier.width(360.dp), contentAlignment = Alignment.Center) { footer() }
    }
}

/**
 * 在线模式的谱面加载门：
 * - 已缓存 → 直接展示内容
 * - 未缓存 → 显示下载进度 → 下载完成后展示内容
 * - 下载失败 → 显示错误信息
 */
@Composable
private fun ScoreLoadingGate(
    vm: AppViewModel,
    score: com.gang.piano.data.ScoreMeta,
    content: @Composable () -> Unit,
) {
    // 非在线模式 或 已有 timeline → 直接展示
    if (!vm.isOnlineMode || vm.timelineOf(score.id) != null) {
        content()
        return
    }

    var loadState by remember { mutableStateOf<ScoreState>(ScoreState.Loading) }

    LaunchedEffect(score.id) {
        loadState = ScoreState.Loading
        val ok = vm.ensureTimeline(score)
        loadState =
            if (ok) {
                ScoreState.Ready
            } else {
                ScoreState.Failed(vm.parseErrorOf(score.id) ?: "下载失败")
            }
    }

    // 用 when(val state = ...) 而不是直接 when(loadState)：
    // loadState 是 by remember 的委托属性，编译器不能对它做智能转换。
    when (val state = loadState) {
        is ScoreState.Loading -> {
            Centered {
                CircularProgressIndicator()
                Spacer(Modifier.height(Space.lg))
                Text("正在下载谱面...", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(Space.sm))
                Text(
                    score.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is ScoreState.Failed -> {
            Centered {
                Text("下载失败", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(Space.sm))
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(Space.xl))
                Button(onClick = {
                    loadState = ScoreState.Loading
                    // 触发重新下载。LaunchedEffect 只在 score.id 变化时重跑，
                    // 所以重试必须在这里显式把结果写回 loadState，否则会永远停在 Loading。
                    vm.viewModelScope.launch {
                        val ok = vm.ensureTimeline(score)
                        loadState =
                            if (ok) {
                                ScoreState.Ready
                            } else {
                                ScoreState.Failed(vm.parseErrorOf(score.id) ?: "下载失败")
                            }
                    }
                }) { Text("重试") }
            }
        }
        ScoreState.Ready -> content()
    }
}
