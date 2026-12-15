package com.gang.piano.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** 间距只保留 4 的倍数六档，别再出现 6/10/14/18 这种野生值。 */
object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 圆角 Token。 */
object Radius {
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val pill = 999.dp
}

/** 阴影 Token。 */
object Elevation {
    val none = 0.dp
    val sm = 2.dp
    val md = 4.dp
    val lg = 8.dp
}

/** 描边 Token。 */
object Stroke {
    val hairline = 1.dp
    val thick = 2.dp
}

/** M3 Shapes，统一使用 Radius Token。 */
internal val AppShapes =
    Shapes(
        small = RoundedCornerShape(Radius.sm),
        medium = RoundedCornerShape(Radius.md),
        large = RoundedCornerShape(Radius.lg),
    )
