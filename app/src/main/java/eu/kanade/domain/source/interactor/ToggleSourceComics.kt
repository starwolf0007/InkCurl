package eu.kanade.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.source.model.Source

@Inject
class ToggleSourceComics(
    private val preferences: SourcePreferences,
) {

    fun await(source: Source) {
        val isComics = source.id.toString() in preferences.comicsSources.get()
        preferences.comicsSources.getAndSet { comics ->
            if (isComics) comics.minus("${source.id}") else comics.plus("${source.id}")
        }
    }
}
