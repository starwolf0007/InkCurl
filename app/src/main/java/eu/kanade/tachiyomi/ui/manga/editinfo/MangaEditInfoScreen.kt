package eu.kanade.tachiyomi.ui.manga.editinfo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.manga.MangaEditInfoScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.core.metro.AppCoroutineScope
import tachiyomi.domain.manga.interactor.UpdateMangaUserEdits
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.model.MetadataField
import tachiyomi.domain.manga.model.MetadataSuggestion
import tachiyomi.domain.manga.model.pendingMetadataSuggestions

/**
 * Edit-info screen: the reader's own metadata layer for one book. What he saves here is
 * stored apart from the source's facts and locked per field — a source refresh updates
 * its own copy underneath and can never overwrite a field he set. Where a source value
 * has since moved away from one of his locked fields, it waits here as a suggestion he
 * can take or leave; nothing about it is applied on its own.
 */
class MangaEditInfoScreen(
    private val manga: Manga,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow

        val viewModel = assistedMetroViewModel<Model, Model.Factory> { create(manga = manga) }
        val state by viewModel.state.collectAsState()

        androidx.compose.runtime.LaunchedEffect(Unit) {
            viewModel.events.collect { event ->
                when (event) {
                    Event.Saved -> navigator.pop()
                }
            }
        }

        MangaEditInfoScreen(
            state = state,
            navigateUp = navigator::pop,
            onTitleChange = viewModel::onTitleChange,
            onAuthorChange = viewModel::onAuthorChange,
            onArtistChange = viewModel::onArtistChange,
            onDescriptionChange = viewModel::onDescriptionChange,
            onGenresChange = viewModel::onGenresChange,
            onStatusChange = viewModel::onStatusChange,
            onSave = viewModel::save,
            onAcceptSuggestion = viewModel::acceptSuggestion,
            onDismissSuggestion = viewModel::dismissSuggestion,
            onResetToSource = viewModel::resetToSource,
            onOpenSearch = viewModel::openSearch,
            onCloseSearch = viewModel::closeSearch,
            onSearchQueryChange = viewModel::onSearchQueryChange,
            onSearch = viewModel::search,
            onFillFromResult = viewModel::fillFromResult,
        )
    }

    @AssistedInject
    class Model(
        @Assisted private val manga: Manga,
        @AppCoroutineScope private val appScope: CoroutineScope,
        private val updateMangaUserEdits: UpdateMangaUserEdits,
        private val trackerManager: TrackerManager,
    ) : ViewModel() {

        private val _events = Channel<Event>()
        val events = _events.receiveAsFlow()

        val state: StateFlow<State>
            field = MutableStateFlow(State.from(manga))

        @AssistedFactory
        @ManualViewModelAssistedFactoryKey
        @ContributesIntoMap(AppScope::class)
        interface Factory : ManualViewModelAssistedFactory {
            fun create(manga: Manga): Model
        }

        fun onTitleChange(value: String) = state.update { it.copy(title = value) }
        fun onAuthorChange(value: String) = state.update { it.copy(author = value) }
        fun onArtistChange(value: String) = state.update { it.copy(artist = value) }
        fun onDescriptionChange(value: String) = state.update { it.copy(description = value) }
        fun onGenresChange(value: String) = state.update { it.copy(genres = value) }
        fun onStatusChange(value: Long) = state.update { it.copy(status = value) }

        /**
         * Saves the form as his layer. A field whose text matches the source's value is
         * left unlocked (null) — it already shows that value and can keep following the
         * source; only a real difference becomes a lock.
         */
        fun save() {
            val current = state.value
            val book = current.manga
            // Clearing a field hands it back to the source, same as retyping the
            // source's value. Locks this save creates or changes are seeded with
            // the source's current value, so the disagreement he just made on
            // purpose doesn't immediately come back as a "suggestion"
            val edits = MangaUserEdits(
                title = current.title.trim()
                    .takeIf { it.isNotEmpty() && it != book.remoteTitle },
                author = current.author.trim()
                    .takeIf { it.isNotEmpty() && it != (book.remoteAuthor ?: "") },
                artist = current.artist.trim()
                    .takeIf { it.isNotEmpty() && it != (book.remoteArtist ?: "") },
                description = current.description.trim()
                    .takeIf { it.isNotEmpty() && it != (book.remoteDescription ?: "") },
                genre = current.genres.toGenreList()
                    .takeIf { it.isNotEmpty() && it != (book.remoteGenre ?: emptyList<String>()) },
                status = current.status.takeIf { it != book.remoteStatus },
                dismissedSuggestions = book.userEdits.dismissedSuggestions,
            ).seededAgainst(previous = book.userEdits, manga = book)
            appScope.launch {
                if (updateMangaUserEdits(book.id, edits)) {
                    _events.send(Event.Saved)
                }
            }
        }

        /** Takes a suggestion: the field's lock is released, so the source value shows. */
        fun acceptSuggestion(field: MetadataField) {
            val current = state.value
            val book = current.manga
            val newEdits = book.userEdits.withFieldCleared(field)
            appScope.launch {
                if (updateMangaUserEdits(book.id, newEdits)) {
                    val updated = book.withEdits(newEdits)
                    state.update {
                        State.from(updated).copy(
                            // Keep whatever he has typed into the other fields
                            title = if (field == MetadataField.TITLE) updated.title else it.title,
                            author = if (field == MetadataField.AUTHOR) updated.author.orEmpty() else it.author,
                            artist = if (field == MetadataField.ARTIST) updated.artist.orEmpty() else it.artist,
                            description = if (field == MetadataField.DESCRIPTION) {
                                updated.description.orEmpty()
                            } else {
                                it.description
                            },
                            genres = if (field == MetadataField.GENRE) {
                                updated.genre.orEmpty().joinToString(", ")
                            } else {
                                it.genres
                            },
                            status = if (field == MetadataField.STATUS) updated.status else it.status,
                            searchOpen = it.searchOpen,
                            searchQuery = it.searchQuery,
                            hasTrackers = it.hasTrackers,
                        )
                    }
                }
            }
        }

        /** Leaves a suggestion: the source value's hash is remembered, not re-offered. */
        fun dismissSuggestion(suggestion: MetadataSuggestion) {
            val current = state.value
            val book = current.manga
            val newEdits = book.userEdits.withDismissed(suggestion.field, suggestion.sourceValueHash)
            appScope.launch {
                if (updateMangaUserEdits(book.id, newEdits)) {
                    val updated = book.withEdits(newEdits)
                    state.update { it.copy(manga = updated, suggestions = updated.pendingMetadataSuggestions()) }
                }
            }
        }

        /** Throws his whole layer for this book away; the source's info shows again. */
        fun resetToSource() {
            val book = state.value.manga
            appScope.launch {
                if (updateMangaUserEdits(book.id, MangaUserEdits())) {
                    _events.send(Event.Saved)
                }
            }
        }

        fun openSearch() {
            state.update {
                it.copy(
                    searchOpen = true,
                    hasTrackers = trackerManager.loggedInTrackers().isNotEmpty(),
                )
            }
        }

        fun closeSearch() = state.update { it.copy(searchOpen = false) }

        fun onSearchQueryChange(value: String) = state.update { it.copy(searchQuery = value) }

        /**
         * Asks every signed-in tracker for matches. Trackers carry no genres, so a fill
         * never touches the genres field; everything else fills the form for him to
         * review before saving — searching alone changes nothing.
         */
        fun search() {
            val query = state.value.searchQuery.trim()
            if (query.isEmpty()) return
            state.update { it.copy(searching = true, searchResults = emptyList(), searchDone = false) }
            viewModelScope.launch {
                val results = trackerManager.loggedInTrackers()
                    .map { tracker ->
                        async {
                            runCatching { tracker.search(query) }
                                .getOrDefault(emptyList())
                                .map { hit ->
                                    SearchResult(
                                        trackerName = tracker.name,
                                        title = hit.title,
                                        authors = hit.authors,
                                        artists = hit.artists,
                                        summary = hit.summary,
                                        publishingStatus = hit.publishing_status,
                                        coverUrl = hit.cover_url,
                                    )
                                }
                        }
                    }
                    .awaitAll()
                    .flatten()
                state.update { it.copy(searching = false, searchResults = results, searchDone = true) }
            }
        }

        fun fillFromResult(result: SearchResult) {
            state.update {
                it.copy(
                    searchOpen = false,
                    title = result.title.ifEmpty { it.title },
                    author = result.authors.joinToString(", ").ifEmpty { it.author },
                    artist = result.artists.joinToString(", ").ifEmpty { it.artist },
                    description = result.summary.ifEmpty { it.description },
                    status = publishingStatusToMangaStatus(result.publishingStatus) ?: it.status,
                )
            }
        }
    }

    sealed interface Event {
        data object Saved : Event
    }

    @Immutable
    data class SearchResult(
        val trackerName: String,
        val title: String,
        val authors: List<String>,
        val artists: List<String>,
        val summary: String,
        val publishingStatus: String,
        val coverUrl: String,
    )

    @Immutable
    data class State(
        val manga: Manga,
        val title: String,
        val author: String,
        val artist: String,
        val description: String,
        val genres: String,
        val status: Long,
        val suggestions: List<MetadataSuggestion>,
        val searchOpen: Boolean = false,
        val searchQuery: String = "",
        val searching: Boolean = false,
        val searchDone: Boolean = false,
        val searchResults: List<SearchResult> = emptyList(),
        val hasTrackers: Boolean = false,
    ) {
        companion object {
            fun from(manga: Manga): State = State(
                manga = manga,
                title = manga.title,
                author = manga.author.orEmpty(),
                artist = manga.artist.orEmpty(),
                description = manga.description.orEmpty(),
                genres = manga.genre.orEmpty().joinToString(", "),
                status = manga.status,
                suggestions = manga.pendingMetadataSuggestions(),
                searchQuery = manga.title,
            )
        }
    }
}

/** This book with a new edits layer applied: the shown values follow from it. */
private fun Manga.withEdits(edits: MangaUserEdits): Manga = copy(
    userEdits = edits,
    title = edits.title ?: remoteTitle,
    author = edits.author ?: remoteAuthor,
    artist = edits.artist ?: remoteArtist,
    description = edits.description ?: remoteDescription,
    genre = edits.genre ?: remoteGenre,
    status = edits.status ?: remoteStatus,
)

private fun String.toGenreList(): List<String> =
    split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** Trackers describe status in their own words; map the common ones, else leave his. */
private fun publishingStatusToMangaStatus(publishingStatus: String): Long? {
    val text = publishingStatus.lowercase()
    return when {
        "hiatus" in text -> SManga.ON_HIATUS.toLong()
        "cancel" in text -> SManga.CANCELLED.toLong()
        "finish" in text || "complet" in text || "ended" in text -> SManga.COMPLETED.toLong()
        "publish" in text || "ongoing" in text || "current" in text -> SManga.ONGOING.toLong()
        else -> null
    }
}
