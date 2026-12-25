package com.example.local_llm

import kotlinx.coroutines.CancellationException

internal class AgentToolBudget(extended: Boolean) {
    val maxRounds = if (extended) 8 else 3
    private var remainingCalls = if (extended) 24 else 12
    val hasCallsRemaining: Boolean get() = remainingCalls > 0

    fun canOfferTools(round: Int): Boolean = round < maxRounds && hasCallsRemaining

    fun tryAcquire(): Boolean {
        if (!hasCallsRemaining) return false
        remainingCalls--
        return true
    }
}

internal class AgentToolRunIssues {
    private val failedTools = linkedSetOf<String>()
    private val shortenedTools = linkedSetOf<String>()
    private var skippedCalls = false

    fun failed(name: String) {
        failedTools += safeName(name)
    }

    fun shortened(name: String) {
        shortenedTools += safeName(name)
    }

    fun skipped() {
        skippedCalls = true
    }

    fun appendTo(answer: String): String {
        val notices = buildList {
            if (failedTools.isNotEmpty()) {
                add("Some tool calls failed or were not confirmed: ${failedTools.joinToString()}.")
            }
            if (shortenedTools.isNotEmpty()) {
                add("Some tool results were shortened: ${shortenedTools.joinToString()}.")
            }
            if (skippedCalls) add("Some tool calls were not executed because the tool limit was reached.")
        }
        return (listOf(answer) + notices).filter(String::isNotBlank).joinToString("\n\n")
    }

    private fun safeName(name: String): String =
        name.take(80).filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "unknown tool" }
}

internal suspend fun executeAgentToolSafely(
    onFailure: (Exception) -> Unit,
    execute: suspend () -> String
): String = try {
    execute()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    onFailure(error)
    "Tool failed: ${error.message?.take(500) ?: error.javaClass.simpleName}. The action was not confirmed."
}
