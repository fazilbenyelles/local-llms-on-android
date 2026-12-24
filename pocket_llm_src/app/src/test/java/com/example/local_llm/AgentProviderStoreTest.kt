package com.example.local_llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProviderStoreTest {
    @Test
    fun acceptsHttpsChatCompletionEndpoint() {
        assertTrue(
            AgentProviderStore.validEndpoint(
                "https://api.mistral.ai/v1/chat/completions"
            )
        )
        assertTrue(
            AgentProviderStore.validEndpoint(
                "https://custom.example/v1/chat/completions"
            )
        )
    }

    @Test
    fun rejectsInsecureOrNonChatCompletionEndpoints() {
        assertFalse(
            AgentProviderStore.validEndpoint(
                "http://api.example/v1/chat/completions"
            )
        )
        assertFalse(
            AgentProviderStore.validEndpoint(
                "https://user:password@api.example/v1/chat/completions"
            )
        )
        assertFalse(
            AgentProviderStore.validEndpoint("https://api.example/v1/models")
        )
        assertFalse(AgentProviderStore.validEndpoint("not a url"))
    }
}
