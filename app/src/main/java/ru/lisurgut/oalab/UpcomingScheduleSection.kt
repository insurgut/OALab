package ru.lisurgut.oalab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalDate

private val scheduleTints = listOf(
    Color(0xFFFFA59F), Color(0xFFFFD48C), Color(0xFFC3D991), Color(0xFF8EDAC8),
    Color(0xFFA2CAFA), Color(0xFFC9B5F5), Color(0xFFF1ACD1)
)

private fun scheduleTint(date: LocalDate): Color = scheduleTints[date.dayOfWeek.value - 1]

@Composable
fun UpcomingScheduleSection(library: LocalLibrary, onOpen: (Anime) -> Unit, modifier: Modifier = Modifier) {
    var schedule by remember(library) { mutableStateOf(library.cachedWeeklySchedule()) }
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var requestId by remember { mutableIntStateOf(0) }
    var selectedDate by rememberSaveable { mutableStateOf<Long?>(null) }
    val today by produceState(LocalDate.now()) {
        while (isActive) {
            value = LocalDate.now()
            delay(30_000)
        }
    }

    LaunchedEffect(library, requestId) {
        var first = true
        while (isActive) {
            if (!first || requestId != 0 || !library.weeklyScheduleCacheFresh()) {
                refreshing = true
                failed = false
                try {
                    schedule = AniLibertyApi.resolveWeeklySchedule()
                    if (schedule.isNotEmpty()) library.saveWeeklySchedule(schedule)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    refreshing = false
                }
            }
            first = false
            delay(30 * 60_000L)
        }
    }

    val days = remember(schedule, today) { UpcomingSchedule.byDate(schedule, today) }
    val active = days.firstOrNull { it.date.toEpochDay() == selectedDate }
        ?: days.firstOrNull { it.items.isNotEmpty() }
        ?: days.first()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Скоро выйдет", Modifier.weight(1f), color = Paper, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { requestId++ }, enabled = !refreshing, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Refresh, "Обновить расписание", Modifier.size(19.dp), tint = Muted)
            }
        }
        if (schedule.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(days, key = { it.date.toEpochDay() }) { day ->
                    val chosen = active.date == day.date
                    Column(
                        Modifier.width(43.dp).heightIn(min = 46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (chosen) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                            .semantics { selected = chosen }
                            .clickable(role = Role.Tab) { selectedDate = day.date.toEpochDay() }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(24.dp).background(scheduleTint(day.date), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(day.date.dayOfMonth.toString(), color = Color(0xFF222129), style = MaterialTheme.typography.labelSmall)
                        }
                        Text(UpcomingSchedule.shortDay(day.date), color = if (chosen) Paper else Muted,
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (active.items.isNotEmpty()) {
            key(active.date.toEpochDay()) { ScheduleCarousel(active, onOpen) }
        } else {
            Text(
                when {
                    refreshing -> "Загружаем расписание…"
                    failed -> "Не удалось обновить расписание"
                    else -> "На этот день релизов нет"
                },
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ScheduleCarousel(day: ScheduledDay, onOpen: (Anime) -> Unit) {
    val pager = rememberPagerState { day.items.size }
    val shapes = remember { ArtworkShapes(recommendationSilhouettes) }
    PagerScrollHaptics(pager)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tileWidth = if (day.items.size == 1) maxWidth.coerceAtMost(290.dp)
        else (maxWidth * .80f).coerceAtMost(272.dp)
        HorizontalPager(
            state = pager, pageSize = PageSize.Fixed(tileWidth), pageSpacing = 8.dp,
            key = { day.items[it].anime.id }
        ) { index ->
            val item = day.items[index]
            var tint by remember(item.anime.cover) { mutableStateOf<Color?>(null) }
            Box(
                Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable(role = Role.Button) { onOpen(item.anime) }
            ) {
                ArtworkSilhouette(
                    shapes, { index * 2f + (pager.currentPage - index) + pager.currentPageOffsetFraction },
                    tint ?: scheduleTint(day.date),
                    Modifier.align(Alignment.Center).size(89.dp)
                )
                ArtworkCover(
                    item.anime.cover,
                    Modifier.align(Alignment.BottomEnd).padding(7.dp).size(width = 49.dp, height = 68.dp)
                        .clip(RoundedCornerShape(8.dp))
                ) { tint = it }
                Row(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).background(scheduleTint(day.date), CircleShape))
                    Text(UpcomingSchedule.displayDate(day.date), color = Paper, style = MaterialTheme.typography.labelSmall)
                }
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(start = 8.dp, end = 62.dp, bottom = 8.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                ) {
                    Text(item.anime.title, color = Paper, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    item.nextEpisode?.let {
                        Text("Ожидается серия " + it, color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
