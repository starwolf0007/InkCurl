package eu.kanade.presentation.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.LocalFloatingNavHeight
import eu.kanade.presentation.theme.paperBackground
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import eu.kanade.tachiyomi.ui.more.DownloadQueueState
import eu.kanade.tachiyomi.ui.profile.CompanionMedallion
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Label
import mihon.icons.materialsymbols.rounded.CloudOff
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.Info
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight
import mihon.icons.materialsymbols.rounded.LocalLibrary
import mihon.icons.materialsymbols.rounded.Palette
import mihon.icons.materialsymbols.rounded.QueryStats
import mihon.icons.materialsymbols.rounded.Schedule
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.Storage
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.adaptive.AdaptiveContentContainer
import tachiyomi.presentation.core.components.adaptive.AdaptiveListDetailPane
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.text.NumberFormat

internal data class MoreProfileSnapshot(
    val displayName: String = "",
    val persona: ReaderPersona = ReaderPersona.Fox,
    val customAvatarPath: String? = null,
    val stageNumber: Int = 1,
    val rankTitle: String = "Spirit Cub",
    val level: Int = 1,
    val currentLevelXp: Long = 0L,
    val nextLevelXpRequired: Long = 250L,
    val xpFraction: Float = 0f,
    val titlesCount: Int = 0,
    val chaptersRead: Long = 0L,
    val bestStreakDays: Int = 0,
)

@Composable
internal fun MoreScreen(
    downloadQueueStateProvider: () -> DownloadQueueState,
    profileSnapshot: MoreProfileSnapshot,
    downloadedOnly: Boolean,
    onDownloadedOnlyChange: (Boolean) -> Unit,
    incognitoMode: Boolean,
    onIncognitoModeChange: (Boolean) -> Unit,
    onClickSearchSettings: () -> Unit,
    onClickDownloadQueue: () -> Unit,
    onClickCategories: () -> Unit,
    onClickStats: () -> Unit,
    onClickReaderProfile: () -> Unit,
    onClickBackupAndRestore: () -> Unit,
    onClickAppearance: () -> Unit,
    onClickReaderAndDisplay: () -> Unit,
    onClickDataAndStorage: () -> Unit,
    onClickAbout: () -> Unit,
    libraryTitlesCount: Int?,
    downloadedChaptersCount: Int?,
) {
    val windowState = LocalInkCurlWindowState.current
    val downloadQueueState = downloadQueueStateProvider()
    val bottomClearance = 24.dp + LocalFloatingNavHeight.current
    val useTwoPane = windowState.canShowTwoPane || windowState.hasVerticalHinge

    Scaffold(containerColor = MaterialTheme.paperBackground) { contentPadding ->
        if (useTwoPane) {
            AdaptiveListDetailPane(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = contentPadding.calculateTopPadding()),
                startContent = {
                    ScrollbarLazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = bottomClearance,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item { MoreHeader() }
                        item {
                            ReaderCompanionCard(
                                snapshot = profileSnapshot,
                                libraryTitlesFallback = libraryTitlesCount,
                                onClickCard = onClickStats,
                                onClickEdit = onClickReaderProfile,
                            )
                        }
                        item {
                            QuickControlsRow(
                                downloadedOnly = downloadedOnly,
                                onDownloadedOnlyChange = onDownloadedOnlyChange,
                                incognitoMode = incognitoMode,
                                onIncognitoModeChange = onIncognitoModeChange,
                            )
                        }
                        if (downloadQueueState is DownloadQueueState.Downloading) {
                            item {
                                ActiveDownloadCard(
                                    pending = downloadQueueState.pending,
                                    onClick = onClickDownloadQueue,
                                )
                            }
                        }
                    }
                },
                endContent = {
                    ScrollbarLazyColumn(
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = bottomClearance,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item { SearchSettingsBar(onClick = onClickSearchSettings) }
                        item {
                            MoreGroupSection(
                                header = stringResource(MR.strings.label_library),
                            ) {
                                MoreActionRow(
                                    title = stringResource(MR.strings.categories),
                                    icon = MaterialSymbols.AutoMirroredRounded.Label,
                                    onClick = onClickCategories,
                                )
                                MoreGroupDivider()
                                DownloadQueueRow(
                                    downloadQueueState = downloadQueueState,
                                    onClick = onClickDownloadQueue,
                                )
                                MoreGroupDivider()
                                MoreActionRow(
                                    title = stringResource(MR.strings.label_stats),
                                    icon = MaterialSymbols.Rounded.QueryStats,
                                    onClick = onClickStats,
                                )
                                MoreGroupDivider()
                                MoreActionRow(
                                    title = stringResource(MR.strings.label_backup),
                                    icon = MaterialSymbols.Rounded.Schedule,
                                    onClick = onClickBackupAndRestore,
                                )
                            }
                        }
                        item {
                            MoreGroupSection(
                                header = stringResource(MR.strings.more_group_app),
                            ) {
                                MoreActionRow(
                                    title = stringResource(MR.strings.pref_category_appearance),
                                    icon = MaterialSymbols.Rounded.Palette,
                                    onClick = onClickAppearance,
                                )
                                MoreGroupDivider()
                                MoreActionRow(
                                    title = stringResource(MR.strings.pref_category_reader),
                                    icon = MaterialSymbols.Rounded.LocalLibrary,
                                    onClick = onClickReaderAndDisplay,
                                )
                                MoreGroupDivider()
                                MoreActionRow(
                                    title = stringResource(MR.strings.label_data_storage),
                                    icon = MaterialSymbols.Rounded.Storage,
                                    onClick = onClickDataAndStorage,
                                )
                                MoreGroupDivider()
                                MoreActionRow(
                                    title = stringResource(MR.strings.pref_category_about),
                                    icon = MaterialSymbols.Rounded.Info,
                                    subtitle = if (downloadedChaptersCount != null) {
                                        "${stringResource(MR.strings.version)} ${BuildConfig.VERSION_NAME}"
                                    } else {
                                        null
                                    },
                                    onClick = onClickAbout,
                                )
                            }
                        }
                    }
                },
            )
        } else {
            AdaptiveContentContainer {
                ScrollbarLazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = contentPadding.calculateTopPadding() + 12.dp,
                        bottom = bottomClearance,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item { MoreHeader() }
                    item { SearchSettingsBar(onClick = onClickSearchSettings) }
                    item {
                        ReaderCompanionCard(
                            snapshot = profileSnapshot,
                            libraryTitlesFallback = libraryTitlesCount,
                            onClickCard = onClickStats,
                            onClickEdit = onClickReaderProfile,
                        )
                    }
                    item {
                        QuickControlsRow(
                            downloadedOnly = downloadedOnly,
                            onDownloadedOnlyChange = onDownloadedOnlyChange,
                            incognitoMode = incognitoMode,
                            onIncognitoModeChange = onIncognitoModeChange,
                        )
                    }
                    if (downloadQueueState is DownloadQueueState.Downloading) {
                        item {
                            ActiveDownloadCard(
                                pending = downloadQueueState.pending,
                                onClick = onClickDownloadQueue,
                            )
                        }
                    }
                    item {
                        MoreGroupSection(
                            header = stringResource(MR.strings.label_library),
                        ) {
                            MoreActionRow(
                                title = stringResource(MR.strings.categories),
                                icon = MaterialSymbols.AutoMirroredRounded.Label,
                                onClick = onClickCategories,
                            )
                            MoreGroupDivider()
                            DownloadQueueRow(
                                downloadQueueState = downloadQueueState,
                                onClick = onClickDownloadQueue,
                            )
                            MoreGroupDivider()
                            MoreActionRow(
                                title = stringResource(MR.strings.label_stats),
                                icon = MaterialSymbols.Rounded.QueryStats,
                                onClick = onClickStats,
                            )
                            MoreGroupDivider()
                            MoreActionRow(
                                title = stringResource(MR.strings.label_backup),
                                icon = MaterialSymbols.Rounded.Schedule,
                                onClick = onClickBackupAndRestore,
                            )
                        }
                    }
                    item {
                        MoreGroupSection(
                            header = stringResource(MR.strings.more_group_app),
                        ) {
                            MoreActionRow(
                                title = stringResource(MR.strings.pref_category_appearance),
                                icon = MaterialSymbols.Rounded.Palette,
                                onClick = onClickAppearance,
                            )
                            MoreGroupDivider()
                            MoreActionRow(
                                title = stringResource(MR.strings.pref_category_reader),
                                icon = MaterialSymbols.Rounded.LocalLibrary,
                                onClick = onClickReaderAndDisplay,
                            )
                            MoreGroupDivider()
                            MoreActionRow(
                                title = stringResource(MR.strings.label_data_storage),
                                icon = MaterialSymbols.Rounded.Storage,
                                onClick = onClickDataAndStorage,
                            )
                            MoreGroupDivider()
                            MoreActionRow(
                                title = stringResource(MR.strings.pref_category_about),
                                icon = MaterialSymbols.Rounded.Info,
                                onClick = onClickAbout,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            InkCurlBrandMark(modifier = Modifier.size(28.dp))
            Text(
                text = stringResource(MR.strings.label_more),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Text(
            text = "INKCURL v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SearchSettingsBar(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(MR.strings.action_search_settings),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReaderCompanionCard(
    snapshot: MoreProfileSnapshot,
    libraryTitlesFallback: Int?,
    onClickCard: () -> Unit,
    onClickEdit: () -> Unit,
) {
    val formatter = NumberFormat.getIntegerInstance()
    val titles = if (snapshot.titlesCount > 0) snapshot.titlesCount else (libraryTitlesFallback ?: 0)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClickCard),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompanionMedallion(
                    persona = snapshot.persona,
                    stageNumber = snapshot.stageNumber,
                    customAvatarPath = snapshot.customAvatarPath,
                    size = 64.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = snapshot.displayName.ifBlank {
                                stringResource(MR.strings.reader_profile_default_name)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = "LV ${snapshot.level}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        text = snapshot.rankTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onClickEdit,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Edit,
                        contentDescription = stringResource(MR.strings.reader_profile_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val isMaxLevel = snapshot.level >= eu.kanade.tachiyomi.data.profile.CompanionEvolution.MAX_LEVEL
                    Text(
                        text = if (isMaxLevel) "Max level" else "${(snapshot.xpFraction * 100).toInt()}% to Lv ${snapshot.level + 1}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (isMaxLevel) {
                            "LV ${snapshot.level}"
                        } else {
                            "${formatter.format(snapshot.currentLevelXp)} / ${formatter.format(snapshot.nextLevelXpRequired)} XP"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { snapshot.xpFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ProfileStatColumn(formatter.format(titles), "titles")
                ProfileStatColumn(formatter.format(snapshot.chaptersRead), "chapters")
                ProfileStatColumn(
                    if (snapshot.bestStreakDays > 0) "${snapshot.bestStreakDays} days" else "Ready",
                    "Best streak",
                )
            }
        }
    }
}

@Composable
private fun ProfileStatColumn(value: String, label: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QuickControlsRow(
    downloadedOnly: Boolean,
    onDownloadedOnlyChange: (Boolean) -> Unit,
    incognitoMode: Boolean,
    onIncognitoModeChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QuickToggleCard(
            title = stringResource(MR.strings.label_downloaded_only),
            icon = MaterialSymbols.Rounded.CloudOff,
            checked = downloadedOnly,
            onToggle = { onDownloadedOnlyChange(!downloadedOnly) },
            modifier = Modifier.weight(1f),
        )
        QuickToggleCard(
            title = stringResource(MR.strings.pref_incognito_mode),
            icon = ImageVector.vectorResource(R.drawable.ic_glasses_24dp),
            checked = incognitoMode,
            onToggle = { onIncognitoModeChange(!incognitoMode) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun QuickToggleCard(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = { onToggle() },
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (checked) colors.primaryContainer.copy(alpha = 0.45f) else colors.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) colors.primary else colors.outlineVariant.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActiveDownloadCard(
    pending: Int,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(MR.strings.label_download_queue),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                ActiveCountBadge(count = pending)
            }
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun MoreGroupSection(
    header: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = header.uppercase(),
            modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun DownloadQueueRow(
    downloadQueueState: DownloadQueueState,
    onClick: () -> Unit,
) {
    val activeCount = when (downloadQueueState) {
        DownloadQueueState.Stopped -> 0
        is DownloadQueueState.Paused -> downloadQueueState.pending
        is DownloadQueueState.Downloading -> downloadQueueState.pending
    }
    val subtitle = when (downloadQueueState) {
        DownloadQueueState.Stopped -> null
        is DownloadQueueState.Paused -> {
            val pending = downloadQueueState.pending
            if (pending == 0) {
                stringResource(MR.strings.paused)
            } else {
                "${stringResource(MR.strings.paused)} • ${
                    pluralStringResource(MR.plurals.download_queue_summary, pending, pending)
                }"
            }
        }
        is DownloadQueueState.Downloading -> {
            pluralStringResource(MR.plurals.download_queue_summary, downloadQueueState.pending, downloadQueueState.pending)
        }
    }
    MoreActionRow(
        title = stringResource(MR.strings.label_download_queue),
        subtitle = subtitle,
        icon = MaterialSymbols.Rounded.Download,
        trailingBadgeCount = activeCount.takeIf { it > 0 },
        onClick = onClick,
    )
}

@Composable
private fun MoreActionRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    subtitle: String? = null,
    trailingBadgeCount: Int? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailingBadgeCount != null) {
            ActiveCountBadge(count = trailingBadgeCount)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Icon(
            imageVector = MaterialSymbols.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ActiveCountBadge(count: Int) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$count active",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onError,
        )
    }
}

@Composable
private fun MoreGroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}
