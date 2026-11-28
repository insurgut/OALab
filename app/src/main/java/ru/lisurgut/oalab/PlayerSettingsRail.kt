package ru.lisurgut.oalab

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal enum class PlayerSetting(val title: String, val icon: ImageVector) {
    About("Об аниме", Icons.Rounded.Info),
    Quality("Качество", Icons.Rounded.HighQuality),
    Speed("Скорость", Icons.Rounded.Speed),
    Size("Кадр", Icons.Rounded.AspectRatio),
    Episodes("Серии", Icons.Rounded.VideoLibrary),
    Skip("Опенинг и эндинг", Icons.Rounded.SkipNext),
    Seek("Перемотка", Icons.Rounded.FastForward),
    Sound("Звук", Icons.Rounded.VolumeUp),
    Traffic("Экономия трафика", Icons.Rounded.DataSaverOn),
    Background("Фон и блокировка", Icons.Rounded.ScreenLockPortrait),
    Pip("Картинка в картинке", Icons.Rounded.PictureInPictureAlt),
    Controls("Управление", Icons.Rounded.LockOpen)
}

@Composable
internal fun PlayerSettingsRail(
    selected: PlayerSetting?,
    onSelect: (PlayerSetting?) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PlayerSetting) -> Unit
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
        val paneHeight = maxHeight
        val side = ((paneHeight - 32.dp) / 3).coerceIn(18.dp, 46.dp)
        val gap = 8.dp
        val contentHeight = side * tabs.size + gap * tabs.lastIndex
        val railHeight = minOf(paneHeight, contentHeight)
        val edge = ((railHeight - side) / 2 / (side + gap)).coerceAtLeast(.55f)
        val railWidth by animateDpAsState(
            if (selected != null) (maxWidth * .36f).coerceIn(86.dp, 156.dp) else 53.dp,
            tween(245, easing = FastOutSlowInEasing), label = "Player setting width"
        )
        val paneWidth = (maxWidth - railWidth - 38.dp).coerceIn(0.dp, 312.dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            SettingsScrollIndicator(
                progress = { (pager.currentPage + pager.currentPageOffsetFraction) / tabs.lastIndex },
                visibleFraction = railHeight / contentHeight,
                modifier = Modifier.width(24.dp).height(minOf(60.dp, railHeight * .40f))
            )
            VerticalPager(
                state = pager,
                modifier = Modifier.width(railWidth).height(railHeight),
                contentPadding = PaddingValues(vertical = (railHeight - side) / 2),
                pageSize = PageSize.Fixed(side),
                pageSpacing = gap,
                beyondViewportPageCount = 2
            ) { index ->
                val tab = tabs[index]
                val focused = pager.currentPage == index
                val opened = selected == tab
                val visible by remember(pager, index, edge) {
                    derivedStateOf { abs(index - pager.currentPage - pager.currentPageOffsetFraction) < edge }
                }
                val rounded by animateFloatAsState(
                    if (opened || tab == PlayerSetting.About || tab == PlayerSetting.Controls) 50f else 38f,
                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                    label = "Player setting corner"
                )
                val scheme = MaterialTheme.colorScheme
                val tint by animateColorAsState(
                    when {
                        opened -> scheme.primary
                        focused -> scheme.primaryContainer
                        else -> scheme.surfaceContainerHigh
                    },
                    animationSpec = tween(260),
                    label = "Player setting color"
                )
                val shape = RoundedCornerShape(percent = rounded.toInt())
                val foreground = when {
                    opened -> scheme.onPrimary
                    focused -> scheme.onPrimaryContainer
                    else -> scheme.onSurface
                }
                val width = if (opened) railWidth else side
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    Row(
                        Modifier.width(width).height(side)
                            .graphicsLayer {
                                val depth = abs(index - pager.currentPage - pager.currentPageOffsetFraction)
                                val scale = 1f - .06f * depth.coerceAtMost(2f)
                                scaleX = scale
                                scaleY = scale
                                alpha = ((edge - depth) / .28f).coerceIn(0f, 1f)
                            }
                            .clip(shape).background(tint)
                            .then(if (visible) Modifier.semantics { this.selected = opened }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { onSelect(if (opened) null else tab) }
                                )
                            else Modifier),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(side).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Icon(
                                tab.icon, tab.title.takeIf { visible && !opened },
                                Modifier.size(minOf(side * .52f, 22.dp)), tint = foreground
                            )
                        }
                        if (opened && width > side + 8.dp) {
                            Text(
                                tab.title, Modifier.padding(end = 8.dp), color = foreground,
                                style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            if (selected != null) {
                Surface(
                    Modifier.width(paneWidth).heightIn(max = paneHeight),
                    shape = RoundedCornerShape(23.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    key(selected) {
                        if (selected == PlayerSetting.About) {
                            content(selected)
                        } else {
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                content(selected)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScrollIndicator(
    progress: () -> Float,
    visibleFraction: Float,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val radius = 1.dp.toPx()
        val thumbHeight = (size.height * visibleFraction).coerceIn(minOf(8.dp.toPx(), size.height), size.height)
        val thumbTop = (size.height - thumbHeight) * progress().coerceIn(0f, 1f)
        drawLine(track, Offset(center.x, radius), Offset(center.x, size.height - radius), radius * 2, StrokeCap.Round)
        drawRoundRect(
            accent, Offset(center.x - 2.dp.toPx(), thumbTop),
            Size(4.dp.toPx(), thumbHeight), CornerRadius(2.dp.toPx())
        )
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


@Composable
internal fun PlayerOptionSwitch(library: LocalLibrary, option: PlaybackOption) {
    PlayerSettingSwitch(option.title, library.playbackOption(option)) { library.updatePlaybackOption(option, it) }
}
