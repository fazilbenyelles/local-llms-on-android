package com.example.local_llm

import org.junit.Assert.assertThrows
import org.junit.Test

class AgentWorkspaceTest {
    @Test
    fun acceptsOrdinaryFileNames() {
        AgentWorkspace.validateName("notes.txt")
        AgentWorkspace.validateName("Projet 2026.md")
    }

    @Test
    fun rejectsPathsAndUnsafeNames() {
        listOf("", "../secret", ".hidden", "a/b", "a\\b", " trailing ", "a\nb", "a".repeat(129))
            .forEach { name ->
                assertThrows(IllegalArgumentException::class.java) {
                    AgentWorkspace.validateName(name)
                }
            }
    }
}
