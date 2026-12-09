package com.lokal.studio

import com.lokal.studio.engine.BigMoeClient
import com.lokal.studio.engine.ChatMessage
import com.lokal.studio.engine.ContentPart
import com.lokal.studio.engine.StreamEvent
import com.lokal.studio.model.EngineConfig
import com.lokal.studio.model.PromptSessionRecord
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.ReasoningEffort
import com.lokal.studio.storage.WinnerLogger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class BigMoeClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: BigMoeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = BigMoeClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchServerStatusParsesBigMoeOnEdgeApiInfoAndVisionProjector() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "version": "0.53.0",
                  "state": "ready",
                  "host": {"ram_total_mib": 11520, "ram_available_mib": 5840},
                  "model": {
                    "name": "Qwen4-35B-A3B-Heretic-Q4_K_M.gguf",
                    "arch": "qwen4exp",
                    "n_ctx": 16384,
                    "streaming": true,
                    "vision": true,
                    "projector": "mmproj-BF16.gguf"
                  }
                }
                """.trimIndent(),
            ),
        )

        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "fold6-secret")
        val status = client.fetchServerStatus(cfg)

        assertTrue(status.isReadyForVision)
        assertEquals("0.53.0", status.version)
        assertEquals("Qwen4-35B-A3B-Heretic-Q4_K_M.gguf", status.modelName)
        assertEquals("mmproj-BF16.gguf", status.projectorName)
        assertTrue(status.streamingEnabled)
        assertEquals(16384, status.nCtx)

        server.takeRequest() // /health
        val infoReq = server.takeRequest()
        assertEquals("Bearer fold6-secret", infoReq.getHeader("Authorization"))
    }

    @Test
    fun streamChatCompletionParsesPrefillProgressReasoningContentAndUsage() = runTest {
        val sse = buildString {
            appendLine("""data: {"prompt_progress":{"total":800,"cache":600,"processed":200,"time_ms":420.5},"choices":[{"delta":{}}]}""")
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":"Checking light angle."}}]}""")
            appendLine("""data: {"choices":[{"delta":{"content":"integrated_multimodal_description: [Shot 1] "}}]}""")
            appendLine("""data: {"choices":[{"delta":{"content":"Live-action frame."}}]}""")
            appendLine("""data: {"choices":[],"usage":{"prompt_tokens":800,"completion_tokens":24},"timings":{"predicted_per_second":5.4}}""")
            appendLine("data: [DONE]")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )

        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "test-key")
        val messages = listOf(
            ChatMessage.text("system", "Rubric"),
            ChatMessage(
                role = "user",
                parts = listOf(
                    ContentPart.Text("[<Picture 1>]"),
                    ContentPart.ImageDataUri("data:image/jpeg;base64,/9j/4AAQ"),
                ),
            ),
        )

        val events = client.streamChatCompletion(cfg, messages, ReasoningEffort.LOW, 512).toList()

        val prefill = events.filterIsInstance<StreamEvent.Prefill>().single()
        assertEquals(75, prefill.progress.cacheHitPercent)

        val reasoning = events.filterIsInstance<StreamEvent.ReasoningDelta>().joinToString("") { it.text }
        assertEquals("Checking light angle.", reasoning)

        val content = events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text }
        assertEquals("integrated_multimodal_description: [Shot 1] Live-action frame.", content)

        val usage = events.filterIsInstance<StreamEvent.UsageStats>().single()
        assertEquals(800, usage.promptTokens)
        assertEquals(24, usage.completionTokens)
        assertEquals(5.4, usage.tokensPerSecond!!, 0.01)

        val req = server.takeRequest()
        assertEquals("Bearer test-key", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"return_progress\":true"))
        assertTrue(body.contains("data:image/jpeg;base64,/9j/4AAQ"))
    }

    @Test
    fun streamChatCompletionIgnoresJsonNullDeltaFieldsAndEmitsFinish() = runTest {
        val sse = buildString {
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":"Inspecting subject.","content":null},"finish_reason":null}]}""")
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":" Checking fabric.","content":null},"finish_reason":null}]}""")
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":"Section 1: Subject"},"finish_reason":null}]}""")
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":null,"content":" details."},"finish_reason":"stop"}]}""")
            appendLine("data: [DONE]")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"version":"0.53.0","state":"ready","error":null,"model":{"name":"Qwen4.gguf","vision":true}}""",
            ),
        )

        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "k")
        val events = client.streamChatCompletion(
            cfg,
            listOf(ChatMessage.text("user", "hi")),
            ReasoningEffort.LOW,
            256,
        ).toList()

        val reasoning = events.filterIsInstance<StreamEvent.ReasoningDelta>().joinToString("") { it.text }
        val content = events.filterIsInstance<StreamEvent.ContentDelta>().joinToString("") { it.text }
        assertEquals("Inspecting subject. Checking fabric.", reasoning)
        assertEquals("Section 1: Subject details.", content)
        assertTrue(events.any { it is StreamEvent.HttpConnected })
        assertEquals("stop", events.filterIsInstance<StreamEvent.Finish>().single().reason)

        val status = client.fetchServerStatus(cfg)
        assertEquals(null, status.errorMessage)
    }

    @Test
    fun cancelSendsJsonContentTypeRequiredByBigMoeOnEdge() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "k")
        client.cancelActiveGeneration(cfg)

        val req = server.takeRequest()
        assertEquals("/api/cancel", req.path)
        assertTrue(req.getHeader("Content-Type")!!.startsWith("application/json"))
    }

    @Test
    fun applyFold6ConfigSendsConfigPutAndReloadPost() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"valid":true}"""))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"state":"planning"}"""))
        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "fold6-key")

        val result = client.applyFold6Config(
            config = cfg,
            ctxSize = 8192,
            ctxCheckpoints = 2,
            imageMaxTokens = 512,
            reloadSession = true,
        )
        assertTrue(result.isSuccess)

        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/api/config", putReq.path)
        assertEquals("Bearer fold6-key", putReq.getHeader("Authorization"))
        val putBody = putReq.body.readUtf8()
        assertTrue(putBody.contains("\"ctx-size\":8192"))
        assertTrue(putBody.contains("\"ctx-checkpoints\":2"))
        assertTrue(putBody.contains("\"image-max-tokens\":512"))

        val loadReq = server.takeRequest()
        assertEquals("POST", loadReq.method)
        assertEquals("/api/session/load", loadReq.path)
        assertTrue(loadReq.getHeader("Content-Type")!!.startsWith("application/json"))
    }

    @Test
    fun fetchProjectorsAndBindProjectorWorkAcrossFolders() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "models_dir": "/data/user/0/io.bigmoeonedge.app/files/models",
                  "local": [
                    {"name": "Qwen4-35B-A3B-Heretic-Q4_K_M.gguf", "path": "/data/models/Qwen4.gguf", "role": "model"},
                    {"name": "mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf", "path": "/storage/emulated/0/Download/mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf", "role": "projector"}
                  ]
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"valid":true}"""))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"state":"loading"}"""))

        val cfg = EngineConfig(baseUrl = server.url("/").toString(), apiKey = "fold6-key")
        val projectors = client.fetchProjectors(cfg)
        assertEquals(1, projectors.size)
        assertEquals("mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf", projectors.first().name)

        val bound = client.bindProjector(cfg, projectors.first().path, reloadSession = true)
        assertTrue(bound.isSuccess)

        val modelsReq = server.takeRequest()
        assertEquals("/api/models", modelsReq.path)
        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/api/config", putReq.path)
        assertTrue(putReq.body.readUtf8().contains("mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf"))
        val loadReq = server.takeRequest()
        assertEquals("/api/session/load", loadReq.path)
    }

    @Test
    fun winnerLoggerRoundTripsJsonlRecords() = runTest {
        val tempFile = File.createTempFile("lokal_winners_", ".jsonl").apply { deleteOnExit() }
        tempFile.delete()
        val logger = WinnerLogger(tempFile)

        val r1 = PromptSessionRecord(
            id = "id-1",
            createdAtIso = "2026-12-08T18:00:00Z",
            target = PromptTarget.MINIMAX_H3_VIDEO,
            modeCode = "Ref2VA",
            durationSec = 8.0,
            userIntent = "Rain alley walk",
            referenceManifest = listOf("<Picture 1> [IMAGE] char.jpg"),
            stage2Assessment = "Subject audit",
            compiledPrompt = "subject_definitions: ...",
        )
        logger.append(r1)
        val loaded = logger.readAll()
        assertEquals(1, loaded.size)
        assertEquals("id-1", loaded.first().id)

        logger.deleteById("id-1")
        assertTrue(logger.readAll().isEmpty())
    }
}
