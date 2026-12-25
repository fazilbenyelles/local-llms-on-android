package com.example.local_llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolBudgetTest {
    @Test
    fun extendedModeStopsAfterItsCallBudget() {
        val budget = AgentToolBudget(extended = true)
        assertTrue(budget.canOfferTools(7))
        assertFalse(budget.canOfferTools(8))
        repeat(24) { assertTrue(budget.tryAcquire()) }
        assertFalse(budget.hasCallsRemaining)
        assertFalse(budget.tryAcquire())
        assertFalse(budget.canOfferTools(0))
    }

    @Test
    fun normalModeAlsoStopsAfterItsCallBudget() {
        val budget = AgentToolBudget(extended = false)
        assertTrue(budget.canOfferTools(2))
        assertFalse(budget.canOfferTools(3))
        repeat(12) { assertTrue(budget.tryAcquire()) }
        assertFalse(budget.tryAcquire())
    }

    @Test
    fun successfulToolReturnsItsResult() = runBlocking {
        assertEquals("done", executeAgentToolSafely({ throw AssertionError(it) }) { "done" })
    }

    @Test
    fun toolIssuesRemainVisibleEvenIfTheModelOmitsThem() {
        val issues = AgentToolRunIssues()
        assertEquals("answer", issues.appendTo("answer"))
        issues.failed("read_project_file")
        issues.failed("read_project_file")
        issues.shortened("delegate_to_agents")
        issues.skipped()
        val result = issues.appendTo("answer")
        assertTrue(result.contains("read_project_file"))
        assertTrue(result.contains("not confirmed"))
        assertTrue(result.contains("delegate_to_agents"))
        assertTrue(result.contains("shortened"))
        assertTrue(result.contains("not executed"))
        assertEquals(1, Regex("read_project_file").findAll(result).count())
    }

    @Test
    fun failedToolReportsFailureWithoutClaimingSuccess() = runBlocking {
        var failure: Exception? = null
        val result = executeAgentToolSafely({ failure = it }) {
            throw IllegalStateException("File unavailable")
        }
        assertEquals("File unavailable", failure?.message)
        assertTrue(result.contains("File unavailable"))
        assertTrue(result.contains("not confirmed"))
    }

    @Test
    fun cancellationIsNotConvertedIntoAToolFailure() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                executeAgentToolSafely({ throw AssertionError("Cancellation was swallowed") }) {
                    throw CancellationException("stopped")
                }
            }
        }
    }
}
