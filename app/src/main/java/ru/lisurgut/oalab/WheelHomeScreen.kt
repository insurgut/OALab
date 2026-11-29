package ru.lisurgut.oalab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random

private const val RecommendationsPerRound = 6
internal val HomeWheelHeight = 162.dp

@Composable
fun WheelHomeScreen(
    modifier: Modifier,
    catalog: List<Anime>,
    library: LocalLibrary,
    onOpen: (Anime) -> Unit,
    onPlay: (Anime) -> Unit,
    onCatalogue: () -> Unit
) {
    val today by produceState(LocalDate.now()) {
        while (true) {
            value = LocalDate.now()
            delay(30_000)
        }
    }
    val day = today.toEpochDay()
    var shuffleDay by rememberSaveable { mutableLongStateOf(day) }
    var savedRound by rememberSaveable { mutableIntStateOf(0) }
    val round = if (shuffleDay == day) savedRound else 0
    var retry by remember { mutableIntStateOf(0) }
    var candidates by remember(library) {
        mutableStateOf(library.recommendationCandidates())
    }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val history = library.entries.toList()
    val known = remember(history, library.hiddenRecommendations) {
        history.map { it.anime.id }.toSet() + library.hiddenRecommendations
    }
    val available = remember(catalog, candidates, known) {
        (catalog + candidates).distinctBy { it.id }.count {
            it.id.startsWith("aniliberty:") && it.id !in known
        }
    }
    LaunchedEffect(available < RecommendationsPerRound, retry) {
        if (available >= RecommendationsPerRound && retry == 0) return@LaunchedEffect
        loading = true
        failed = false
        try {
            val page = if (available == 0) 1 else 2
            val fetched = AnimeApi.load(library.catalogProvider, page = page)
            if (fetched.isNotEmpty()) {
                candidates = (candidates + fetched).distinctBy { it.id }
            } else {
                failed = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    val genres = library.recommendationGenres
    val hidden = library.hiddenRecommendations
    val mode = library.recommendationMode
    val ranked = remember(catalog, candidates, history, genres, hidden, mode, today) {
        RecommendationEngine.rank(
            candidates = (catalog + candidates).distinctBy { it.id },
            history = history, explicitGenres = genres, hidden = hidden, mode = mode
        ).map { it.anime }.shuffled(Random(today.toEpochDay()))
    }
    val picks = remember(ranked, round) {
        if (ranked.size <= RecommendationsPerRound) {
            val shift = round % ranked.size.coerceAtLeast(1)
            ranked.drop(shift) + ranked.take(shift)
        } else {
            val groupCount = (ranked.size + RecommendationsPerRound - 1) / RecommendationsPerRound
            val group = round % groupCount
            ranked.filterIndexed { index, _ -> index % groupCount == group }
        }
    }
    val haptics = LocalHapticFeedback.current
    val shuffle = {
        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
        shuffleDay = day
        savedRound = if (round == Int.MAX_VALUE) 0 else round + 1
    }

    val last = library.lastInProgress()
    val anime = last?.anime
    val context = LocalContext.current
    LaunchedEffect(context) {
        HomeCharactersData.clearRetiredArtwork(context)
    }

    val positionMs = last?.let {
        library.episodePosition(it.anime, it.lastEpisode)
            .takeIf { position -> position > 0L } ?: it.lastPosition
    } ?: 0L

    Column(modifier.fillMaxSize().background(Ink).statusBarsPadding().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            Text(
                "OA Lab", Modifier.align(Alignment.BottomCenter).padding(bottom = if (anime == null) 8.dp else 1.dp), color = Paper,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onCatalogue, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Rounded.Search, "Поиск аниме", tint = Paper)
            }
        }
        if (anime != null) HomeCharacterStrip(anime)
        ContinueWatchingCard(
            entry = last, positionMs = positionMs,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            onPlay = onPlay, onCatalogue = onCatalogue
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Рекомендации на сегодня", Modifier.weight(1f), color = Paper,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = shuffle, enabled = ranked.size > 1) {
                Icon(Icons.Rounded.Shuffle, "Встряхнуть рекомендации")
            }
        }
        Box(Modifier.fillMaxWidth().height(HomeWheelHeight), contentAlignment = Alignment.Center) {
            if (picks.isEmpty()) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    failed -> TextButton(onClick = { retry++ }) { Text("Повторить загрузку") }
                    else -> TextButton(onClick = onCatalogue) { Text("Открыть каталог") }
                }
            } else {
                key(day, round) {
                    HomeArtworkWheel(picks, day, onOpen, Modifier.fillMaxSize(), round = round)
                }
            }
        }
        UpcomingScheduleSection(library, onOpen, Modifier.padding(bottom = 14.dp))
    }
}

@Composable
private fun ContinueWatchingCard(
    entry: LibraryEntry?,
    positionMs: Long,
    modifier: Modifier,
    onPlay: (Anime) -> Unit,
    onCatalogue: () -> Unit
) {
    val shape = RoundedCornerShape(23.dp)
    val scheme = MaterialTheme.colorScheme
    val image = entry?.anime?.let { it.banner.ifBlank { it.cover } }.orEmpty()
    val hasArtwork = image.startsWith("http")
    val foreground = if (hasArtwork) Color.White else scheme.onPrimaryContainer
    val accent = if (hasArtwork) Color.White else scheme.primary
    val shade = Color(0xFF0D1020)
    val action = { if (entry == null) onCatalogue() else onPlay(entry.anime) }
    Box(
        modifier.clip(shape)
            .background(scheme.primaryContainer)
            .clickable(role = Role.Button, onClick = action)
    ) {
        if (hasArtwork) {
            Cover(image, Modifier.matchParentSize())
            Box(
                Modifier.matchParentSize().background(
                    Brush.horizontalGradient(
                        0f to shade.copy(alpha = .96f),
                        .56f to shade.copy(alpha = .88f),
                        1f to shade.copy(alpha = .58f)
                    )
                )
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 110.dp)
                .padding(start = 19.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "Продолжить просмотр", color = accent,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    entry?.anime?.title ?: "Выбрать аниме",
                    color = foreground, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry != null) {
                    val seconds = positionMs.coerceAtLeast(0L) / 1_000
                    val time = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                    Text(
                        "Серия ${entry.lastEpisode} · $time",
                        color = foreground.copy(alpha = .86f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Box(
                Modifier.size(46.dp).background(
                    if (hasArtwork) Color.White.copy(alpha = .94f) else scheme.primary, CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (entry == null) Icons.Rounded.ArrowForward else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (hasArtwork) shade else scheme.onPrimary
                )
            }
        }
    }
}

internal data class HomeWheelDetails(val date: String, val dateTint: Color, val episode: String?)

@Composable
internal fun HomeArtworkWheel(
    titles: List<Anime>,
    seed: Long,
    onOpen: (Anime) -> Unit,
    modifier: Modifier = Modifier,
    round: Int = 0,
    details: (Int) -> HomeWheelDetails? = { null }
) {
    if (titles.isEmpty()) return
    val shapes = remember(seed) { ArtworkShapes(recommendationSilhouettes.shuffled(Random(seed))) }
    val repeats = if (titles.size >= 3) 1_000 else 1
    val pager = rememberPagerState(initialPage = titles.size * (repeats / 2)) {
        titles.size * repeats
    }
    PagerScrollHaptics(pager)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val wheelWidth = maxWidth.coerceAtMost(552.dp)
        val gap = 4.dp
        val pageWidth = (wheelWidth - gap * 2) / 3
        val sidePadding = (wheelWidth - pageWidth) / 2
        val drop = with(LocalDensity.current) { (maxHeight * .09f).toPx() }
        HorizontalPager(
            state = pager,
            modifier = Modifier.width(wheelWidth).fillMaxHeight(),
            pageSize = PageSize.Fixed(pageWidth),
            contentPadding = PaddingValues(horizontal = sidePadding),
            pageSpacing = gap,
            key = { "${it / titles.size}:${titles[it % titles.size].id}" }
        ) { index ->
            val titleIndex = index % titles.size
            val anime = titles[titleIndex]
            val base = titleIndex * 2 + round % recommendationSilhouettes.size
            WheelTile(
                anime = anime, shapes = shapes, details = details(titleIndex),
                phase = { base + (pager.currentPage - index) + pager.currentPageOffsetFraction },
                modifier = Modifier.fillMaxWidth().fillMaxHeight(.88f)
                    .graphicsLayer {
                        val distance = (index - pager.currentPage - pager.currentPageOffsetFraction)
                            .coerceIn(-2f, 2f)
                        val edge = abs(distance).coerceAtMost(1.4f)
                        translationY = drop * edge
                        scaleX = 1f - edge * .12f
                        scaleY = scaleX
                    },
                onOpen = { onOpen(anime) }
            )
        }
    }
}

@Composable
private fun WheelTile(
    anime: Anime,
    shapes: ArtworkShapes,
    phase: () -> Float,
    details: HomeWheelDetails?,
    modifier: Modifier,
    onOpen: () -> Unit
) {
    BoxWithConstraints(
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null, role = Role.Button, onClick = onOpen
        ),
        contentAlignment = Alignment.TopCenter
    ) {
        val figureSize = minOf(maxWidth * .82f, maxHeight * .61f)
        val posterHeight = minOf(maxHeight * (if (details?.episode == null) .51f else .47f), maxWidth * .87f)
        val fallback = MaterialTheme.colorScheme.secondaryContainer
        var tint by remember(anime.cover) { mutableStateOf<Color?>(null) }
        ArtworkSilhouette(
            shapes, phase, tint ?: fallback,
            Modifier.align(Alignment.TopStart).offset(x = maxWidth * .04f, y = 4.dp).size(figureSize)
        )
        ArtworkCover(
            anime.cover,
            Modifier.align(Alignment.TopEnd)
                .padding(top = maxHeight * .22f, end = maxWidth * .04f)
                .height(posterHeight).width(posterHeight * .72f)
                .clip(RoundedCornerShape(9.dp))
        ) { tint = it }
        if (details != null) {
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 4.dp)
                    .background(Ink, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).background(details.dateTint, CircleShape))
                Text(details.date, color = Paper, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                anime.title, color = Paper, fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            details?.episode?.let {
                Text(it, color = Muted, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
