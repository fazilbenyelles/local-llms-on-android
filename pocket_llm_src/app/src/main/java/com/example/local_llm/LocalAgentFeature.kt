package com.example.local_llm

import android.content.Context
import android.os.Build
import org.json.JSONObject

internal class LocalAgentFeature(
    context: Context,
    private val sessionId: String?,
    private val attachmentId: String?,
    private val localModelName: String
) {
    private val attachments = AttachmentRepository(context.applicationContext)
    private val providerStore = AgentProviderStore(context.applicationContext)

    val tools: List<ExternalToolDefinition> = buildList {
        add(ExternalToolDefinition(
            name = "list_available_models",
            description = "List the chat models offered by this Pocket LLM build.",
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ))
        add(ExternalToolDefinition(
            name = "get_device_info",
            description = "Get the Android device model and Android version.",
            parametersJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ))
        if (sessionId != null && attachmentId != null) {
            add(ExternalToolDefinition(
                name = "search_attached_document",
                description = "Search relevant excerpts in the active text or PDF attachment. Return source page labels with passages.",
                parametersJson = """{"type":"object","properties":{"query":{"type":"string","minLength":1}},"required":["query"],"additionalProperties":false}"""
            ))
        }
        if (providerStore.isConfigured()) {
            add(ExternalToolDefinition(
                name = "delegate_subtask",
                description = "Ask the configured remote model to complete one independent subtask. Requires the user's explicit approval; only the task text is sent.",
                parametersJson = """{"type":"object","properties":{"task":{"type":"string","minLength":1,"maxLength":4000}},"required":["task"],"additionalProperties":false}"""
            ))
        }
        add(ExternalToolDefinition(
            name = "delegate_local_subtask",
            description = "Ask the selected on-device model to independently analyze a short subtask. Requires the user's explicit approval; the child receives only the task text and cannot call tools.",
            parametersJson = """{"type":"object","properties":{"task":{"type":"string","minLength":1,"maxLength":4000}},"required":["task"],"additionalProperties":false}"""
        ))
    }

    suspend fun execute(
        call: ExternalToolCall,
        runLocalSubtask: suspend (String) -> String
    ): String {
        val arguments = JSONObject(call.argumentsJson)
        if (call.name !in setOf("search_attached_document", "delegate_subtask", "delegate_local_subtask")) {
            require(arguments.length() == 0) { "The ${call.name} tool does not accept arguments." }
        }
        return when (call.name) {
            "list_available_models" -> ModelDescriptor.all
                .filterNot { it is ImageGenSpec }
                .joinToString("\n") { "- ${it.displayName}" }
                .ifBlank { "No chat models are available." }
            "get_device_info" -> "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
            "search_attached_document" -> searchAttachedDocument(arguments)
            "delegate_subtask" -> delegateSubtask(arguments)
            "delegate_local_subtask" -> delegateLocalSubtask(arguments, runLocalSubtask)
            else -> error("Unsupported local agent tool: ${call.name}")
        }
    }

    private suspend fun delegateSubtask(arguments: JSONObject): String {
        val task = arguments.getString("task").trim()
        require(task.isNotBlank() && task.length <= AgentProviderStore.MAX_TASK_CHARS) {
            "Subtasks must contain 1 to ${AgentProviderStore.MAX_TASK_CHARS} characters."
        }
        val provider = providerStore.loadConfig()
        require(providerStore.isConfigured()) { "Configure a compatible API provider first." }
        if (!AgentSubtaskApprovalGate.request(provider.name, task)) {
            return "The user declined to send this subtask to the remote provider. Continue without it."
        }
        return providerStore.runSubtask(task)
    }

    private suspend fun delegateLocalSubtask(
        arguments: JSONObject,
        runLocalSubtask: suspend (String) -> String
    ): String {
        val task = arguments.getString("task").trim()
        require(task.isNotBlank() && task.length <= AgentProviderStore.MAX_TASK_CHARS) {
            "Subtasks must contain 1 to ${AgentProviderStore.MAX_TASK_CHARS} characters."
        }
        check(AgentSubtaskApprovalGate.request("local model $localModelName", task)) {
            "The user declined this local subtask. Continue without it."
        }
        return runLocalSubtask(task)
    }

    private fun searchAttachedDocument(arguments: JSONObject): String {
        val query = arguments.optString("query").trim()
        require(query.isNotBlank() && query.length <= 500) { "Enter a document search query of at most 500 characters." }
        val session = requireNotNull(sessionId)
        val attachment = requireNotNull(attachmentId)
        val descriptor = attachments.loadDescriptor(session, attachment)
            ?: error("The active attachment is no longer available.")
        require(descriptor.status == AttachmentStatus.READY) { "The active attachment is not ready." }
        require(descriptor.kind != AttachmentKind.AUDIO) { "Document search is available for text and PDF attachments." }
        val chunks = attachments.loadChunks(descriptor)
        require(chunks.isNotEmpty()) { "The active attachment contains no searchable text." }
        return Bm25AttachmentRetriever(chunks)
            .retrieve(query, DOCUMENT_SEARCH_TOKEN_BUDGET)
            .joinToString("\n\n") { "[${it.source.label()}]\n${it.text}" }
            .ifBlank { "No matching passage was found in the active attachment." }
    }

    fun systemInstruction(webSearchEnabled: Boolean): String = buildString {
        append(
            "You are Pocket LLM's on-device assistant, running on the selected local model. " +
                "You may call read-only device-information tools. Never claim to have run shell commands, " +
                "changed files, installed software, compiled code, or modified user data; those capabilities " +
                "are not available to you."
        )
        if (sessionId != null && attachmentId != null) {
            append(" A text or PDF attachment is active; search it before answering questions about its contents.")
        }
        if (!webSearchEnabled) append(" Do not claim to have accessed the internet.")
        if (providerStore.isConfigured()) {
            append(
                " You may propose one independent remote subtask using delegate_subtask, but the user " +
                    "must approve each request. Never include unrelated chat history or secrets in the task."
            )
        }
        append(
            " You may propose bounded one-shot subtasks to the local model; the user must approve each one. " +
                "A child receives only its approved task and cannot call tools or create further agents."
        )
    }

    private companion object {
        const val DOCUMENT_SEARCH_TOKEN_BUDGET = 1_200
    }
}
