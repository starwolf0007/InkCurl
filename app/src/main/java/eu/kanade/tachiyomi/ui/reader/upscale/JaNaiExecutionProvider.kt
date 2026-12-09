package eu.kanade.tachiyomi.ui.reader.upscale

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.os.Build
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.util.EnumSet

internal enum class JaNaiTensorPrecision {
    FP16,
    FP32,
}

internal enum class JaNaiExecutionBackend {
    QNN,
    XNNPACK,
    NNAPI,
    CPU,
}

internal data class JaNaiQnnSupport(
    val providerCompiledIn: Boolean,
    val backendLibPath: String?,
    val isAvailable: Boolean,
)

internal data class JaNaiSessionPlan(
    val primaryBackend: JaNaiExecutionBackend,
    val fallbackBackend: JaNaiExecutionBackend = JaNaiExecutionBackend.CPU,
    val xnnpackIntraOpThreads: Int? = null,
    val nnapiFlags: EnumSet<NNAPIFlags> = EnumSet.noneOf(NNAPIFlags::class.java),
    val qnnOptions: Map<String, String> = emptyMap(),
    val intraOpNumThreads: Int,
    val interOpNumThreads: Int = 1,
    val sequentialExecution: Boolean = true,
    val memoryPatternOptimization: Boolean = true,
    val cpuArenaAllocator: Boolean,
    val allowIntraOpSpinning: Boolean = false,
    val allowInterOpSpinning: Boolean = false,
)

internal interface JaNaiSessionOptionsTarget {
    fun setOptimizationAll()
    fun setExecutionSequential()
    fun setIntraOpNumThreads(threads: Int)
    fun setInterOpNumThreads(threads: Int)
    fun setMemoryPatternOptimization(enabled: Boolean)
    fun setCpuArenaAllocator(enabled: Boolean)
    fun addConfigEntry(key: String, value: String)
    fun addXnnpack(options: Map<String, String>)
    fun addNnapi(flags: EnumSet<NNAPIFlags>)
    fun addQnn(options: Map<String, String>)
}

/**
 * A successfully created session plus the backend it runs on and the session options it
 * was created from. Ownership of [options] transfers to the caller: ONNX Runtime requires
 * `SessionOptions` to outlive the session created from them, so the owner must close the
 * session first and [options] only after it.
 */
internal data class JaNaiCreatedSession<T>(
    val session: T,
    val backend: JaNaiExecutionBackend,
    val options: JaNaiClosableSessionOptions,
)

internal interface JaNaiClosableSessionOptions : JaNaiSessionOptionsTarget, AutoCloseable

private class OrtSessionOptionsAdapter(
    private val delegate: OrtSession.SessionOptions,
) : JaNaiClosableSessionOptions {
    override fun setOptimizationAll() {
        delegate.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    override fun setExecutionSequential() {
        delegate.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
    }

    override fun setIntraOpNumThreads(threads: Int) {
        delegate.setIntraOpNumThreads(threads)
    }

    override fun setInterOpNumThreads(threads: Int) {
        delegate.setInterOpNumThreads(threads)
    }

    override fun setMemoryPatternOptimization(enabled: Boolean) {
        delegate.setMemoryPatternOptimization(enabled)
    }

    override fun setCpuArenaAllocator(enabled: Boolean) {
        delegate.setCPUArenaAllocator(enabled)
    }

    override fun addConfigEntry(key: String, value: String) {
        delegate.addConfigEntry(key, value)
    }

    override fun addXnnpack(options: Map<String, String>) {
        delegate.addXnnpack(options)
    }

    override fun addNnapi(flags: EnumSet<NNAPIFlags>) {
        delegate.addNnapi(flags)
    }

    override fun addQnn(options: Map<String, String>) {
        delegate.addQnn(options)
    }

    fun unwrap(): OrtSession.SessionOptions = delegate

    override fun close() {
        delegate.close()
    }
}

/**
 * Pure-planning and runtime configuration helper for ONNX Runtime Android execution providers.
 *
 * Pure planning/probing methods ([inferPrecision], [probeQnnSupport], [buildSessionPlan],
 * [applyPlan], [createSessionWithFactory]) avoid touching [OrtEnvironment] or
 * [OrtSession.SessionOptions] static initializers so pure JVM unit tests run without JNI libs.
 */
internal object JaNaiExecutionProvider {

    const val CONFIG_INTRA_OP_ALLOW_SPINNING = "session.intra_op.allow_spinning"
    const val CONFIG_INTER_OP_ALLOW_SPINNING = "session.inter_op.allow_spinning"

    fun inferPrecision(
        modelFile: File,
        variant: JaNaiModelVariant? = null,
    ): JaNaiTensorPrecision {
        val name = variant?.fileName ?: modelFile.name
        return if (name.contains("fp16", ignoreCase = true)) {
            JaNaiTensorPrecision.FP16
        } else {
            JaNaiTensorPrecision.FP32
        }
    }

    /**
     * Checks whether ONNX Runtime QNN EP is compiled in and a QNN HTP runtime library is present
     * on disk without invoking `System.loadLibrary` or requiring external AAR changes.
     */
    fun probeQnnSupport(
        availableProviders: Set<OrtProvider>,
        nativeLibraryDir: String? = null,
        fileExists: (String) -> Boolean = { path -> File(path).isFile },
    ): JaNaiQnnSupport {
        val providerCompiledIn = OrtProvider.QNN in availableProviders
        val candidates = buildList {
            if (!nativeLibraryDir.isNullOrBlank()) {
                val trimmed = nativeLibraryDir.trimEnd('/')
                add("$trimmed/libQnnHtp.so")
                add("$trimmed/libonnxruntime_providers_qnn.so")
            }
            add("/vendor/lib64/libQnnHtp.so")
            add("/odm/lib64/libQnnHtp.so")
        }
        val backendLibPath = candidates.firstOrNull(fileExists)
        return JaNaiQnnSupport(
            providerCompiledIn = providerCompiledIn,
            backendLibPath = backendLibPath,
            isAvailable = providerCompiledIn && backendLibPath != null,
        )
    }

    fun buildSessionPlan(
        precision: JaNaiTensorPrecision,
        budget: DevicePerformanceBudget,
        availableProviders: Set<OrtProvider>,
        isArmAbi: Boolean,
        availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
        qnnSupport: JaNaiQnnSupport = JaNaiQnnSupport(
            providerCompiledIn = false,
            backendLibPath = null,
            isAvailable = false,
        ),
        cpuOnlyFallback: Boolean = false,
    ): JaNaiSessionPlan {
        val safeProcessors = availableProcessors.coerceAtLeast(1)
        val tierThreads = if (budget.tier == DevicePerformanceTier.CONSTRAINED) {
            safeProcessors.coerceIn(1, 2)
        } else {
            safeProcessors.coerceIn(2, 4)
        }
        val cpuArenaAllocator = budget.tier != DevicePerformanceTier.CONSTRAINED
        val hasXnnpack = isArmAbi && OrtProvider.XNNPACK in availableProviders

        if (cpuOnlyFallback) {
            return JaNaiSessionPlan(
                primaryBackend = JaNaiExecutionBackend.CPU,
                fallbackBackend = JaNaiExecutionBackend.CPU,
                intraOpNumThreads = tierThreads,
                interOpNumThreads = 1,
                sequentialExecution = true,
                memoryPatternOptimization = true,
                cpuArenaAllocator = cpuArenaAllocator,
                allowIntraOpSpinning = false,
                allowInterOpSpinning = false,
            )
        }

        return when (precision) {
            JaNaiTensorPrecision.FP16 -> {
                // Skip NNAPI unconditionally for FP16 dynamic-shape models on ORT 1.20.0.
                when {
                    qnnSupport.isAvailable && !qnnSupport.backendLibPath.isNullOrBlank() -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.QNN,
                        fallbackBackend = if (hasXnnpack) JaNaiExecutionBackend.XNNPACK else JaNaiExecutionBackend.CPU,
                        xnnpackIntraOpThreads = if (hasXnnpack) tierThreads else null,
                        qnnOptions = mapOf(
                            "backend_path" to qnnSupport.backendLibPath,
                            "htp_performance_mode" to if (budget.tier == DevicePerformanceTier.CONSTRAINED) {
                                "balanced"
                            } else {
                                "burst"
                            },
                        ),
                        intraOpNumThreads = 1,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )

                    hasXnnpack -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.XNNPACK,
                        fallbackBackend = JaNaiExecutionBackend.CPU,
                        xnnpackIntraOpThreads = tierThreads,
                        intraOpNumThreads = 1,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )

                    else -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.CPU,
                        fallbackBackend = JaNaiExecutionBackend.CPU,
                        intraOpNumThreads = tierThreads,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )
                }
            }

            JaNaiTensorPrecision.FP32 -> {
                when {
                    OrtProvider.NNAPI in availableProviders -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.NNAPI,
                        fallbackBackend = if (hasXnnpack) JaNaiExecutionBackend.XNNPACK else JaNaiExecutionBackend.CPU,
                        xnnpackIntraOpThreads = if (hasXnnpack) tierThreads else null,
                        nnapiFlags = EnumSet.of(NNAPIFlags.USE_FP16, NNAPIFlags.CPU_DISABLED),
                        intraOpNumThreads = 1,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )

                    hasXnnpack -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.XNNPACK,
                        fallbackBackend = JaNaiExecutionBackend.CPU,
                        xnnpackIntraOpThreads = tierThreads,
                        intraOpNumThreads = 1,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )

                    else -> JaNaiSessionPlan(
                        primaryBackend = JaNaiExecutionBackend.CPU,
                        fallbackBackend = JaNaiExecutionBackend.CPU,
                        intraOpNumThreads = tierThreads,
                        interOpNumThreads = 1,
                        sequentialExecution = true,
                        memoryPatternOptimization = true,
                        cpuArenaAllocator = cpuArenaAllocator,
                        allowIntraOpSpinning = false,
                        allowInterOpSpinning = false,
                    )
                }
            }
        }
    }

    fun applyPlan(
        target: JaNaiSessionOptionsTarget,
        plan: JaNaiSessionPlan,
    ): JaNaiExecutionBackend {
        target.setOptimizationAll()
        if (plan.sequentialExecution) {
            target.setExecutionSequential()
        }
        target.setIntraOpNumThreads(plan.intraOpNumThreads)
        target.setInterOpNumThreads(plan.interOpNumThreads)
        target.setMemoryPatternOptimization(plan.memoryPatternOptimization)
        target.setCpuArenaAllocator(plan.cpuArenaAllocator)
        target.addConfigEntry(CONFIG_INTRA_OP_ALLOW_SPINNING, if (plan.allowIntraOpSpinning) "1" else "0")
        target.addConfigEntry(CONFIG_INTER_OP_ALLOW_SPINNING, if (plan.allowInterOpSpinning) "1" else "0")

        return when (plan.primaryBackend) {
            JaNaiExecutionBackend.QNN -> {
                val qnnApplied = runCatching { target.addQnn(plan.qnnOptions) }.isSuccess
                if (qnnApplied) {
                    JaNaiExecutionBackend.QNN
                } else {
                    tryXnnpackFallback(target, plan.xnnpackIntraOpThreads)
                }
            }

            JaNaiExecutionBackend.XNNPACK -> {
                tryXnnpackFallback(target, plan.xnnpackIntraOpThreads ?: plan.intraOpNumThreads)
            }

            JaNaiExecutionBackend.NNAPI -> {
                val nnapiApplied = runCatching { target.addNnapi(plan.nnapiFlags) }.isSuccess
                if (nnapiApplied) {
                    JaNaiExecutionBackend.NNAPI
                } else {
                    tryXnnpackFallback(target, plan.xnnpackIntraOpThreads)
                }
            }

            JaNaiExecutionBackend.CPU -> JaNaiExecutionBackend.CPU
        }
    }

    private fun tryXnnpackFallback(
        target: JaNaiSessionOptionsTarget,
        threads: Int?,
    ): JaNaiExecutionBackend {
        if (threads == null || threads <= 0) return JaNaiExecutionBackend.CPU
        val xnnpackApplied = runCatching {
            target.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
        }.isSuccess
        return if (xnnpackApplied) JaNaiExecutionBackend.XNNPACK else JaNaiExecutionBackend.CPU
    }

    internal fun <T> createSessionWithFactory(
        modelPath: String,
        plan: JaNaiSessionPlan,
        cpuFallbackPlan: JaNaiSessionPlan,
        optionsFactory: () -> JaNaiClosableSessionOptions,
        sessionCreator: (modelPath: String, options: JaNaiClosableSessionOptions) -> T,
    ): JaNaiCreatedSession<T> {
        var appliedBackend = JaNaiExecutionBackend.CPU
        val primaryOptions = optionsFactory()
        val primaryAttempt = runCatching {
            appliedBackend = applyPlan(primaryOptions, plan)
            sessionCreator(modelPath, primaryOptions)
        }
        primaryAttempt.onSuccess { session ->
            // Success: options ownership transfers to the session owner, which closes
            // them only after the session itself has been closed.
            return JaNaiCreatedSession(session, appliedBackend, primaryOptions)
        }

        // The primary attempt failed, so its options own nothing: close them before
        // propagating the error or starting the CPU retry.
        runCatching { primaryOptions.close() }
        val primaryError = primaryAttempt.exceptionOrNull()!!
        if (primaryError is Error || appliedBackend == JaNaiExecutionBackend.CPU) {
            throw primaryError
        }
        logcat(LogPriority.WARN, primaryError) {
            "JaNai ORT session creation failed on $appliedBackend; retrying CPU-only"
        }
        val cpuOptions = optionsFactory()
        return runCatching {
            val fallbackBackend = applyPlan(cpuOptions, cpuFallbackPlan)
            val session = sessionCreator(modelPath, cpuOptions)
            JaNaiCreatedSession(session, fallbackBackend, cpuOptions)
        }.onFailure {
            runCatching { cpuOptions.close() }
        }.getOrThrow()
    }

    fun detectAvailableProviders(): Set<OrtProvider> =
        runCatching { OrtEnvironment.getAvailableProviders() }.getOrElse { emptySet() }

    fun detectIsArmAbi(): Boolean =
        runCatching {
            Build.SUPPORTED_ABIS.any { abi -> abi.startsWith("arm", ignoreCase = true) }
        }.getOrDefault(false)

    fun createSession(
        env: OrtEnvironment,
        modelFile: File,
        variant: JaNaiModelVariant,
        budget: DevicePerformanceBudget,
        nativeLibraryDir: String?,
    ): JaNaiCreatedSession<OrtSession> {
        val availableProviders = detectAvailableProviders()
        val isArmAbi = detectIsArmAbi()
        val precision = inferPrecision(modelFile, variant)
        val qnnSupport = probeQnnSupport(availableProviders, nativeLibraryDir)
        val plan = buildSessionPlan(
            precision = precision,
            budget = budget,
            availableProviders = availableProviders,
            isArmAbi = isArmAbi,
            qnnSupport = qnnSupport,
        )
        val cpuFallbackPlan = buildSessionPlan(
            precision = precision,
            budget = budget,
            availableProviders = availableProviders,
            isArmAbi = isArmAbi,
            cpuOnlyFallback = true,
        )
        return createSessionWithFactory(
            modelPath = modelFile.absolutePath,
            plan = plan,
            cpuFallbackPlan = cpuFallbackPlan,
            optionsFactory = { OrtSessionOptionsAdapter(OrtSession.SessionOptions()) },
            sessionCreator = { path, opts ->
                val adapter = opts as OrtSessionOptionsAdapter
                env.createSession(path, adapter.unwrap())
            },
        )
    }

    fun isRetryableOrtException(t: Throwable): Boolean = t is OrtException
}
