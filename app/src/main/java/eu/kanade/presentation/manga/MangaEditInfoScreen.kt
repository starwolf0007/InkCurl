package eu.kanade.presentation.manga

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.manga.editinfo.MangaEditInfoScreen
import tachiyomi.domain.manga.model.MetadataField
import tachiyomi.domain.manga.model.MetadataSuggestion
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun MangaEditInfoScreen(
    state: MangaEditInfoScreen.State,
    navigateUp: () -> Unit,
    onTitleChange: (String) -> Unit,
    onAuthorChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onGenresChange: (String) -> Unit,
    onStatusChange: (Long) -> Unit,
    onSave: () -> Unit,
    onAcceptSuggestion: (MetadataField) -> Unit,
    onDismissSuggestion: (MetadataSuggestion) -> Unit,
    onResetToSource: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onFillFromResult: (MangaEditInfoScreen.SearchResult) -> Unit,
) {
    var showResetConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { topBarScrollBehavior ->
            AppBar(
                titleContent = {
                    AppBarTitle(
                        title = stringResource(MR.strings.action_edit_info),
                        subtitle = stringResource(
                            MR.strings.edit_info_source_value,
                            state.manga.remoteTitle,
                        ),
                    )
                },
                navigateUp = navigateUp,
                actions = {
                    TextButton(onClick = onSave) {
                        Text(text = stringResource(MR.strings.action_save))
                    }
                },
                scrollBehavior = topBarScrollBehavior,
            )
        },
    ) { contentPadding ->
        val book = state.manga
        LazyColumn(
            modifier = Modifier.padding(contentPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        ) {
            item {
                Text(
                    text = stringResource(MR.strings.edit_info_clear_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                OutlinedButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.edit_info_fill_from_tracker))
                }
            }

            item {
                EditField(
                    label = stringResource(MR.strings.title),
                    value = state.title,
                    onValueChange = onTitleChange,
                    locked = book.userEdits.title != null,
                    sourceValue = book.remoteTitle,
                    suggestion = state.suggestions.forField(MetadataField.TITLE),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                )
            }
            item {
                EditField(
                    label = stringResource(MR.strings.author),
                    value = state.author,
                    onValueChange = onAuthorChange,
                    locked = book.userEdits.author != null,
                    sourceValue = book.remoteAuthor,
                    suggestion = state.suggestions.forField(MetadataField.AUTHOR),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                )
            }
            item {
                EditField(
                    label = stringResource(MR.strings.artist),
                    value = state.artist,
                    onValueChange = onArtistChange,
                    locked = book.userEdits.artist != null,
                    sourceValue = book.remoteArtist,
                    suggestion = state.suggestions.forField(MetadataField.ARTIST),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                )
            }
            item {
                EditField(
                    label = stringResource(MR.strings.edit_info_genres),
                    value = state.genres,
                    onValueChange = onGenresChange,
                    locked = book.userEdits.genre != null,
                    sourceValue = book.remoteGenre?.joinToString(", "),
                    suggestion = state.suggestions.forField(MetadataField.GENRE),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                    supportingHint = stringResource(MR.strings.edit_info_genres_hint),
                )
            }
            item {
                StatusField(
                    status = state.status,
                    onStatusChange = onStatusChange,
                    locked = book.userEdits.status != null,
                    sourceValue = statusLabel(book.remoteStatus),
                    suggestion = state.suggestions.forField(MetadataField.STATUS),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                )
            }
            item {
                EditField(
                    label = stringResource(MR.strings.edit_info_description),
                    value = state.description,
                    onValueChange = onDescriptionChange,
                    locked = book.userEdits.description != null,
                    sourceValue = book.remoteDescription,
                    suggestion = state.suggestions.forField(MetadataField.DESCRIPTION),
                    onAcceptSuggestion = onAcceptSuggestion,
                    onDismissSuggestion = onDismissSuggestion,
                    singleLine = false,
                    minLines = 4,
                )
            }

            item {
                Button(
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(MR.strings.action_save))
                }
            }

            if (book.userEdits.hasEdits) {
                item {
                    TextButton(
                        onClick = { showResetConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(MR.strings.edit_info_reset_to_source),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            text = { Text(text = stringResource(MR.strings.edit_info_reset_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetToSource()
                    },
                ) {
                    Text(text = stringResource(MR.strings.edit_info_reset_to_source))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    if (state.searchOpen) {
        TrackerSearchDialog(
            state = state,
            onClose = onCloseSearch,
            onQueryChange = onSearchQueryChange,
            onSearch = onSearch,
            onFill = onFillFromResult,
        )
    }
}

private fun List<MetadataSuggestion>.forField(field: MetadataField): MetadataSuggestion? =
    firstOrNull { it.field == field }

@Composable
private fun EditField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    locked: Boolean,
    sourceValue: String?,
    suggestion: MetadataSuggestion?,
    onAcceptSuggestion: (MetadataField) -> Unit,
    onDismissSuggestion: (MetadataSuggestion) -> Unit,
    supportingHint: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(text = label) },
            singleLine = singleLine,
            minLines = minLines,
            supportingText = {
                Column {
                    if (locked) {
                        Text(text = stringResource(MR.strings.edit_info_locked))
                        if (!sourceValue.isNullOrEmpty()) {
                            Text(
                                text = stringResource(
                                    MR.strings.edit_info_source_value,
                                    sourceValue.truncatedForDisplay(singleLine),
                                ),
                            )
                        }
                        Text(text = stringResource(MR.strings.edit_info_unlock_hint))
                    } else if (value.isNotEmpty() && value != (sourceValue ?: "")) {
                        Text(text = stringResource(MR.strings.edit_info_will_lock))
                    }
                    if (supportingHint != null) {
                        Text(text = supportingHint)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (suggestion != null) {
            SuggestionCard(
                suggestion = suggestion,
                displayValue = suggestion.sourceValue?.truncatedForDisplay(singleLine),
                onAccept = { onAcceptSuggestion(suggestion.field) },
                onDismiss = { onDismissSuggestion(suggestion) },
            )
        }
    }
}

/** Long source texts (a full description) are capped in hints and suggestion cards. */
private fun String.truncatedForDisplay(singleLine: Boolean): String =
    if (singleLine || length <= 240) this else take(240) + "…"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusField(
    status: Long,
    onStatusChange: (Long) -> Unit,
    locked: Boolean,
    sourceValue: String,
    suggestion: MetadataSuggestion?,
    onAcceptSuggestion: (MetadataField) -> Unit,
    onDismissSuggestion: (MetadataSuggestion) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
        ) {
            OutlinedTextField(
                value = statusLabel(status),
                onValueChange = {},
                readOnly = true,
                label = { Text(text = stringResource(MR.strings.status)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                supportingText = {
                    Column {
                        if (locked) {
                            Text(text = stringResource(MR.strings.edit_info_locked))
                            Text(text = stringResource(MR.strings.edit_info_source_value, sourceValue))
                            Text(text = stringResource(MR.strings.edit_info_unlock_hint))
                        } else if (statusLabel(status) != sourceValue) {
                            Text(text = stringResource(MR.strings.edit_info_will_lock))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                STATUS_OPTIONS.forEach { (value, labelRes) ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(labelRes)) },
                        onClick = {
                            onStatusChange(value)
                            expanded = false
                        },
                    )
                }
            }
        }
        if (suggestion != null) {
            SuggestionCard(
                suggestion = suggestion,
                displayValue = suggestion.sourceValue?.toLongOrNull()?.let { statusLabel(it) },
                onAccept = { onAcceptSuggestion(suggestion.field) },
                onDismiss = { onDismissSuggestion(suggestion) },
            )
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: MetadataSuggestion,
    displayValue: String? = suggestion.sourceValue,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            Text(
                text = stringResource(
                    MR.strings.edit_info_suggestion,
                    displayValue ?: "",
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(MR.strings.edit_info_suggestion_immediate),
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                TextButton(onClick = onAccept) {
                    Text(text = stringResource(MR.strings.edit_info_suggestion_accept))
                }
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(MR.strings.edit_info_suggestion_dismiss))
                }
            }
        }
    }
}

@Composable
private fun TrackerSearchDialog(
    state: MangaEditInfoScreen.State,
    onClose: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onFill: (MangaEditInfoScreen.SearchResult) -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.edit_info_fill_from_tracker),
                    navigateUp = onClose,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(
                modifier = Modifier
                    .padding(contentPadding)
                    .padding(MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                if (!state.hasTrackers) {
                    Text(
                        text = stringResource(MR.strings.edit_info_search_no_trackers),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = stringResource(MR.strings.edit_info_search_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = onSearch, enabled = !state.searching) {
                            Text(text = stringResource(MR.strings.action_search))
                        }
                    }
                    when {
                        state.searching -> CircularProgressIndicator()
                        state.searchDone && state.searchResults.isEmpty() -> {
                            Text(text = stringResource(MR.strings.no_results_found))
                        }
                        else -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            ) {
                                items(state.searchResults) { result ->
                                    Surface(
                                        onClick = { onFill(result) },
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(MaterialTheme.padding.small),
                                            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                        ) {
                                            if (result.coverUrl.isNotEmpty()) {
                                                AsyncImage(
                                                    model = result.coverUrl,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(width = 40.dp, height = 56.dp)
                                                        .clip(MaterialTheme.shapes.extraSmall),
                                                )
                                            }
                                            Column {
                                                Text(
                                                    text = result.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                                val byline = result.authors.joinToString(", ")
                                                if (byline.isNotEmpty()) {
                                                    Text(
                                                        text = byline,
                                                        style = MaterialTheme.typography.bodySmall,
                                                    )
                                                }
                                                if (result.summary.isNotEmpty()) {
                                                    Text(
                                                        text = result.summary,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 2,
                                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Text(
                                                    text = listOf(result.trackerName, result.publishingStatus)
                                                        .filter { it.isNotEmpty() }
                                                        .joinToString(" · "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val STATUS_OPTIONS: List<Pair<Long, StringResource>> = listOf(
    SManga.UNKNOWN.toLong() to MR.strings.unknown,
    SManga.ONGOING.toLong() to MR.strings.ongoing,
    SManga.COMPLETED.toLong() to MR.strings.completed,
    SManga.LICENSED.toLong() to MR.strings.licensed,
    SManga.PUBLISHING_FINISHED.toLong() to MR.strings.publishing_finished,
    SManga.CANCELLED.toLong() to MR.strings.cancelled,
    SManga.ON_HIATUS.toLong() to MR.strings.on_hiatus,
)

@Composable
private fun statusLabel(status: Long): String {
    val res = STATUS_OPTIONS.firstOrNull { it.first == status }?.second ?: MR.strings.unknown
    return stringResource(res)
}
