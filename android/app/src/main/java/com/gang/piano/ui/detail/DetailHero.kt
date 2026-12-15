package com.gang.piano.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gang.piano.R
import com.gang.piano.ui.theme.BrandRedAccent
import com.gang.piano.ui.theme.Space

private val HERO_HEIGHT = 320.dp
private const val BG_BLUR_RADIUS = 24
private const val BG_SCALE = 1.2f
private const val GRADIENT_START_FRACTION = 0.3f
private const val COVER_HEIGHT_FRACTION = 0.6f
private const val COVER_WIDTH_FRACTION = 0.5f

/**
 * 沉浸式详情页顶部：封面大图 + 渐变遮罩 + 浮动导航按钮 + 标题。
 *
 * 背景模糊：Modifier.blur 在 API 31+ 可用；低版本降级为纯渐变遮罩。
 * （降级是 API 限制，非兜底——blur 对 minSdk 26 不保证硬件加速支持。）
 */
@Suppress("LongParameterList", "LongMethod") // Hero 组件参数
@Composable
internal fun DetailHero(
    coverUri: String?,
    title: String,
    composer: String,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface

    Box(
        modifier
            .fillMaxWidth()
            .height(HERO_HEIGHT),
    ) {
        // 模糊背景
        if (coverUri != null) {
            AsyncImage(
                model = coverUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = BG_SCALE
                            scaleY = BG_SCALE
                        }.blur(BG_BLUR_RADIUS.dp),
            )
        }

        // 底部渐变遮罩
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, surfaceColor),
                        startY = HERO_HEIGHT.value * GRADIENT_START_FRACTION,
                    ),
                ),
        )

        // 封面主图（居中、小一号）
        if (coverUri != null) {
            AsyncImage(
                model = coverUri,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .height(HERO_HEIGHT * COVER_HEIGHT_FRACTION)
                        .fillMaxWidth(COVER_WIDTH_FRACTION),
            )
        }

        // 浮动顶部栏：返回 + 收藏
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = Space.sm, vertical = Space.sm),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = Color.White,
                )
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(
                    if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = stringResource(R.string.cd_favorite),
                    tint = if (favorite) BrandRedAccent else Color.White,
                )
            }
        }

        // 标题叠在底部
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = Space.xl, vertical = Space.lg),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (composer.isNotBlank()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    composer,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
