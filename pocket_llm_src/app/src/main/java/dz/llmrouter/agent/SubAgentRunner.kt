package dz.llmrouter.agent

import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.router.FailoverEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray

class SubAgentRunner(
    private val repo: ProviderRepository,
    private val router: FailoverEngine,
    private val tools: ToolExecutor,
    private val history: AgentHistory,
    private val toolLib: ToolLibrary,
    private val projectConfig: ProjectConfig,
    private val parentDepth: Int
) {
    private val maxConcurrent = 4

    suspend fun run(tasksJson: JSONArray): String = coroutineScope {
        if (parentDepth >= 2) {
            return@coroutineScope "ERREUR: profondeur max de sous-agents atteinte."
        }

        val allKeys = repo.listKeys().filter {
            it.enabled && it.cooldownUntil <= System.currentTimeMillis()
        }

        val subGoals = mutableListOf<String>()
        for (i in 0 until minOf(tasksJson.length(), maxConcurrent)) {
            val t = tasksJson.optJSONObject(i) ?: continue
            val goal = t.optString("goal").takeIf { it.isNotBlank() } ?: continue
            subGoals.add(goal)
        }
        if (subGoals.isEmpty()) return@coroutineScope "ERREUR: aucune sous-tâche valide."

        val results = subGoals.mapIndexed { i, goal ->
            val key = if (allKeys.isNotEmpty()) allKeys[i % allKeys.size] else null
            async(Dispatchers.IO) {
                val subEngine = AgentEngine(
                    repo = repo,
                    router = router,
                    tools = tools,
                    history = history,
                    toolLib = toolLib,
                    projectConfig = projectConfig,
                    confirmTool = { _, _ -> true },
                    pinnedKeyId = key?.id,
                    maxSteps = 10,
                    depth = parentDepth + 1
                )
                try {
                    val ans = subEngine.runTask(
                        goalInput = goal,
                        modelId = repo.getSelectedModelId(),
                        existingSessionId = null,
                        planOnly = false,
                        attachments = emptyList(),
                        onSession = { },
                        onStep = { }
                    )
                    SubResult(i, goal, "done", ans.take(1200), key?.label ?: "auto")
                } catch (e: Exception) {
                    SubResult(i, goal, "error", "Erreur: ${e.message?.take(200)}", key?.label ?: "auto")
                }
            }
        }.awaitAll()

        buildString {
            appendLine("Résultats des ${results.size} sous-agents (parallèle) :")
            results.forEach { r ->
                appendLine()
                appendLine("### Sous-agent ${r.index} [${r.status}] · clé ${r.keyLabel}")
                appendLine("Tâche: ${r.goal.take(100)}")
                appendLine(r.answer.take(800))
            }
            appendLine()
            appendLine("Synthétise ces résultats pour l'objectif global.")
        }
    }

    private data class SubResult(
        val index: Int,
        val goal: String,
        val status: String,
        val answer: String,
        val keyLabel: String
    )
}
