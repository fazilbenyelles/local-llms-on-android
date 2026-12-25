package com.example.local_llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentProfileStoreTest {
    private val credential = AgentCredential("key-1", "Provider", "https://example.com/v1/chat/completions")
    private val skill = AgentSkill("one", "Analysis", "Cite sources.", enabled = false)
    private val other = AgentSkill("two", "Other", "Do not include.")
    private val profile = AgentProfile("agent-1", "Analyst", "key-1", "model", listOf("one"))

    @Test
    fun requestIncludesOnlyTheAssignedSkillAndCredential() {
        val request = AgentProfileStore.buildRequest(profile, credential, listOf(skill, other), "Question")
        assertEquals("key-1", request.credentialId)
        assertEquals("model", request.model)
        assertEquals("Skill: Analysis\nCite sources.", request.skillInstructions)
    }

    @Test
    fun requestRejectsMissingSkillsAndWrongCredential() {
        assertThrows(IllegalStateException::class.java) {
            AgentProfileStore.buildRequest(profile, credential, listOf(other), "Question")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentProfileStore.buildRequest(profile, credential.copy(id = "different"), listOf(skill), "Question")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentProfileStore.buildRequest(profile, credential.copy(enabled = false), listOf(skill), "Question")
        }
    }
}
