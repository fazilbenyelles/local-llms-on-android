package com.example.local_llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiAgentRequestsTest {
    private fun request(id: String) = AgentRemoteRequest(
        id, id, "https://example.com/v1/chat/completions", "model", "task", ""
    )

    @Test
    fun requestsRunTogetherAndKeepTheirOrder() = runBlocking {
        val bothStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var started = 0
        val results = async {
            runAgentRequests(listOf(request("one"), request("two"))) {
                started++
                if (started == 2) bothStarted.complete(Unit)
                release.await()
                it.credentialId
            }
        }
        withTimeout(1_000) { bothStarted.await() }
        release.complete(Unit)
        assertEquals(listOf("one", "two"), results.await().map { it.getOrThrow() })
    }

    @Test
    fun oneFailureDoesNotDiscardOtherResults() = runBlocking {
        val results = runAgentRequests(listOf(request("one"), request("two"))) {
            if (it.credentialId == "one") error("failed")
            "success"
        }
        assertTrue(results[0].isFailure)
        assertEquals("success", results[1].getOrThrow())
    }

    @Test
    fun cancellationIsNotReportedAsAnAgentFailure() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                runAgentRequests(listOf(request("one"))) { throw CancellationException("stopped") }
            }
        }
    }
}
