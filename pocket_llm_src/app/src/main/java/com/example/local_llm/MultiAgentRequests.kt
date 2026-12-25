package com.example.local_llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal suspend fun runAgentRequests(
    requests: List<AgentRemoteRequest>,
    execute: suspend (AgentRemoteRequest) -> String
): List<Result<String>> = coroutineScope {
    requests.map { request ->
        async {
            try {
                Result.success(execute(request))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }.awaitAll()
}
