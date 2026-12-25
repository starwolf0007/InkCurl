package mihon.app.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.data.sync.DocumentsContractSyncDocumentProvider
import eu.kanade.tachiyomi.data.library.LayoutPreferenceStore
import eu.kanade.tachiyomi.data.sync.SafSyncFileStore
import eu.kanade.tachiyomi.data.sync.SyncDocumentProvider
import eu.kanade.tachiyomi.data.sync.SyncFileStore
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.SyncPreferences
import eu.kanade.tachiyomi.data.sync.SyncPublishedStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import mihon.core.metro.IsDebugBuild
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager

@BindingContainer
object AppBindings {

    @Provides
    @SingleIn(AppScope::class)
    @AppCoroutineScope
    fun providesAppCoroutineScope(@IsDebugBuild isDebugBuild: Boolean): CoroutineScope {
        // Work here outlives the screen that started it, so a failure would crash the app on whatever screen is open
        // by then. Debug builds still crash so the bug gets noticed.
        val handler = CoroutineExceptionHandler { _, throwable ->
            if (isDebugBuild) {
                val thread = Thread.currentThread()
                thread.uncaughtExceptionHandler?.uncaughtException(thread, throwable)
            } else {
                logcat(LogPriority.ERROR, throwable) { "Uncaught exception in the app scope" }
            }
        }
        return CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)
    }

    @Provides
    @SingleIn(AppScope::class)
    fun providesJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Provides
    @SingleIn(AppScope::class)
    fun providesXML(): XML = XML.v1 {
        policy {
            ignoreUnknownChildren()
            autoPolymorphic = true
        }
        xmlDeclMode = XmlDeclMode.Charset
        xmlVersion = XmlVersion.XML10
        setIndent(2)
    }

    @Provides
    @SingleIn(AppScope::class)
    fun providesProtoBuf(): ProtoBuf = ProtoBuf

    @Provides
    @SingleIn(AppScope::class)
    fun providesSyncFileStore(
        preferences: SyncPreferences,
        provider: SyncDocumentProvider,
        profileStore: ReaderProfileStore,
    ): SyncFileStore = SafSyncFileStore(
        preferences = preferences,
        provider = provider,
        activeProfileId = { profileStore.activeProfileIdFlow.value },
    )

    @Provides
    @SingleIn(AppScope::class)
    fun providesSyncManager(
        chapterRepository: ChapterRepository,
        historyRepository: HistoryRepository,
        mangaRepository: MangaRepository,
        categoryRepository: CategoryRepository,
        sourceManager: SourceManager,
        stubSourceRepository: StubSourceRepository,
        publishedStore: SyncPublishedStore,
        fileStore: SyncFileStore,
        preferences: SyncPreferences,
        @AppCoroutineScope appScope: CoroutineScope,
        layoutPreferences: LayoutPreferenceStore,
        profileStore: ReaderProfileStore,
        familyModeGate: FamilyModeGate,
    ): SyncManager = SyncManager(
        chapterRepository = chapterRepository,
        historyRepository = historyRepository,
        mangaRepository = mangaRepository,
        categoryRepository = categoryRepository,
        sourceManager = sourceManager,
        stubSourceRepository = stubSourceRepository,
        publishedStore = publishedStore,
        fileStore = fileStore,
        preferences = preferences,
        appScope = appScope,
        layoutPreferences = layoutPreferences,
        activeProfileId = { profileStore.activeProfileIdFlow.value },
        familyModeGate = familyModeGate,
    )

    @Provides
    @SingleIn(AppScope::class)
    fun providesSyncDocumentProvider(
        impl: DocumentsContractSyncDocumentProvider,
    ): SyncDocumentProvider = impl
}
