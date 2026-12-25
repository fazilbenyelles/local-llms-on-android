package com.example.local_llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentProjectsTest {
    @Test
    fun acceptsRelativePathsAndTheProjectRoot() {
        assertEquals(emptyList<String>(), projectPathSegments(""))
        assertEquals(listOf("src", "Main.kt"), projectPathSegments("src/Main.kt"))
        assertEquals(listOf(".github", "workflow.yml"), projectPathSegments(".github/workflow.yml"))
    }

    @Test
    fun rejectsPathsThatEscapeOrCannotBeResolvedSafely() {
        listOf("../secret", "/absolute", "a/../b", "a//b", "a/", "a\\b", "a\nb")
            .forEach { path ->
                assertThrows(IllegalArgumentException::class.java) { projectPathSegments(path) }
            }
        assertThrows(IllegalArgumentException::class.java) { projectPathSegments("a/".repeat(32) + "b") }
        assertThrows(IllegalArgumentException::class.java) { projectPathSegments("a".repeat(256)) }
    }
}
