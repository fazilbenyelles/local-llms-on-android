package dz.llmrouter.router

import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class LocalApiServer(
    private val port: Int = 3001,
    private val engine: FailoverEngine,
    private val apiToken: String = ""
) : NanoHTTPD("127.0.0.1", port) {

    override fun serve(session: IHTTPSession): Response {
        if (session.method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, "text/plain", ""))
        }
        return when (session.uri) {
            "/", "/health" -> withCors(
                newFixedLengthResponse(
                    Response.Status.OK,
                    "application/json",
                    """{"status":"ok","app":"FazilBnLLMAPI","endpoint":"http://127.0.0.1:$port/v1"}"""
                )
            )
            "/v1/models" -> if (isAuthorized(session)) withCors(handleModels()) else unauthorized()
            "/v1/chat/completions" -> if (isAuthorized(session)) withCors(handleChat(session)) else unauthorized()
            else -> withCors(
                newFixedLengthResponse(
                    Response.Status.NOT_FOUND,
                    "application/json",
                    """{"error":"Not found"}"""
                )
            )
        }
    }

    private fun isAuthorized(session: IHTTPSession): Boolean {
        val token = session.headers["authorization"]
            ?.takeIf { it.startsWith("Bearer ") }
            ?.removePrefix("Bearer ")
            ?.trim()
            ?: return false
        return apiToken.isNotBlank() &&
            MessageDigest.isEqual(token.toByteArray(Charsets.UTF_8), apiToken.toByteArray(Charsets.UTF_8))
    }

    private fun unauthorized(): Response = withCors(
        newFixedLengthResponse(
            Response.Status.UNAUTHORIZED,
            "application/json",
            """{"error":{"message":"Bearer token required"}}"""
        )
    )

    private fun handleModels(): Response {
        val data = JSONArray()
        data.put(JSONObject().apply {
            put("id", "auto")
            put("object", "model")
            put("owned_by", "fazilbn-llmapi")
        })
        engine.getCatalogModels().forEach { m ->
            data.put(JSONObject().apply {
                put("id", m.id)
                put("object", "model")
                put("owned_by", m.providerLabel)
            })
        }
        val out = JSONObject().apply {
            put("object", "list")
            put("data", data)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", out.toString())
    }

    private fun handleChat(session: IHTTPSession): Response {
        val files = HashMap<String, String>()
        return try {
            session.parseBody(files)
            val body = files["postData"] ?: return newFixedLengthResponse(
                Response.Status.BAD_REQUEST,
                "application/json",
                """{"error":{"message":"empty body"}}"""
            )
            val json = JSONObject(body)
            val modelReq = json.optString("model", "auto").ifBlank { "auto" }
            val maxTokens = json.optInt("max_tokens", json.optInt("max_completion_tokens", 1024))
            val stream = json.optBoolean("stream", false)

            val arr = json.getJSONArray("messages")
            val messages = (0 until arr.length()).map {
                val m = arr.getJSONObject(it)
                m.getString("role") to m.getString("content")
            }

            val res = engine.ask(messages, modelReq, maxTokens)
            if (res.error != null) {
                val err = JSONObject().apply {
                    put("error", JSONObject().apply {
                        put("message", res.error)
                        put("type", "failover_error")
                    })
                }
                return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", err.toString())
            }

            if (stream) {
                val created = System.currentTimeMillis() / 1000
                val chunk1 = JSONObject().apply {
                    put("id", "chatcmpl-fazil")
                    put("object", "chat.completion.chunk")
                    put("created", created)
                    put("model", res.modelId)
                    put("choices", JSONArray().put(JSONObject().apply {
                        put("index", 0)
                        put("delta", JSONObject().apply {
                            put("role", "assistant")
                            put("content", res.answer)
                        })
                        put("finish_reason", JSONObject.NULL)
                    }))
                }
                val chunk2 = JSONObject().apply {
                    put("id", "chatcmpl-fazil")
                    put("object", "chat.completion.chunk")
                    put("created", created)
                    put("model", res.modelId)
                    put("choices", JSONArray().put(JSONObject().apply {
                        put("index", 0)
                        put("delta", JSONObject())
                        put("finish_reason", "stop")
                    }))
                }
                val sse = "data: $chunk1\n\ndata: $chunk2\n\ndata: [DONE]\n\n"
                return newFixedLengthResponse(Response.Status.OK, "text/event-stream", sse)
            } else {
                val out = JSONObject().apply {
                    put("id", "chatcmpl-fazil")
                    put("object", "chat.completion")
                    put("created", System.currentTimeMillis() / 1000)
                    put("model", res.modelId)
                    put("choices", JSONArray().put(JSONObject().apply {
                        put("index", 0)
                        put("message", JSONObject().apply {
                            put("role", "assistant")
                            put("content", res.answer)
                        })
                        put("finish_reason", "stop")
                    }))
                    put("usage", JSONObject().apply {
                        put("prompt_tokens", 0)
                        put("completion_tokens", 0)
                        put("total_tokens", 0)
                    })
                }
                return newFixedLengthResponse(Response.Status.OK, "application/json", out.toString())
            }
        } catch (e: Exception) {
            val err = JSONObject().apply {
                put("error", JSONObject().apply {
                    put("message", e.message ?: "Erreur serveur")
                })
            }
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", err.toString())
        }
    }

    private fun withCors(resp: Response): Response {
        resp.addHeader("Access-Control-Allow-Origin", "*")
        resp.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        resp.addHeader("Access-Control-Allow-Headers", "Content-Type, Authorization")
        return resp
    }
}
