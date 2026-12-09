package com.lokal.studio.engine

import com.lokal.studio.model.DiscoveredProjector
import com.lokal.studio.model.EngineConfig
import com.lokal.studio.model.PrefillProgress
import com.lokal.studio.model.ReasoningEffort
import com.lokal.studio.model.ServerStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** A multimodal OpenAI-compatible message part. */
sealed interface ContentPart {
    data class Text(val text: String) : ContentPart
    data class ImageDataUri(val dataUri: String) : ContentPart
}

/** A single chat turn supporting plain text or interleaved text + inline base64 images. */
data class ChatMessage(
    val role: String,
    val parts: List<ContentPart>,
) {
    companion object {
        fun text(role: String, content: String): ChatMessage =
            ChatMessage(role = role, parts = listOf(ContentPart.Text(content)))
    }
}

/** Streaming events emitted during BigMoeOnEdge generation. */
sealed interface StreamEvent {
    data class HttpConnected(val code: Int, val latencyMs: Long) : StreamEvent
    data class Prefill(val progress: PrefillProgress) : StreamEvent
    data class ReasoningDelta(val text: String) : StreamEvent
    data class ContentDelta(val text: String) : StreamEvent
    data class Finish(val reason: String) : StreamEvent
    data class UsageStats(
        val promptTokens: Int,
        val completionTokens: Int,
        val tokensPerSecond: Double?,
    ) : StreamEvent
    data object Done : StreamEvent
}

/**
 * Local HTTP + SSE client tailored to Helldez/BigMoeOnEdge (v0.52.0+/v0.53.0+) running on-device
 * on Galaxy Z Fold 6 (also works with llama-server).
 *
 * Enforces every BigMoeOnEdge server-api.md contract:
 * - Always sends `Content-Type: application/json` on POST/PUT (including /api/cancel)
 * - Sends `Authorization: Bearer <key>` when an API key is configured
 * - Uses `return_progress: true` to stream live NPU prefill & KV cache hit telemetry
 * - Parses `reasoning_content` + `content` deltas and in-stream error chunks
 */
class BigMoeClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val activeCall = AtomicReference<Call?>(null)

    /** Checks /health and /api/info on the local BigMoeOnEdge server. */
    suspend fun fetchServerStatus(config: EngineConfig): ServerStatus = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val base = config.normalizedBaseUrl
        if (base.isBlank()) {
            return@withContext ServerStatus(
                reachable = false,
                state = "unconfigured",
                errorMessage = "Server URL is empty",
                lastCheckedEpochMs = now,
            )
        }

        try {
            // 1. Lightweight /health probe (never requires auth)
            val healthReq = Request.Builder().url("$base/health").get().build()
            httpClient.newCall(healthReq).execute().use { healthResp ->
                if (!healthResp.isSuccessful && healthResp.code != 503) {
                    return@withContext ServerStatus(
                        reachable = false,
                        state = "http_${healthResp.code}",
                        errorMessage = "Health probe returned HTTP ${healthResp.code}",
                        lastCheckedEpochMs = now,
                    )
                }
            }

            // 2. Detailed /api/info query (provides model, vision projector, streaming, RAM)
            val infoReq = Request.Builder()
                .url("$base/api/info")
                .applyAuth(config)
                .get()
                .build()

            httpClient.newCall(infoReq).execute().use { infoResp ->
                if (infoResp.code == 401) {
                    return@withContext ServerStatus(
                        reachable = true,
                        state = "auth_required",
                        errorMessage = "API key required (copy key from BigMoeOnEdge Settings -> Serve on network)",
                        lastCheckedEpochMs = now,
                    )
                }
                if (!infoResp.isSuccessful) {
                    // Fallback for plain llama-server without /api/info
                    return@withContext ServerStatus(
                        reachable = true,
                        state = "ready",
                        modelName = "OpenAI-compatible server",
                        visionEnabled = true,
                        lastCheckedEpochMs = now,
                    )
                }
                val bodyText = infoResp.body?.string().orEmpty()
                parseApiInfo(bodyText, now)
            }
        } catch (e: IOException) {
            ServerStatus(
                reachable = false,
                state = "offline",
                errorMessage = e.message ?: "Unable to connect to $base",
                lastCheckedEpochMs = now,
            )
        }
    }

    /** Cancels any active generation both on the OkHttp stream and on BigMoeOnEdge's /api/cancel. */
    suspend fun cancelActiveGeneration(config: EngineConfig) = withContext(Dispatchers.IO) {
        activeCall.getAndSet(null)?.cancel()
        runCatching {
            val req = Request.Builder()
                .url("${config.normalizedBaseUrl}/api/cancel")
                .applyAuth(config)
                // BigMoeOnEdge requires Content-Type: application/json on every POST even with empty body
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    /**
     * Pushes Galaxy Z Fold 6 tuned memory/vision parameters (`ctx-size`, `ctx-checkpoints`,
     * `image-max-tokens`) to BigMoeOnEdge via `PUT /api/config`, then triggers a session reload
     * (`POST /api/session/load`) so `--auto` re-plans with the reclaimed RAM for Expert Cache
     * and double-buffered `HTP0` Hexagon NPU prefill slots.
     */
    suspend fun applyFold6Config(
        config: EngineConfig,
        ctxSize: Int,
        ctxCheckpoints: Int,
        imageMaxTokens: Int,
        reloadSession: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put(
                    "values",
                    buildJsonObject {
                        put("ctx-size", ctxSize)
                        put("ctx-checkpoints", ctxCheckpoints)
                        put("image-max-tokens", imageMaxTokens)
                    },
                )
            }
            val putReq = Request.Builder()
                .url("${config.normalizedBaseUrl}/api/config")
                .applyAuth(config)
                .put(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(body) ?: "PUT /api/config failed (HTTP ${resp.code})")
                }
            }

            if (reloadSession) {
                val loadReq = Request.Builder()
                    .url("${config.normalizedBaseUrl}/api/session/load")
                    .applyAuth(config)
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(loadReq).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 202) {
                        val body = resp.body?.string().orEmpty()
                        error(extractErrorMessage(body) ?: "POST /api/session/load failed (HTTP ${resp.code})")
                    }
                }
            }
            "Applied ctx=$ctxSize, checkpoints=$ctxCheckpoints, image-tokens=$imageMaxTokens (re-planning on Fold 6...)"
        }
    }

    /** Resets Fold 6 overrides (`ctx-size`, `ctx-checkpoints`, `image-max-tokens`) back to BigMoeOnEdge defaults. */
    suspend fun resetFold6Config(
        config: EngineConfig,
        reloadSession: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put(
                    "reset",
                    buildJsonArray {
                        add(JsonPrimitive("ctx-size"))
                        add(JsonPrimitive("ctx-checkpoints"))
                        add(JsonPrimitive("image-max-tokens"))
                    },
                )
            }
            val putReq = Request.Builder()
                .url("${config.normalizedBaseUrl}/api/config")
                .applyAuth(config)
                .put(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(body) ?: "PUT /api/config reset failed (HTTP ${resp.code})")
                }
            }

            if (reloadSession) {
                val loadReq = Request.Builder()
                    .url("${config.normalizedBaseUrl}/api/session/load")
                    .applyAuth(config)
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(loadReq).execute().close()
            }
            "Reset BigMoeOnEdge settings to defaults"
        }
    }

    /** Lists all mmproj vision projector GGUFs visible to BigMoeOnEdge (models dir + scan dirs like Downloads). */
    suspend fun fetchProjectors(config: EngineConfig): List<DiscoveredProjector> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${config.normalizedBaseUrl}/api/models")
                .applyAuth(config)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val localArr = root["local"] as? JsonArray ?: return@runCatching emptyList()
                localArr.mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    val name = obj.stringOrNull("name").orEmpty()
                    val path = obj.stringOrNull("path").orEmpty()
                    val role = obj.stringOrNull("role").orEmpty()
                    val isProjector = role.equals("projector", ignoreCase = true) ||
                        name.contains("mmproj", ignoreCase = true)
                    if (isProjector && path.isNotBlank()) {
                        DiscoveredProjector(name = name.ifBlank { path.substringAfterLast('/') }, path = path)
                    } else {
                        null
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Explicitly binds a vision projector (`mmproj`) path via `PUT /api/config` and reloads the session.
     * Solves both cross-folder storage (e.g. Downloads vs internal models) and GGUF `general.name`
     * header mismatches (e.g. stock Qwen4 mmproj paired with Qwen4 Heretic weights).
     */
    suspend fun bindProjector(
        config: EngineConfig,
        mmprojPath: String,
        reloadSession: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = mmprojPath.trim()
            require(cleanPath.isNotEmpty()) { "Projector path is empty" }
            val payload = buildJsonObject {
                put("values", buildJsonObject { put("mmproj", cleanPath) })
            }
            val putReq = Request.Builder()
                .url("${config.normalizedBaseUrl}/api/config")
                .applyAuth(config)
                .put(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(putReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractErrorMessage(body) ?: "PUT /api/config mmproj failed (HTTP ${resp.code})")
                }
            }

            if (reloadSession) {
                val loadReq = Request.Builder()
                    .url("${config.normalizedBaseUrl}/api/session/load")
                    .applyAuth(config)
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(loadReq).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 202) {
                        val body = resp.body?.string().orEmpty()
                        error(extractErrorMessage(body) ?: "POST /api/session/load failed (HTTP ${resp.code})")
                    }
                }
            }
            "Paired ${cleanPath.substringAfterLast('/')} — reloading model with vision..."
        }
    }

    /**
     * Streams a chat completion from BigMoeOnEdge /v1/chat/completions.
     * Supports interleaved image parts (up to 8 per user message) and KV-prefix reuse across turns.
     */
    fun streamChatCompletion(
        config: EngineConfig,
        messages: List<ChatMessage>,
        reasoningEffort: ReasoningEffort,
        maxTokens: Int,
    ): Flow<StreamEvent> = callbackFlow {
        val payload = buildChatPayload(
            messages = messages,
            config = config,
            reasoningEffort = reasoningEffort,
            maxTokens = maxTokens,
        )

        val request = Request.Builder()
            .url("${config.normalizedBaseUrl}/v1/chat/completions")
            .applyAuth(config)
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        val call = httpClient.newCall(request)
        activeCall.set(call)

        val startTimeNs = System.nanoTime()
        var firstContentNs = 0L
        var completionChunks = 0

        try {
            withContext(Dispatchers.IO) {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        val parsedErr = extractErrorMessage(errBody)
                            ?: "HTTP ${response.code}: ${response.message}"
                        throw IOException(parsedErr)
                    }
                    val connectMs = ((System.nanoTime() - startTimeNs) / 1_000_000L).coerceAtLeast(0L)
                    trySend(StreamEvent.HttpConnected(response.code, connectMs))

                    val source: BufferedSource = response.body?.source()
                        ?: throw IOException("Empty response stream from BigMoeOnEdge")

                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") {
                            trySend(StreamEvent.Done)
                            break
                        }

                        val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull()
                            ?: continue

                        // In-stream error chunk (BigMoeOnEdge server-api.md)
                        root["error"]?.let { errEl ->
                            val msg = when (errEl) {
                                is JsonObject -> errEl.stringOrNull("message") ?: errEl.toString()
                                is JsonPrimitive -> errEl.contentOrNull
                                else -> errEl.toString()
                            }
                            if (!msg.isNullOrBlank()) {
                                throw IOException(msg)
                            }
                        }

                        // Prompt prefill progress (return_progress: true)
                        (root["prompt_progress"] as? JsonObject)?.let { prog ->
                            val progress = PrefillProgress(
                                total = prog["total"]?.jsonPrimitive?.intOrNull ?: 0,
                                cache = prog["cache"]?.jsonPrimitive?.intOrNull ?: 0,
                                processed = prog["processed"]?.jsonPrimitive?.intOrNull ?: 0,
                                timeMs = prog["time_ms"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                            )
                            trySend(StreamEvent.Prefill(progress))
                        }

                        // Reasoning + Content deltas (must use contentOrNull so JSON null never becomes "null")
                        val choices = root["choices"] as? JsonArray
                        val firstChoice = choices?.firstOrNull() as? JsonObject
                        val delta = firstChoice?.get("delta") as? JsonObject
                        if (delta != null) {
                            val reasoning = delta.stringOrNull("reasoning_content")
                                ?: delta.stringOrNull("reasoning")
                            if (!reasoning.isNullOrEmpty()) {
                                if (firstContentNs == 0L) firstContentNs = System.nanoTime()
                                completionChunks++
                                trySend(StreamEvent.ReasoningDelta(reasoning))
                            }
                            val content = delta.stringOrNull("content")
                            if (!content.isNullOrEmpty()) {
                                if (firstContentNs == 0L) firstContentNs = System.nanoTime()
                                completionChunks++
                                trySend(StreamEvent.ContentDelta(content))
                            }
                        }
                        val finishReason = firstChoice?.stringOrNull("finish_reason")
                        if (!finishReason.isNullOrBlank()) {
                            trySend(StreamEvent.Finish(finishReason))
                        }

                        // Usage / timings summary
                        val usage = root["usage"] as? JsonObject
                        val timings = root["timings"] as? JsonObject
                        if (usage != null || timings != null) {
                            val promptTok = usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull
                                ?: timings?.get("prompt_n")?.jsonPrimitive?.intOrNull ?: 0
                            val compTok = usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull
                                ?: timings?.get("predicted_n")?.jsonPrimitive?.intOrNull ?: completionChunks
                            val serverTps = timings?.get("predicted_per_second")?.jsonPrimitive?.doubleOrNull
                            val computedTps = serverTps ?: run {
                                val elapsedSec = if (firstContentNs > 0L) {
                                    (System.nanoTime() - firstContentNs) / 1_000_000_000.0
                                } else {
                                    (System.nanoTime() - startTimeNs) / 1_000_000_000.0
                                }
                                if (elapsedSec > 0.05 && compTok > 0) compTok / elapsedSec else null
                            }
                            trySend(StreamEvent.UsageStats(promptTok, compTok, computedTps))
                        }
                    }
                }
            }
            close()
        } catch (t: Throwable) {
            close(t)
        } finally {
            activeCall.compareAndSet(call, null)
        }

        awaitClose {
            call.cancel()
            activeCall.compareAndSet(call, null)
        }
    }

    internal fun buildChatPayload(
        messages: List<ChatMessage>,
        config: EngineConfig,
        reasoningEffort: ReasoningEffort,
        maxTokens: Int,
    ): JsonObject = buildJsonObject {
        put("model", "local")
        put("stream", true)
        put("return_progress", true)
        put("stream_options", buildJsonObject { put("include_usage", true) })
        put("reasoning_effort", reasoningEffort.apiValue)
        put(
            "chat_template_kwargs",
            buildJsonObject {
                put("enable_thinking", reasoningEffort != ReasoningEffort.NONE)
            },
        )
        put("temperature", config.temperature)
        put("min_p", config.minP)
        put("presence_penalty", config.presencePenalty)
        if (maxTokens > 0) {
            put("max_tokens", maxTokens)
        }
        put(
            "messages",
            buildJsonArray {
                for (msg in messages) {
                    add(
                        buildJsonObject {
                            put("role", msg.role)
                            if (msg.parts.size == 1 && msg.parts[0] is ContentPart.Text) {
                                put("content", (msg.parts[0] as ContentPart.Text).text)
                            } else {
                                put(
                                    "content",
                                    buildJsonArray {
                                        for (part in msg.parts) {
                                            when (part) {
                                                is ContentPart.Text -> add(
                                                    buildJsonObject {
                                                        put("type", "text")
                                                        put("text", part.text)
                                                    },
                                                )
                                                is ContentPart.ImageDataUri -> add(
                                                    buildJsonObject {
                                                        put("type", "image_url")
                                                        put(
                                                            "image_url",
                                                            buildJsonObject { put("url", part.dataUri) },
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
            },
        )
    }

    internal fun parseApiInfo(bodyText: String, checkedAtMs: Long): ServerStatus {
        val obj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            ?: return ServerStatus(
                reachable = true,
                state = "parse_error",
                errorMessage = "Unexpected /api/info payload",
                lastCheckedEpochMs = checkedAtMs,
            )

        val host = obj["host"] as? JsonObject
        val model = obj["model"] as? JsonObject
        val state = obj.stringOrNull("state") ?: "unknown"
        val err = obj.stringOrNull("error")?.takeIf { it.isNotBlank() }

        return ServerStatus(
            reachable = true,
            state = state,
            version = obj.stringOrNull("version").orEmpty(),
            modelName = model?.stringOrNull("name").orEmpty(),
            arch = model?.stringOrNull("arch").orEmpty(),
            visionEnabled = model?.get("vision")?.jsonPrimitive?.booleanOrNull ?: false,
            projectorName = model?.stringOrNull("projector").orEmpty(),
            streamingEnabled = model?.get("streaming")?.jsonPrimitive?.booleanOrNull ?: false,
            nCtx = model?.get("n_ctx")?.jsonPrimitive?.intOrNull ?: 0,
            ramTotalMib = host?.get("ram_total_mib")?.jsonPrimitive?.intOrNull ?: 0,
            ramAvailableMib = host?.get("ram_available_mib")?.jsonPrimitive?.intOrNull ?: 0,
            errorMessage = err,
            lastCheckedEpochMs = checkedAtMs,
        )
    }

    private fun extractErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return body.take(200)
        val direct = obj["error"]
        return when (direct) {
            is JsonPrimitive -> {
                val msg = direct.contentOrNull ?: return body.take(200)
                val code = obj.stringOrNull("code")
                if (code != null) "$msg ($code)" else msg
            }
            is JsonObject -> direct.stringOrNull("message") ?: direct.toString()
            else -> body.take(200)
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun Request.Builder.applyAuth(config: EngineConfig): Request.Builder {
        val key = config.apiKey.trim()
        if (key.isNotEmpty()) {
            header("Authorization", "Bearer $key")
        }
        return this
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            // On-device NPU image prefill + flash-streamed MoE decode can run several minutes
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
