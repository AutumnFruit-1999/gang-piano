package com.gang.piano.ui

import androidx.compose.runtime.Composable
import com.gang.piano.ui.navigation.GangNavHost

/**
 * App 根入口。
 *
 * 路由、转场、深链、状态恢复全由 [GangNavHost] 处理。
 */
@Composable
fun AppRoot() {
    GangNavHost()
}
