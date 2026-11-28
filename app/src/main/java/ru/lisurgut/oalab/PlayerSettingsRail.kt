package ru.lisurgut.oalab

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.abs

internal enum class PlayerSetting(val title: String, val icon: ImageVector, val silhouette: Int) {
    Quality("Качество", Icons.Rounded.HighQuality, 1),
    Speed("Скорость", Icons.Rounded.Speed, 4),
    Size("Кадр", Icons.Rounded.AspectRatio, 2),
    Episodes("Серии", Icons.Rounded.VideoLibrary, 3),
    Skip("Опенинг и эндинг", Icons.Rounded.SkipNext, 0),
    Seek("Перемотка", Icons.Rounded.FastForward, 5),
    Sound("Звук", Icons.Rounded.VolumeUp, 7),
    Traffic("Экономия трафика", Icons.Rounded.DataSaverOn, 6)
}

private val playerSettingSquare by lazy {
    RoundedPolygon(
        vertices = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
        perVertexRounding = listOf(
            CornerRounding(.32f), CornerRounding(.13f), CornerRounding(.13f), CornerRounding(.32f)
        ),
        centerX = .5f, centerY = .5f
    ).normalized()
}

@Composable
internal fun PlayerSettingsRail(
    selected: PlayerSetting?,
    onSelect: (PlayerSetting?) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(PlayerSetting) -> Unit
) {
    val tabs = PlayerSetting.entries
    val pager = rememberPagerState(initialPage = selected?.ordinal ?: 0) { tabs.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) onSelect(null)
    }
    LaunchedEffect(selected) {
        if (selected != null && selected.ordinal != pager.currentPage) pager.animateScrollToPage(selected.ordinal)
    }
    PagerScrollHaptics(pager)

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val side = minOf(48.dp, maxHeight * .56f)
        val stride = ((maxHeight - side) / 5f).coerceAtMost(40.dp)
        val paneWidth = (maxWidth - 55.dp).coerceIn(0.dp, 276.dp)
        val paneHeight = maxHeight
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            VerticalPager(
                state = pager,
                modifier = Modifier.width(53.dp).fillMaxHeight(),
                contentPadding = PaddingValues(vertical = (paneHeight - side) / 2),
                pageSize = PageSize.Fixed(side),
                pageSpacing = stride - side,
                beyondViewportPageCount = 2
            ) { index ->
                val tab = tabs[index]
                val focused = pager.currentPage == index
                val opened = selected == tab
                val visible by remember(pager, index) {
                    derivedStateOf { abs(index - pager.currentPage - pager.currentPageOffsetFraction) < 2.5f }
                }
                val morph = remember(tab) { Morph(recommendationSilhouettes[tab.silhouette], playerSettingSquare) }
                val progress by animateFloatAsState(
                    if (opened) 1f else 0f, tween(240), label = "Player setting shape"
                )
                val scheme = MaterialTheme.colorScheme
                val tint by animateColorAsState(
                    when {
                        opened -> scheme.primary
                        focused -> scheme.primaryContainer
                        else -> scheme.surfaceContainerHigh
                    },
                    label = "Player setting color"
                )
                Box(
                    Modifier.size(side)
                        .zIndex(-abs(index - pager.currentPage).toFloat())
                        .graphicsLayer {
                            val depth = abs(index - pager.currentPage - pager.currentPageOffsetFraction)
                            val scale = 1f - .09f * depth.coerceAtMost(2f)
                            scaleX = scale
                            scaleY = scale
                            alpha = ((2.5f - depth) / .63f).coerceIn(0f, 1f)
                        }
                        .then(if (visible) Modifier.semantics { this.selected = opened }
                            .clickable(role = Role.Button) { onSelect(if (opened) null else tab) }
                        else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.fillMaxSize().padding(2.dp)) {
                        val outline = Path()
                        var first = true
                        morph.forEachCubic(progress) { cubic ->
                            if (first) {
                                outline.moveTo(cubic.anchor0X * size.width, cubic.anchor0Y * size.height)
                                first = false
                            }
                            outline.cubicTo(
                                cubic.control0X * size.width, cubic.control0Y * size.height,
                                cubic.control1X * size.width, cubic.control1Y * size.height,
                                cubic.anchor1X * size.width, cubic.anchor1Y * size.height
                            )
                        }
                        outline.close()
                        drawPath(outline, tint)
                    }
                    Icon(
                        tab.icon, tab.title.takeIf { visible }, Modifier.size(21.dp),
                        tint = when {
                            opened -> scheme.onPrimary
                            focused -> scheme.onPrimaryContainer
                            else -> scheme.onSurface
                        }
                    )
                }
            }
            Crossfade(selected, animationSpec = tween(180), label = "Player settings panel") { tab ->
                if (tab != null) {
                    Surface(
                        Modifier.width(paneWidth).heightIn(max = paneHeight),
                        shape = RoundedCornerShape(topStart = 9.dp, bottomStart = 9.dp, topEnd = 24.dp, bottomEnd = 24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        key(tab) {
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(tab.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                content(tab)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> PlayerSettingChoices(
    choices: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (choice in choices) {
            FilterChip(
                selected = choice == selected,
                onClick = { onSelect(choice) },
                label = { Text(label(choice)) }
            )
        }
    }
}

@Composable
internal fun PlayerSettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Switch(checked = value, onCheckedChange = onChange)
    }
}
