package dz.llmrouter.router

import dz.llmrouter.data.ApiKeyEntry
import dz.llmrouter.data.AiModel
import dz.llmrouter.data.DefaultModels
import dz.llmrouter.data.DefaultProviders
import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.data.RequestLog
import dz.llmrouter.agent.LocalRoutingMode
import dz.llmrouter.net.ChatAttachment
import dz.llmrouter.net.LocalServerClient
import dz.llmrouter.net.OpenAiClient
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FailoverResult(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val modelName: String,
    val answer: String,
    val latencyMs: Long = 0,
    val error: String? = null,
    val attempts: List<String> = emptyList(),
    val tokensEstimated: Int = 0,
    val keyLabel: String? = null
)

data class SyncReport(val successCount: Int, val totalModels: Int, val errors: List<String>)

class FailoverEngine(
    private val repo: ProviderRepository,
    private val client: OpenAiClient = OpenAiClient()
) {
    private val localClient = OpenAiClient(followRedirects = false)
    private data class VisionSpec(val providerId: String, val apiModelId: String, val label: String)

    private val visionSpecs = listOf(
        VisionSpec("agnes", "agnes-3.0-flash", "Agnes 3.0 Flash (Vision)"),
        VisionSpec("agnes", "agnes-2.5-flash", "Agnes 2.5 Flash (Vision)"),
        VisionSpec("google_ai", "gemini-2.0-flash", "Gemini 2.0 Flash (Vision)"),
        VisionSpec("google_ai", "gemini-2.5-flash", "Gemini 2.5 Flash (Vision)"),
        VisionSpec("openrouter", "google/gemini-2.0-flash-exp:free", "Gemini 2.0 Flash Free (OpenRouter)"),
        VisionSpec("groq", "llama-3.2-11b-vision-preview", "Llama 3.2 Vision (Groq)")
    )

    private fun preferredStaticApiIds(providerId: String): List<String> = when (providerId) {
        "agnes" -> listOf("agnes-3.0-flash", "agnes-2.5-flash", "agnes-3.0-pro", "agnes-2.5-pro", "agnes-2.0-flash")
        "google_ai" -> listOf("gemini-2.0-flash", "gemini-2.5-flash", "gemini-2.5-pro")
        "groq" -> listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "qwen/qwen3-32b")
        "openrouter" -> listOf("openrouter/free", "meta-llama/llama-3.3-70b-instruct:free", "deepseek/deepseek-r1:free")
        "cerebras" -> listOf("llama3.1-8b", "qwen-3-32b")
        "mistral" -> listOf("mistral-small-latest", "mistral-large-latest")
        "deepseek" -> listOf("deepseek-chat", "deepseek-reasoner")
        "together" -> listOf("meta-llama/Llama-3.3-70B-Instruct-Turbo")
        "pollinations" -> listOf("openai", "openai-fast", "mistral", "deepseek")
        else -> emptyList()
    }

    private fun testFallbackModel(providerId: String): String = when (providerId) {
        "agnes" -> "agnes-2.5-flash"
        "google_ai" -> "gemini-2.0-flash"
        "groq" -> "llama-3.1-8b-instant"
        "openrouter" -> "openrouter/free"
        "cerebras" -> "llama3.1-8b"
        "mistral" -> "mistral-small-latest"
        "deepseek" -> "deepseek-chat"
        "pollinations" -> "openai"
        else -> "gpt-4o-mini"
    }

    fun ask(
        messages: List<Pair<String, String>>,
        requestedModelId: String? = null,
        maxTokens: Int = 1024,
        requiredCapability: String? = null,
        attachments: List<ChatAttachment> = emptyList(),
        pinnedKeyId: String? = null
    ): FailoverResult {
        val selectedId = requestedModelId ?: repo.getSelectedModelId()
        val explicit = selectedId != "auto"
        val candidates = buildCandidateList(selectedId, requiredCapability)

        if (candidates.isEmpty()) {
            return FailoverResult(
                "none", "Aucun", "none", "Aucun", "", 0,
                "Aucun modèle disponible. Ajoute une clé dans « Mes clés »."
            )
        }

        val attempts = mutableListOf<String>()
        var lastError = "Échec"
        val maxTotalAttempts = if (explicit) 8 else 20
        var totalAttempts = 0

        for (model in candidates) {
            if (totalAttempts >= maxTotalAttempts && model.providerId != "pocket_local") continue
            val provider = DefaultProviders.find(model.providerId) ?: continue
            if (provider.id == "pocket_local") {
                val config = repo.projectConfig
                if (!config.isLocalConfigured()) continue
                if (config.localRoutingMode == LocalRoutingMode.OFFLINE_ONLY && config.localHost != "127.0.0.1" && config.localHost != "localhost") {
                    lastError = "Le mode hors-ligne exige le serveur sur cet appareil."
                    attempts.add(lastError)
                    continue
                }
                val modelResult = LocalServerClient(config).listModels()
                val localModel = modelResult.getOrNull()?.firstOrNull()
                if (localModel == null) {
                    lastError = "Pocket LLM : ${modelResult.exceptionOrNull()?.message ?: "aucun modèle disponible"}"
                    attempts.add(lastError)
                    continue
                }
                val start = System.currentTimeMillis()
                val response = localClient.chatCompletion(config.localBaseUrl(), config.localPassword, localModel, messages, maxTokens, attachments = attachments)
                val latency = System.currentTimeMillis() - start
                response.onSuccess { answer ->
                    val tokens = (messages.sumOf { it.first.length + it.second.length } + answer.length) / 4
                    repo.recordProviderSuccess(provider.id, localModel, latency, tokens)
                    repo.addLog(RequestLog(System.currentTimeMillis(), provider.id, provider.name, model.id, model.displayName, true, latency, "OK (~$tokens tok)"))
                    return FailoverResult(provider.id, provider.name, model.id, model.displayName, answer, latency, attempts = attempts.toList(), tokensEstimated = tokens)
                }
                response.onFailure { error ->
                    lastError = "Pocket LLM : ${error.message ?: "erreur"}"
                    attempts.add(lastError)
                    repo.addLog(RequestLog(System.currentTimeMillis(), provider.id, provider.name, model.id, model.displayName, false, latency, lastError))
                }
                continue
            }
            val baseUrl = repo.getProviderCustomUrl(provider.id)?.takeIf { it.isNotBlank() } ?: provider.baseUrl
            if (baseUrl.isBlank()) { lastError = "${provider.name}: URL manquante"; continue }

            val normalKeys = repo.getActiveKeysForProvider(provider.id)
            val orderedKeys: List<ApiKeyEntry> = if (!pinnedKeyId.isNullOrBlank()) {
                val pinned = normalKeys.firstOrNull { it.id == pinnedKeyId }
                if (pinned != null) listOf(pinned) + normalKeys.filter { it.id != pinnedKeyId }
                else normalKeys
            } else normalKeys

            val toTry: List<ApiKeyEntry?> = when {
                !provider.requiresKey -> listOf(null)
                orderedKeys.isEmpty() -> {
                    val soonest = repo.getSoonestCooldownSec(provider.id)
                    val msg = if (soonest > 0) "${provider.name}: toutes les clés en cooldown (${soonest}s)"
                    else "${provider.name}: aucune clé active"
                    attempts.add(msg); lastError = msg; continue
                }
                else -> orderedKeys.take(4)
            }

            for (entry in toTry) {
                if (totalAttempts >= maxTotalAttempts) break
                totalAttempts++
                val keyVal = when {
                    provider.id == "pollinations" -> null
                    provider.id == "aihorde" && entry?.key.isNullOrBlank() -> "0000000000"
                    else -> entry?.key
                }
                val start = System.currentTimeMillis()
                val res = client.chatCompletion(
                    baseUrl = baseUrl,
                    apiKey = keyVal,
                    model = model.apiModelId,
                    messages = messages,
                    maxTokens = maxTokens,
                    attachments = attachments
                )
                val latency = System.currentTimeMillis() - start

                res.onSuccess { answer ->
                    val tokens = (messages.sumOf { it.first.length + it.second.length } / 4) + (answer.length / 4)
                    if (entry != null) repo.recordKeySuccess(entry.id, tokens, latency)
                    repo.recordProviderSuccess(provider.id, model.apiModelId, latency, tokens)
                    repo.addLog(RequestLog(
                        timestamp = System.currentTimeMillis(), providerId = provider.id,
                        providerName = provider.name, modelId = model.id, modelName = model.displayName,
                        success = true, latencyMs = latency, message = "OK (~$tokens tok)"
                    ))
                    return FailoverResult(
                        providerId = provider.id, providerName = provider.name,
                        modelId = model.id, modelName = model.displayName,
                        answer = answer, latencyMs = latency, error = null,
                        attempts = attempts.toList(), tokensEstimated = tokens,
                        keyLabel = entry?.label
                    )
                }

                res.onFailure { err ->
                    val msg = err.message ?: "Erreur"
                    val code = parseHttpCode(msg)
                    if (entry != null) repo.recordKeyFailure(entry.id, code, msg)
                    repo.recordProviderFailure(provider.id, model.apiModelId, code, msg)
                    val line = "${provider.name}${entry?.let { " [${it.label}]" } ?: ""} · ${model.displayName} : ${msg.take(90)}"
                    attempts.add(line); lastError = line
                    repo.addLog(RequestLog(
                        timestamp = System.currentTimeMillis(), providerId = provider.id,
                        providerName = provider.name, modelId = model.id, modelName = model.displayName,
                        success = false, latencyMs = latency, message = msg
                    ))
                }
            }
        }
        return FailoverResult("none", "Échec", selectedId, selectedId, "", 0, lastError, attempts)
    }

    fun testKeyById(keyId: String): Result<String> {
        val entry = repo.getKeyById(keyId) ?: return Result.failure(IOException("Clé introuvable"))
        val p = DefaultProviders.find(entry.providerId) ?: return Result.failure(IOException("Fournisseur inconnu"))
        val baseUrl = repo.getProviderCustomUrl(p.id)?.takeIf { it.isNotBlank() } ?: p.baseUrl
        val res = client.testConnection(baseUrl, if (p.id == "pollinations") null else entry.key, testFallbackModel(p.id))
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        res.onSuccess { repo.setKeyTestResult(keyId, true, time); repo.recordKeySuccess(keyId, 0, 0) }
        res.onFailure { repo.setKeyTestResult(keyId, false, time) }
        return res
    }

    fun testProvider(providerId: String): Result<String> {
        val p = DefaultProviders.find(providerId) ?: return Result.failure(IOException("Fournisseur inconnu"))
        val entry = repo.listKeys(providerId).firstOrNull()
        val baseUrl = repo.getProviderCustomUrl(p.id)?.takeIf { it.isNotBlank() } ?: p.baseUrl
        val key = entry?.key ?: repo.getKey(providerId)
        val res = client.testConnection(baseUrl, if (p.id == "pollinations") null else key, testFallbackModel(p.id))
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        if (entry != null) {
            res.onSuccess { repo.setKeyTestResult(entry.id, true, time); repo.recordKeySuccess(entry.id, 0, 0) }
            res.onFailure { repo.setKeyTestResult(entry.id, false, time) }
        }
        return res
    }

    fun syncAllModels(): SyncReport {
        if (repo.projectConfig.localRoutingMode == LocalRoutingMode.OFFLINE_ONLY) {
            return SyncReport(0, 0, listOf("Synchronisation cloud désactivée en mode hors-ligne."))
        }
        var successCount = 0; var totalModels = 0
        val errors = mutableListOf<String>()
        val providers = DefaultProviders.list.filter {
            it.id != "custom" && it.baseUrl.isNotBlank() && it.id != "parallel" && it.id != "keenable"
        }
        for (p in providers) {
            val key = repo.listKeys(p.id).firstOrNull { it.enabled }?.key ?: repo.getKey(p.id)
            if (p.requiresKey && key.isNullOrBlank()) continue
            if (!repo.isProviderEnabled(p.id)) continue
            val baseUrl = repo.getProviderCustomUrl(p.id)?.takeIf { it.isNotBlank() } ?: p.baseUrl
            val res = client.fetchModels(baseUrl, if (p.id == "pollinations" || p.id == "aihorde") null else key)
            res.onSuccess { models -> if (models.isNotEmpty()) { repo.saveSyncedModels(p.id, models); successCount++; totalModels += models.size } }
            res.onFailure { err -> errors.add("${p.name}: ${err.message ?: "erreur"}") }
        }
        val time = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        repo.setLastSyncTime(time)
        return SyncReport(successCount, totalModels, errors)
    }

    fun getCatalogModels(): List<AiModel> = (DefaultModels.list + repo.getAllSyncedModels()).distinctBy { it.id }

    private fun parseHttpCode(msg: String): Int {
        val m = Regex("HTTP\\s*(\\d{3})").find(msg)
        if (m != null) return m.groupValues[1].toIntOrNull() ?: -1
        val lower = msg.lowercase()
        return when {
            lower.contains("timeout") || lower.contains("timed out") ||
                lower.contains("failed to connect") || lower.contains("unreachable") -> 0
            lower.contains("réponse vide") -> 204
            else -> -1
        }
    }

    private fun resolveModel(id: String): AiModel? {
        DefaultModels.find(id)?.let { return it }
        DefaultModels.parseDynamicId(id)?.let { (pid, apiId) ->
            if (DefaultProviders.find(pid) != null) return DefaultModels.dynamicModel(pid, apiId)
        }
        return null
    }

    private fun sortModelsForProvider(pid: String, models: List<AiModel>): List<AiModel> {
        val pref = preferredStaticApiIds(pid)
        return models.sortedWith(compareBy<AiModel> { m ->
            val idx = pref.indexOf(m.apiModelId)
            if (idx >= 0) idx else 100
        }.thenBy { it.tier })
    }

    private fun buildCandidateList(selectedId: String, requiredCapability: String?): List<AiModel> {
        val config = repo.projectConfig
        val local = if (config.isLocalConfigured()) listOfNotNull(DefaultModels.find("pocket_default")) else emptyList()
        if (config.localRoutingMode == LocalRoutingMode.OFFLINE_ONLY) return local
        val cloud = buildCloudCandidateList(selectedId, requiredCapability).filter { it.providerId != "pocket_local" }
        if (selectedId == "pocket_default") return local
        return if (config.localRoutingMode == LocalRoutingMode.LOCAL_FIRST) local + cloud else cloud + local
    }

    private fun buildCloudCandidateList(selectedId: String, requiredCapability: String?): List<AiModel> {
        val result = mutableListOf<AiModel>()

        if (requiredCapability == "vision") {
            for (v in visionSpecs) {
                val p = DefaultProviders.find(v.providerId) ?: continue
                if (p.requiresKey && repo.getActiveKeysForProvider(p.id).isEmpty()) continue
                val ai = AiModel(
                    id = "vision|${v.providerId}|${v.apiModelId}",
                    displayName = v.label,
                    providerId = v.providerId,
                    providerLabel = v.providerId,
                    tier = "Vision",
                    capabilities = listOf("vision"),
                    apiModelId = v.apiModelId
                )
                result.add(ai)
            }
            if (result.isNotEmpty()) return result.distinctBy { it.id }
        }

        if (selectedId != "auto") {
            val resolved = resolveModel(selectedId)
            if (resolved != null) {
                result.add(resolved)
                return result
            }
        }

        val providersSorted = DefaultProviders.list.sortedBy { it.priority }

        for (p in providersSorted) {
            if (p.id == "pocket_local") continue
            if (!p.requiresKey || p.id == "custom") continue
            if (repo.getActiveKeysForProvider(p.id).isEmpty()) continue
            val synced = repo.getSyncedModels(p.id).map { DefaultModels.dynamicModel(p.id, it) }
            val static = DefaultModels.list.filter { it.providerId == p.id }
            val ordered = sortModelsForProvider(p.id, (static + synced).distinctBy { it.apiModelId })
            result.addAll(ordered.take(3))
        }

        val poll = DefaultProviders.find("pollinations")
        if (poll != null && poll.baseUrl.isNotBlank()) {
            val static = DefaultModels.list.filter { it.providerId == "pollinations" }
            result.addAll(sortModelsForProvider("pollinations", static).take(2))
        }

        for (pid in listOf("kilo", "ovh", "aihorde")) {
            val synced = repo.getSyncedModels(pid).map { DefaultModels.dynamicModel(pid, it) }
            if (synced.isNotEmpty()) result.addAll(sortModelsForProvider(pid, synced).take(2))
        }

        return result.distinctBy { it.id }
    }
}
