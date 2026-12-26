package com.mobiinfer.demo

class LlamaEngine {
    private external fun init(nativeLibDir: String, allowHtp: Boolean, probePath: String)
    private external fun nativeSetCacheDir(cacheDir: String)
    private external fun nativeGetActiveBackend(): String
    private external fun nativeGetBackendDescription(): String
    private external fun load(modelPath: String, expertsPath: String?, memoryBudgetMb: Int, contextSize: Int): Int
    private external fun prepare(): Int
    private external fun lastErrorNative(): String
    private external fun setEnableThinkingNative(enable: Boolean)
    private external fun processSystemPrompt(systemPrompt: String): Int
    private external fun processUserPrompt(userPrompt: String, predictLength: Int): Int
    private external fun generateNextToken(): String?
    private external fun restoreHistory(
        roles: Array<String>,
        texts: Array<String>,
        imageCounts: IntArray,
        images: Array<ByteArray>
    ): Int
    private external fun fullReset()
    private external fun nativeCancelGeneration()
    private external fun unload()
    private external fun shutdown()
    private external fun nativeMoeStats(): String

    fun initialize(nativeLibDir: String, allowHtp: Boolean, probePath: String) =
        init(nativeLibDir, allowHtp, probePath)

    fun setCacheDir(path: String) = nativeSetCacheDir(path)
    fun activeBackend(): String = nativeGetActiveBackend()
    fun backendDescription(): String = nativeGetBackendDescription()
    fun loadModel(path: String, expertsPath: String, memoryBudgetMb: Int, contextSize: Int) =
        load(path, expertsPath, memoryBudgetMb, contextSize)
    fun prepareModel(): Int = prepare()
    fun lastError(): String = lastErrorNative()
    fun setThinkingEnabled(enabled: Boolean) = setEnableThinkingNative(enabled)
    fun setSystemPrompt(prompt: String): Int = processSystemPrompt(prompt)
    fun submitUserPrompt(prompt: String, predictLength: Int): Int =
        processUserPrompt(prompt, predictLength)
    fun nextToken(): String? = generateNextToken()
    fun restoreConversation(roles: Array<String>, texts: Array<String>): Int =
        restoreHistory(roles, texts, IntArray(roles.size), emptyArray())
    fun reset() = fullReset()
    fun cancel() = nativeCancelGeneration()
    fun unloadModel() = unload()
    fun shutdownRuntime() = shutdown()
    fun moeStats(): String = nativeMoeStats()

    fun onPrefillProgressFromNative(
        current: Int,
        total: Int,
        stage: Int,
        elapsedMillis: Long
    ): Unit = Unit

    companion object {
        init {
            System.loadLibrary("mobiinfer")
        }
    }
}

internal data class HtpInitDecision(
    val allowHtp: Boolean,
    val probePath: String,
    val crashedFallback: Boolean
)

internal class HtpProbeLog(dir: java.io.File) {
    private val pending = java.io.File(dir, "htp-probe.pending")

    fun resolveInitDecision(mediaTek: Boolean): HtpInitDecision = when {
        mediaTek -> HtpInitDecision(allowHtp = false, probePath = "", crashedFallback = false)
        pending.isFile -> HtpInitDecision(allowHtp = false, probePath = "", crashedFallback = true)
        else -> HtpInitDecision(
            allowHtp = true,
            probePath = pending.absolutePath,
            crashedFallback = false
        )
    }
}
