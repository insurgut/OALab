package ru.lisurgut.oalab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Скоро выйдет", Modifier.weight(1f), color = Paper,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { requestId++ }, enabled = !refreshing) {
                Icon(Icons.Rounded.Refresh, "Обновить расписание")
            }
        }
        if (schedule.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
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
            val date = active.date
            val titles = remember(active) { active.items.map { it.anime } }
            key(date.toEpochDay()) {
                HomeArtworkWheel(titles, date.toEpochDay(), onOpen, Modifier.height(HomeWheelHeight)) { index ->
                    HomeWheelDetails(
                        UpcomingSchedule.displayDate(date), scheduleTint(date),
                        active.items[index].nextEpisode?.let { "Ожидается серия " + it }
                    )
                }
            }
        } else {
            Text(
                when {
                    refreshing -> "Загружаем расписание…"
                    failed -> "Не удалось обновить расписание"
                    else -> "На этот день релизов нет"
                },
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
