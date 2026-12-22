@file:Suppress("MagicNumber") // Canvas illustration coordinates and visual proportions.

package com.gang.piano.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gang.piano.ui.theme.Space

/** 琴房的公共结构；窄屏保留完整文字导航，触控目标至少 48dp。 */
@Composable
fun QuietRoomShell(
    selected: String,
    onNavigate: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    if (selected.startsWith("practice/") || selected.startsWith("score/") || selected == "player") {
        content()
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val expanded = maxWidth >= 900.dp
        if (expanded) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(184.dp).fillMaxHeight().padding(Space.lg)) {
                    QuietBrand()
                    Spacer(Modifier.height(48.dp))
                    QuietDestinations.forEach { destination ->
                        NavigationDrawerItem(
                            label = { Text(destination.title, style = MaterialTheme.typography.bodySmall) },
                            selected = destination.route == selected,
                            onClick = { onNavigate(destination.route) },
                            icon = { Icon(destination.icon, null, Modifier.size(20.dp)) },
                            modifier = Modifier.padding(bottom = Space.sm),
                            colors =
                                NavigationDrawerItemDefaults.colors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                ),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        "把时间，留给弹琴。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = Space.xl),
                    )
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { content() }
                NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                    QuietDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = selected == destination.route,
                            onClick = { onNavigate(destination.route) },
                            icon = { Icon(destination.icon, destination.title) },
                            label = { Text(destination.title, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        }
    }
}

private data class QuietDestination(
    val route: String,
    val title: String,
    val icon: ImageVector,
)

private val QuietDestinations =
    listOf(
        QuietDestination("library", "曲库", Icons.Outlined.GridView),
        QuietDestination("favorites", "我的收藏", Icons.Outlined.FavoriteBorder),
        QuietDestination("downloads", "离线曲谱", Icons.Outlined.Download),
        QuietDestination("settings", "设置", Icons.Outlined.Settings),
    )

@Composable
fun QuietBrand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text("Ⅲ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.displaySmall)
        Column {
            Text("gang piano", fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleLarge)
            Text(
                "YOUR PERSONAL PIANO ROOM",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun QuietScoreCover(
    uri: String?,
    key: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        QuietArtwork(key, Modifier.fillMaxSize())
        if (!uri.isNullOrBlank()) {
            AsyncImage(
                model = uri,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.align(Alignment.BottomStart).padding(Space.lg)) {
                Text(
                    title,
                    color = Color(0xFFFFFBEA),
                    fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                )
                Text(
                    "GANG PIANO · SELECTED SCORES",
                    color = Color(0xFFFFFBEA),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

/** 无封面时绘制本地山月插画，色彩由曲目 ID 稳定决定。 */
@Composable
fun QuietArtwork(
    key: String,
    modifier: Modifier = Modifier,
) {
    val palettes =
        listOf(
            listOf(Color(0xFFB5C2AA), Color(0xFF839A85), Color(0xFF4D7161)),
            listOf(Color(0xFFC5A484), Color(0xFFAC7054), Color(0xFF814D3F)),
            listOf(Color(0xFFB7CDD0), Color(0xFF71969B), Color(0xFF486F78)),
            listOf(Color(0xFFC7BBC4), Color(0xFFAA949F), Color(0xFF8E8799)),
        )
    val palette = palettes[(key.hashCode() and Int.MAX_VALUE) % palettes.size]
    Canvas(modifier) {
        drawRect(palette[0])
        drawCircle(Color(0xFFEFEBCA), size.minDimension * .17f, Offset(size.width * .7f, size.height * .3f))
        drawPath(
            Path().apply {
                moveTo(0f, size.height * .7f)
                lineTo(size.width * .35f, size.height * .37f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            },
            palette[1],
        )
        drawPath(
            Path().apply {
                moveTo(0f, size.height * .95f)
                lineTo(size.width, size.height * .45f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            },
            palette[2],
        )
    }
}
