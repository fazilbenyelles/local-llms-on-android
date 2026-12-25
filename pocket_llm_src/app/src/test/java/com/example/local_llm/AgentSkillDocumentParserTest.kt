package com.example.local_llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentSkillDocumentParserTest {
    @Test
    fun acceptsSkillNamesContainingDigits() {
        val document = AgentSkillStore.AgentSkillDocumentParser.parse(
            "---\nname: model-2026\ndescription: Help with models.\n---\nInstructions."
        )
        assertEquals("model-2026", requireNotNull(document).name)
    }

    @Test
    fun parsesMetadataAndKeepsOnlyInstructions() {
        val document = AgentSkillStore.AgentSkillDocumentParser.parse(
            """
            ---
            name: pdf-processing
            description: "Extract and summarize PDF content."
            license: Apache-2.0
            ---

            # PDF processing

            Extract the relevant pages.
            """.trimIndent()
        )

        requireNotNull(document)
        assertEquals("pdf-processing", document.name)
        assertEquals("Extract and summarize PDF content.", document.description)
        assertEquals("Apache-2.0", document.license)
        assertEquals("# PDF processing\n\nExtract the relevant pages.", document.instructions)
    }

    @Test
    fun foldsMultilineDescriptionsAndAllowsPlainMarkdownImports() {
        val document = AgentSkillStore.AgentSkillDocumentParser.parse(
            """
            ---
            name: data-analysis
            description: >
              Analyze structured data.
              Explain findings clearly.
            ---
            Use evidence from the input.
            """.trimIndent()
        )

        requireNotNull(document)
        assertEquals("Analyze structured data. Explain findings clearly.", document.description)
        assertEquals("Use evidence from the input.", document.instructions)
        assertNull(AgentSkillStore.AgentSkillDocumentParser.parse("# Personal skill\nUse this text."))
    }

    @Test
    fun rejectsInvalidAgentSkillMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentSkillStore.AgentSkillDocumentParser.parse(
                """
                ---
                name: Invalid-Name
                description: A description.
                ---
                Instructions.
                """.trimIndent()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentSkillStore.AgentSkillDocumentParser.parse(
                """
                ---
                name: valid-name
                ---
                Instructions.
                """.trimIndent()
            )
        }
    }
}
