package ru.lisurgut.oalab

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun TimelineEpisodeCards(
    queue: List<StreamVariant>,
    durations: List<Long>,
    activeIndex: Int,
    previewIndex: Int?,
    slideshows: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (queue.isEmpty()) return
    val highlighted = (previewIndex ?: activeIndex).coerceIn(queue.indices)
    val chapterState = rememberLazyListState(initialFirstVisibleItemIndex = highlighted)
    val scheme = MaterialTheme.colorScheme
    val starts = remember(durations) { EpisodeTimeline.chapterStarts(durations) }
    LaunchedEffect(highlighted, queue.size) {
        if (chapterState.layoutInfo.visibleItemsInfo.none { it.index == highlighted }) {
            chapterState.animateScrollToItem(highlighted)
        }
    }
    LazyRow(
        state = chapterState,
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(queue, key = { _, stream -> stream.episode }) { index, stream ->
            val selected = index == highlighted
            val background = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh
            val foreground = if (selected) scheme.onPrimaryContainer else scheme.onSurface
            Row(
                Modifier.width(166.dp).height(56.dp).clip(RoundedCornerShape(15.dp))
                    .background(background).clickable(role = Role.Button) { onSelect(index) }.padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                    AnimatedEpisodePreview(stream, Modifier.fillMaxSize(), active = slideshows, contentScale = ContentScale.Crop)
                    if (selected) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(19.dp)
                            .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = .55f)), tint = Color.White)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Серия " + stream.episode, color = foreground, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    stream.details?.title?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = foreground, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val timing = starts.getOrNull(index)?.let { "Начало " + timelineTime(it) }
                        ?: durations.getOrNull(index)?.takeIf { it > 0 }?.let(::episodeDuration)
                    timing?.let { Text(it, color = foreground.copy(alpha = .78f), fontSize = 10.sp) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CombinedTimelineBar(
    queue: List<StreamVariant>,
    activeIndex: Int,
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    chapterBoundaries: List<Float>,
    combined: Boolean,
    pendingSeek: Long?,
    onPreview: (Long) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val position = pendingSeek ?: positionMs
    val progress = if (durationMs > 0L) (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buffered = if (durationMs > 0L) (bufferedPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val accent = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val intensity by animateFloatAsState(if (pendingSeek == null) .7f else 1.25f, label = "Timeline wave")

    Column(modifier) {
        Slider(
            value = progress,
            onValueChange = { onPreview((it.toDouble() * durationMs).toLong()) },
            onValueChangeFinished = onCommit,
            enabled = durationMs > 0,
            modifier = Modifier.fillMaxWidth().height(36.dp),
            thumb = {
                Box(
                    Modifier.width(10.dp).height((14 + 5 * intensity).dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.width(4.dp).fillMaxHeight()
                        .background(accent, RoundedCornerShape(3.dp)))
                }
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                    val center = size.height / 2
                    fun x(fraction: Float) = size.width * if (rtl) 1f - fraction else fraction
                    fun flat(end: Float, color: Color) {
                        if (end > progress) drawLine(
                            color, Offset(x(progress), center), Offset(x(end), center), 3.dp.toPx(), StrokeCap.Round
                        )
                    }
                    flat(1f, Color.White.copy(alpha = .25f))
                    flat(buffered, Color.White.copy(alpha = .5f))
                    val end = progress * size.width
                    if (end > 0f) {
                        val wavelength = 22.dp.toPx()
                        val amplitude = 3.dp.toPx() * intensity
                        val step = 2.dp.toPx()
                        val line = Path().apply {
                            moveTo(x(0f), center)
                            var offset = minOf(step, end)
                            while (offset < end) {
                                val envelope = minOf(1f, (end - offset) / (wavelength * .45f))
                                val y = center + amplitude * envelope * sin((offset / wavelength) * 2f * PI.toFloat())
                                lineTo(x(offset / size.width), y)
                                offset += step
                            }
                            lineTo(x(progress), center)
                        }
                        drawPath(line, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                    }
                    for (boundary in chapterBoundaries) {
                        drawCircle(Color.White.copy(alpha = .76f), 1.8.dp.toPx(), Offset(x(boundary), center))
                    }
                }
            }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timelineTime(position), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            val label = if (combined) "Общий таймлайн" else queue.getOrNull(activeIndex)?.let { "Серия " + it.episode }.orEmpty()
            Text(label, color = Color.White.copy(alpha = .72f), fontSize = 10.sp)
            Text(if (durationMs > 0) episodeDuration(durationMs) else "—:—", color = Color.White, fontSize = 11.sp)
        }
    }
}

private fun timelineTime(timeMs: Long): String = if (timeMs <= 0L) "0:00" else episodeDuration(timeMs)

/**
 * Preview follows the actual chapter containing the drag point. A cached real frame
 * is preferred; AniLibria's real episode preview image is the safe fallback.
 */
@Composable
fun CombinedSeekPreview(
    stream: StreamVariant,
    localTimeMs: Long,
    globalTimeMs: Long,
    chapterStartMs: Long,
    showGlobal: Boolean,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val duration = stream.details?.durationMs ?: 0L
    val sampleIndex = if (duration > 0L)
        ((localTimeMs.toDouble() / duration) * 10).toInt().coerceIn(0, 9)
    else 0
    var cached by remember(stream.url) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(stream.url, sampleIndex) {
        cached = EpisodeFrames.cachedFrame(context.applicationContext, stream, localTimeMs)
    }
    Row(
        modifier.clip(RoundedCornerShape(15.dp))
            .background(Color(0xF019191F))
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.width(106.dp).height(60.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF32323A)),
            contentAlignment = Alignment.Center
        ) {
            if (cached != null) {
                Image(
                    bitmap = cached!!.asImageBitmap(), contentScale = ContentScale.Fit,
                    contentDescription = "Кадр серии " + stream.episode,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (!stream.details?.previewUrl.isNullOrBlank()) {
                AsyncImage(
                    model = stream.details?.previewUrl,
                    contentScale = ContentScale.Fit,
                    contentDescription = "Предпросмотр серии " + stream.episode,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("Серия " + stream.episode,
                    color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Серия " + stream.episode,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            Text(
                stream.details?.title?.ifBlank { "Без названия" } ?: "Без названия",
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = .85f),
                fontSize = 11.sp, lineHeight = 13.sp
            )
            Text(
                if (showGlobal)
                    timelineTime(localTimeMs) + " · всего " + timelineTime(globalTimeMs)
                else timelineTime(localTimeMs),
                color = Color.White.copy(alpha = .9f), fontSize = 10.sp
            )
            if (showGlobal) {
                Text(
                    "Начало: " + timelineTime(chapterStartMs),
                    color = Color.White.copy(alpha = .66f),
                    fontSize = 10.sp
                )
            }
        }
    }
}
