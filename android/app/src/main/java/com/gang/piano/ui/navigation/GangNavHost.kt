package com.gang.piano.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import com.gang.piano.R
import com.gang.piano.ui.ScoreState
import com.gang.piano.ui.component.GangEmptyState
import com.gang.piano.ui.component.GangErrorPane
import com.gang.piano.ui.component.GangMiniPlayer
import com.gang.piano.ui.component.QuietRoomShell
import com.gang.piano.ui.detail.ScoreDetailScreen
import com.gang.piano.ui.library.LibraryScreen
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.library.SkeletonGrid
import com.gang.piano.ui.player.FullScreenPlayer
import com.gang.piano.ui.practice.PracticeScreen
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.score.ScoreScreen
import com.gang.piano.ui.settings.SettingsScreen
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.Space
import com.gang.piano.ui.theme.WindowSize
import kotlinx.coroutines.launch

private const val TRANSITION_MS = 300

/** 跟练 / 五线谱路由前缀，这些页面自带播放控件，隐藏迷你播放条。 */
private val ROUTES_WITHOUT_MINI_PLAYER = setOf("practice", "score", "player")

@Suppress("LongMethod") // NavHost 路由注册，逻辑已最小化
@Composable
fun GangNavHost(
    libraryVm: LibraryViewModel = hiltViewModel(),
    settingsVm: SettingsViewModel = hiltViewModel(),
    practiceVm: PracticeViewModel = hiltViewModel(),
    navController: NavHostController = rememberNavController(),
) {
    LaunchedEffect(practiceVm) { practiceVm.ensureLoaded() }
    LaunchedEffect(settingsVm) {
        settingsVm.onLibraryNeedsReload = { libraryVm.reload() }
    }

    val currentRoute by navController.currentBackStackEntryFlow
        .collectAsState(initial = navController.currentBackStackEntry)
    val showMiniPlayer =
        currentRoute?.destination?.route?.let { route ->
            ROUTES_WITHOUT_MINI_PLAYER.none { route.startsWith(it) }
        } ?: true

    QuietRoomShell(
        selected = currentRoute?.destination?.route.orEmpty(),
        onNavigate = { destination -> navController.navigate(destination) { launchSingleTop = true } },
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                if (!practiceVm.recordsReady) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.LIBRARY,
                        enterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                tween(TRANSITION_MS),
                            )
                        },
                        exitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                tween(TRANSITION_MS),
                            )
                        },
                        popEnterTransition = {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                tween(TRANSITION_MS),
                            )
                        },
                        popExitTransition = {
                            slideOutOfContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                tween(TRANSITION_MS),
                            )
                        },
                    ) {
                        composable(
                            Routes.LIBRARY,
                            deepLinks = listOf(navDeepLink { uriPattern = "${DEEP_LINK_BASE}library" }),
                        ) {
                            LibraryRoute(
                                libraryVm = libraryVm,
                                navController = navController,
                            )
                        }

                        listOf("favorites", "downloads").forEach { section ->
                            composable(section) {
                                LibraryRoute(libraryVm = libraryVm, navController = navController, section = section)
                            }
                        }
                        composable(
                            Routes.SETTINGS,
                            deepLinks = listOf(navDeepLink { uriPattern = "${DEEP_LINK_BASE}settings" }),
                        ) {
                            SettingsScreen(
                                vm = settingsVm,
                                libraryVm = libraryVm,
                                onBack = {
                                    libraryVm.refreshOnlineLibrary()
                                    navController.popBackStack()
                                },
                            )
                        }

                        composable(
                            Routes.DETAIL,
                            deepLinks =
                                listOf(navDeepLink { uriPattern = "${DEEP_LINK_BASE}score/{scoreId}" }),
                        ) { entry ->
                            val scoreId =
                                Routes.decodeScoreId(entry.arguments?.getString("scoreId").orEmpty())
                            ScoreRoute(
                                libraryVm = libraryVm,
                                scoreId = scoreId,
                                navController = navController,
                            ) { score ->
                                ScoreDetailScreen(
                                    libraryVm = libraryVm,
                                    practiceVm = practiceVm,
                                    score = score,
                                    onBack = { navController.popBackStack() },
                                    onPractice = {
                                        navController.navigate(Routes.practice(score.id))
                                    },
                                    onScore = { navController.navigate(Routes.score(score.id)) },
                                )
                            }
                        }

                        composable(
                            Routes.SCORE,
                            deepLinks =
                                listOf(
                                    navDeepLink {
                                        uriPattern = "${DEEP_LINK_BASE}score/{scoreId}/sheet"
                                    },
                                ),
                        ) { entry ->
                            val scoreId =
                                Routes.decodeScoreId(entry.arguments?.getString("scoreId").orEmpty())
                            ScoreRoute(
                                libraryVm = libraryVm,
                                scoreId = scoreId,
                                navController = navController,
                            ) { score ->
                                ScoreScreen(
                                    libraryVm = libraryVm,
                                    practiceVm = practiceVm,
                                    settingsVm = settingsVm,
                                    score = score,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }

                        composable(
                            Routes.PRACTICE,
                            deepLinks =
                                listOf(
                                    navDeepLink {
                                        uriPattern = "${DEEP_LINK_BASE}score/{scoreId}/practice"
                                    },
                                ),
                        ) { entry ->
                            val scoreId =
                                Routes.decodeScoreId(entry.arguments?.getString("scoreId").orEmpty())
                            ScoreRoute(
                                libraryVm = libraryVm,
                                scoreId = scoreId,
                                navController = navController,
                            ) { score ->
                                PracticeScreen(
                                    libraryVm = libraryVm,
                                    practiceVm = practiceVm,
                                    settingsVm = settingsVm,
                                    score = score,
                                    onBack = { navController.popBackStack() },
                                    onOpenScore = {
                                        navController.navigate(Routes.score(score.id))
                                    },
                                )
                            }
                        }

                        composable(Routes.PLAYER) {
                            FullScreenPlayer(
                                controller = practiceVm.controller,
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
            }

            if (showMiniPlayer) {
                GangMiniPlayer(
                    controller = practiceVm.controller,
                    onClick = { navController.navigate(Routes.PLAYER) },
                )
            }
        }
    }
}

/** 曲库首页路由：处理加载/错误/空态。 */
@Composable
private fun LibraryRoute(
    libraryVm: LibraryViewModel,
    navController: NavHostController,
    section: String = "library",
) {
    when {
        libraryVm.loading -> {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val cols =
                    when {
                        maxWidth > WindowSize.MediumMax -> 4
                        maxWidth > WindowSize.CompactMax -> 3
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
        }

        libraryVm.error != null -> {
            GangErrorPane(
                error =
                    com.gang.piano.domain.AppError
                        .Network(RuntimeException(libraryVm.error.orEmpty())),
                onRetry = { libraryVm.reload() },
                onSecondary = { navController.navigate(Routes.SETTINGS) },
                secondaryLabel = stringResource(R.string.app_action_go_settings),
            )
        }

        else -> {
            val library = libraryVm.library
            if (library == null) {
                GangEmptyState(
                    title = stringResource(R.string.app_library_empty_title),
                    body = stringResource(R.string.app_library_empty_body),
                    actionLabel = stringResource(R.string.app_action_retry),
                    onAction = { libraryVm.reload() },
                )
            } else {
                LibraryScreen(
                    vm = libraryVm,
                    library = library,
                    section = section,
                    onOpenScore = { navController.navigate(Routes.detail(it.id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
        }
    }
}

/** 需要指定曲目的路由：处理曲目未找到 + ScoreLoadingGate。 */
@Composable
private fun ScoreRoute(
    libraryVm: LibraryViewModel,
    scoreId: String,
    navController: NavHostController,
    content: @Composable (com.gang.piano.data.ScoreMeta) -> Unit,
) {
    val score = libraryVm.scoreById(scoreId)
    if (score == null) {
        GangEmptyState(
            title = stringResource(R.string.app_score_not_found_title),
            body = stringResource(R.string.app_score_not_found_body),
            actionLabel = stringResource(R.string.app_action_back),
            onAction = { navController.popBackStack() },
        )
        return
    }

    ScoreLoadingGate(libraryVm, score) {
        content(score)
    }
}

@Suppress("LongMethod") // 加载门三态展示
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
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
        }
        is ScoreState.Failed -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
        }
        ScoreState.Ready -> content()
    }
}
