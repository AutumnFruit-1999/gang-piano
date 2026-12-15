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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.R
import com.gang.piano.ui.detail.ScoreDetailScreen
import com.gang.piano.ui.library.LibraryScreen
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.library.SkeletonGrid
import com.gang.piano.ui.practice.PracticeScreen
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.score.ScoreScreen
import com.gang.piano.ui.settings.SettingsScreen
import com.gang.piano.ui.settings.SettingsViewModel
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
fun AppRoot(
    libraryVm: LibraryViewModel = hiltViewModel(),
    settingsVm: SettingsViewModel = hiltViewModel(),
    practiceVm: PracticeViewModel = hiltViewModel(),
) {
    var route by remember { mutableStateOf<Route>(Route.Library) }

    // 设置页 URL 变化时通知 LibraryViewModel 重新加载
    LaunchedEffect(settingsVm) {
        settingsVm.onLibraryNeedsReload = { libraryVm.reload() }
    }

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
        libraryVm.loading ->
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
                        stringResource(R.string.app_loading_library),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = Space.xl),
                    )
                    SkeletonGrid(columns = cols, modifier = Modifier.fillMaxSize())
                }
            }

        libraryVm.error != null ->
            MessagePane(
                title = stringResource(R.string.app_library_load_failed),
                body = libraryVm.error ?: "",
                actionLabel = stringResource(R.string.app_action_retry),
                onAction = { libraryVm.reload() },
                secondaryLabel = stringResource(R.string.app_action_go_settings),
                onSecondary = { route = Route.Settings },
            )

        else -> {
            val library = libraryVm.library
            if (library == null) {
                MessagePane(
                    stringResource(R.string.app_library_empty_title),
                    stringResource(R.string.app_library_empty_body),
                    stringResource(R.string.app_action_retry),
                    { libraryVm.reload() },
                )
                return
            }

            when (val r = route) {
                Route.Library ->
                    LibraryScreen(
                        vm = libraryVm,
                        library = library,
                        onOpenScore = { route = Route.Detail(it.id) },
                        onOpenSettings = { route = Route.Settings },
                    )

                Route.Settings ->
                    SettingsScreen(
                        vm = settingsVm,
                        libraryVm = libraryVm,
                        onBack = {
                            libraryVm.refreshOnlineLibrary()
                            route = Route.Library
                        },
                    )

                is Route.Detail -> {
                    val score = libraryVm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane(
                            stringResource(R.string.app_score_not_found_title),
                            stringResource(R.string.app_score_not_found_body),
                            stringResource(R.string.app_action_back),
                            { route = Route.Library },
                        )
                    } else {
                        ScoreLoadingGate(libraryVm, score) {
                            ScoreDetailScreen(
                                libraryVm = libraryVm,
                                practiceVm = practiceVm,
                                score = score,
                                onBack = { route = Route.Library },
                                onPractice = { route = Route.Practice(score.id) },
                                onScore = { route = Route.Score(score.id) },
                            )
                        }
                    }
                }

                is Route.Score -> {
                    val score = libraryVm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane(
                            stringResource(R.string.app_score_not_found_title),
                            stringResource(R.string.app_score_not_found_body),
                            stringResource(R.string.app_action_back),
                            { route = Route.Library },
                        )
                    } else {
                        ScoreLoadingGate(libraryVm, score) {
                            ScoreScreen(
                                libraryVm = libraryVm,
                                practiceVm = practiceVm,
                                settingsVm = settingsVm,
                                score = score,
                                onBack = { route = Route.Detail(score.id) },
                            )
                        }
                    }
                }

                is Route.Practice -> {
                    val score = libraryVm.scoreById(r.scoreId)
                    if (score == null) {
                        MessagePane(
                            stringResource(R.string.app_score_not_found_title),
                            stringResource(R.string.app_score_not_found_body),
                            stringResource(R.string.app_action_back),
                            { route = Route.Library },
                        )
                    } else {
                        ScoreLoadingGate(libraryVm, score) {
                            PracticeScreen(
                                libraryVm = libraryVm,
                                practiceVm = practiceVm,
                                settingsVm = settingsVm,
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

@Composable
private fun ScoreLoadingGate(
    vm: LibraryViewModel,
    score: com.gang.piano.data.ScoreMeta,
    content: @Composable () -> Unit,
) {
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
