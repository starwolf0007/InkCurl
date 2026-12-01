package app.inkcurl.designlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.adaptive.HardwarePreset
import app.inkcurl.designlab.adaptive.TabletUiMode
import app.inkcurl.designlab.model.SampleLabCatalog
import app.inkcurl.designlab.theme.InkCurlDesignLabTheme
import app.inkcurl.designlab.theme.InkCurlFilterChip
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.LabThemeMode
import app.inkcurl.designlab.theme.inkCurl
import kotlinx.coroutines.launch

enum class LabDestination(
    val label: String,
    val shortLabel: String,
    val icon: ImageVector,
) {
    Library("Library Home", "Library", Icons.Outlined.CollectionsBookmark),
    Discover("Get New Stories", "Stories", Icons.Outlined.Explore),
    Canvas("Reading Canvas", "Canvas", Icons.Outlined.AutoStories),
    Tokens("Design System", "Tokens", Icons.Outlined.Palette),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkCurlDesignLabApp(
    initialPreset: HardwarePreset = HardwarePreset.LiveWindow,
    initialTheme: LabThemeMode = LabThemeMode.ArchivalLight,
) {
    // Persistent interactive prototype state — survives fold/unfold/resize/theme changes
    var destination by rememberSaveable { mutableStateOf(LabDestination.Library) }
    var themeMode by rememberSaveable { mutableStateOf(initialTheme) }
    var hardwarePreset by rememberSaveable { mutableStateOf(initialPreset) }
    var tabletUiMode by rememberSaveable { mutableStateOf(TabletUiMode.Automatic) }
    var explicitColumns by rememberSaveable { mutableStateOf<Int?>(null) }

    // Lab state toggles for visual review
    var showLabSheet by rememberSaveable { mutableStateOf(false) }
    var simulateEmptyLibrary by rememberSaveable { mutableStateOf(false) }
    var simulateDiscoveryLoading by rememberSaveable { mutableStateOf(false) }
    var simulateSourceError by rememberSaveable { mutableStateOf(false) }
    var showHingeGuide by rememberSaveable { mutableStateOf(true) }

    // Library Home state
    var stories by remember { mutableStateOf(SampleLabCatalog.initialStories) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var libraryMedium by rememberSaveable { mutableStateOf(LibraryMediumFilter.All) }
    var libraryOfflineOnly by rememberSaveable { mutableStateOf(false) }
    var libraryShelf by rememberSaveable { mutableStateOf("All Shelves") }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    val libraryGridState = rememberLazyStaggeredGridState()

    // Get New Stories state
    var discoveryQuery by rememberSaveable { mutableStateOf("") }
    var discoveryScope by rememberSaveable { mutableStateOf(DiscoveryScope.All) }
    var discoveryWithResults by rememberSaveable { mutableStateOf(false) }
    var selectedSourceId by rememberSaveable { mutableStateOf<Long?>(null) }
    val discoveryListState = rememberLazyListState()

    // Reading Canvas Concept state (continuity check across fold/unfold)
    var activeReaderStoryId by rememberSaveable { mutableStateOf(101L) }
    var canvasFitMode by rememberSaveable { mutableStateOf(CanvasFitMode.AutoBook) }
    var canvasRtl by rememberSaveable { mutableStateOf(true) }
    var canvasPage by rememberSaveable { mutableIntStateOf(14) }
    var canvasZoom by rememberSaveable { mutableFloatStateOf(1.0f) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    InkCurlDesignLabTheme(themeMode = themeMode) {
        val palette = MaterialTheme.inkCurl

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.canvas)
                .safeDrawingPadding(),
        ) {
            val containerWidthDp = maxWidth.value.toInt().coerceAtLeast(280)
            val containerHeightDp = maxHeight.value.toInt().coerceAtLeast(320)

            val activeWidthDp = hardwarePreset.simulatedWidthDp ?: containerWidthDp
            val activeHeightDp = hardwarePreset.simulatedHeightDp ?: containerHeightDp
            val layout = remember(activeWidthDp, activeHeightDp, hardwarePreset, tabletUiMode) {
                AdaptiveLabLayout.calculate(
                    widthDp = activeWidthDp,
                    heightDp = activeHeightDp,
                    posture = hardwarePreset.posture,
                    hingeWidthDp = hardwarePreset.hingeWidthDp,
                    tabletUiMode = tabletUiMode,
                )
            }

            // When simulating a narrower viewport inside a wide window, frame it cleanly
            val isFramedSimulation = hardwarePreset != HardwarePreset.LiveWindow &&
                (hardwarePreset.simulatedWidthDp ?: Int.MAX_VALUE) < containerWidthDp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isFramedSimulation) palette.recessedSurface else palette.canvas),
                contentAlignment = Alignment.TopCenter,
            ) {
                val frameModifier = if (isFramedSimulation) {
                    Modifier
                        .padding(vertical = 8.dp)
                        .widthIn(max = activeWidthDp.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, palette.hairline, RoundedCornerShape(20.dp))
                        .background(palette.canvas)
                } else {
                    Modifier
                        .fillMaxSize()
                        .background(palette.canvas)
                }

                Scaffold(
                    modifier = frameModifier,
                    containerColor = palette.canvas,
                    contentColor = palette.inkPrimary,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        LabTopBar(
                            destination = destination,
                            preset = hardwarePreset,
                            layout = layout,
                            onOpenLabSheet = { showLabSheet = true },
                        )
                    },
                    bottomBar = {
                        if (!layout.useNavRail) {
                            Column {
                                HorizontalDivider(thickness = 0.75.dp, color = palette.hairline)
                                NavigationBar(
                                    containerColor = palette.elevatedSurface,
                                    tonalElevation = 0.dp,
                                ) {
                                    LabDestination.entries.forEach { dest ->
                                        NavigationBarItem(
                                            selected = destination == dest,
                                            onClick = { destination = dest },
                                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                                            label = {
                                                Text(
                                                    text = dest.shortLabel,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = palette.accent,
                                                selectedTextColor = palette.accent,
                                                indicatorColor = palette.accentSoft,
                                                unselectedIconColor = palette.inkSecondary,
                                                unselectedTextColor = palette.inkSecondary,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        if (layout.useNavRail) {
                            NavigationRail(
                                containerColor = palette.elevatedSurface,
                                contentColor = palette.inkPrimary,
                            ) {
                                Spacer(modifier = Modifier.height(10.dp))
                                LabDestination.entries.forEach { dest ->
                                    NavigationRailItem(
                                        selected = destination == dest,
                                        onClick = { destination = dest },
                                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                                        label = { Text(dest.shortLabel, maxLines = 1) },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = palette.accent,
                                            selectedTextColor = palette.accent,
                                            indicatorColor = palette.accentSoft,
                                            unselectedIconColor = palette.inkSecondary,
                                            unselectedTextColor = palette.inkSecondary,
                                        ),
                                    )
                                }
                            }
                            VerticalDivider(thickness = 0.75.dp, color = palette.hairline)
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            when (destination) {
                                LabDestination.Library -> LibraryHomeScreen(
                                    stories = stories,
                                    layout = layout,
                                    gridState = libraryGridState,
                                    searchQuery = libraryQuery,
                                    onSearchQueryChange = { libraryQuery = it },
                                    mediumFilter = libraryMedium,
                                    onMediumFilterChange = { libraryMedium = it },
                                    offlineOnly = libraryOfflineOnly,
                                    onToggleOfflineOnly = { libraryOfflineOnly = !libraryOfflineOnly },
                                    selectedShelf = libraryShelf,
                                    onSelectShelf = { libraryShelf = it },
                                    selectedIds = selectedIds,
                                    onToggleSelect = { id ->
                                        selectedIds = if (selectedIds.contains(id)) {
                                            selectedIds - id
                                        } else {
                                            selectedIds + id
                                        }
                                    },
                                    onSelectAll = { visible -> selectedIds = visible.toSet() },
                                    onInvertSelection = { visible ->
                                        selectedIds = visible.filterNot { selectedIds.contains(it) }.toSet()
                                    },
                                    onClearSelection = { selectedIds = emptySet() },
                                    onToggleOfflineSelected = {
                                        val ids = selectedIds
                                        stories = stories.map { s ->
                                            if (ids.contains(s.id)) s.copy(isOffline = !s.isOffline) else s
                                        }
                                        selectedIds = emptySet()
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Updated offline status for ${ids.size} sample title(s)")
                                        }
                                    },
                                    explicitColumns = explicitColumns,
                                    simulateEmptyLibrary = simulateEmptyLibrary,
                                    showHingeGuide = showHingeGuide,
                                    onResumeStory = { story ->
                                        activeReaderStoryId = story.id
                                        canvasPage = story.currentPage
                                        canvasRtl = story.medium == app.inkcurl.designlab.model.StoryMedium.Manga
                                        destination = LabDestination.Canvas
                                    },
                                    onBrowseSources = { prefill ->
                                        discoveryQuery = prefill
                                        destination = LabDestination.Discover
                                    },
                                )

                                LabDestination.Discover -> GetNewStoriesScreen(
                                    stories = stories,
                                    sources = SampleLabCatalog.sources,
                                    layout = layout,
                                    listState = discoveryListState,
                                    query = discoveryQuery,
                                    onQueryChange = { discoveryQuery = it },
                                    scope = discoveryScope,
                                    onScopeChange = { discoveryScope = it },
                                    withResultsOnly = discoveryWithResults,
                                    onToggleWithResultsOnly = { discoveryWithResults = !discoveryWithResults },
                                    selectedSourceId = selectedSourceId,
                                    onSelectSource = { selectedSourceId = it },
                                    simulateLoading = simulateDiscoveryLoading,
                                    simulateSourceError = simulateSourceError,
                                    onRetryError = {
                                        simulateSourceError = false
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Retried source cleanly (Sample)")
                                        }
                                    },
                                    showHingeGuide = showHingeGuide,
                                    onKeepStory = { storyId, shelf, policy ->
                                        var keptTitle = ""
                                        stories = stories.map { s ->
                                            if (s.id == storyId) {
                                                keptTitle = s.title
                                                s.copy(
                                                    isKept = true,
                                                    shelf = shelf,
                                                    downloadPolicy = policy,
                                                    isOffline = policy == app.inkcurl.designlab.model.DownloadPolicy.Always || s.isOffline,
                                                )
                                            } else {
                                                s
                                            }
                                        }
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Kept \"$keptTitle\" in $shelf")
                                        }
                                    },
                                    onOpenReader = { story ->
                                        activeReaderStoryId = story.id
                                        canvasPage = story.currentPage
                                        canvasRtl = story.medium == app.inkcurl.designlab.model.StoryMedium.Manga
                                        destination = LabDestination.Canvas
                                    },
                                )

                                LabDestination.Canvas -> {
                                    val activeStory = stories.firstOrNull { it.id == activeReaderStoryId } ?: stories.first()
                                    ReadingCanvasSandboxScreen(
                                        story = activeStory,
                                        layout = layout,
                                        fitMode = canvasFitMode,
                                        onFitModeChange = { canvasFitMode = it },
                                        isRtl = canvasRtl,
                                        onToggleRtl = { canvasRtl = !canvasRtl },
                                        currentPage = canvasPage,
                                        onPageChange = { canvasPage = it },
                                        zoomLevel = canvasZoom,
                                        onZoomChange = { canvasZoom = it },
                                        showHingeGuide = showHingeGuide,
                                    )
                                }

                                LabDestination.Tokens -> DesignTokensScreen(
                                    layout = layout,
                                    themeMode = themeMode,
                                    onThemeModeChange = { themeMode = it },
                                )
                            }
                        }
                    }
                }
            }

            if (showLabSheet) {
                LabControlsSheet(
                    preset = hardwarePreset,
                    onPresetChange = { hardwarePreset = it },
                    themeMode = themeMode,
                    onThemeModeChange = { themeMode = it },
                    tabletUiMode = tabletUiMode,
                    onTabletUiModeChange = { tabletUiMode = it },
                    explicitColumns = explicitColumns,
                    onExplicitColumnsChange = { explicitColumns = it },
                    simulateEmptyLibrary = simulateEmptyLibrary,
                    onSimulateEmptyLibraryChange = { simulateEmptyLibrary = it },
                    simulateDiscoveryLoading = simulateDiscoveryLoading,
                    onSimulateDiscoveryLoadingChange = { simulateDiscoveryLoading = it },
                    simulateSourceError = simulateSourceError,
                    onSimulateSourceErrorChange = { simulateSourceError = it },
                    showHingeGuide = showHingeGuide,
                    onShowHingeGuideChange = { showHingeGuide = it },
                    onDismiss = { showLabSheet = false },
                )
            }
        }
    }
}

@Composable
private fun LabTopBar(
    destination: LabDestination,
    preset: HardwarePreset,
    layout: AdaptiveLabLayout,
    onOpenLabSheet: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Column(modifier = Modifier.fillMaxWidth().background(palette.canvas)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = layout.horizontalPaddingDp.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = destination.label,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = RoundedCornerShape(InkCurlRadius.pill),
                        color = palette.recessedSurface,
                        border = BorderStroke(0.75.dp, palette.hairline),
                    ) {
                        Text(
                            text = "PROTOTYPE · SAMPLE",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.inkSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(InkCurlRadius.pill))
                    .clickable(onClick = onOpenLabSheet),
                shape = RoundedCornerShape(InkCurlRadius.pill),
                color = palette.accentSoft,
                border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Open Design Lab simulator",
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${preset.shortLabel} · ${layout.widthDp}dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        maxLines = 1,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = palette.hairline)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabControlsSheet(
    preset: HardwarePreset,
    onPresetChange: (HardwarePreset) -> Unit,
    themeMode: LabThemeMode,
    onThemeModeChange: (LabThemeMode) -> Unit,
    tabletUiMode: TabletUiMode,
    onTabletUiModeChange: (TabletUiMode) -> Unit,
    explicitColumns: Int?,
    onExplicitColumnsChange: (Int?) -> Unit,
    simulateEmptyLibrary: Boolean,
    onSimulateEmptyLibraryChange: (Boolean) -> Unit,
    simulateDiscoveryLoading: Boolean,
    onSimulateDiscoveryLoadingChange: (Boolean) -> Unit,
    simulateSourceError: Boolean,
    onSimulateSourceErrorChange: (Boolean) -> Unit,
    showHingeGuide: Boolean,
    onShowHingeGuideChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        contentColor = palette.inkPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "InkCurl Design Lab Controls",
                style = MaterialTheme.typography.titleLarge,
                color = palette.inkPrimary,
            )
            Text(
                text = "Switch hardware form factors, themes, and states live — search, filters, selections, and reading position persist.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
            )

            // Hardware Preset
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HARDWARE VIEWPORT & POSTURE", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HardwarePreset.entries.forEach { item ->
                        InkCurlFilterChip(
                            label = item.label,
                            selected = preset == item,
                            onClick = { onPresetChange(item) },
                        )
                    }
                }
                Text(
                    text = preset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
                )
            }

            // Theme Mode
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MATTE THEME", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LabThemeMode.entries.forEach { mode ->
                        InkCurlFilterChip(
                            label = mode.label,
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                        )
                    }
                }
            }

            // Tablet UI Preference Override
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TABLET UI MODE PREFERENCE", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TabletUiMode.entries.forEach { mode ->
                        InkCurlFilterChip(
                            label = mode.label,
                            selected = tabletUiMode == mode,
                            onClick = { onTabletUiModeChange(mode) },
                        )
                    }
                }
            }

            // Explicit Column Override
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LIBRARY SHELF COLUMNS", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InkCurlFilterChip(
                        label = "Adaptive Auto",
                        selected = explicitColumns == null,
                        onClick = { onExplicitColumnsChange(null) },
                    )
                    listOf(2, 3, 4, 5).forEach { col ->
                        InkCurlFilterChip(
                            label = "$col cols",
                            selected = explicitColumns == col,
                            onClick = { onExplicitColumnsChange(col) },
                        )
                    }
                }
            }

            // State Simulators
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("EDGE-STATE INSPECTORS", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
                LabToggleRow("Show Book hinge guide", showHingeGuide, onShowHingeGuideChange)
                LabToggleRow("Simulate Empty Library guide", simulateEmptyLibrary, onSimulateEmptyLibraryChange)
                LabToggleRow("Simulate Get New Stories skeletons", simulateDiscoveryLoading, onSimulateDiscoveryLoadingChange)
                LabToggleRow("Simulate per-source error + Retry", simulateSourceError, onSimulateSourceErrorChange)
            }
        }
    }
}

@Composable
private fun LabToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// --- Multi-Device Compose Previews for Design Review ---

@Preview(name = "Razr Outer — Archival Light (Sample)", widthDp = 360, heightDp = 780)
@Composable
private fun PreviewRazrOuterLight() {
    InkCurlDesignLabApp(
        initialPreset = HardwarePreset.RazrFoldOuter,
        initialTheme = LabThemeMode.ArchivalLight,
    )
}

@Preview(name = "Razr Outer — Matte Dark (Sample)", widthDp = 360, heightDp = 780)
@Composable
private fun PreviewRazrOuterDark() {
    InkCurlDesignLabApp(
        initialPreset = HardwarePreset.RazrFoldOuter,
        initialTheme = LabThemeMode.MatteDark,
    )
}

@Preview(name = "Razr Inner Book — Archival Light (Sample)", widthDp = 780, heightDp = 820)
@Composable
private fun PreviewRazrInnerBookLight() {
    InkCurlDesignLabApp(
        initialPreset = HardwarePreset.RazrFoldInnerBook,
        initialTheme = LabThemeMode.ArchivalLight,
    )
}

@Preview(name = "NXTPAPER Tablet — High Contrast Paper (Sample)", widthDp = 1140, heightDp = 760)
@Composable
private fun PreviewNxtpaperTablet() {
    InkCurlDesignLabApp(
        initialPreset = HardwarePreset.NxtpaperTablet,
        initialTheme = LabThemeMode.NxtpaperHighContrast,
    )
}
