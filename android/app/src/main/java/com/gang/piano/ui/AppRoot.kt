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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gang.piano.ui.detail.ScoreDetailScreen
import com.gang.piano.ui.library.LibraryScreen
import com.gang.piano.ui.library.SkeletonGrid
import com.gang.piano.ui.practice.PracticeScreen
import com.gang.piano.ui.score.ScoreScreen
import com.gang.piano.ui.settings.SettingsScreen
import com.gang.piano.ui.theme.Space

sealed interface Route {
    data object Library : Route
    data class Detail(val scoreId: String) : Route
    data class Score(val scoreId: String) : Route
    data class Practice(val scoreId: String) : Route
    data object Settings : Route
}

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    var route by remember { mutableStateOf<Route>(Route.Library) }

    BackHandler(enabled = route != Route.Library) {
        route = when (val r = route) {
            is Route.Detail -> Route.Library
            is Route.Score -> Route.Detail(r.scoreId)
            is Route.Practice -> Route.Detail(r.scoreId)
            Route.Settings -> Route.Library
            Route.Library -> Route.Library
        }
    }

    when {
        vm.loading -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = when {
                maxWidth > com.gang.piano.ui.theme.WindowSize.MediumMax -> 4
                maxWidth > com.gang.piano.ui.theme.WindowSize.CompactMax -> 3
                else -> 2
            }
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(Space.xxl))
                Text(
                    "正在读取曲库…",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = Space.xl)
                )
                SkeletonGrid(columns = cols, modifier = Modifier.fillMaxSize())
            }
        }

        vm.error != null -> MessagePane(
            title = "曲库读取失败",
            body = vm.error ?: "",
            actionLabel = "重试",
            onAction = { vm.reload() },
            secondaryLabel = "从更新地址修复",
            onSecondary = { vm.checkUpdate(manual = true) }
        ) {
            UpdateStatusText(vm.updateState, idleHint = null)
        }

        else -> {
            val library = vm.library
            if (library == null) {
                MessagePane("曲库为空", "安装包里没有找到曲库包", "重试", { vm.reload() })
                return
            }

            when (val r = route) {
                Route.Library -> LibraryScreen(
                    vm = vm,
                    library = library,
                    onOpenScore = { route = Route.Detail(it.id) },
                    onOpenSettings = { route = Route.Settings }
                )

                Route.Settings -> SettingsScreen(
                    vm = vm,
                    onBack = { route = Route.Library }
                )

                is Route.Detail -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        ScoreDetailScreen(
                            vm = vm,
                            score = score,
                            onBack = { route = Route.Library },
                            onPractice = { route = Route.Practice(score.id) },
                            onScore = { route = Route.Score(score.id) }
                        )
                    }
                }

                is Route.Score -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        ScoreScreen(
                            vm = vm,
                            score = score,
                            onBack = { route = Route.Detail(score.id) }
                        )
                    }
                }

                is Route.Practice -> {
                    val score = vm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane("曲目不存在", "可能在更新中被移除", "返回", {
                            route = Route.Library
                        })
                    } else {
                        PracticeScreen(
                            vm = vm,
                            score = score,
                            onBack = { route = Route.Detail(score.id) },
                            onOpenScore = { route = Route.Score(score.id) }
                        )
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
    footer: @Composable () -> Unit = {}
) {
    Centered {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(Space.sm))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Space.xxl)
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
