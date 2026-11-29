package ru.lisurgut.oalab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val YearFilterMin = 1950
private const val YearFilterMax = 2027

fun yearTint(year: Int): Color = Color.hsl(
    hue = Math.floorMod(year.toLong() * 137, 360L).toFloat(),
    saturation = .61f,
    lightness = .69f
)

@Composable
fun AnimeYearMark(year: Int) {
    if (year <= 0) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(yearTint(year), CircleShape))
        Text(year.toString(), color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun PlumAnimeLine(
    anime: Anime, library: LocalLibrary, onOpen: () -> Unit, onPlay: () -> Unit,
    modifier: Modifier = Modifier, entry: LibraryEntry? = null
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Cover(anime.cover, Modifier.size(width = 46.dp, height = 55.dp)
                .clip(RoundedCornerShape(9.dp)), description = anime.title)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(anime.title, color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 16.sp, lineHeight = 19.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AnimeYearMark(anime.year)
                    val caption = entry?.let {
                        if (it.status == "Смотрю" && it.lastPosition > 0L) "Серия " + it.lastEpisode + " · " + episodeDuration(it.lastPosition)
                        else it.status.takeUnless { status -> status == "Не смотрел" }
                    } ?: anime.format.takeIf { it.isNotBlank() }?.replace("_", " ")
                    if (caption != null) Text(caption, Modifier.weight(1f, fill = false),
                        color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (library.isFavorite(anime)) Icon(Icons.Rounded.Favorite, "В избранном",
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                }
            }
            IconButton(onClick = onPlay) {
                Icon(Icons.Rounded.PlayArrow, "Смотреть", tint = Muted, modifier = Modifier.size(23.dp))
            }
        }
        HorizontalDivider(color = Edge.copy(alpha = .48f), thickness = .5.dp)
    }
}

@Composable
fun YearSpectrumPicker(first: Int?, last: Int?, onChange: (Int?, Int?) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YearSelect(
            label = "От", selected = first,
            years = YearFilterMin..(last ?: YearFilterMax).coerceIn(YearFilterMin, YearFilterMax),
            modifier = Modifier.weight(1f),
            onSelect = { onChange(it, last) }
        )
        YearSelect(
            label = "До", selected = last,
            years = (first ?: YearFilterMin).coerceIn(YearFilterMin, YearFilterMax)..YearFilterMax,
            modifier = Modifier.weight(1f),
            onSelect = { onChange(first, it) }
        )
    }
}

@Composable
private fun YearSelect(
    label: String, selected: Int?, years: IntRange,
    modifier: Modifier = Modifier, onSelect: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = Muted, fontSize = 11.sp)
        Box {
            Surface(
                onClick = { expanded = true },
                shape = RoundedCornerShape(11.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (selected == null) Text("Любой", color = Paper, fontSize = 13.sp)
                        else AnimeYearMark(selected)
                    }
                    Icon(Icons.Rounded.ArrowDropDown, "Выбрать год", tint = Muted)
                }
            }
            DropdownMenu(
                expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 300.dp)
            ) {
                DropdownMenuItem(
                    text = { Text("Любой") },
                    onClick = { onSelect(null); expanded = false }
                )
                years.reversed().forEach { year ->
                    DropdownMenuItem(
                        text = { AnimeYearMark(year) },
                        trailingIcon = {
                            if (selected == year) Icon(Icons.Rounded.Check, "Выбран")
                        },
                        onClick = { onSelect(year); expanded = false }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlumCatalogScreen(
    catalog: List<Anime>, library: LocalLibrary,
    search: String, onSearch: (String) -> Unit,
    category: String, onCategory: (String) -> Unit,
    sort: String, onSort: (String) -> Unit,
    fromYear: Int?, toYear: Int?, onYears: (Int?, Int?) -> Unit,
    loading: Boolean, error: String?,
    onOpen: (Anime) -> Unit, onPlay: (Anime) -> Unit,
    onMore: () -> Unit, onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val active = listOfNotNull(
        category.takeUnless { it == "Все" },
        sort.takeUnless { it == "Популярные" },
        if (fromYear != null || toYear != null) {
            (fromYear ?: YearFilterMin).toString() + "–" + (toYear ?: YearFilterMax)
        } else null
    )
    val visible = remember(catalog, fromYear, toYear) {
        if (fromYear == null && toYear == null) catalog
        else catalog.filter { it.year in (fromYear ?: YearFilterMin)..(toYear ?: YearFilterMax) }
    }

    Column(modifier.fillMaxSize().background(Ink).statusBarsPadding().padding(horizontal = 16.dp)) {
        Text("Каталог", color = Paper, style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 7.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            TextField(
                value = search, onValueChange = onSearch, modifier = Modifier.weight(1f),
                singleLine = true, shape = RoundedCornerShape(14.dp),
                placeholder = { Text("Поиск аниме") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
                trailingIcon = if (search.isNotEmpty()) {
                    { IconButton(onClick = { onSearch("") }) { Icon(Icons.Rounded.Close, "Очистить поиск") } }
                } else null,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Panel, unfocusedContainerColor = Panel,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                )
            )
            IconButton(onClick = { showFilters = true }) {
                BadgedBox(badge = { if (active.isNotEmpty()) Badge { Text(active.size.toString()) } }) {
                    Icon(Icons.Rounded.Tune, "Фильтры каталога")
                }
            }
        }
        if (active.isNotEmpty()) {
            Text(active.joinToString(" · "), color = Muted, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        }
        Spacer(Modifier.height(7.dp))
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            if (error != null) item(key = "catalog-error") { ErrorPanel(error, onRetry) }
            items(visible, key = { it.id }) { anime ->
                PlumAnimeLine(anime, library, { onOpen(anime) }, { onPlay(anime) })
            }
            when {
                loading -> item(key = "catalog-loading") {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp))
                }
                error == null && visible.isEmpty() -> item(key = "catalog-empty") {
                    Text("Ничего не нашлось", color = Muted, modifier = Modifier.padding(vertical = 18.dp))
                }
                visible.isNotEmpty() -> item(key = "catalog-more") {
                    TextButton(onClick = onMore, modifier = Modifier.fillMaxWidth()) { Text("Показать ещё") }
                }
            }
        }
    }

    if (showFilters) {
        var draftSort by rememberSaveable { mutableStateOf(sort) }
        var draftCategory by rememberSaveable { mutableStateOf(category) }
        var lower by rememberSaveable { mutableIntStateOf(fromYear ?: YearFilterMin) }
        var upper by rememberSaveable { mutableIntStateOf(toYear ?: YearFilterMax) }
        ModalBottomSheet(onDismissRequest = { showFilters = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                    .navigationBarsPadding().padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Фильтры", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = {
                        draftSort = "Популярные"
                        draftCategory = "Все"
                        lower = YearFilterMin
                        upper = YearFilterMax
                    }) { Text("Сбросить") }
                }
                CatalogChoice("Сортировка", draftSort, AnimeApi.sorting) { draftSort = it }
                CatalogChoice("Жанр", draftCategory, AnimeApi.categories) { draftCategory = it }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Годы выпуска", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    AnimeYearMark(lower)
                    Text(" — ", color = Muted)
                    AnimeYearMark(upper)
                }
                RangeSlider(
                    value = lower.toFloat()..upper.toFloat(),
                    onValueChange = { range ->
                        lower = range.start.roundToInt()
                        upper = range.endInclusive.roundToInt()
                    },
                    valueRange = YearFilterMin.toFloat()..YearFilterMax.toFloat(),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onSort(draftSort)
                        onCategory(draftCategory)
                        if (lower == YearFilterMin && upper == YearFilterMax) onYears(null, null)
                        else onYears(lower, upper)
                        showFilters = false
                    },
                    modifier = Modifier.fillMaxWidth(), elevation = null
                ) { Text("Применить") }
            }
        }
    }
}

@Composable
private fun CatalogChoice(label: String, chosen: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(chosen)
                Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp))
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                options.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item) },
                        onClick = { expanded = false; onSelect(item) },
                        trailingIcon = if (item == chosen) {{ Icon(Icons.Rounded.Check, "Выбрано") }} else null
                    )
                }
            }
        }
    }
}

@Composable
fun PlumLibraryScreen(
    library: LocalLibrary, onOpen: (Anime) -> Unit, onPlay: (Anime) -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by rememberSaveable { mutableStateOf("Все") }
    val all = library.entries.filter { it.anime.id.startsWith("aniliberty:") }
    val groups = mapOf(
        "Все" to all,
        "Смотрю" to all.filter { it.status == "Смотрю" },
        "В планах" to all.filter { it.status == "В планах" },
        "Просмотрено" to all.filter { it.status == "Просмотрено" },
        "Избранное" to all.filter { it.favorite }
    )
    val last = library.lastInProgress()
    val records = groups[mode].orEmpty().sortedByDescending { it.lastPlayedAt }
    LazyColumn(
        modifier.fillMaxSize().background(Ink).statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        item {
            Text("Библиотека", color = Paper, style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 8.dp, bottom = 5.dp))
        }
        if (last != null && mode == "Все") item {
            LibrarySpotlight(last, onPlay = { onPlay(last.anime) })
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                groups.forEach { (label, group) ->
                    FilterChip(
                        selected = mode == label,
                        onClick = { mode = label },
                        label = { Text("$label · ${group.size}", maxLines = 1) },
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        }
        items(records, key = { it.anime.id }) { entry ->
            PlumAnimeLine(entry.anime, library, { onOpen(entry.anime) }, { onPlay(entry.anime) }, entry = entry)
        }
        if (records.isEmpty()) item {
            Text("Здесь пока пусто", color = Muted, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 14.dp))
        }
    }
}

@Composable
private fun LibrarySpotlight(entry: LibraryEntry, onPlay: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shapes = remember { ArtworkShapes(recommendationSilhouettes) }
    var tint by remember(entry.anime.cover) { mutableStateOf<Color?>(null) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerLow)
            .clickable(onClick = onPlay).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Продолжить просмотр", color = scheme.primary, style = MaterialTheme.typography.labelMedium)
            Text(entry.anime.title, color = Paper, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val position = if (entry.lastPosition > 0L) " · " + episodeDuration(entry.lastPosition) else ""
            Text("Серия " + entry.lastEpisode + position, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.size(92.dp, 83.dp)) {
            ArtworkSilhouette(shapes, { 3f }, tint ?: scheme.secondaryContainer,
                Modifier.align(Alignment.CenterStart).size(76.dp))
            ArtworkCover(entry.anime.cover,
                Modifier.align(Alignment.BottomEnd).size(47.dp, 65.dp).clip(RoundedCornerShape(9.dp))) {
                tint = it
            }
        }
    }
}
