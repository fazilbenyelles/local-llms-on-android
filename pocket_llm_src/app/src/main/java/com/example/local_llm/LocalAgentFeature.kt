package com.example.local_llm

import android.os.Build
import org.json.JSONObject

internal class LocalAgentFeature {
    val tools = listOf(
        ExternalToolDefinition(
            name = "list_available_models",
            description = "List the chat models offered by this Pocket LLM build.",
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        ExternalToolDefinition(
            name = "get_device_info",
            description = "Get the Android device model and Android version.",
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        )
    )

    fun execute(call: ExternalToolCall): String {
        val arguments = JSONObject(call.argumentsJson)
        require(arguments.length() == 0) { "The ${call.name} tool does not accept arguments." }
        return when (call.name) {
            "list_available_models" -> ModelDescriptor.all
                .filterNot { it is ImageGenSpec }
                .joinToString("\n") { "- ${it.displayName}" }
                .ifBlank { "No chat models are available." }
            "get_device_info" -> "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
            else -> error("Unsupported local agent tool: ${call.name}")
        }
    }

    fun systemInstruction(webSearchEnabled: Boolean): String = buildString {
        append(
            "You are Pocket LLM's on-device assistant, running on the selected local model. " +
                "You may call read-only device-information tools. Never claim to have run shell commands, " +
                "changed files, installed software, compiled code, or modified user data; those capabilities " +
                "are not available to you."
        )
        if (!webSearchEnabled) append(" Do not claim to have accessed the internet.")
    }
}
