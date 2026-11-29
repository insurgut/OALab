package ru.lisurgut.oalab

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.MaterialTheme
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

data class PlaybackRequest(val anime: Anime, val episode: Int, val stream: StreamVariant)

class MainActivity : ComponentActivity() {
    private var pipMode by mutableStateOf(false)
    private var playerOpen = false

    internal val playbackSystem by lazy { PlayerSystemControls(this) }

    override fun onStart() {
        super.onStart()
        playbackSystem.onStart()
    }

    override fun onStop() {
        playbackSystem.onStop()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        playbackSystem.enterAutomaticallyOnLegacyAndroid()
    }

    override fun onPictureInPictureModeChanged(active: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(active, config)
        pipMode = active
        playbackSystem.onPictureInPictureChanged(active)
        requestedOrientation = if (active) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else if (playerOpen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val library = remember { LocalLibrary(applicationContext) }
            var immersivePlayer by remember { mutableStateOf(false) }
            OALabTheme {
                val background = MaterialTheme.colorScheme.background
                val dark = isSystemInDarkTheme()
                SideEffect {
                    window.statusBarColor = background.toArgb()
                    window.navigationBarColor = background.toArgb()
                    window.decorView.systemUiVisibility = if (immersivePlayer) {
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                            View.SYSTEM_UI_FLAG_FULLSCREEN or
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    } else if (dark) 0
                    else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                        View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                }
                OALabApp(
                    library = library,
                    pipMode = pipMode,
                    fullscreen = { enabled ->
                        immersivePlayer = enabled
                        playerOpen = enabled
                        if (!pipMode) {
                            requestedOrientation = if (enabled)
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun OALabApp(
    library: LocalLibrary,
    fullscreen: (Boolean) -> Unit,
    pipMode: Boolean
) {
    var tab by remember { mutableIntStateOf(0) }
    var category by remember { mutableStateOf("Все") }
    var sorting by remember { mutableStateOf("Популярные") }
    var fromYear by remember { mutableStateOf<Int?>(null) }
    var toYear by remember { mutableStateOf<Int?>(null) }
    var search by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var homeCatalog by remember { mutableStateOf(library.cachedCatalog()) }
    var catalog by remember { mutableStateOf(homeCatalog) }
    val homeState = rememberSaveableStateHolder()
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedAnime by remember { mutableStateOf<Anime?>(null) }
    var playback by remember { mutableStateOf<PlaybackRequest?>(null) }
    var watch by remember { mutableStateOf<WatchRequest?>(null) }
    var updatesOpen by remember { mutableStateOf(false) }
    var updateScan by remember { mutableStateOf(UpdateScan()) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateRefresh by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // The UI polls every 5 seconds while in the foreground.
    // Network requests are cached/backed off to respect GitHub API limits.
    LaunchedEffect(updateRefresh, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var first = true
            while (isActive) {
                try {
                    updateScan = OAlabUpdates.check(context, force = first && updateRefresh > 0)
                } finally {
                    updateChecking = false
                }
                first = false
                delay(5_000)
            }
        }
    }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(library.catalogProvider, category, sorting, search, page, fromYear, toYear, refreshKey) {
        loading = true
        delay(1_000) // Debounce searches and all filters before network request.
        loadError = null
        try {
            val result = AnimeApi.load(library.catalogProvider, search, category, sorting, page, fromYear, toYear)
            catalog = if (page == 1) result else (catalog + result).distinctBy { it.id }
            if (page == 1 && search.isBlank() && category == "Все" &&
                fromYear == null && toYear == null && sorting == "Популярные"
            ) {
                homeCatalog = result
                library.saveCache(result)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadError = error.localizedMessage ?: "Каталог временно недоступен"
            if (catalog.isEmpty()) catalog = library.cachedCatalog()
        } finally {
            loading = false
        }
    }

    BackHandler(enabled = updatesOpen || playback != null || watch != null || selectedAnime != null) {
        if (updatesOpen) {
            updatesOpen = false
        } else if (playback != null) {
            fullscreen(false)
            playback = null
        } else if (watch != null) {
            watch = null
        } else {
            selectedAnime = null
        }
    }

    val openAnime: (Anime) -> Unit = { selectedAnime = it }
    val playOrOpen: (Anime) -> Unit = { anime ->
        watch = WatchRequest(anime, library.entry(anime)?.lastEpisode ?: 1)
    }
    val showCatalogue: (String) -> Unit = {
        category = it
        search = ""
        sorting = "Популярные"
        page = 1
        tab = 1
    }

    when {
        updatesOpen -> {
            UpdatesScreen(scan = updateScan, checking = updateChecking,
                onBack = { updatesOpen = false },
                onRescan = {
                    updateChecking = true
                    updateRefresh++
                })
        }
        playback != null -> {
            val active = playback!!
            PlayerScreen(
                request = active,
                library = library,
                onBack = {
                    fullscreen(false)
                    playback = null
                },
                onFullscreen = fullscreen,
                pipMode = pipMode,
                onSelect = { stream -> playback = active.copy(episode = stream.episode, stream = stream) }
            )
        }
        watch != null -> {
            val pending = watch!!
            WatchResolverScreen(
                request = pending,
                library = library,
                onBack = { watch = null },
                onNativePlay = { stream ->
                    watch = null
                    playback = PlaybackRequest(pending.anime, stream.episode, stream)
                }
            )
        }
        selectedAnime != null -> {
            val anime = selectedAnime!!
            DetailScreen(
                anime = anime,
                library = library,
                onBack = { selectedAnime = null },
                onWatch = { episode, preferredUrl ->
                    watch = WatchRequest(anime, episode, preferredUrl)
                }
            )
        }
        else -> {
            Scaffold(
                containerColor = Ink,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    BottomPill(
                        selected = tab, onSelect = { tab = it },
                        updateAvailable = updateScan.update != null,
                        onOpenUpdate = { updatesOpen = true }
                    )
                }
            ) { innerPadding ->
                when (tab) {
                    0 -> homeState.SaveableStateProvider("home") {
                        WheelHomeScreen(
                            modifier = Modifier.padding(innerPadding),
                            catalog = homeCatalog, library = library, onOpen = openAnime,
                            onPlay = playOrOpen, onCatalogue = { tab = 1 }
                        )
                    }
                    1 -> PlumCatalogScreen(
                        catalog = catalog, library = library, search = search,
                        onSearch = { search = it; page = 1 },
                        category = category, onCategory = { category = it; page = 1 },
                        sort = sorting, onSort = { sorting = it; page = 1 },
                        fromYear = fromYear, toYear = toYear,
                        onYears = { a, b -> fromYear = a; toYear = b; page = 1 },
                        loading = loading, error = loadError, onOpen = openAnime,
                        onPlay = playOrOpen, onMore = { if (!loading) page++ },
                        onRetry = { refreshKey++ }, modifier = Modifier.padding(innerPadding)
                    )
                    2 -> PlumLibraryScreen(library, openAnime, playOrOpen, Modifier.padding(innerPadding))
                    3 -> RecommendationsScreen(library = library, onOpen = openAnime)
                    else -> SettingsScreen(
                        library = library, onReload = { refreshKey++ },
                        onUpdates = { updatesOpen = true }
                    )
                }
            }
        }
    }
}
