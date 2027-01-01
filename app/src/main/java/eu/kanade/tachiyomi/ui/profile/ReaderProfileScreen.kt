package eu.kanade.tachiyomi.ui.profile

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.ParentPinPromptDialog
import eu.kanade.presentation.more.settings.screen.rememberParentAuthorizer
import eu.kanade.presentation.theme.paperBackground
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.profile.CompanionEvolution
import eu.kanade.tachiyomi.data.profile.ProfileChangeAuthorization
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileDraft
import eu.kanade.tachiyomi.data.profile.XpProgress
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight
import mihon.icons.materialsymbols.rounded.Security
import mihon.icons.materialsymbols.rounded.Share
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.adaptive.AdaptiveContentContainer
import tachiyomi.presentation.core.components.adaptive.AdaptiveListDetailPane
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import java.text.NumberFormat

internal class ReaderProfileScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val model = metroViewModel<ReaderProfileViewModel>()
        val state by model.state.collectAsStateWithLifecycle()
        val windowState = LocalInkCurlWindowState.current
        val useTwoPane = windowState.canShowTwoPane || windowState.hasVerticalHinge

        val profile = state.profile
        var draftProfileId by rememberSaveable { mutableStateOf("") }
        var draftName by rememberSaveable { mutableStateOf("") }
        var draftPersonaKey by rememberSaveable { mutableStateOf(ReaderPersona.Fox.key) }
        var draftCustomAvatarPath by rememberSaveable { mutableStateOf<String?>(null) }
        var pendingDraftAvatarPath by rememberSaveable { mutableStateOf<String?>(null) }
        var avatarImportFailed by rememberSaveable { mutableStateOf(false) }
        var showEvolutionPreview by rememberSaveable { mutableStateOf(false) }
        var showAddFamilyDialog by rememberSaveable { mutableStateOf(false) }
        val parentAuthorizer = rememberParentAuthorizer(model.familyPreferences)

        androidx.compose.runtime.LaunchedEffect(profile?.id) {
            val loaded = profile ?: return@LaunchedEffect
            if (draftProfileId != loaded.id) {
                draftProfileId = loaded.id
                draftName = loaded.displayName
                draftPersonaKey = loaded.persona.key
                draftCustomAvatarPath = loaded.customAvatarPath
                pendingDraftAvatarPath = null
                avatarImportFailed = false
            }
        }

        val draftPersona = ReaderPersona.fromKey(draftPersonaKey)
        val currentDraft = profile?.let {
            ReaderProfileDraft(
                profileId = draftProfileId.ifEmpty { it.id },
                displayName = draftName,
                persona = draftPersona,
                avatar = it.avatar,
                customAvatarPath = draftCustomAvatarPath,
            )
        }

        val pickCustomPicture = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri ->
            val targetId = profile?.id ?: return@rememberLauncherForActivityResult
            if (uri != null) {
                avatarImportFailed = false
                model.importCustomAvatar(
                    contentResolver = context.contentResolver,
                    uri = uri,
                    profileId = targetId,
                    onSaved = { savedPath ->
                        if (targetId != draftProfileId) {
                            model.discardDraftAvatar(savedPath)
                            return@importCustomAvatar
                        }
                        val previousPending = pendingDraftAvatarPath
                        pendingDraftAvatarPath = savedPath
                        draftCustomAvatarPath = savedPath
                        if (previousPending != null && previousPending != savedPath) {
                            model.discardDraftAvatar(previousPending)
                        }
                    },
                    onRejected = {
                        if (targetId == draftProfileId) {
                            avatarImportFailed = true
                        }
                    },
                )
            }
        }

        Scaffold(
            containerColor = MaterialTheme.paperBackground,
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.reader_profile_title),
                    navigateUp = {
                        pendingDraftAvatarPath?.let(model::discardDraftAvatar)
                        pendingDraftAvatarPath = null
                        navigator.pop()
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                if (profile != null && currentDraft != null) {
                    DraftActionBar(
                        saving = state.saving,
                        saveEnabled = currentDraft.isNameValid && !state.saving,
                        onCancel = {
                            pendingDraftAvatarPath?.let(model::discardDraftAvatar)
                            pendingDraftAvatarPath = null
                            draftName = profile.displayName
                            draftPersonaKey = profile.persona.key
                            draftCustomAvatarPath = profile.customAvatarPath
                            avatarImportFailed = false
                            model.clearSaveError()
                            navigator.pop()
                        },
                        onSave = {
                            val updated = currentDraft.applyTo(profile)
                            model.save(updated) {
                                pendingDraftAvatarPath = null
                                navigator.pop()
                            }
                        },
                    )
                }
            },
        ) { padding ->
            if (profile == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(
                            if (state.loadFailed) MR.strings.reader_profile_load_failed else MR.strings.loading,
                        ),
                    )
                }
                return@Scaffold
            }

            val stage = CompanionEvolution.stageForLevel(draftPersona, state.xp.level)
            val controlsContent: @Composable () -> Unit = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    FamilyProfileChips(
                        profiles = state.profiles,
                        activeId = profile.id,
                        onSelect = { targetId ->
                            if (targetId != profile.id) {
                                if (model.requiresParentAuthorization()) {
                                    parentAuthorizer.authorizeProfileChange(
                                        profileId = profile.id,
                                        onRejected = model::rejectProfileChange,
                                    ) { authorization -> model.switchProfile(targetId, authorization) }
                                } else {
                                    model.switchProfile(targetId)
                                }
                            }
                        },
                        onAdd = { showAddFamilyDialog = true },
                    )
                    if (state.profileChangeFailed) {
                        Text(
                            text = stringResource(MR.strings.family_mode_profile_change_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!useTwoPane) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompanionMedallion(
                                    persona = draftPersona,
                                    stageNumber = stage.stageNumber,
                                    customAvatarPath = draftCustomAvatarPath,
                                    size = 104.dp,
                                    modifier = Modifier.clickable { showEvolutionPreview = true },
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = "STAGE ${stage.stageNumber} · ${stage.title.uppercase()}",
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = "Tap portrait to preview evolution",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    DisplayNameCard(
                        value = draftName,
                        onValueChange = { draftName = it },
                        enabled = !state.saving,
                        isError = currentDraft?.isNameValid == false,
                    )
                    PersonaGridCard(
                        selectedPersona = draftPersona,
                        stageNumber = stage.stageNumber,
                        onSelect = {
                            draftPersonaKey = it.key
                            pendingDraftAvatarPath?.let(model::discardDraftAvatar)
                            pendingDraftAvatarPath = null
                            draftCustomAvatarPath = null
                        },
                    )
                    CustomPictureRow(
                        hasCustomPicture = !draftCustomAvatarPath.isNullOrBlank(),
                        onClick = { pickCustomPicture.launch("image/*") },
                    )
                    if (avatarImportFailed) {
                        Text(
                            text = "Couldn’t import that image. Choose an image under 5 MB.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (state.saveFailed) {
                        Text(
                            text = stringResource(MR.strings.reader_profile_save_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (useTwoPane) {
                AdaptiveListDetailPane(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    startContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
                        ) {
                            controlsContent()
                        }
                    },
                    endContent = {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                        ) {
                            LiveCompanionPreviewCard(
                                displayName = draftName.ifBlank { stringResource(MR.strings.reader_profile_default_name) },
                                persona = draftPersona,
                                customAvatarPath = draftCustomAvatarPath,
                                xp = state.xp,
                                titlesCount = state.stats?.titlesCount ?: 0,
                                chaptersRead = state.stats?.libraryChaptersRead ?: 0L,
                                bestStreakDays = state.stats?.personalBestStreakDays ?: profile.personalBestStreakDays,
                                onTapPreview = { showEvolutionPreview = true },
                            )
                        }
                    },
                )
            } else {
                AdaptiveContentContainer(maxContentWidth = 600.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(padding)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        controlsContent()
                    }
                }
            }
        }

        if (showEvolutionPreview && profile != null) {
            CompanionEvolutionPreviewDialog(
                persona = draftPersona,
                currentLevel = state.xp.level,
                displayName = draftName.ifBlank { stringResource(MR.strings.reader_profile_default_name) },
                onDismiss = { showEvolutionPreview = false },
                onUseCompanion = { showEvolutionPreview = false },
                onShare = {
                    val currentStage = CompanionEvolution.stageForLevel(draftPersona, state.xp.level)
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "InkCurl Reader Identity: ${draftName.ifBlank { "Reader" }} — ${currentStage.title} (Lv ${state.xp.level}, ${draftPersona.displayName})",
                        )
                    }
                    context.startActivity(Intent.createChooser(share, "Share companion"))
                },
            )
        }

        ParentPinPromptDialog(parentAuthorizer, model.familyPreferences)

        if (showAddFamilyDialog) {
            AddFamilyProfileDialog(
                onDismiss = { showAddFamilyDialog = false },
                onCreate = { name, persona ->
                    val create: (ProfileChangeAuthorization?) -> Unit = { authorization ->
                        model.createProfile(name, persona, authorization) { created ->
                            draftProfileId = created.id
                            draftName = created.displayName
                            draftPersonaKey = created.persona.key
                            draftCustomAvatarPath = null
                            showAddFamilyDialog = false
                        }
                    }
                    if (model.requiresParentAuthorization()) {
                        showAddFamilyDialog = false
                        val activeId = profile?.id
                        if (activeId == null) {
                            model.rejectProfileChange()
                        } else {
                            parentAuthorizer.authorizeProfileChange(
                                profileId = activeId,
                                onRejected = model::rejectProfileChange,
                                action = create,
                            )
                        }
                    } else {
                        create(null)
                    }
                },
            )
        }
    }
}

@Composable
private fun FamilyProfileChips(
    profiles: List<ReaderProfile>,
    activeId: String,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (item in profiles) {
            val selected = item.id == activeId
            FilterChip(
                selected = selected,
                onClick = { onSelect(item.id) },
                label = {
                    Text(
                        text = item.displayName.ifBlank { stringResource(MR.strings.reader_profile_default_name) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ),
            )
        }
        FilterChip(
            selected = false,
            onClick = onAdd,
            leadingIcon = { Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("Add profile") },
        )
    }
}

@Composable
private fun DisplayNameCard(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isError: Boolean,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "DISPLAY NAME",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                isError = isError,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(MR.strings.reader_profile_default_name)) },
                supportingText = if (isError) {
                    { Text(stringResource(MR.strings.reader_profile_name_limit, ReaderProfile.MAX_NAME_LENGTH)) }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun PersonaGridCard(
    selectedPersona: ReaderPersona,
    stageNumber: Int,
    onSelect: (ReaderPersona) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "STARTER PERSONA",
            modifier = Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        val personas = ReaderPersona.entries
        for (row in personas.chunked(2)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (persona in row) {
                    val selected = persona == selectedPersona
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onSelect(persona) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            },
                        ),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MaterialSymbols.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompanionMedallion(persona = persona, stageNumber = stageNumber, size = 60.dp)
                                Text(
                                    text = persona.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomPictureRow(
    hasCustomPicture: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (hasCustomPicture) "Change custom picture" else "Choose custom picture",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Stored privately on this device only",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = MaterialSymbols.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LiveCompanionPreviewCard(
    displayName: String,
    persona: ReaderPersona,
    customAvatarPath: String?,
    xp: XpProgress,
    titlesCount: Int,
    chaptersRead: Long,
    bestStreakDays: Int,
    onTapPreview: () -> Unit,
) {
    val formatter = NumberFormat.getIntegerInstance()
    val stages = CompanionEvolution.stagesFor(persona)
    val currentStage = CompanionEvolution.stageForLevel(persona, xp.level)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onTapPreview),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "LIVE COMPANION PREVIEW",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "LV ${xp.level}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            CompanionMedallion(
                persona = persona,
                stageNumber = currentStage.stageNumber,
                customAvatarPath = customAvatarPath,
                size = 132.dp,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    text = currentStage.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LinearProgressIndicator(
                progress = { xp.fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (stage in stages) {
                    val unlocked = xp.level >= stage.unlockLevel
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        stage.stageNumber == currentStage.stageNumber -> MaterialTheme.colorScheme.primary
                                        unlocked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Lv ${stage.unlockLevel}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (unlocked) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                PreviewMiniStat(formatter.format(titlesCount), "titles")
                PreviewMiniStat(formatter.format(chaptersRead), "chapters")
                PreviewMiniStat(if (bestStreakDays > 0) "${bestStreakDays}d" else "Ready", "best streak")
            }
            Text(
                text = "Tap to swipe all 6 evolution stages",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PreviewMiniStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DraftActionBar(
    saving: Boolean,
    saveEnabled: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !saving,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(stringResource(MR.strings.action_cancel))
            }
            Button(
                onClick = onSave,
                enabled = saveEnabled,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(MR.strings.action_save))
            }
        }
    }
}

@Composable
private fun CompanionEvolutionPreviewDialog(
    persona: ReaderPersona,
    currentLevel: Int,
    displayName: String,
    onDismiss: () -> Unit,
    onUseCompanion: () -> Unit,
    onShare: () -> Unit,
) {
    val stages = CompanionEvolution.stagesFor(persona)
    val initialPage = stages.indexOfLast { currentLevel >= it.unlockLevel }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { stages.size })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.paperBackground,
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(MaterialSymbols.Rounded.Close, contentDescription = stringResource(MR.strings.action_cancel))
                    }
                    Text(
                        text = "${persona.displayName} Evolution",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "STAGE ${pagerState.currentPage + 1} OF ${stages.size}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    pageSpacing = 16.dp,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { page ->
                    val stage = stages[page]
                    val unlocked = currentLevel >= stage.unlockLevel
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CompanionMedallion(
                            persona = persona,
                            stageNumber = stage.stageNumber,
                            locked = !unlocked,
                            size = 200.dp,
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = stage.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (unlocked) {
                                "Unlocked at Level ${stage.unlockLevel} · $displayName"
                            } else {
                                stage.unlockHint
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onUseCompanion,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("Use This Companion")
                    }
                    IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
                        Icon(MaterialSymbols.Rounded.Share, contentDescription = "Share companion")
                    }
                }
            }
        }
    }
}

@Composable
private fun AddFamilyProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (String, ReaderPersona) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var personaKey by rememberSaveable { mutableStateOf(ReaderPersona.Fox.key) }
    val persona = ReaderPersona.fromKey(personaKey)
    val valid = name.isNotBlank() && ReaderProfile.isNameValid(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New family profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Name") },
                    placeholder = { Text("e.g., Patrick") },
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (option in ReaderPersona.entries) {
                        FilterChip(
                            selected = option == persona,
                            onClick = { personaKey = option.key },
                            label = { Text(option.displayName) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name, persona) }, enabled = valid) {
                Text(stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}
