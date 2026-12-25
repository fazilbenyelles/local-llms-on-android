package dz.llmrouter.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ChatAttachment(
    val path: String,
    val mime: String,
    val kind: String // image | video | audio | text | file
)

class OpenAiClient(followRedirects: Boolean = true) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .followRedirects(followRedirects)
        .followSslRedirects(followRedirects)
        .build()

    private fun buildChatUrl(baseUrl: String): String {
        val trimmed = baseUrl.trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed
            trimmed.contains("pollinations.ai") -> trimmed
            else -> "$trimmed/chat/completions"
        }
    }

    private fun buildModelsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed.removeSuffix("/chat/completions") + "/models"
            else -> "$trimmed/models"
        }
    }

    private fun compressBitmap(bitmap: Bitmap, maxDim: Int = 1024, quality: Int = 78): String {
        val width = bitmap.width
        val height = bitmap.height
        val scaled = if (width > maxDim || height > maxDim) {
            val ratio = width.toFloat() / height.toFloat()
            val newW: Int
            val newH: Int
            if (width > height) {
                newW = maxDim
                newH = (maxDim / ratio).toInt().coerceAtLeast(1)
            } else {
                newH = maxDim
                newW = (maxDim * ratio).toInt().coerceAtLeast(1)
            }
            Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        } else bitmap

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        val bytes = baos.toByteArray()
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun fileToDataUrl(file: File): String? {
        if (!file.exists() || file.length() == 0L || file.length() > 12_000_000L) return null
        return try {
            val ext = file.extension.lowercase()
            val mime = when (ext) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            val b64 = compressBitmap(bmp)
            bmp.recycle()
            "data:$mime;base64,$b64"
        } catch (_: Exception) {
            null
        }
    }

    private fun videoFrameToDataUrl(file: File): String? {
        if (!file.exists() || file.length() == 0L) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: return null
            val b64 = compressBitmap(frame, maxDim = 960, quality = 75)
            frame.recycle()
            "data:image/jpeg;base64,$b64"
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    fun chatCompletion(
        baseUrl: String,
        apiKey: String?,
        model: String,
        messages: List<Pair<String, String>>,
        maxTokens: Int = 1024,
        temperature: Double = 0.7,
        attachments: List<ChatAttachment> = emptyList()
    ): Result<String> {
        if (baseUrl.isBlank()) return Result.failure(IOException("URL de base manquante"))
        val url = buildChatUrl(baseUrl)

        val imageUrls = mutableListOf<String>()
        for (att in attachments) {
            val f = File(att.path)
            when {
                att.kind == "image" -> fileToDataUrl(f)?.let { imageUrls.add(it) }
                att.kind == "video" -> videoFrameToDataUrl(f)?.let { imageUrls.add(it) }
            }
        }

        val msgArray = JSONArray()
        messages.forEachIndexed { index, (role, content) ->
            val isLastUser = index == messages.lastIndex && role == "user" && imageUrls.isNotEmpty()
            if (isLastUser) {
                val parts = JSONArray()
                parts.put(JSONObject().apply {
                    put("type", "text")
                    put("text", content)
                })
                imageUrls.forEach { dataUrl ->
                    parts.put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply { put("url", dataUrl) })
                    })
                }
                msgArray.put(JSONObject().apply {
                    put("role", role)
                    put("content", parts)
                })
            } else {
                msgArray.put(JSONObject().apply {
                    put("role", role)
                    put("content", content)
                })
            }
        }

        val json = JSONObject().apply {
            put("model", model)
            put("max_tokens", maxTokens)
            put("temperature", temperature)
            put("messages", msgArray)
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val builder = Request.Builder().url(url).post(body)
        if (!apiKey.isNullOrBlank()) builder.addHeader("Authorization", "Bearer $apiKey")
        builder.addHeader("HTTP-Referer", "https://github.com/fazilbenyelles/tape-DzLLMRouter")
        builder.addHeader("X-Title", "FazilBnLLMAPI")

        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    val errMsg = try {
                        JSONObject(text).optJSONObject("error")?.optString("message") ?: text.take(200)
                    } catch (_: Exception) { text.take(200) }
                    return Result.failure(IOException("HTTP ${resp.code}: $errMsg"))
                }
                val parsed = JSONObject(text)
                val content = parsed.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .optString("content", "")
                if (content.isBlank()) Result.failure(IOException("Réponse vide du modèle"))
                else Result.success(content)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fetchModels(baseUrl: String, apiKey: String?): Result<List<String>> {
        if (baseUrl.isBlank()) return Result.failure(IOException("URL de base manquante"))
        val trimmed = baseUrl.trimEnd('/')
        if (trimmed.contains("pollinations.ai")) {
            return Result.success(listOf("openai", "openai-fast", "mistral", "deepseek", "qwen-coder", "llama"))
        }
        if (trimmed.contains("aihorde.net")) {
            return Result.success(listOf("google/gemma-3-27b-it", "google/gemma-3-12b-it", "google/gemma-3-4b-it"))
        }
        val url = buildModelsUrl(trimmed)
        val builder = Request.Builder().url(url).get()
        if (!apiKey.isNullOrBlank()) builder.addHeader("Authorization", "Bearer $apiKey")
        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) return Result.failure(IOException("HTTP ${resp.code}"))
                val out = mutableListOf<String>()
                val t = text.trim()
                if (t.startsWith("[")) {
                    val arr = JSONArray(t)
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        when (item) {
                            is String -> if (item.isNotBlank()) out.add(item)
                            is JSONObject -> {
                                val id = item.optString("id", item.optString("name", ""))
                                if (id.isNotBlank()) out.add(id)
                            }
                        }
                    }
                } else {
                    val obj = JSONObject(t)
                    val data = obj.optJSONArray("data")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val id = data.optJSONObject(i)?.optString("id", "") ?: ""
                            if (id.isNotBlank()) out.add(id)
                        }
                    }
                }
                Result.success(out.distinct())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun testConnection(
        baseUrl: String,
        apiKey: String?,
        fallbackModel: String = "gpt-4o-mini"
    ): Result<String> {
        if (baseUrl.isBlank()) return Result.failure(IOException("URL manquante"))
        val trimmed = baseUrl.trimEnd('/')
        if (trimmed.contains("pollinations.ai")) {
            return chatCompletion(trimmed, null, fallbackModel, listOf("user" to "ping"), maxTokens = 8)
        }
        val modelsUrl = buildModelsUrl(trimmed)
        val builder = Request.Builder().url(modelsUrl).get()
        if (!apiKey.isNullOrBlank()) builder.addHeader("Authorization", "Bearer $apiKey")
        return try {
            client.newCall(builder.build()).execute().use { resp ->
                if (resp.isSuccessful) Result.success("OK")
                else if (resp.code == 404 || resp.code == 405) {
                    chatCompletion(baseUrl, apiKey, fallbackModel, listOf("user" to "ping"), maxTokens = 8)
                } else Result.failure(IOException("HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
