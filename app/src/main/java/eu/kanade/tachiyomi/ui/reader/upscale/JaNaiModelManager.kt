package eu.kanade.tachiyomi.ui.reader.upscale

import android.content.Context
import androidx.compose.runtime.Immutable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.ProgressListener
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.newCachelessCallWithProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mihon.core.archive.SinglePassArchiveExtractor
import mihon.core.metro.AppCoroutineScope
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

enum class JaNaiPackStatus {
    NOT_INSTALLED,
    PARTIALLY_INSTALLED,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    INSTALLED,
    ERROR,
}

@Immutable
data class JaNaiModelStatus(
    val variant: JaNaiModelVariant,
    val installed: Boolean,
    val fileSizeBytes: Long,
    val expectedSizeBytes: Long,
)

@Immutable
data class JaNaiPackState(
    val pack: JaNaiModelPack,
    val status: JaNaiPackStatus,
    val models: List<JaNaiModelStatus>,
    val installedBytesOnDisk: Long,
    val expectedDownloadBytes: Long,
    val expectedInstalledBytes: Long,
) {
    val installedCount: Int
        get() = models.count { it.installed }

    val totalCount: Int
        get() = models.size

    val isInstalled: Boolean
        get() = status == JaNaiPackStatus.INSTALLED

    val isBusy: Boolean
        get() = status == JaNaiPackStatus.DOWNLOADING ||
            status == JaNaiPackStatus.VERIFYING ||
            status == JaNaiPackStatus.EXTRACTING
}

enum class JaNaiOperationPhase {
    DOWNLOADING,
    VERIFYING_ARCHIVE,
    EXTRACTING,
    CLEARING,
}

@Immutable
data class JaNaiActiveOperation(
    val activePack: JaNaiModelPack?,
    val phase: JaNaiOperationPhase,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val extractedCount: Int = 0,
    val totalExtractCount: Int = 0,
    val isBatchAll: Boolean = false,
    val batchIndex: Int = 0,
    val batchTotal: Int = 0,
) {
    val progressFraction: Float?
        get() = when (phase) {
            JaNaiOperationPhase.DOWNLOADING ->
                totalBytes?.takeIf { it > 0L }?.let { total ->
                    (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                }

            JaNaiOperationPhase.VERIFYING_ARCHIVE -> null

            JaNaiOperationPhase.EXTRACTING ->
                if (totalExtractCount > 0) {
                    (extractedCount.toFloat() / totalExtractCount.toFloat()).coerceIn(0f, 1f)
                } else {
                    null
                }

            JaNaiOperationPhase.CLEARING -> null
        }
}

@Immutable
sealed interface JaNaiModelError {
    val failedPack: JaNaiModelPack?

    data class InsufficientStorage(
        override val failedPack: JaNaiModelPack?,
        val requiredBytes: Long,
        val availableBytes: Long,
    ) : JaNaiModelError

    data class NetworkError(
        override val failedPack: JaNaiModelPack?,
        val httpStatusCode: Int? = null,
    ) : JaNaiModelError

    data class ArchiveVerificationFailed(
        override val failedPack: JaNaiModelPack,
    ) : JaNaiModelError

    data class ModelVerificationFailed(
        override val failedPack: JaNaiModelPack,
        val variant: JaNaiModelVariant? = null,
    ) : JaNaiModelError

    data class ExtractionFailed(
        override val failedPack: JaNaiModelPack,
    ) : JaNaiModelError

    data class UnsafeArchiveEntry(
        override val failedPack: JaNaiModelPack,
    ) : JaNaiModelError

    data class Cancelled(
        override val failedPack: JaNaiModelPack? = null,
    ) : JaNaiModelError
}

@Immutable
data class JaNaiModelManagerState(
    val packs: Map<JaNaiModelPack, JaNaiPackState> = emptyMap(),
    val models: Map<JaNaiModelVariant, JaNaiModelStatus> = emptyMap(),
    val activeOperation: JaNaiActiveOperation? = null,
    val lastError: JaNaiModelError? = null,
    val totalInstalledBytes: Long = 0L,
    val hasAnyInstalledModel: Boolean = false,
    val areAllModelsInstalled: Boolean = false,
) {
    val isBusy: Boolean
        get() = activeOperation != null

    val isDownloading: Boolean
        get() = activeOperation != null && activeOperation.phase != JaNaiOperationPhase.CLEARING
}

fun interface JaNaiCleanupHandle {
    fun dispose()
}

internal fun interface JaNaiDiskSpaceChecker {
    fun usableBytes(directory: File): Long
}

internal fun interface JaNaiPackDownloader {
    suspend fun download(
        url: String,
        destinationPartFile: File,
        maxAllowedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    )

    /**
     * Fetches exactly [maxAllowedBytes] bytes starting at [rangeStartBytes] (HTTP Range).
     * Used for single-model packs carved out of a larger upstream zip.
     */
    suspend fun downloadRange(
        url: String,
        rangeStartBytes: Long,
        destinationPartFile: File,
        maxAllowedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ) {
        throw IOException("Ranged downloads are not supported by this downloader")
    }
}

internal data class JaNaiArchiveEntryMeta(
    val pathname: String,
    val isRegularFile: Boolean,
    val isHardlink: Boolean,
    val sizeBytes: Long?,
)

internal fun interface JaNaiArchiveEntrySource {
    fun forEachEntry(
        archiveFile: File,
        onCheckCancelled: () -> Unit,
        onEntry: (entry: JaNaiArchiveEntryMeta, openStream: () -> InputStream) -> Unit,
    )
}

internal data class JaNaiDownloadStreamResult(
    val bytesWritten: Long,
    val sha256Hex: String,
)

@SingleIn(AppScope::class)
class JaNaiModelManager internal constructor(
    private val modelsDir: File,
    private val packDownloader: JaNaiPackDownloader,
    private val archiveEntrySource: JaNaiArchiveEntrySource,
    private val diskSpaceChecker: JaNaiDiskSpaceChecker,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val catalog: JaNaiModelCatalogProvider = DefaultJaNaiModelCatalogProvider,
    private val storageSafetyMarginBytes: Long = DEFAULT_STORAGE_SAFETY_MARGIN_BYTES,
) {

    @Inject
    constructor(
        context: Context,
        networkHelper: NetworkHelper,
        @AppCoroutineScope scope: CoroutineScope,
        upscaledPageCache: Lazy<JaNaiUpscaledPageCache>,
        coordinator: JaNaiUpscaleCoordinator,
    ) : this(
        modelsDir = File(context.filesDir, JaNaiModelCatalog.MODELS_SUBDIR),
        packDownloader = OkHttpJaNaiPackDownloader(networkHelper),
        archiveEntrySource = LibArchiveJaNaiEntrySource,
        diskSpaceChecker = DefaultJaNaiDiskSpaceChecker,
        scope = scope,
        ioDispatcher = Dispatchers.IO,
        catalog = DefaultJaNaiModelCatalogProvider,
        storageSafetyMarginBytes = DEFAULT_STORAGE_SAFETY_MARGIN_BYTES,
    ) {
        registerCleanupHook {
            coordinator.releaseUpscaler()
            upscaledPageCache.value.clear()
        }
    }

    private class HookEntry(val action: () -> Unit)

    private val stateLock = Any()
    private val operationMutex = Mutex()
    private val cleanupHooks = CopyOnWriteArrayList<HookEntry>()

    private var activeJob: Job? = null
    private var activeOperationState: JaNaiActiveOperation? = null
    private var erroredPackState: JaNaiModelPack? = null
    private var lastErrorState: JaNaiModelError? = null
    private var cancelRequested = false
    private var clearAbortRequested = false
    private var pendingClearCount = 0

    private val _state = MutableStateFlow(buildSnapshot())
    val state: StateFlow<JaNaiModelManagerState> = _state.asStateFlow()

    fun modelFileFor(variant: JaNaiModelVariant): File = File(modelsDir, variant.fileName)

    fun isModelInstalled(variant: JaNaiModelVariant): Boolean {
        val file = modelFileFor(variant)
        val expectedSize = catalog.modelSpec(variant).sizeBytes
        return file.isFile && file.length() == expectedSize
    }

    fun isPackInstalled(pack: JaNaiModelPack): Boolean =
        catalog.modelsForPack(pack).all { spec -> isModelInstalled(spec.variant) }

    fun hasAnyInstalledModel(): Boolean =
        JaNaiModelVariant.entries.any { variant -> isModelInstalled(variant) }

    fun refreshStatus() {
        publishSnapshot()
    }

    fun clearError() {
        synchronized(stateLock) {
            erroredPackState = null
            lastErrorState = null
            _state.value = buildSnapshotLocked()
        }
    }

    fun registerCleanupHook(onBeforeClearModels: () -> Unit): JaNaiCleanupHandle {
        val entry = HookEntry(onBeforeClearModels)
        cleanupHooks.add(entry)
        return JaNaiCleanupHandle { cleanupHooks.remove(entry) }
    }

    fun downloadPack(pack: JaNaiModelPack) {
        val packSpec = catalog.packSpec(pack)
        launchDownloadJob(listOf(packSpec), isBatchAll = false)
    }

    suspend fun downloadAll() {
        val missingPacks = catalog.packs().filter { spec -> !isPackInstalled(spec.pack) }
        if (missingPacks.isEmpty()) return

        val job = launchDownloadJob(missingPacks, isBatchAll = true) ?: return
        job.join()
    }

    fun cancelDownload() {
        val jobToCancel = synchronized(stateLock) {
            val current = activeJob
            if (current != null && !current.isCompleted && pendingClearCount == 0 && !clearAbortRequested) {
                cancelRequested = true
                current
            } else {
                null
            }
        }
        jobToCancel?.cancel()
    }

    suspend fun clearModels() {
        val jobToCancel = synchronized(stateLock) {
            pendingClearCount++
            val current = activeJob
            if (current != null && !current.isCompleted) {
                clearAbortRequested = true
                current
            } else {
                null
            }
        }

        try {
            jobToCancel?.cancelAndJoin()
            withContext(ioDispatcher) {
                operationMutex.withLock {
                    synchronized(stateLock) {
                        erroredPackState = null
                        lastErrorState = null
                        activeOperationState = JaNaiActiveOperation(
                            activePack = null,
                            phase = JaNaiOperationPhase.CLEARING,
                        )
                        _state.value = buildSnapshotLocked()
                    }

                    try {
                        for (entry in cleanupHooks) {
                            try {
                                entry.action()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // Ensure remaining cleanup hooks and file removal still execute.
                            }
                        }

                        withContext(NonCancellable) {
                            deleteAllModelAndTempFiles()
                        }
                    } finally {
                        withContext(NonCancellable) {
                            synchronized(stateLock) {
                                activeOperationState = null
                                erroredPackState = null
                                lastErrorState = null
                                _state.value = buildSnapshotLocked()
                            }
                        }
                    }
                }
            }
        } finally {
            synchronized(stateLock) {
                pendingClearCount--
                if (pendingClearCount == 0 && activeJob == null) {
                    clearAbortRequested = false
                }
            }
        }
    }

    private fun launchDownloadJob(
        packSpecs: List<JaNaiPackSpec>,
        isBatchAll: Boolean,
    ): Job? {
        if (packSpecs.isEmpty()) return null

        return synchronized(stateLock) {
            val existing = activeJob
            if ((existing != null && !existing.isCompleted) || pendingClearCount > 0) {
                return null
            }

            cancelRequested = false
            clearAbortRequested = false
            erroredPackState = null
            lastErrorState = null
            val firstPack = packSpecs.first()
            activeOperationState = JaNaiActiveOperation(
                activePack = firstPack.pack,
                phase = JaNaiOperationPhase.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = null,
                extractedCount = 0,
                totalExtractCount = firstPack.models.size,
                isBatchAll = isBatchAll,
                batchIndex = if (isBatchAll) 1 else 0,
                batchTotal = if (isBatchAll) packSpecs.size else 0,
            )

            val created = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
                runDownloadJob(packSpecs, isBatchAll)
            }
            activeJob = created
            created.invokeOnCompletion { _ ->
                synchronized(stateLock) {
                    if (activeJob === created) {
                        val cleared = clearAbortRequested || pendingClearCount > 0
                        activeJob = null
                        activeOperationState = null
                        erroredPackState = null
                        lastErrorState = if (cleared) null else JaNaiModelError.Cancelled(firstPack.pack)
                        cancelRequested = false
                        clearAbortRequested = false
                        _state.value = buildSnapshotLocked()
                    }
                }
            }
            created.start()
            if (activeJob === created) {
                _state.value = buildSnapshotLocked()
            }
            created
        }
    }

    private suspend fun runDownloadJob(
        packSpecs: List<JaNaiPackSpec>,
        isBatchAll: Boolean,
    ) {
        var currentPack: JaNaiModelPack? = packSpecs.firstOrNull()?.pack
        var failedPack: JaNaiModelPack? = null
        var recordedError: JaNaiModelError? = null
        var abortedByCancellation = false
        var trySucceeded = false

        try {
            val earlyAbort = synchronized(stateLock) {
                cancelRequested || clearAbortRequested || pendingClearCount > 0
            }
            if (earlyAbort) {
                abortedByCancellation = true
                throw CancellationException("Download cancelled before start")
            }
            currentCoroutineContext().ensureActive()

            operationMutex.withLock {
                currentCoroutineContext().ensureActive()

                if (isBatchAll) {
                    val peakRequired = computeBatchRequiredBytes(packSpecs)
                    val available = diskSpaceChecker.usableBytes(modelsDir)
                    if (available < peakRequired) {
                        val first = packSpecs.first().pack
                        failedPack = first
                        recordedError = JaNaiModelError.InsufficientStorage(
                            failedPack = first,
                            requiredBytes = peakRequired,
                            availableBytes = available.coerceAtLeast(0L),
                        )
                        return@withLock
                    }
                }

                for ((index, packSpec) in packSpecs.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    currentPack = packSpec.pack
                    installSinglePack(
                        packSpec = packSpec,
                        isBatchAll = isBatchAll,
                        batchIndex = if (isBatchAll) index + 1 else 0,
                        batchTotal = if (isBatchAll) packSpecs.size else 0,
                    )
                }
            }
            trySucceeded = true
        } catch (e: CancellationException) {
            abortedByCancellation = true
            if (isUserOrExternalCancel()) {
                recordedError = JaNaiModelError.Cancelled(currentPack)
            }
            throw e
        } catch (e: ManagedPackFailure) {
            failedPack = e.error.failedPack
            recordedError = e.error
        } catch (e: HttpException) {
            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: CancellationException) {
                abortedByCancellation = true
                throw ce
            }
            failedPack = currentPack
            recordedError = JaNaiModelError.NetworkError(
                failedPack = currentPack,
                httpStatusCode = e.code,
            )
        } catch (e: IOException) {
            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: CancellationException) {
                abortedByCancellation = true
                throw ce
            }
            failedPack = currentPack
            recordedError = JaNaiModelError.NetworkError(
                failedPack = currentPack,
                httpStatusCode = null,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) {
                abortedByCancellation = true
                throw t
            }
            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: CancellationException) {
                abortedByCancellation = true
                throw ce
            }
            val pack = currentPack
            if (pack != null) {
                failedPack = pack
                recordedError = JaNaiModelError.ExtractionFailed(pack)
            }
        } finally {
            withContext(NonCancellable) {
                cleanupAllTempFiles()
                synchronized(stateLock) {
                    val cleared = clearAbortRequested || pendingClearCount > 0
                    val cancelled = !cleared && !trySucceeded && (
                        cancelRequested ||
                            abortedByCancellation ||
                            recordedError is JaNaiModelError.Cancelled
                        )
                    activeJob = null
                    activeOperationState = null
                    if (cleared) {
                        erroredPackState = null
                        lastErrorState = null
                    } else if (cancelled) {
                        erroredPackState = null
                        lastErrorState = JaNaiModelError.Cancelled(currentPack)
                    } else if (recordedError != null) {
                        erroredPackState = failedPack
                        lastErrorState = recordedError
                    } else {
                        erroredPackState = null
                        lastErrorState = null
                    }
                    cancelRequested = false
                    clearAbortRequested = false
                    _state.value = buildSnapshotLocked()
                }
            }
        }
    }

    private fun isUserOrExternalCancel(): Boolean = synchronized(stateLock) {
        !clearAbortRequested && pendingClearCount == 0
    }

    private suspend fun installSinglePack(
        packSpec: JaNaiPackSpec,
        isBatchAll: Boolean,
        batchIndex: Int,
        batchTotal: Int,
    ) {
        val pack = packSpec.pack
        val requiredBeforeDownload = packSpec.archiveSizeBytes +
            packSpec.installedSizeBytes +
            storageSafetyMarginBytes
        val availableBeforeDownload = diskSpaceChecker.usableBytes(modelsDir)
        if (availableBeforeDownload < requiredBeforeDownload) {
            throw ManagedPackFailure(
                JaNaiModelError.InsufficientStorage(
                    failedPack = pack,
                    requiredBytes = requiredBeforeDownload,
                    availableBytes = availableBeforeDownload.coerceAtLeast(0L),
                ),
            )
        }

        modelsDir.mkdirs()
        val archivePartFile = File(modelsDir, "${packSpec.archiveFileName}.part")
        val archiveFile = File(modelsDir, packSpec.archiveFileName)
        archivePartFile.delete()
        archiveFile.delete()

        try {
            updateActiveOperation(
                JaNaiActiveOperation(
                    activePack = pack,
                    phase = JaNaiOperationPhase.DOWNLOADING,
                    downloadedBytes = 0L,
                    totalBytes = null,
                    extractedCount = 0,
                    totalExtractCount = packSpec.models.size,
                    isBatchAll = isBatchAll,
                    batchIndex = batchIndex,
                    batchTotal = batchTotal,
                ),
            )

            try {
                val rangeStart = packSpec.rangeStartBytes
                if (rangeStart != null) {
                    packDownloader.downloadRange(
                        url = packSpec.downloadUrl,
                        rangeStartBytes = rangeStart,
                        destinationPartFile = archivePartFile,
                        maxAllowedBytes = packSpec.archiveSizeBytes,
                    ) { downloadedBytes, totalBytes ->
                        updateDownloadProgress(pack, downloadedBytes, totalBytes)
                    }
                } else {
                    packDownloader.download(
                        url = packSpec.downloadUrl,
                        destinationPartFile = archivePartFile,
                        maxAllowedBytes = packSpec.archiveSizeBytes,
                    ) { downloadedBytes, totalBytes ->
                        updateDownloadProgress(pack, downloadedBytes, totalBytes)
                    }
                }
            } catch (e: ArchiveSizeExceededException) {
                throw ManagedPackFailure(JaNaiModelError.ArchiveVerificationFailed(pack), e)
            }

            currentCoroutineContext().ensureActive()

            updateActiveOperation(
                JaNaiActiveOperation(
                    activePack = pack,
                    phase = JaNaiOperationPhase.VERIFYING_ARCHIVE,
                    downloadedBytes = packSpec.archiveSizeBytes,
                    totalBytes = packSpec.archiveSizeBytes,
                    extractedCount = 0,
                    totalExtractCount = packSpec.models.size,
                    isBatchAll = isBatchAll,
                    batchIndex = batchIndex,
                    batchTotal = batchTotal,
                ),
            )

            verifyArchiveFile(packSpec, archivePartFile)
            moveFileReplacing(archivePartFile, archiveFile)

            currentCoroutineContext().ensureActive()

            val requiredBeforeExtract = packSpec.installedSizeBytes + storageSafetyMarginBytes
            val availableBeforeExtract = diskSpaceChecker.usableBytes(modelsDir)
            if (availableBeforeExtract < requiredBeforeExtract) {
                throw ManagedPackFailure(
                    JaNaiModelError.InsufficientStorage(
                        failedPack = pack,
                        requiredBytes = requiredBeforeExtract,
                        availableBytes = availableBeforeExtract.coerceAtLeast(0L),
                    ),
                )
            }

            updateActiveOperation(
                JaNaiActiveOperation(
                    activePack = pack,
                    phase = JaNaiOperationPhase.EXTRACTING,
                    downloadedBytes = packSpec.archiveSizeBytes,
                    totalBytes = packSpec.archiveSizeBytes,
                    extractedCount = 0,
                    totalExtractCount = packSpec.models.size,
                    isBatchAll = isBatchAll,
                    batchIndex = batchIndex,
                    batchTotal = batchTotal,
                ),
            )

            val jobContext = currentCoroutineContext()
            extractAndCommitPackModels(
                packSpec = packSpec,
                archiveFile = archiveFile,
                onCheckCancelled = { jobContext.ensureActive() },
                onModelExtracted = { extractedCount ->
                    updateExtractionProgress(pack, extractedCount)
                },
            )
        } finally {
            withContext(NonCancellable) {
                archivePartFile.delete()
                archiveFile.delete()
                deletePartFilesForSpecs(packSpec.models)
            }
        }
    }

    private suspend fun verifyArchiveFile(
        packSpec: JaNaiPackSpec,
        archivePartFile: File,
    ) {
        val pack = packSpec.pack
        if (!archivePartFile.isFile || archivePartFile.length() != packSpec.archiveSizeBytes) {
            throw ManagedPackFailure(JaNaiModelError.ArchiveVerificationFailed(pack))
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var bytesReadTotal = 0L
        FileInputStream(archivePartFile).use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer, 0, buffer.size)
                if (read == -1) break
                bytesReadTotal += read
                if (bytesReadTotal > packSpec.archiveSizeBytes) {
                    throw ManagedPackFailure(JaNaiModelError.ArchiveVerificationFailed(pack))
                }
                digest.update(buffer, 0, read)
            }
        }

        if (bytesReadTotal != packSpec.archiveSizeBytes) {
            throw ManagedPackFailure(JaNaiModelError.ArchiveVerificationFailed(pack))
        }
        val actualSha256 = digest.digest().toLowerHex()
        if (actualSha256 != packSpec.archiveSha256) {
            throw ManagedPackFailure(JaNaiModelError.ArchiveVerificationFailed(pack))
        }
    }

    private fun extractAndCommitPackModels(
        packSpec: JaNaiPackSpec,
        archiveFile: File,
        onCheckCancelled: () -> Unit,
        onModelExtracted: (extractedCount: Int) -> Unit,
    ) {
        val pack = packSpec.pack
        val expectedByFileName = packSpec.models.associateBy { it.fileName }
        val expectedBasenames = expectedByFileName.keys
        val stagedParts = mutableListOf<Pair<JaNaiModelSpec, File>>()
        val seenModels = HashSet<String>(expectedByFileName.size)
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        val entrySource = if (packSpec.rangeStartBytes != null) {
            RawDeflateSingleModelEntrySource(packSpec.models.single())
        } else {
            archiveEntrySource
        }

        try {
            try {
                entrySource.forEachEntry(archiveFile, onCheckCancelled) { entry, openStream ->
                    onCheckCancelled()

                    val safeBasename = validateEntryPathAndBasename(
                        rawPath = entry.pathname,
                        isRegularFile = entry.isRegularFile,
                        isHardlink = entry.isHardlink,
                        expectedBasenames = expectedBasenames,
                    ) ?: return@forEachEntry

                    val spec = expectedByFileName[safeBasename] ?: return@forEachEntry

                    if (!seenModels.add(safeBasename)) {
                        throw ManagedPackFailure(JaNaiModelError.ExtractionFailed(pack))
                    }

                    if (entry.sizeBytes != null && entry.sizeBytes != spec.sizeBytes) {
                        throw ManagedPackFailure(
                            JaNaiModelError.ModelVerificationFailed(pack, spec.variant),
                        )
                    }

                    val partFile = File(modelsDir, "${spec.fileName}.part")
                    partFile.delete()

                    val digest = MessageDigest.getInstance("SHA-256")
                    var written = 0L
                    openStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                onCheckCancelled()
                                val read = input.read(buffer, 0, buffer.size)
                                if (read == -1) break
                                if (read == 0) continue
                                written += read
                                if (written > spec.sizeBytes) {
                                    throw ManagedPackFailure(
                                        JaNaiModelError.ModelVerificationFailed(pack, spec.variant),
                                    )
                                }
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }

                    if (written != spec.sizeBytes) {
                        partFile.delete()
                        throw ManagedPackFailure(
                            JaNaiModelError.ModelVerificationFailed(pack, spec.variant),
                        )
                    }
                    val actualSha256 = digest.digest().toLowerHex()
                    if (actualSha256 != spec.sha256) {
                        partFile.delete()
                        throw ManagedPackFailure(
                            JaNaiModelError.ModelVerificationFailed(pack, spec.variant),
                        )
                    }

                    stagedParts += spec to partFile
                    onModelExtracted(stagedParts.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ManagedPackFailure) {
                throw e
            } catch (e: UnsafeArchivePathException) {
                throw ManagedPackFailure(JaNaiModelError.UnsafeArchiveEntry(pack), e)
            } catch (e: IOException) {
                onCheckCancelled()
                throw ManagedPackFailure(JaNaiModelError.ExtractionFailed(pack), e)
            } catch (t: Throwable) {
                onCheckCancelled()
                throw ManagedPackFailure(JaNaiModelError.ExtractionFailed(pack), t)
            }

            if (seenModels.size != packSpec.models.size) {
                throw ManagedPackFailure(JaNaiModelError.ExtractionFailed(pack))
            }

            for ((spec, partFile) in stagedParts) {
                onCheckCancelled()
                val targetFile = modelFileFor(spec.variant)
                moveFileReplacing(partFile, targetFile)
            }
        } catch (t: Throwable) {
            stagedParts.forEach { (_, partFile) -> partFile.delete() }
            deletePartFilesForSpecs(packSpec.models)
            throw t
        }
    }

    private fun computeBatchRequiredBytes(missingPacks: List<JaNaiPackSpec>): Long {
        var cumulativeModels = 0L
        var maxRequired = 0L
        for (spec in missingPacks) {
            val stepPeak = cumulativeModels +
                spec.archiveSizeBytes +
                spec.installedSizeBytes +
                storageSafetyMarginBytes
            if (stepPeak > maxRequired) {
                maxRequired = stepPeak
            }
            cumulativeModels += spec.installedSizeBytes
        }
        return maxRequired
    }

    private fun deletePartFilesForSpecs(specs: List<JaNaiModelSpec>) {
        specs.forEach { spec ->
            File(modelsDir, "${spec.fileName}.part").delete()
        }
    }

    private fun cleanupAllTempFiles() {
        val entries = modelsDir.listFiles() ?: return
        for (file in entries) {
            if (!file.isFile) continue
            val name = file.name
            if (name.endsWith(".part") || name.endsWith(".7z") || name.endsWith(".tmp")) {
                file.delete()
            }
        }
    }

    private fun deleteAllModelAndTempFiles() {
        JaNaiModelVariant.entries.forEach { variant ->
            modelFileFor(variant).delete()
        }
        val entries = modelsDir.listFiles() ?: return
        for (file in entries) {
            if (!file.isFile) continue
            val name = file.name
            if (
                name.endsWith(".onnx") ||
                name.endsWith(".part") ||
                name.endsWith(".7z") ||
                name.endsWith(".tmp")
            ) {
                file.delete()
            }
        }
    }

    private fun updateActiveOperation(operation: JaNaiActiveOperation) {
        synchronized(stateLock) {
            activeOperationState = operation
            _state.value = buildSnapshotLocked()
        }
    }

    private fun updateDownloadProgress(
        pack: JaNaiModelPack,
        downloadedBytes: Long,
        totalBytes: Long?,
    ) {
        synchronized(stateLock) {
            val current = activeOperationState ?: return
            if (current.activePack != pack || current.phase != JaNaiOperationPhase.DOWNLOADING) {
                return
            }
            activeOperationState = current.copy(
                downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                totalBytes = totalBytes?.takeIf { it > 0L },
            )
            _state.value = buildSnapshotLocked()
        }
    }

    private fun updateExtractionProgress(
        pack: JaNaiModelPack,
        extractedCount: Int,
    ) {
        synchronized(stateLock) {
            val current = activeOperationState ?: return
            if (current.activePack != pack || current.phase != JaNaiOperationPhase.EXTRACTING) {
                return
            }
            activeOperationState = current.copy(extractedCount = extractedCount)
            _state.value = buildSnapshotLocked()
        }
    }

    private fun publishSnapshot() {
        synchronized(stateLock) {
            _state.value = buildSnapshotLocked()
        }
    }

    private fun buildSnapshot(): JaNaiModelManagerState = synchronized(stateLock) {
        buildSnapshotLocked()
    }

    private fun buildSnapshotLocked(): JaNaiModelManagerState {
        val modelStatuses = LinkedHashMap<JaNaiModelVariant, JaNaiModelStatus>(JaNaiModelVariant.entries.size)
        for (variant in JaNaiModelVariant.entries) {
            val spec = catalog.modelSpec(variant)
            val file = modelFileFor(variant)
            val fileSize = if (file.isFile) file.length() else 0L
            modelStatuses[variant] = JaNaiModelStatus(
                variant = variant,
                installed = file.isFile && fileSize == spec.sizeBytes,
                fileSizeBytes = fileSize,
                expectedSizeBytes = spec.sizeBytes,
            )
        }

        val activeOp = activeOperationState
        val packStates = LinkedHashMap<JaNaiModelPack, JaNaiPackState>(JaNaiModelPack.entries.size)
        for (packSpec in catalog.packs()) {
            val pack = packSpec.pack
            val modelsForPack = packSpec.models.map { spec ->
                modelStatuses.getValue(spec.variant)
            }
            val installedCount = modelsForPack.count { it.installed }
            val totalCount = modelsForPack.size
            val status = when {
                activeOp?.activePack == pack -> when (activeOp.phase) {
                    JaNaiOperationPhase.DOWNLOADING -> JaNaiPackStatus.DOWNLOADING
                    JaNaiOperationPhase.VERIFYING_ARCHIVE -> JaNaiPackStatus.VERIFYING
                    JaNaiOperationPhase.EXTRACTING -> JaNaiPackStatus.EXTRACTING
                    JaNaiOperationPhase.CLEARING ->
                        computeIdlePackStatus(installedCount, totalCount)
                }

                erroredPackState == pack -> JaNaiPackStatus.ERROR

                else -> computeIdlePackStatus(installedCount, totalCount)
            }
            packStates[pack] = JaNaiPackState(
                pack = pack,
                status = status,
                models = modelsForPack,
                installedBytesOnDisk = modelsForPack.sumOf { it.fileSizeBytes },
                expectedDownloadBytes = packSpec.archiveSizeBytes,
                expectedInstalledBytes = packSpec.installedSizeBytes,
            )
        }

        val totalInstalledBytes = modelStatuses.values.sumOf { it.fileSizeBytes }
        val hasAnyInstalled = modelStatuses.values.any { it.installed }
        val areAllInstalled = modelStatuses.values.all { it.installed }

        return JaNaiModelManagerState(
            packs = packStates,
            models = modelStatuses,
            activeOperation = activeOp,
            lastError = lastErrorState,
            totalInstalledBytes = totalInstalledBytes,
            hasAnyInstalledModel = hasAnyInstalled,
            areAllModelsInstalled = areAllInstalled,
        )
    }

    private fun computeIdlePackStatus(installedCount: Int, totalCount: Int): JaNaiPackStatus = when {
        totalCount > 0 && installedCount == totalCount -> JaNaiPackStatus.INSTALLED
        installedCount > 0 -> JaNaiPackStatus.PARTIALLY_INSTALLED
        else -> JaNaiPackStatus.NOT_INSTALLED
    }

    companion object {
        private const val DEFAULT_STORAGE_SAFETY_MARGIN_BYTES = 64L * 1024L * 1024L
        private const val DOWNLOAD_CALL_TIMEOUT_MINUTES = 30L
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_EMIT_INTERVAL_NS = 150_000_000L
    }
}

private class ManagedPackFailure(
    val error: JaNaiModelError,
    cause: Throwable? = null,
) : RuntimeException(cause)

private class UnsafeArchivePathException(message: String) : RuntimeException(message)

private class ArchiveSizeExceededException(message: String) : IOException(message)

internal class JaNaiProgressAdapter(
    private val streamActive: AtomicBoolean,
    private val minIntervalNs: Long = 150_000_000L,
    private val nanoClock: () -> Long = System::nanoTime,
    private val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
) : ProgressListener {

    @Volatile
    private var lastEmitNs: Long = Long.MIN_VALUE

    override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
        if (!streamActive.get()) return
        val safeTotal = contentLength.takeIf { it > 0L }
        val now = nanoClock()
        if (done || lastEmitNs == Long.MIN_VALUE || now - lastEmitNs >= minIntervalNs) {
            lastEmitNs = now
            onProgress(bytesRead.coerceAtLeast(0L), safeTotal)
        }
    }
}

internal fun streamBufferedSourceToPartFile(
    source: BufferedSource,
    destinationPartFile: File,
    maxAllowedBytes: Long,
    onCheckCancelled: () -> Unit,
): JaNaiDownloadStreamResult {
    destinationPartFile.parentFile?.mkdirs()
    destinationPartFile.delete()

    val buffer = ByteArray(64 * 1024)
    val digest = MessageDigest.getInstance("SHA-256")
    var totalBytes = 0L
    var completed = false

    try {
        FileOutputStream(destinationPartFile).use { output ->
            while (true) {
                onCheckCancelled()
                val read = source.read(buffer, 0, buffer.size)
                if (read == -1) break
                if (read == 0) continue
                totalBytes += read
                if (maxAllowedBytes >= 0L && totalBytes > maxAllowedBytes) {
                    throw ArchiveSizeExceededException(
                        "Download exceeded allowed size of $maxAllowedBytes bytes",
                    )
                }
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
            }
            output.flush()
        }
        completed = true
        return JaNaiDownloadStreamResult(
            bytesWritten = totalBytes,
            sha256Hex = digest.digest().toLowerHex(),
        )
    } finally {
        if (!completed) {
            destinationPartFile.delete()
        }
    }
}

internal fun validateEntryPathAndBasename(
    rawPath: String,
    isRegularFile: Boolean,
    isHardlink: Boolean,
    expectedBasenames: Set<String>,
): String? {
    if (rawPath.isEmpty()) {
        throw UnsafeArchivePathException("Empty archive entry pathname")
    }
    if (rawPath.indexOf('\u0000') >= 0) {
        throw UnsafeArchivePathException("Null byte in archive entry pathname")
    }
    if (rawPath.contains('\\') || rawPath.startsWith('/') || rawPath.contains(':')) {
        throw UnsafeArchivePathException("Unsafe path syntax in archive entry: $rawPath")
    }

    if (isRegularFile && rawPath.endsWith('/')) {
        throw UnsafeArchivePathException("Trailing slash on regular archive entry: $rawPath")
    }

    val trimmed = rawPath.trimEnd('/')
    val segments = trimmed.split('/')
    if (segments.any { it == ".." }) {
        throw UnsafeArchivePathException("Path traversal in archive entry: $rawPath")
    }
    if (segments.any { it.isEmpty() }) {
        throw UnsafeArchivePathException("Empty path segment in archive entry: $rawPath")
    }

    val candidateLeaf = segments.last()
    if (!isRegularFile || isHardlink) {
        if (candidateLeaf in expectedBasenames) {
            throw UnsafeArchivePathException(
                "Non-regular or hardlink entry spoofs expected model: $rawPath",
            )
        }
        return null
    }

    val hasInvalidDotSegment = (segments.size == 1 && candidateLeaf == ".") ||
        segments.drop(1).any { it == "." }
    if (hasInvalidDotSegment) {
        throw UnsafeArchivePathException("Dot path segment in regular entry: $rawPath")
    }

    return candidateLeaf
}

internal class OkHttpJaNaiPackDownloader internal constructor(
    private val baseClientProvider: () -> OkHttpClient,
) : JaNaiPackDownloader {

    constructor(networkHelper: NetworkHelper) : this(
        baseClientProvider = { networkHelper.client },
    )

    private val downloadClient by lazy {
        baseClientProvider().newBuilder()
            .connectTimeout(30L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .callTimeout(30L, TimeUnit.MINUTES)
            .build()
    }

    override suspend fun download(
        url: String,
        destinationPartFile: File,
        maxAllowedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ) {
        execute(GET(url = url, cache = CacheControl.FORCE_NETWORK), null, destinationPartFile, maxAllowedBytes, onProgress)
    }

    override suspend fun downloadRange(
        url: String,
        rangeStartBytes: Long,
        destinationPartFile: File,
        maxAllowedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ) {
        require(rangeStartBytes >= 0L && maxAllowedBytes > 0L)
        val rangeEnd = rangeStartBytes + maxAllowedBytes - 1L
        val headers = Headers.Builder().add("Range", "bytes=$rangeStartBytes-$rangeEnd").build()
        val request = GET(url = url, headers = headers, cache = CacheControl.FORCE_NETWORK)
        execute(request, rangeStartBytes, destinationPartFile, maxAllowedBytes, onProgress)
    }

    private suspend fun execute(
        request: Request,
        expectedRangeStart: Long?,
        destinationPartFile: File,
        maxAllowedBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ) {
        val streamActive = AtomicBoolean(false)
        val progressAdapter = JaNaiProgressAdapter(
            streamActive = streamActive,
            onProgress = onProgress,
        )

        val call = downloadClient.newCachelessCallWithProgress(request, progressAdapter)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion(
            onCancelling = true,
            invokeImmediately = true,
        ) { cause ->
            if (cause != null) {
                runCatching { call.cancel() }
            }
        }
        try {
            call.awaitSuccess().use { response ->
                val jobContext = currentCoroutineContext()
                jobContext.ensureActive()
                if (expectedRangeStart != null) {
                    // A server that ignores Range would send the whole zip; refuse rather than stream it.
                    val contentRange = response.header("Content-Range").orEmpty()
                    if (response.code != 206 || !contentRange.startsWith("bytes $expectedRangeStart-")) {
                        throw IOException("Server did not honor byte range (HTTP ${response.code})")
                    }
                }
                val safeInitialTotal = response.body.contentLength().takeIf { it > 0L }
                onProgress(0L, safeInitialTotal)
                streamActive.set(true)
                streamBufferedSourceToPartFile(
                    source = response.body.source(),
                    destinationPartFile = destinationPartFile,
                    maxAllowedBytes = maxAllowedBytes,
                    onCheckCancelled = { jobContext.ensureActive() },
                )
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }
}

/**
 * Presents a verified raw-DEFLATE slice (one zip entry body) as a single archive entry named after
 * the one model in the pack. Size and SHA-256 of the inflated output are still checked by the caller.
 */
internal class RawDeflateSingleModelEntrySource(
    private val model: JaNaiModelSpec,
) : JaNaiArchiveEntrySource {
    override fun forEachEntry(
        archiveFile: File,
        onCheckCancelled: () -> Unit,
        onEntry: (entry: JaNaiArchiveEntryMeta, openStream: () -> InputStream) -> Unit,
    ) {
        onCheckCancelled()
        val inflater = Inflater(true)
        try {
            onEntry(
                JaNaiArchiveEntryMeta(
                    pathname = model.fileName,
                    isRegularFile = true,
                    isHardlink = false,
                    sizeBytes = model.sizeBytes,
                ),
            ) {
                // Trailing zero byte: java.util.zip raw (nowrap) inflate may need one extra input byte.
                InflaterInputStream(
                    SequenceInputStream(FileInputStream(archiveFile), ByteArrayInputStream(byteArrayOf(0))),
                    inflater,
                    STREAM_BUFFER_BYTES_FOR_INFLATE,
                )
            }
        } finally {
            inflater.end()
        }
    }

    private companion object {
        const val STREAM_BUFFER_BYTES_FOR_INFLATE = 64 * 1024
    }
}

private object LibArchiveJaNaiEntrySource : JaNaiArchiveEntrySource {
    override fun forEachEntry(
        archiveFile: File,
        onCheckCancelled: () -> Unit,
        onEntry: (entry: JaNaiArchiveEntryMeta, openStream: () -> InputStream) -> Unit,
    ) {
        SinglePassArchiveExtractor.readEntries(
            archiveFile = archiveFile,
            onCheckCancelled = onCheckCancelled,
        ) { entry, openStream ->
            onEntry(
                JaNaiArchiveEntryMeta(
                    pathname = entry.pathname,
                    isRegularFile = entry.isRegularFile,
                    isHardlink = entry.isHardlink,
                    sizeBytes = entry.sizeBytes,
                ),
                openStream,
            )
        }
    }
}

private object DefaultJaNaiDiskSpaceChecker : JaNaiDiskSpaceChecker {
    override fun usableBytes(directory: File): Long {
        directory.mkdirs()
        var probe: File? = directory
        while (probe != null && !probe.exists()) {
            probe = probe.parentFile
        }
        return probe?.usableSpace ?: 0L
    }
}

private fun moveFileReplacing(source: File, target: File) {
    val srcPath = source.toPath()
    val dstPath = target.toPath()
    try {
        Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: UnsupportedOperationException) {
        Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
    }
}

private fun ByteArray.toLowerHex(): String = joinToString(separator = "") { byte ->
    "%02x".format(byte.toInt() and 0xFF)
}
