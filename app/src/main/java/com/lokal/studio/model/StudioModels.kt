package com.lokal.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Target generator profile for compiled prompts. */
@Serializable
enum class PromptTarget(val label: String, val shortLabel: String) {
    MINIMAX_H3_VIDEO("MiniMax H3 Video", "H3 Video"),
    KREA_IMAGE("Krea 2 / 3 Image", "Krea"),
}

/** Official MiniMax H3 video generation modes. */
@Serializable
enum class H3Mode(
    val code: String,
    val label: String,
    val summary: String,
    val usesRef2VaSchema: Boolean = false,
) {
    T2VA("T2VA", "Text → Video", "Full audiovisual timeline from text only"),
    I2VA("I2VA", "First Frame", "Starts from <Picture 1> at 0.00s and develops forward"),
    FL2VA("FL2VA", "First + Last", "Continuous trajectory from Picture 1 (0.00s) to Picture 2 (end)"),
    L2VA("L2VA", "Last Frame", "Infers opening state and lands cleanly on <Picture 1>"),
    REF2VA("Ref2VA", "Multi-Ref", "6-section full reference routing (<Subject>/<Picture>/<Video>/<Audio>)", true),
}

/** Krea generation / editing profiles. */
@Serializable
enum class KreaMode(val code: String, val label: String, val summary: String) {
    KREA_2_CINEMATIC("Krea 2", "Cinematic T2I", "Dense photographic natural language for Krea 2"),
    KREA_3_REF_EDIT("Krea 3", "Reference Edit", "Numbered Image 1..N lock/change/light order for Krea 3"),
}

@Serializable
enum class AssetKind {
    IMAGE,
    VIDEO,
    AUDIO_REF,
}

@Serializable
enum class ReferenceRole(val label: String, val promptHint: String) {
    SUBJECT_IDENTITY("Subject Identity", "Character face, complexion, hair, build"),
    FIRST_FRAME("First Frame (0.00s)", "Exact opening keyframe anchor at 0.00s"),
    LAST_FRAME("Last Frame (End)", "Exact final keyframe anchor at video end"),
    SCENE_ENVIRONMENT("Scene / Location", "Environment layout, props, lighting atmosphere"),
    WARDROBE_PROP("Wardrobe / Prop", "Specific garment cut, fabric, or held object"),
    MOTION_CAMERA_REF("Motion / Camera Ref", "Reference motion trajectory, pacing, or camera movement"),
    SOURCE_VIDEO_EDIT("Source Video Edit", "Base video to modify directly while preserving continuity"),
    VOICE_TIMBRE("Voice / Audio Ref", "Speaker voice timbre, cadence, or copied audio layer"),
    STYLE_MOOD("Style / Palette", "Color grade, film texture, lighting mood only"),
}

/** Exact MiniMax H3 retention markers (visible + audio). */
@Serializable
enum class RetentionTag(val marker: String, val label: String, val isAudio: Boolean = false) {
    FULLY_PRESERVED("fully_preserved", "Fully Preserved"),
    PARTIALLY_PRESERVED("partially_preserved", "Partially Preserved"),
    ATTRIBUTE_TRANSFER("attribute_transfer", "Attribute Transfer"),
    WEAK_REFERENCE("weak_reference", "Weak Reference"),
    AUDIO_FULLY_COPY("fully_copy", "Audio Full Copy", true),
    AUDIO_PARTIALLY_COPY("partially_copy", "Audio Partial Copy", true),
    AUDIO_REFERENCE("reference", "Audio Timbre/Style Ref", true),
    AUDIO_WEAK_REF("weak_reference", "Audio Weak Ref", true),
}

/** A single frame prepared for inline base64 vision encoding. */
data class EncodedFrame(
    val label: String,
    val timestampSec: Double? = null,
    val width: Int,
    val height: Int,
    val dataUri: String,
    val byteSize: Int,
    val sceneChangeScore: Float = 0f,
)

/** Reference item attached to the Studio or QA rack. */
data class MediaAsset(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val kind: AssetKind,
    val role: ReferenceRole = ReferenceRole.SUBJECT_IDENTITY,
    val retention: RetentionTag = RetentionTag.FULLY_PRESERVED,
    val ignoreNotes: String = "",
    val durationSec: Double? = null,
    val requestedKeyframes: Int = 4,
    val frames: List<EncodedFrame> = emptyList(),
    val isProcessing: Boolean = false,
    val error: String? = null,
) {
    /** Number of BigMoeOnEdge vision image slots consumed by this asset. */
    val visionSlotCount: Int
        get() = when (kind) {
            AssetKind.IMAGE -> if (frames.isNotEmpty()) frames.size else 1
            AssetKind.VIDEO -> if (frames.isNotEmpty()) frames.size else requestedKeyframes
            AssetKind.AUDIO_REF -> 0
        }
}

/** Reasoning effort level supported by Qwen4-35B-A3B / BigMoeOnEdge. */
@Serializable
enum class ReasoningEffort(val apiValue: String, val label: String) {
    NONE("none", "Off (Fast)"),
    LOW("low", "Low"),
    HIGH("high", "High"),
}

/** Persisted on-device Fold 6 engine configuration. */
@Serializable
data class EngineConfig(
    val baseUrl: String = "http://127.0.0.1:8765",
    val apiKey: String = "",
    val imageMaxLongEdge: Int = 768,
    val jpegQuality: Int = 85,
    val maxVisionSlots: Int = 8, // BigMoeOnEdge hard cap per user message is 8 images
    val singlePassFastMode: Boolean = false,
    val stage2Reasoning: ReasoningEffort = ReasoningEffort.LOW,
    val stage3Reasoning: ReasoningEffort = ReasoningEffort.HIGH,
    val temperature: Double = 0.6,
    val minP: Double = 0.01,
    val presencePenalty: Double = 0.2,
    val maxTokensStage2: Int = 1400,
    val maxTokensStage3: Int = 2200,
) {
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')
}

/** Live BigMoeOnEdge server diagnostics parsed from /health and /api/info. */
data class ServerStatus(
    val reachable: Boolean = false,
    val state: String = "offline",
    val version: String = "",
    val modelName: String = "",
    val arch: String = "",
    val visionEnabled: Boolean = false,
    val projectorName: String = "",
    val streamingEnabled: Boolean = false,
    val nCtx: Int = 0,
    val ramTotalMib: Int = 0,
    val ramAvailableMib: Int = 0,
    val errorMessage: String? = null,
    val lastCheckedEpochMs: Long = 0L,
) {
    val isReadyForVision: Boolean
        get() = reachable && state == "ready" && visionEnabled
}

/** Multimodal projector (mmproj) discovered in BigMoeOnEdge's models or scan directories. */
data class DiscoveredProjector(
    val name: String,
    val path: String,
)

/** Live prompt prefill progress emitted by BigMoeOnEdge return_progress SSE chunks. */
data class PrefillProgress(
    val total: Int = 0,
    val cache: Int = 0,
    val processed: Int = 0,
    val timeMs: Double = 0.0,
) {
    val fraction: Float
        get() = if (total <= 0) 0f else ((cache + processed).toFloat() / total.toFloat()).coerceIn(0f, 1f)

    val cacheHitPercent: Int
        get() = if (total <= 0) 0 else ((cache * 100f) / total).toInt().coerceIn(0, 100)
}

enum class PipelineStage(val label: String) {
    IDLE("Ready"),
    INGESTING("Stage 1 · Extracting Frames"),
    STAGE2_ASSESSMENT("Stage 2 · Visual Audit"),
    STAGE3_COMPILE("Stage 3 · Compiling Prompt"),
    STAGE4_QA("Stage 4 · Closed-Loop QA"),
    COMPLETED("Complete"),
    ERROR("Error"),
}

data class ValidationIssue(
    val severity: Severity,
    val message: String,
) {
    enum class Severity { PASS, WARN, ERROR }
}

data class ValidationReport(
    val issues: List<ValidationIssue> = emptyList(),
) {
    val errorCount: Int get() = issues.count { it.severity == ValidationIssue.Severity.ERROR }
    val warnCount: Int get() = issues.count { it.severity == ValidationIssue.Severity.WARN }
    val passCount: Int get() = issues.count { it.severity == ValidationIssue.Severity.PASS }
    val isClean: Boolean get() = errorCount == 0 && warnCount == 0 && passCount > 0
}

/** Phase 2 JSONL dataset entry saved for future Micro-LoRA fine-tuning. */
@Serializable
data class PromptSessionRecord(
    val id: String = UUID.randomUUID().toString(),
    val createdAtIso: String,
    val target: PromptTarget,
    val modeCode: String,
    val durationSec: Double,
    val userIntent: String,
    val referenceManifest: List<String>,
    val stage2Assessment: String,
    val compiledPrompt: String,
    val qaAudit: String = "",
    val qaPatchedPrompt: String = "",
    val modelName: String = "",
)

/** Navigation tabs for Lokal Prompt Studio. */
enum class StudioTab(val label: String) {
    STUDIO("Studio"),
    QA("QA Loop"),
    DATASET("Dataset"),
    ENGINE("Engine"),
}
