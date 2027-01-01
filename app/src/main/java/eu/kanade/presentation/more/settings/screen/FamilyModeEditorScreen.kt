package eu.kanade.presentation.more.settings.screen

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.family.FamilyContentFilter
import tachiyomi.domain.family.SourceClassification
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.source.local.isLocal

/**
 * Parent-only editor for Family Mode (entry is parent-gated from
 * [SettingsFamilyModeScreen]): choose which profiles are gated, approve
 * sources, approve individual network and local titles, and manage blocked
 * words.
 *
 * Adult- and unknown-classified sources are shown for review but their
 * switches are disabled — they can never be approved. Profile selection is
 * persisted by the profile store before writing Family Mode preferences, which backup
 * restore can never overwrite.
 */
object FamilyModeEditorScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val appGraph = remember { context.appGraph }
        val gate = remember { appGraph.familyModeGate }
        val preferences = gate.preferences
        val scope = rememberCoroutineScope()

        val snapshot by gate.snapshot.collectAsStateWithLifecycle()
        val extensions by appGraph.extensionManager.loadedExtensionsFlow
            .collectAsStateWithLifecycle(initialValue = emptyList())

        var profiles by remember { mutableStateOf<List<ReaderProfile>>(emptyList()) }
        var localTitles by remember { mutableStateOf<List<Manga>>(emptyList()) }
        var networkTitles by remember { mutableStateOf<List<Manga>>(emptyList()) }
        LaunchedEffect(Unit) {
            profiles = try {
                appGraph.readerProfileStore.readAll().profiles
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.toast(MR.strings.reader_profile_load_failed)
                emptyList()
            }
            val favorites = appGraph.getFavorites.await().sortedBy { it.title.lowercase() }
            localTitles = favorites.filter { it.isLocal() }
            networkTitles = favorites.filterNot { it.isLocal() }
        }

        var keywordDraft by remember { mutableStateOf("") }

        val config = snapshot.config
        val gatedProfileIds = snapshot.gatedProfileIds
        val sourceRows = remember(extensions) {
            extensions.flatMap { it.sources }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.family_mode_editor_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(contentPadding = contentPadding) {
                if (profiles.isNotEmpty()) {
                    item {
                        SectionHeader(stringResource(MR.strings.family_mode_profiles_header))
                    }
                    item {
                        Text(
                            text = stringResource(MR.strings.family_mode_profiles_summary),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    items(profiles, key = { "profile_${it.id}" }) { profile ->
                        val label = profile.displayName.ifBlank {
                            if (profile.id == ReaderProfile.DEFAULT_PROFILE_ID) {
                                stringResource(MR.strings.family_mode_profile_default)
                            } else {
                                profile.id
                            }
                        }
                        ListItem(
                            headlineContent = { Text(label) },
                            trailingContent = {
                                Switch(
                                    checked = profile.id in gatedProfileIds,
                                    onCheckedChange = { checked ->
                                        scope.launch {
                                            try {
                                                appGraph.readerProfileStore.setProfileGated(profile.id, checked)
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                context.toast(MR.strings.reader_profile_save_failed)
                                            }
                                        }
                                    },
                                )
                            },
                        )
                    }
                }

                item {
                    SectionHeader(stringResource(MR.strings.family_mode_sources_header))
                }
                item {
                    Text(
                        text = stringResource(MR.strings.family_mode_sources_summary),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (sourceRows.isEmpty()) {
                    item {
                        EmptyNote(stringResource(MR.strings.family_mode_sources_empty))
                    }
                }
                items(sourceRows, key = { "source_${it.id}" }) { source ->
                    val classification = gate.classificationOf(source.id)
                    val approvable = FamilyContentFilter.isApprovable(classification)
                    ListItem(
                        headlineContent = { Text(source.name) },
                        supportingContent = {
                            Text(stringResource(classification.labelRes()))
                        },
                        trailingContent = {
                            Switch(
                                checked = source.id in config.approvedSourceIds,
                                enabled = approvable,
                                onCheckedChange = { checked ->
                                    preferences.approvedSourceIds.getAndSet { current ->
                                        if (checked) current + source.id else current - source.id
                                    }
                                },
                            )
                        },
                    )
                }

                item {
                    SectionHeader(stringResource(MR.strings.family_mode_titles_header))
                }
                item {
                    Text(
                        text = stringResource(MR.strings.family_mode_titles_summary),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // Keep explicit exceptions editable even after a source is approved:
                // a parent may revoke that separate exception before revoking the source.
                val exceptionTitles = networkTitles.filter {
                    it.source !in config.approvedSourceIds || it.id in config.approvedTitleIds
                }
                if (exceptionTitles.isEmpty()) {
                    item {
                        EmptyNote(stringResource(MR.strings.family_mode_titles_empty))
                    }
                }
                items(exceptionTitles, key = { "title_${it.id}" }) { manga ->
                    val classification = gate.classificationOf(manga.source)
                    val approvable = FamilyContentFilter.isApprovable(classification)
                    ListItem(
                        headlineContent = { Text(manga.title) },
                        supportingContent = { manga.author?.let { Text(it) } },
                        trailingContent = {
                            Switch(
                                checked = manga.id in config.approvedTitleIds,
                                enabled = approvable,
                                onCheckedChange = { checked ->
                                    preferences.approvedTitleIds.getAndSet { current ->
                                        if (checked) current + manga.id else current - manga.id
                                    }
                                },
                            )
                        },
                    )
                }

                item {
                    SectionHeader(stringResource(MR.strings.family_mode_local_header))
                }
                if (localTitles.isEmpty()) {
                    item {
                        EmptyNote(stringResource(MR.strings.family_mode_local_empty))
                    }
                }
                items(localTitles, key = { "local_${it.id}" }) { manga ->
                    ListItem(
                        headlineContent = { Text(manga.title) },
                        supportingContent = { manga.author?.let { Text(it) } },
                        trailingContent = {
                            Switch(
                                checked = manga.id in config.approvedLocalTitleIds,
                                onCheckedChange = { checked ->
                                    preferences.approvedLocalTitleIds.getAndSet { current ->
                                        if (checked) current + manga.id else current - manga.id
                                    }
                                },
                            )
                        },
                    )
                }

                item {
                    SectionHeader(stringResource(MR.strings.family_mode_keywords_header))
                }
                item {
                    Text(
                        text = stringResource(MR.strings.family_mode_keywords_summary),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                items(config.blockedKeywords.sorted(), key = { "keyword_$it" }) { keyword ->
                    ListItem(
                        headlineContent = { Text(keyword) },
                        trailingContent = {
                            IconButton(
                                onClick = {
                                    preferences.blockedKeywords.getAndSet { it - keyword }
                                },
                            ) {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.Close,
                                    contentDescription = null,
                                )
                            }
                        },
                    )
                }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        OutlinedTextField(
                            value = keywordDraft,
                            onValueChange = { keywordDraft = it },
                            singleLine = true,
                            label = { Text(stringResource(MR.strings.family_mode_keyword_hint)) },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = keywordDraft.isNotBlank(),
                            onClick = {
                                val keyword = keywordDraft.trim()
                                if (keyword.isNotEmpty()) {
                                    preferences.blockedKeywords.getAndSet { it + keyword }
                                }
                                keywordDraft = ""
                            },
                        ) {
                            Text(stringResource(MR.strings.family_mode_keyword_add))
                        }
                    }
                }

                item {
                    TextButton(
                        enabled = config.approvedSourceIds.isNotEmpty() ||
                            config.approvedTitleIds.isNotEmpty() ||
                            config.approvedLocalTitleIds.isNotEmpty(),
                        onClick = {
                            preferences.approvedSourceIds.set(emptySet())
                            preferences.approvedTitleIds.set(emptySet())
                            preferences.approvedLocalTitleIds.set(emptySet())
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(MR.strings.family_mode_clear_approvals))
                    }
                }
            }
        }
    }

    @Composable
    private fun SectionHeader(text: String) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        )
    }

    @Composable
    private fun EmptyNote(text: String) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private fun SourceClassification.labelRes() = when (this) {
    SourceClassification.SAFE -> MR.strings.family_mode_classification_safe
    SourceClassification.MIXED -> MR.strings.family_mode_classification_mixed
    SourceClassification.ADULT -> MR.strings.family_mode_classification_adult
    SourceClassification.UNKNOWN -> MR.strings.family_mode_classification_unknown
}
