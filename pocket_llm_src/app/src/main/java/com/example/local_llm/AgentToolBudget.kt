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
