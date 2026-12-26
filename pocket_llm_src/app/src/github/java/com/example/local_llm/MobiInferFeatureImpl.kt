package com.example.local_llm

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.mobiinfer.demo.HtpProbeLog
import com.mobiinfer.demo.LlamaEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File

object MobiInferFeatureImpl : MobiInferFeature {
    override fun createBackend(
        context: Context,
        spec: MobiInferSpec,
        modelFileResolver: ModelFileResolver,
        runtimeSettings: ModelRuntimeSettings
    ): ChatBackend = MobiInferChatBackend(
        context.applicationContext,
        spec,
        modelFileResolver,
        runtimeSettings
    )
}

private object MobiInferRuntimeLease {
    val mutex = Mutex()
}

private class MobiInferChatBackend(
    private val context: Context,
    private val spec: MobiInferSpec,
    private val fileResolver: ModelFileResolver,
    private val runtimeSettings: ModelRuntimeSettings
) : ChatBackend {
    companion object {
        private const val MIB = 1024L * 1024L
        private const val DEFAULT_RAM_BUDGET_MB = 10_200
        private const val SYSTEM_RAM_RESERVE_MB = 3_072
        private const val DEFAULT_OUTPUT_TOKENS = 1_024
    }

    @Volatile
    private var engine: LlamaEngine? = null
    private var leaseAcquired = false
    private var initialized = false
    private var appliedTurns: List<ChatTurn> = emptyList()
    private var appliedInstruction = ""
    private var appliedThinking = false
    private var effectiveContextTokens = runtimeSettings.contextLengthTokens

    override val capabilities: BackendCapabilities
        get() = BackendCapabilities(
            contextWindowTokens = effectiveContextTokens.coerceAtLeast(ModelRuntimeSettingsLimits.minFor(spec))
        )

    override suspend fun initialize() {
        if (initialized) return
        MobiInferRuntimeLease.mutex.lock()
        leaseAcquired = true
        if (initialized) {
            releaseLease()
            return
        }
        try {
            val validation = ModelFileValidator(fileResolver).validate(spec)
            check(validation.valid) {
                validation.message ?: "The Qwen4 model bundle is incomplete or corrupted."
            }

            val activityManager = checkNotNull(context.getSystemService(ActivityManager::class.java))
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            check(!memoryInfo.lowMemory) {
                "Android is low on memory. Close other apps before starting Qwen4."
            }
            check(memoryInfo.availMem >= (MobiInferSpec.MIN_RAM_BUDGET_MB + 2_560L) * MIB) {
                "Qwen4 needs about 7.6 GiB of available RAM to start safely. Close other apps and try again."
            }
            val memoryBudgetMb = memoryBudgetMb(memoryInfo.totalMem, memoryInfo.availMem)

            val runtime = LlamaEngine()
            engine = runtime
            runtime.setCacheDir(context.cacheDir.absolutePath)

            val mediaTek = Build.HARDWARE.contains("mt", ignoreCase = true) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    Build.SOC_MANUFACTURER.equals("MediaTek", ignoreCase = true))
            val probeDecision = HtpProbeLog(context.noBackupFilesDir).resolveInitDecision(mediaTek)
            check(!probeDecision.crashedFallback) {
                "A previous Hexagon initialization was interrupted by the device. Qwen4 is disabled to prevent another native crash; restart the phone and clear Oria's app data before retrying."
            }
            runtime.initialize(
                nativeLibDir = context.applicationInfo.nativeLibraryDir,
                allowHtp = probeDecision.allowHtp,
                probePath = probeDecision.probePath
            )
            check(runtime.activeBackend() == "NPU_HEXAGON") {
                "Qwen4 requires Qualcomm Hexagon HTP. Detected ${runtime.backendDescription().ifBlank { runtime.activeBackend() }}; CPU/Vulkan fallback is intentionally disabled."
            }

            val modelPath = fileResolver.resolveModelFile(spec).absolutePath
            val expertsPath = File(fileResolver.getModelDirectory(spec), spec.expertsDirectory).absolutePath
            val loadResult = runtime.loadModel(
                modelPath,
                expertsPath,
                memoryBudgetMb,
                runtimeSettings.contextLengthTokens
            )
            check(loadResult == 0) { nativeFailure(runtime, "Qwen4 model load failed", loadResult) }

            val prepareResult = runtime.prepareModel()
            check(prepareResult == 0) { nativeFailure(runtime, "Qwen4 runtime preparation failed", prepareResult) }
            check(runtime.activeBackend() == "NPU_HEXAGON") {
                "Qwen4 was not loaded on Hexagon HTP. CPU/Vulkan fallback is intentionally disabled."
            }
            effectiveContextTokens = parseContextSize(runtime.moeStats())
                ?.coerceAtMost(runtimeSettings.contextLengthTokens)
                ?: runtimeSettings.contextLengthTokens
            initialized = true
        } catch (error: Throwable) {
            try {
                disposeRuntime()
            } catch (cleanupError: Throwable) {
                error.addSuppressed(cleanupError)
            }
            releaseLease()
            throw error
        }
    }

    override suspend fun resetConversation(
        history: List<ChatTurn>,
        thinkingEnabled: Boolean,
        modelInstruction: String
    ) {
        check(initialized) { "The Qwen4 backend is not initialized." }
        rebuildConversation(history, thinkingEnabled, modelInstruction)
    }

    override suspend fun streamReply(
        request: InferenceRequest,
        onPartial: (BackendResponse) -> Unit
    ): BackendResponse {
        check(initialized) { "The Qwen4 backend is not initialized." }
        require(request.imageFilePaths.isEmpty() && request.nativeAudioInputs.isEmpty()) {
            "This Qwen4 Hexagon package is text-only."
        }
        require(request.tools.isEmpty() && request.history.none { it.isToolResult || it.toolCalls.isNotEmpty() }) {
            "This Qwen4 backend does not support native tool calling."
        }
        require(request.history.isNotEmpty() && request.history.last().role == ChatRole.USER) {
            "Qwen4 expects the current user message as the last conversation turn."
        }
        requirePromptFits(request)

        val previousTurns = request.history.dropLast(1)
        if (
            !sameHistory(previousTurns, appliedTurns) ||
            request.modelInstruction != appliedInstruction ||
            request.thinkingEnabled != appliedThinking
        ) {
            rebuildConversation(previousTurns, request.thinkingEnabled, request.modelInstruction)
        }

        val userPrompt = request.history.last().text
        val outputTokens = maxOf(DEFAULT_OUTPUT_TOKENS, request.outputTokenReserve)
            .coerceAtMost(effectiveContextTokens)
        val maxChars = request.maxOutputChars
        val response = if (maxChars == null) {
            streamNative(userPrompt, outputTokens, onPartial)
        } else {
            streamGuarded(
                maxChars = maxChars,
                cancel = ::cancelGeneration,
                onPartial = onPartial
            ) { guardedPartial ->
                streamNative(userPrompt, outputTokens, guardedPartial)
            }
        }
        appliedTurns = if (response.stoppedBy == null) {
            request.history.dropLast(1) + request.history.last() +
                ChatTurn(role = ChatRole.ASSISTANT, text = response.text, thinkingText = response.thinkingText)
        } else {
            emptyList()
        }
        return response
    }

    override fun cancelGeneration() {
        engine?.cancel()
    }

    override fun close() {
        try {
            disposeRuntime()
        } finally {
            releaseLease()
        }
    }

    private suspend fun rebuildConversation(
        history: List<ChatTurn>,
        thinkingEnabled: Boolean,
        modelInstruction: String
    ) {
        require(history.none { it.isToolResult || it.toolCalls.isNotEmpty() }) {
            "This Qwen4 backend does not support tool-call history."
        }
        val runtime = checkNotNull(engine)
        runtime.reset()
        runtime.setThinkingEnabled(thinkingEnabled)
        val promptResult = runtime.setSystemPrompt(modelInstruction)
        check(promptResult == 0) { nativeFailure(runtime, "Qwen4 could not apply the system prompt", promptResult) }
        val roles = buildList {
            if (modelInstruction.isNotBlank()) add("system")
            history.forEach { add(if (it.role == ChatRole.USER) "user" else "assistant") }
        }.toTypedArray()
        val texts = buildList {
            if (modelInstruction.isNotBlank()) add(modelInstruction)
            history.forEach { add(it.text) }
        }.toTypedArray()
        val restoreResult = runtime.restoreConversation(roles, texts)
        check(restoreResult == 0) { nativeFailure(runtime, "Qwen4 could not restore chat history", restoreResult) }
        appliedTurns = history
        appliedInstruction = modelInstruction
        appliedThinking = thinkingEnabled
    }

    private fun sameHistory(left: List<ChatTurn>, right: List<ChatTurn>): Boolean =
        left.size == right.size && left.indices.all { index ->
            val first = left[index]
            val second = right[index]
            first.role == second.role &&
                first.text == second.text &&
                first.isToolResult == second.isToolResult &&
                first.toolCalls == second.toolCalls
        }

    private suspend fun streamNative(
        userPrompt: String,
        outputTokens: Int,
        onPartial: (BackendResponse) -> Unit
    ): BackendResponse {
        val runtime = checkNotNull(engine)
        val promptResult = runtime.submitUserPrompt(userPrompt, outputTokens)
        check(promptResult == 0) {
            nativeFailure(runtime, "Qwen4 could not process the user prompt", promptResult)
        }

        val output = StringBuilder()
        var tokenCount = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val token = runtime.nextToken() ?: break
            output.append(token)
            tokenCount++
            if (tokenCount % 8 == 0) {
                onPartial(QwenResponseParser.parseVisibleResponse(output.toString()))
            }
        }
        currentCoroutineContext().ensureActive()
        val response = QwenResponseParser.parseVisibleResponse(output.toString())
        onPartial(response)
        return response
    }

    private fun memoryBudgetMb(totalMemoryBytes: Long, availableMemoryBytes: Long): Int {
        val totalMemoryMb = totalMemoryBytes / MIB
        val availableMemoryBudgetMb = availableMemoryBytes / MIB - 2_560L
        val availableBudgetMb = minOf(
            DEFAULT_RAM_BUDGET_MB.toLong(),
            totalMemoryMb - SYSTEM_RAM_RESERVE_MB,
            availableMemoryBudgetMb
        )
        require(availableBudgetMb >= MobiInferSpec.MIN_RAM_BUDGET_MB) {
            "Qwen4 needs at least 8.2 GiB of device RAM and about 7.6 GiB available to start safely. Close other apps and try again."
        }
        return availableBudgetMb.toInt()
    }

    private fun nativeFailure(runtime: LlamaEngine, action: String, code: Int): String {
        val detail = runtime.lastError().trim()
        return if (detail.isEmpty()) "$action (code $code)." else "$action: $detail (code $code)."
    }

    private fun parseContextSize(stats: String): Int? = runCatching {
        JSONObject(stats).optInt("context_size").takeIf { it > 0 }
    }.getOrNull()

    private fun disposeRuntime() {
        val runtime = engine ?: return
        var failure: Throwable? = null
        try {
            runtime.unloadModel()
        } catch (error: Throwable) {
            failure = error
        }
        try {
            runtime.shutdownRuntime()
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        engine = null
        initialized = false
        appliedTurns = emptyList()
        if (failure != null) throw failure
    }

    private fun releaseLease() {
        if (leaseAcquired) {
            leaseAcquired = false
            MobiInferRuntimeLease.mutex.unlock()
        }
    }
}
