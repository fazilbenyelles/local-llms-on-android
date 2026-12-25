package com.example.local_llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTeamRequestsTest {
    private fun member(id: String) = AgentTeamRequest(
        id, "Agent $id",
        AgentRemoteRequest(id, "Provider $id", "https://$id.example/v1/chat/completions",
            "model-$id", "task-$id", "skill-$id")
    )

    @Test
    fun approvalShowsAllPayloadsAndDenialSendsNothing() = runBlocking {
        var sent = false
        val result = runApprovedAgentTeam(listOf(member("one"), member("two")), approve = { text ->
            assertTrue(text.contains("Agent one"))
            assertTrue(text.contains("https://two.example/v1/chat/completions"))
            assertTrue(text.contains("model-two"))
            assertTrue(text.contains("task-one"))
            assertTrue(text.contains("task-two"))
            assertTrue(text.contains("skill-one"))
            assertTrue(text.contains("skill-two"))
            false
        }, execute = {
            sent = true
            "unexpected"
        })
        assertNull(result)
        assertFalse(sent)
    }

    @Test
    fun approvedRequestsRunTogetherAndKeepPartialFailures() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var count = 0
        val work = async {
            runApprovedAgentTeam(listOf(member("one"), member("two")), { true }) { request ->
                count++
                if (count == 2) started.complete(Unit)
                release.await()
                if (request.credentialId == "two") error("failed")
                "success"
            }
        }
        withTimeout(1_000) { started.await() }
        release.complete(Unit)
        val result = requireNotNull(work.await())
        assertEquals("success", result[0].getOrThrow())
        assertTrue(result[1].isFailure)
    }

    @Test
    fun rejectsInvalidTeamsBeforeApproval() {
        listOf(
            listOf(member("one")),
            listOf(member("one"), member("one")),
            (1..5).map { member(it.toString()) }
        ).forEach { members ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    runApprovedAgentTeam(members, { throw AssertionError("Unexpected approval") }) {
                        throw AssertionError("Unexpected request")
                    }
                }
            }
        }
    }

    @Test
    fun cancellationIsPropagated() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                runApprovedAgentTeam(listOf(member("one"), member("two")), { true }) {
                    throw CancellationException("stopped")
                }
            }
        }
    }
}
