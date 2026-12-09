package com.lokal.studio.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lokal.studio.engine.BigMoeClient
import com.lokal.studio.engine.ChatMessage
import com.lokal.studio.engine.ContentPart
import com.lokal.studio.engine.StreamEvent
import com.lokal.studio.media.FrameBudgetPlanner
import com.lokal.studio.media.MediaProcessor
import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.EngineConfig
import com.lokal.studio.model.H3Mode
import com.lokal.studio.model.KreaMode
import com.lokal.studio.model.MediaAsset
import com.lokal.studio.model.PipelineStage
import com.lokal.studio.model.PrefillProgress
import com.lokal.studio.model.PromptSessionRecord
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.ReferenceRole
import com.lokal.studio.model.RetentionTag
import com.lokal.studio.model.ServerStatus
import com.lokal.studio.model.DiscoveredProjector
import com.lokal.studio.model.StudioTab
import com.lokal.studio.model.ValidationReport
import com.lokal.studio.prompts.PromptCompiler
import com.lokal.studio.prompts.PromptValidator
import com.lokal.studio.storage.StudioPreferences
import com.lokal.studio.storage.WinnerLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class StudioUiState(
    val activeTab: StudioTab = StudioTab.STUDIO,
    val config: EngineConfig = EngineConfig(),
    val serverStatus: ServerStatus = ServerStatus(),
    val isCheckingServer: Boolean = false,
    val discoveredProjectors: List<DiscoveredProjector> = emptyList(),
    val customMmprojPath: String = "/storage/emulated/0/Download/mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf",

    // Target & Mode
    val target: PromptTarget = PromptTarget.MINIMAX_H3_VIDEO,
    val h3Mode: H3Mode = H3Mode.REF2VA,
    val autoH3Mode: Boolean = true,
    val kreaMode: KreaMode = KreaMode.KREA_2_CINEMATIC,
    val durationSec: Double = 6.0,
    val shotCountHint: Int = 1,

    // Inputs
    val assets: List<MediaAsset> = emptyList(),
    val userIntent: String = "",
    val dialogueNotes: String = "",
    val audioNotes: String = "",

    // Live Pipeline Telemetry & Outputs (Stages 1–3)
    val stage: PipelineStage = PipelineStage.IDLE,
    val prefillProgress: PrefillProgress = PrefillProgress(),
    val stage2Reasoning: String = "",
    val stage2Assessment: String = "",
    val stage3Reasoning: String = "",
    val compiledPrompt: String = "",
    val validationReport: ValidationReport = ValidationReport(),
    val tokensPerSecond: Double? = null,
    val lastPromptTokens: Int = 0,
    val lastCompletionTokens: Int = 0,
    val runStartedEpochMs: Long = 0L,
    val decodeStartedEpochMs: Long = 0L,
    val lastEventEpochMs: Long = 0L,
    val livePhase: String = "",
    val liveChunks: Int = 0,
    val liveChars: Int = 0,
    val engineLogs: List<String> = emptyList(),
    val errorMessage: String? = null,
    val toastMessage: String? = null,

    // Stage 4 Closed-Loop QA
    val qaGeneratedAssets: List<MediaAsset> = emptyList(),
    val qaOriginalPrompt: String = "",
    val qaUserComplaints: String = "",
    val qaReasoning: String = "",
    val qaAuditText: String = "",
    val qaPatchedPrompt: String = "",
    val qaValidationReport: ValidationReport = ValidationReport(),
    val isRunningQa: Boolean = false,

    // Phase 2 Dataset Log
    val savedWinners: List<PromptSessionRecord> = emptyList(),
) {
    val isBusy: Boolean
        get() = stage == PipelineStage.INGESTING ||
            stage == PipelineStage.STAGE2_ASSESSMENT ||
            stage == PipelineStage.STAGE3_COMPILE ||
            stage == PipelineStage.STAGE4_QA ||
            isRunningQa

    val assignedLabels: Map<String, String>
        get() = PromptCompiler.assignReferenceLabels(assets)

    val allocatedSlots: Map<String, Int>
        get() = FrameBudgetPlanner.allocateSlots(assets, config.maxVisionSlots)

    val usedVisionSlots: Int
        get() = allocatedSlots.values.sum()
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = StudioPreferences(application)
    private val mediaProcessor = MediaProcessor(application)
    private val client = BigMoeClient()
    private val winnerLogger = WinnerLogger.forContext(application)

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var activeRunJob: Job? = null

    init {
        viewModelScope.launch {
            preferences.configFlow.collect { cfg ->
                val firstLoad = _uiState.value.serverStatus.lastCheckedEpochMs == 0L
                _uiState.update { it.copy(config = cfg) }
                if (firstLoad) {
                    refreshServerStatus()
                }
            }
        }
        viewModelScope.launch {
            val winners = winnerLogger.readAll()
            _uiState.update { it.copy(savedWinners = winners) }
        }
    }

    fun selectTab(tab: StudioTab) {
        _uiState.update { state ->
            val prefilledQaPrompt = if (tab == StudioTab.QA && state.qaOriginalPrompt.isBlank() && state.compiledPrompt.isNotBlank()) {
                state.compiledPrompt
            } else {
                state.qaOriginalPrompt
            }
            state.copy(activeTab = tab, qaOriginalPrompt = prefilledQaPrompt)
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun setTarget(target: PromptTarget) {
        _uiState.update { state ->
            val nextReport = PromptValidator.validate(
                state.compiledPrompt,
                target,
                state.h3Mode,
                state.kreaMode,
                state.durationSec,
            )
            state.copy(target = target, validationReport = nextReport)
        }
    }

    fun setH3Mode(mode: H3Mode) {
        _uiState.update { state ->
            val nextReport = PromptValidator.validate(
                state.compiledPrompt,
                state.target,
                mode,
                state.kreaMode,
                state.durationSec,
            )
            state.copy(h3Mode = mode, autoH3Mode = false, validationReport = nextReport)
        }
    }

    fun setKreaMode(mode: KreaMode) {
        _uiState.update { state ->
            val nextReport = PromptValidator.validate(
                state.compiledPrompt,
                state.target,
                state.h3Mode,
                mode,
                state.durationSec,
            )
            state.copy(kreaMode = mode, validationReport = nextReport)
        }
    }

    fun setDurationSec(sec: Double) {
        val clamped = sec.coerceIn(4.0, 15.0)
        _uiState.update { state ->
            state.copy(
                durationSec = clamped,
                validationReport = PromptValidator.validate(
                    state.compiledPrompt,
                    state.target,
                    state.h3Mode,
                    state.kreaMode,
                    clamped,
                ),
            )
        }
    }

    fun setShotCountHint(shots: Int) {
        _uiState.update { it.copy(shotCountHint = shots.coerceIn(1, 5)) }
    }

    fun setUserIntent(text: String) {
        _uiState.update { it.copy(userIntent = text) }
    }

    fun setDialogueNotes(text: String) {
        _uiState.update { it.copy(dialogueNotes = text) }
    }

    fun setAudioNotes(text: String) {
        _uiState.update { it.copy(audioNotes = text) }
    }

    fun setQaOriginalPrompt(text: String) {
        _uiState.update { it.copy(qaOriginalPrompt = text) }
    }

    fun setQaUserComplaints(text: String) {
        _uiState.update { it.copy(qaUserComplaints = text) }
    }

    fun updateConfig(transform: (EngineConfig) -> EngineConfig) {
        val updated = transform(_uiState.value.config)
        _uiState.update { it.copy(config = updated) }
        viewModelScope.launch {
            preferences.saveConfig(updated)
        }
    }

    fun refreshServerStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingServer = true) }
            val cfg = _uiState.value.config
            val status = client.fetchServerStatus(cfg)
            val projectors = if (status.reachable) client.fetchProjectors(cfg) else emptyList()
            _uiState.update { st ->
                val bestPath = projectors.firstOrNull()?.path ?: st.customMmprojPath
                st.copy(
                    serverStatus = status,
                    discoveredProjectors = projectors,
                    customMmprojPath = bestPath,
                    isCheckingServer = false,
                )
            }
        }
    }

    fun setCustomMmprojPath(path: String) {
        _uiState.update { it.copy(customMmprojPath = path) }
    }

    fun bindProjector(mmprojPath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingServer = true) }
            val cfg = _uiState.value.config
            val res = client.bindProjector(cfg, mmprojPath, reloadSession = true)
            val status = client.fetchServerStatus(cfg)
            _uiState.update {
                it.copy(
                    serverStatus = status,
                    isCheckingServer = false,
                    toastMessage = res.fold(
                        onSuccess = { it },
                        onFailure = { err -> "Projector bind failed: ${err.message}" },
                    ),
                )
            }
        }
    }

    /** Pushes Fold 6 tuned ctx/checkpoint/image-token values to BigMoeOnEdge and reloads session. */
    fun applyFold6EnginePreset(
        ctxSize: Int,
        ctxCheckpoints: Int,
        imageMaxTokens: Int,
        imageLongEdgePx: Int,
        presetLabel: String,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingServer = true) }
            updateConfig { it.copy(imageMaxLongEdge = imageLongEdgePx) }
            val res = client.applyFold6Config(
                config = _uiState.value.config,
                ctxSize = ctxSize,
                ctxCheckpoints = ctxCheckpoints,
                imageMaxTokens = imageMaxTokens,
                reloadSession = true,
            )
            val status = client.fetchServerStatus(_uiState.value.config)
            _uiState.update {
                it.copy(
                    serverStatus = status,
                    isCheckingServer = false,
                    toastMessage = res.fold(
                        onSuccess = { "$presetLabel applied — BigMoeOnEdge is re-planning with extra Expert Cache" },
                        onFailure = { err -> "Preset failed: ${err.message}" },
                    ),
                )
            }
        }
    }

    fun resetFold6EnginePreset() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingServer = true) }
            val res = client.resetFold6Config(config = _uiState.value.config, reloadSession = true)
            val status = client.fetchServerStatus(_uiState.value.config)
            _uiState.update {
                it.copy(
                    serverStatus = status,
                    isCheckingServer = false,
                    toastMessage = res.fold(
                        onSuccess = { it },
                        onFailure = { err -> "Reset failed: ${err.message}" },
                    ),
                )
            }
        }
    }

    /** Adds picked images or videos into the Studio reference rack and extracts thumbnails/keyframes immediately. */
    fun addReferenceUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = getApplication<Application>().contentResolver
        val newAssets = uris.map { uri ->
            val mime = resolver.getType(uri).orEmpty()
            val kind = when {
                mime.startsWith("video/") -> AssetKind.VIDEO
                mime.startsWith("audio/") -> AssetKind.AUDIO_REF
                else -> AssetKind.IMAGE
            }
            val defaultRole = when (kind) {
                AssetKind.VIDEO -> ReferenceRole.MOTION_CAMERA_REF
                AssetKind.AUDIO_REF -> ReferenceRole.VOICE_TIMBRE
                AssetKind.IMAGE -> ReferenceRole.SUBJECT_IDENTITY
            }
            val defaultRetention = if (kind == AssetKind.AUDIO_REF) {
                RetentionTag.AUDIO_REFERENCE
            } else {
                RetentionTag.FULLY_PRESERVED
            }
            MediaAsset(
                uriString = uri.toString(),
                displayName = mediaProcessor.resolveDisplayName(uri),
                kind = kind,
                role = defaultRole,
                retention = defaultRetention,
                requestedKeyframes = if (kind == AssetKind.VIDEO) 4 else 1,
                isProcessing = kind != AssetKind.AUDIO_REF,
            )
        }

        _uiState.update { state ->
            val merged = state.assets + newAssets
            val recommended = if (state.autoH3Mode) PromptCompiler.recommendH3Mode(merged) else state.h3Mode
            val nextKrea = if (merged.count { it.kind == AssetKind.IMAGE } >= 2) KreaMode.KREA_3_REF_EDIT else state.kreaMode
            state.copy(assets = merged, h3Mode = recommended, kreaMode = nextKrea, errorMessage = null)
        }

        reprocessMediaAssets(targetIds = newAssets.map { it.id }.toSet())
    }

    /** Adds an audio reference placeholder tag (for <Audio N> timbre/copy routing in MiniMax H3). */
    fun addAudioReferenceTag(labelName: String) {
        val clean = labelName.trim().ifEmpty { "Voice / Audio Reference" }
        val asset = MediaAsset(
            uriString = "",
            displayName = clean,
            kind = AssetKind.AUDIO_REF,
            role = ReferenceRole.VOICE_TIMBRE,
            retention = RetentionTag.AUDIO_REFERENCE,
            requestedKeyframes = 0,
            isProcessing = false,
        )
        _uiState.update { state ->
            val merged = state.assets + asset
            val recommended = if (state.autoH3Mode) PromptCompiler.recommendH3Mode(merged) else state.h3Mode
            state.copy(assets = merged, h3Mode = recommended)
        }
    }

    fun removeAsset(assetId: String) {
        _uiState.update { state ->
            val remaining = state.assets.filterNot { it.id == assetId }
            val recommended = if (state.autoH3Mode) PromptCompiler.recommendH3Mode(remaining) else state.h3Mode
            state.copy(assets = remaining, h3Mode = recommended)
        }
    }

    fun updateAssetRole(assetId: String, role: ReferenceRole) {
        _uiState.update { state ->
            val updated = state.assets.map { if (it.id == assetId) it.copy(role = role) else it }
            val recommended = if (state.autoH3Mode) PromptCompiler.recommendH3Mode(updated) else state.h3Mode
            state.copy(assets = updated, h3Mode = recommended)
        }
    }

    fun updateAssetRetention(assetId: String, retention: RetentionTag) {
        _uiState.update { state ->
            state.copy(assets = state.assets.map { if (it.id == assetId) it.copy(retention = retention) else it })
        }
    }

    fun updateAssetIgnoreNotes(assetId: String, notes: String) {
        _uiState.update { state ->
            state.copy(assets = state.assets.map { if (it.id == assetId) it.copy(ignoreNotes = notes) else it })
        }
    }

    fun updateVideoKeyframeCount(assetId: String, count: Int) {
        val clamped = count.coerceIn(2, 6)
        _uiState.update { state ->
            state.copy(
                assets = state.assets.map {
                    if (it.id == assetId) it.copy(requestedKeyframes = clamped, isProcessing = true) else it
                },
            )
        }
        reprocessMediaAssets(targetIds = setOf(assetId))
    }

    /** Re-encodes selected assets (or all visual assets after a resolution change) within the 8-slot budget. */
    fun reprocessAllAssets() {
        val ids = _uiState.value.assets.filter { it.kind != AssetKind.AUDIO_REF }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        _uiState.update { state ->
            state.copy(assets = state.assets.map { if (it.id in ids) it.copy(isProcessing = true) else it })
        }
        reprocessMediaAssets(ids)
    }

    private fun reprocessMediaAssets(targetIds: Set<String>) {
        viewModelScope.launch {
            val snapshot = _uiState.value
            val labels = PromptCompiler.assignReferenceLabels(snapshot.assets)
            val slots = FrameBudgetPlanner.allocateSlots(snapshot.assets, snapshot.config.maxVisionSlots)
            val cfg = snapshot.config

            for (asset in snapshot.assets) {
                if (asset.id !in targetIds || asset.kind == AssetKind.AUDIO_REF) continue
                val label = labels[asset.id] ?: asset.displayName
                val allowedSlots = slots[asset.id] ?: 0
                if (allowedSlots <= 0) {
                    updateSingleAsset(asset.id) {
                        it.copy(
                            frames = emptyList(),
                            isProcessing = false,
                            error = "Exceeds BigMoeOnEdge 8-image turn cap — remove an image or lower video keyframes",
                        )
                    }
                    continue
                }
                val uri = Uri.parse(asset.uriString)
                try {
                    when (asset.kind) {
                        AssetKind.IMAGE -> {
                            val frame = mediaProcessor.processImage(
                                uri = uri,
                                label = label,
                                maxLongEdge = cfg.imageMaxLongEdge,
                                jpegQuality = cfg.jpegQuality,
                            )
                            updateSingleAsset(asset.id) {
                                it.copy(frames = listOf(frame), isProcessing = false, error = null)
                            }
                        }
                        AssetKind.VIDEO -> {
                            val extracted = mediaProcessor.extractVideoKeyframes(
                                uri = uri,
                                videoLabel = label,
                                targetKeyframes = allowedSlots,
                                maxLongEdge = cfg.imageMaxLongEdge,
                                jpegQuality = cfg.jpegQuality,
                            )
                            updateSingleAsset(asset.id) {
                                it.copy(
                                    durationSec = extracted.durationSec,
                                    frames = extracted.frames,
                                    isProcessing = false,
                                    error = null,
                                )
                            }
                        }
                        AssetKind.AUDIO_REF -> Unit
                    }
                } catch (e: Exception) {
                    updateSingleAsset(asset.id) {
                        it.copy(isProcessing = false, error = e.message ?: "Failed to decode media")
                    }
                }
            }
        }
    }

    private fun updateSingleAsset(assetId: String, transform: (MediaAsset) -> MediaAsset) {
        _uiState.update { state ->
            state.copy(assets = state.assets.map { if (it.id == assetId) transform(it) else it })
        }
    }

    private val logTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun clearEngineLogs() {
        _uiState.update { it.copy(engineLogs = emptyList()) }
    }

    private fun appendLog(message: String) {
        val now = System.currentTimeMillis()
        val stamped = "[${LocalTime.now().format(logTimeFmt)}] $message"
        _uiState.update { st ->
            st.copy(
                lastEventEpochMs = now,
                engineLogs = (st.engineLogs + stamped).takeLast(120),
            )
        }
    }

    /** Executes Stage 1 -> Stage 2 -> Stage 3 on local BigMoeOnEdge with KV-prefix reuse. */
    fun runStudioPipeline() {
        if (_uiState.value.isBusy) return
        val snapshot = _uiState.value
        if (snapshot.assets.isEmpty() && snapshot.userIntent.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Add at least one reference image/video or describe your creative intent.") }
            return
        }

        activeRunJob?.cancel()
        activeRunJob = viewModelScope.launch {
            val runStart = System.currentTimeMillis()
            try {
                _uiState.update {
                    it.copy(
                        stage = PipelineStage.INGESTING,
                        errorMessage = null,
                        prefillProgress = PrefillProgress(),
                        stage2Reasoning = "",
                        stage2Assessment = "",
                        stage3Reasoning = "",
                        compiledPrompt = "",
                        validationReport = ValidationReport(),
                        tokensPerSecond = null,
                        lastPromptTokens = 0,
                        lastCompletionTokens = 0,
                        runStartedEpochMs = runStart,
                        decodeStartedEpochMs = 0L,
                        lastEventEpochMs = runStart,
                        livePhase = "Preparing media frames...",
                        liveChunks = 0,
                        liveChars = 0,
                        engineLogs = emptyList(),
                    )
                }

                // Ensure every visual asset has encoded frames respecting the 8-image cap
                val readyAssets = ensureAssetsEncoded(snapshot.assets, snapshot.config)
                val labels = PromptCompiler.assignReferenceLabels(readyAssets)
                val config = _uiState.value.config
                val visualParts = buildInterleavedVisualParts(readyAssets, labels, config.maxVisionSlots)
                val imgCount = visualParts.count { it is ContentPart.ImageDataUri }
                val totalKb = readyAssets.flatMap { it.frames }.sumOf { it.byteSize } / 1024
                appendLog("Stage 1: Ready ($imgCount frame(s), ${totalKb} KB, max ${config.imageMaxLongEdge}px)")

                if (config.singlePassFastMode) {
                    val promptText = PromptCompiler.buildSinglePassText(
                        target = snapshot.target,
                        h3Mode = snapshot.h3Mode,
                        kreaMode = snapshot.kreaMode,
                        durationSec = snapshot.durationSec,
                        shotCountHint = snapshot.shotCountHint,
                        userIntent = snapshot.userIntent,
                        dialogueNotes = snapshot.dialogueNotes,
                        audioNotes = snapshot.audioNotes,
                        assets = readyAssets,
                        labels = labels,
                    )
                    val userParts = visualParts + ContentPart.Text(promptText)
                    val messages = listOf(
                        ChatMessage.text("system", PromptCompiler.STUDIO_SYSTEM_PROMPT),
                        ChatMessage("user", userParts),
                    )
                    _uiState.update {
                        it.copy(
                            stage = PipelineStage.STAGE3_COMPILE,
                            livePhase = "Connecting to BigMoeOnEdge...",
                        )
                    }
                    val maxTok = config.maxTokensStage2 + config.maxTokensStage3
                    appendLog("Fast Pass: POST /v1/chat/completions ($imgCount img, think=${config.stage2Reasoning.apiValue}, max=$maxTok)")

                    val rawContent = StringBuilder()
                    val rawThink = StringBuilder()
                    collectStreamWithLogs(
                        stageTag = "Fast Pass",
                        config = config,
                        messages = messages,
                        reasoningEffort = config.stage2Reasoning,
                        maxTokens = maxTok,
                        onReasoning = { delta ->
                            rawThink.append(delta)
                            _uiState.update { it.copy(stage3Reasoning = rawThink.toString()) }
                        },
                        onContent = { delta ->
                            rawContent.append(delta)
                            val (audit, compiled) = PromptCompiler.splitByDelimiter(
                                rawContent.toString(),
                                "===FINAL_PROMPT===",
                            )
                            _uiState.update {
                                it.copy(
                                    stage2Assessment = audit,
                                    compiledPrompt = compiled,
                                )
                            }
                        },
                    )
                    finalizeCompiledPrompt(snapshot)
                } else {
                    // 2-Pass Pipeline with KV-Prefix Reuse (images prefilled ONLY ONCE!)
                    val stage2Text = PromptCompiler.buildStage2AssessmentText(
                        target = snapshot.target,
                        h3Mode = snapshot.h3Mode,
                        kreaMode = snapshot.kreaMode,
                        durationSec = snapshot.durationSec,
                        userIntent = snapshot.userIntent,
                        dialogueNotes = snapshot.dialogueNotes,
                        audioNotes = snapshot.audioNotes,
                        assets = readyAssets,
                        labels = labels,
                    )
                    val stage2UserMessage = ChatMessage("user", visualParts + ContentPart.Text(stage2Text))
                    val stage2Messages = listOf(
                        ChatMessage.text("system", PromptCompiler.STUDIO_SYSTEM_PROMPT),
                        stage2UserMessage,
                    )

                    _uiState.update {
                        it.copy(
                            stage = PipelineStage.STAGE2_ASSESSMENT,
                            livePhase = "Sending frames to BigMoeOnEdge...",
                        )
                    }
                    appendLog("Stage 2: POST /v1/chat/completions ($imgCount img, think=${config.stage2Reasoning.apiValue}, max=${config.maxTokensStage2})")
                    val s2Content = StringBuilder()
                    val s2Think = StringBuilder()
                    collectStreamWithLogs(
                        stageTag = "Stage 2",
                        config = config,
                        messages = stage2Messages,
                        reasoningEffort = config.stage2Reasoning,
                        maxTokens = config.maxTokensStage2,
                        onReasoning = { delta ->
                            s2Think.append(delta)
                            _uiState.update { it.copy(stage2Reasoning = s2Think.toString()) }
                        },
                        onContent = { delta ->
                            s2Content.append(delta)
                            _uiState.update { it.copy(stage2Assessment = s2Content.toString()) }
                        },
                    )

                    // Stage 3 continues the exact same prefix so BigMoeOnEdge reuses the vision KV cache!
                    val stage3Text = PromptCompiler.buildStage3CompileText(
                        target = snapshot.target,
                        h3Mode = snapshot.h3Mode,
                        kreaMode = snapshot.kreaMode,
                        durationSec = snapshot.durationSec,
                        shotCountHint = snapshot.shotCountHint,
                        userIntent = snapshot.userIntent,
                        dialogueNotes = snapshot.dialogueNotes,
                        audioNotes = snapshot.audioNotes,
                        assets = readyAssets,
                        labels = labels,
                    )
                    val stage3Messages = stage2Messages + listOf(
                        ChatMessage.text("assistant", s2Content.toString().trim()),
                        ChatMessage.text("user", stage3Text),
                    )

                    _uiState.update {
                        it.copy(
                            stage = PipelineStage.STAGE3_COMPILE,
                            prefillProgress = PrefillProgress(),
                            decodeStartedEpochMs = 0L,
                            livePhase = "Reusing KV cache for Stage 3...",
                            liveChunks = 0,
                            liveChars = 0,
                        )
                    }
                    appendLog("Stage 3: POST /v1/chat/completions (KV prefix reuse, think=${config.stage3Reasoning.apiValue}, max=${config.maxTokensStage3})")
                    val s3Content = StringBuilder()
                    val s3Think = StringBuilder()
                    collectStreamWithLogs(
                        stageTag = "Stage 3",
                        config = config,
                        messages = stage3Messages,
                        reasoningEffort = config.stage3Reasoning,
                        maxTokens = config.maxTokensStage3,
                        onReasoning = { delta ->
                            s3Think.append(delta)
                            _uiState.update { it.copy(stage3Reasoning = s3Think.toString()) }
                        },
                        onContent = { delta ->
                            s3Content.append(delta)
                            _uiState.update {
                                it.copy(compiledPrompt = PromptCompiler.stripMarkdownFence(s3Content.toString()))
                            }
                        },
                    )
                    finalizeCompiledPrompt(snapshot)
                }
            } catch (_: CancellationException) {
                appendLog("Cancelled by user")
                _uiState.update {
                    it.copy(
                        stage = PipelineStage.IDLE,
                        livePhase = "Stopped",
                        toastMessage = "Generation stopped",
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Inference error on BigMoeOnEdge"
                appendLog("ERROR: $msg")
                _uiState.update {
                    it.copy(
                        stage = PipelineStage.ERROR,
                        livePhase = "Error",
                        errorMessage = msg,
                    )
                }
            }
        }
    }

    private suspend fun collectStreamWithLogs(
        stageTag: String,
        config: EngineConfig,
        messages: List<ChatMessage>,
        reasoningEffort: com.lokal.studio.model.ReasoningEffort,
        maxTokens: Int,
        onReasoning: (String) -> Unit,
        onContent: (String) -> Unit,
    ) {
        var prefillStartedLogged = false
        var prefillDoneLogged = false
        var thinkingLogged = false
        var outputLogged = false
        var decodeStartMs = 0L
        var chunks = 0
        var chars = 0
        var lastFinishReason: String? = null

        client.streamChatCompletion(
            config = config,
            messages = messages,
            reasoningEffort = reasoningEffort,
            maxTokens = maxTokens,
        ).collect { ev ->
            val now = System.currentTimeMillis()
            when (ev) {
                is StreamEvent.HttpConnected -> {
                    appendLog("$stageTag: Stream connected (HTTP ${ev.code}, ${ev.latencyMs}ms)")
                    _uiState.update {
                        it.copy(
                            lastEventEpochMs = now,
                            livePhase = "Prefilling vision + prompt on Fold 6...",
                        )
                    }
                }
                is StreamEvent.Prefill -> {
                    val p = ev.progress
                    if (!prefillStartedLogged && p.total > 0) {
                        prefillStartedLogged = true
                        appendLog("$stageTag: Prefill started (${p.total} tokens, ${p.cache} cached)")
                    }
                    if (!prefillDoneLogged && p.total > 0 && p.fraction >= 1f) {
                        prefillDoneLogged = true
                        val sec = String.format(Locale.US, "%.1fs", p.timeMs / 1000.0)
                        appendLog("$stageTag: Prefill complete ${p.cache + p.processed}/${p.total} (${p.cacheHitPercent}% KV hit, $sec)")
                    }
                    _uiState.update {
                        it.copy(
                            prefillProgress = p,
                            lastEventEpochMs = now,
                            livePhase = if (p.fraction < 1f) {
                                "Prefilling ${p.cache + p.processed}/${p.total} tokens..."
                            } else {
                                "Prefill done — starting decode..."
                            },
                        )
                    }
                }
                is StreamEvent.ReasoningDelta -> {
                    if (decodeStartMs == 0L) decodeStartMs = now
                    chunks++
                    chars += ev.text.length
                    if (!thinkingLogged) {
                        thinkingLogged = true
                        appendLog("$stageTag: Thinking started (streaming reasoning)")
                    } else if (chunks % 30 == 0) {
                        val sec = ((now - decodeStartMs) / 1000.0).coerceAtLeast(0.1)
                        val estTps = String.format(Locale.US, "%.1f", (chars / 4.0) / sec)
                        appendLog("$stageTag: Thinking... $chars chars (~$estTps tok/s)")
                    }
                    val liveTps = computeLiveTps(decodeStartMs, now, chars)
                    onReasoning(ev.text)
                    _uiState.update {
                        it.copy(
                            decodeStartedEpochMs = decodeStartMs,
                            lastEventEpochMs = now,
                            livePhase = "Thinking · $chars chars",
                            liveChunks = chunks,
                            liveChars = chars,
                            tokensPerSecond = liveTps ?: it.tokensPerSecond,
                        )
                    }
                }
                is StreamEvent.ContentDelta -> {
                    if (decodeStartMs == 0L) decodeStartMs = now
                    chunks++
                    chars += ev.text.length
                    if (!outputLogged) {
                        outputLogged = true
                        appendLog("$stageTag: Streaming output text...")
                    } else if (chunks % 30 == 0) {
                        val sec = ((now - decodeStartMs) / 1000.0).coerceAtLeast(0.1)
                        val estTps = String.format(Locale.US, "%.1f", (chars / 4.0) / sec)
                        appendLog("$stageTag: Streaming output... $chars chars (~$estTps tok/s)")
                    }
                    val liveTps = computeLiveTps(decodeStartMs, now, chars)
                    onContent(ev.text)
                    _uiState.update {
                        it.copy(
                            decodeStartedEpochMs = decodeStartMs,
                            lastEventEpochMs = now,
                            livePhase = "Streaming output · $chars chars",
                            liveChunks = chunks,
                            liveChars = chars,
                            tokensPerSecond = liveTps ?: it.tokensPerSecond,
                        )
                    }
                }
                is StreamEvent.Finish -> {
                    lastFinishReason = ev.reason
                }
                is StreamEvent.UsageStats -> {
                    val tpsText = ev.tokensPerSecond?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "n/a"
                    val reasonNote = lastFinishReason?.let { ", finish=$it" }.orEmpty()
                    appendLog("$stageTag: Done (${ev.promptTokens} in / ${ev.completionTokens} out, $tpsText$reasonNote)")
                    _uiState.update {
                        it.copy(
                            lastEventEpochMs = now,
                            lastPromptTokens = ev.promptTokens,
                            lastCompletionTokens = ev.completionTokens,
                            tokensPerSecond = ev.tokensPerSecond ?: it.tokensPerSecond,
                        )
                    }
                }
                StreamEvent.Done -> {
                    if (lastFinishReason != null) {
                        _uiState.update { it.copy(lastEventEpochMs = now) }
                    }
                }
            }
        }
    }

    private fun computeLiveTps(decodeStartMs: Long, nowMs: Long, totalChars: Int): Double? {
        if (decodeStartMs <= 0L || totalChars < 8) return null
        val elapsedSec = (nowMs - decodeStartMs) / 1000.0
        if (elapsedSec < 0.8) return null
        // ~4 characters per token on English/structured prompts gives a smooth live readout until server timings arrive
        return (totalChars / 4.0) / elapsedSec
    }

    private fun finalizeCompiledPrompt(snapshot: StudioUiState) {
        _uiState.update { state ->
            val cleaned = PromptCompiler.stripMarkdownFence(state.compiledPrompt)
            val report = PromptValidator.validate(
                cleaned,
                snapshot.target,
                snapshot.h3Mode,
                snapshot.kreaMode,
                snapshot.durationSec,
            )
            state.copy(
                stage = PipelineStage.COMPLETED,
                livePhase = "Completed (${cleaned.length} chars)",
                compiledPrompt = cleaned,
                validationReport = report,
                qaOriginalPrompt = state.qaOriginalPrompt.ifBlank { cleaned },
            )
        }
        appendLog("Pipeline complete — prompt ready")
    }

    /** Adds generated H3/Krea render image(s) or video clip(s) into the Stage 4 QA tray. */
    fun addQaGeneratedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = getApplication<Application>().contentResolver
        val added = uris.map { uri ->
            val mime = resolver.getType(uri).orEmpty()
            val kind = if (mime.startsWith("video/")) AssetKind.VIDEO else AssetKind.IMAGE
            MediaAsset(
                uriString = uri.toString(),
                displayName = mediaProcessor.resolveDisplayName(uri),
                kind = kind,
                requestedKeyframes = if (kind == AssetKind.VIDEO) 3 else 1,
                isProcessing = true,
            )
        }
        _uiState.update { it.copy(qaGeneratedAssets = it.qaGeneratedAssets + added) }

        viewModelScope.launch {
            val cfg = _uiState.value.config
            for (asset in added) {
                val uri = Uri.parse(asset.uriString)
                try {
                    val processed = if (asset.kind == AssetKind.VIDEO) {
                        val res = mediaProcessor.extractVideoKeyframes(
                            uri = uri,
                            videoLabel = "Generated Render",
                            targetKeyframes = 3,
                            maxLongEdge = cfg.imageMaxLongEdge,
                            jpegQuality = cfg.jpegQuality,
                        )
                        asset.copy(durationSec = res.durationSec, frames = res.frames, isProcessing = false)
                    } else {
                        val frame = mediaProcessor.processImage(
                            uri = uri,
                            label = "Generated Render",
                            maxLongEdge = cfg.imageMaxLongEdge,
                            jpegQuality = cfg.jpegQuality,
                        )
                        asset.copy(frames = listOf(frame), isProcessing = false)
                    }
                    _uiState.update { st ->
                        st.copy(qaGeneratedAssets = st.qaGeneratedAssets.map { if (it.id == asset.id) processed else it })
                    }
                } catch (e: Exception) {
                    _uiState.update { st ->
                        st.copy(
                            qaGeneratedAssets = st.qaGeneratedAssets.map {
                                if (it.id == asset.id) it.copy(isProcessing = false, error = e.message) else it
                            },
                        )
                    }
                }
            }
        }
    }

    fun removeQaGeneratedAsset(id: String) {
        _uiState.update { it.copy(qaGeneratedAssets = it.qaGeneratedAssets.filterNot { a -> a.id == id }) }
    }

    /** Executes Stage 4 Closed-Loop QA: compares original references side-by-side against generated renders. */
    fun runClosedLoopQa() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return
        if (snapshot.qaGeneratedAssets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Attach a generated H3 video or Krea image to audit.") }
            return
        }
        val basePrompt = snapshot.qaOriginalPrompt.ifBlank { snapshot.compiledPrompt }
        if (basePrompt.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste or compile a v1 prompt before running QA.") }
            return
        }

        activeRunJob?.cancel()
        activeRunJob = viewModelScope.launch {
            val runStart = System.currentTimeMillis()
            try {
                _uiState.update {
                    it.copy(
                        isRunningQa = true,
                        stage = PipelineStage.STAGE4_QA,
                        errorMessage = null,
                        prefillProgress = PrefillProgress(),
                        qaReasoning = "",
                        qaAuditText = "",
                        qaPatchedPrompt = "",
                        qaValidationReport = ValidationReport(),
                        tokensPerSecond = null,
                        runStartedEpochMs = runStart,
                        decodeStartedEpochMs = 0L,
                        lastEventEpochMs = runStart,
                        livePhase = "Preparing Stage 4 QA comparison...",
                        liveChunks = 0,
                        liveChars = 0,
                        engineLogs = emptyList(),
                    )
                }

                val cfg = _uiState.value.config
                val refBudget = (cfg.maxVisionSlots / 2).coerceAtLeast(2)
                val genBudget = (cfg.maxVisionSlots - refBudget).coerceAtLeast(2)

                val refLabels = PromptCompiler.assignReferenceLabels(snapshot.assets)
                val refParts = buildInterleavedVisualParts(
                    assets = snapshot.assets,
                    labels = refLabels,
                    maxImages = refBudget,
                    prefixTag = "ORIGINAL REFERENCE",
                )
                val genLabels = snapshot.qaGeneratedAssets.mapIndexed { idx, a -> a.id to "Render ${idx + 1}" }.toMap()
                val genParts = buildInterleavedVisualParts(
                    assets = snapshot.qaGeneratedAssets,
                    labels = genLabels,
                    maxImages = genBudget,
                    prefixTag = "GENERATED OUTPUT",
                )

                val qaText = PromptCompiler.buildStage4QaText(
                    target = snapshot.target,
                    h3Mode = snapshot.h3Mode,
                    kreaMode = snapshot.kreaMode,
                    durationSec = snapshot.durationSec,
                    originalPrompt = basePrompt,
                    userComplaints = snapshot.qaUserComplaints,
                )

                val messages = listOf(
                    ChatMessage.text("system", PromptCompiler.STUDIO_SYSTEM_PROMPT),
                    ChatMessage("user", refParts + genParts + ContentPart.Text(qaText)),
                )
                val totalImg = (refParts + genParts).count { it is ContentPart.ImageDataUri }
                val maxTok = cfg.maxTokensStage2 + cfg.maxTokensStage3
                appendLog("Stage 4 QA: POST /v1/chat/completions ($totalImg img, think=${cfg.stage3Reasoning.apiValue}, max=$maxTok)")

                val rawContent = StringBuilder()
                val rawThink = StringBuilder()
                collectStreamWithLogs(
                    stageTag = "Stage 4 QA",
                    config = cfg,
                    messages = messages,
                    reasoningEffort = cfg.stage3Reasoning,
                    maxTokens = maxTok,
                    onReasoning = { delta ->
                        rawThink.append(delta)
                        _uiState.update { it.copy(qaReasoning = rawThink.toString()) }
                    },
                    onContent = { delta ->
                        rawContent.append(delta)
                        val (audit, patched) = PromptCompiler.splitByDelimiter(
                            rawContent.toString(),
                            "===PATCHED_V2_PROMPT===",
                        )
                        _uiState.update {
                            it.copy(qaAuditText = audit, qaPatchedPrompt = patched)
                        }
                    },
                )

                _uiState.update { st ->
                    val patched = PromptCompiler.stripMarkdownFence(st.qaPatchedPrompt)
                    val report = PromptValidator.validate(
                        patched,
                        snapshot.target,
                        snapshot.h3Mode,
                        snapshot.kreaMode,
                        snapshot.durationSec,
                    )
                    st.copy(
                        isRunningQa = false,
                        stage = PipelineStage.COMPLETED,
                        livePhase = "QA complete",
                        qaPatchedPrompt = patched,
                        qaValidationReport = report,
                    )
                }
                appendLog("Stage 4 QA complete — v2 patch ready")
            } catch (_: CancellationException) {
                appendLog("Stage 4 QA cancelled by user")
                _uiState.update {
                    it.copy(
                        isRunningQa = false,
                        stage = PipelineStage.IDLE,
                        livePhase = "Stopped",
                        toastMessage = "QA stopped",
                    )
                }
            } catch (e: Exception) {
                val msg = e.message ?: "QA audit failed"
                appendLog("QA ERROR: $msg")
                _uiState.update {
                    it.copy(
                        isRunningQa = false,
                        stage = PipelineStage.ERROR,
                        livePhase = "Error",
                        errorMessage = msg,
                    )
                }
            }
        }
    }

    fun stopActiveRun() {
        activeRunJob?.cancel()
        activeRunJob = null
        appendLog("Stopping generation (/api/cancel)...")
        viewModelScope.launch {
            client.cancelActiveGeneration(_uiState.value.config)
        }
        _uiState.update { it.copy(stage = PipelineStage.IDLE, isRunningQa = false, livePhase = "Stopped") }
    }

    /** Phase 2 Winner Dataset Logging: persists current verified session to lokal_winners.jsonl. */
    fun saveCurrentAsWinner(useQaPatched: Boolean = false) {
        val st = _uiState.value
        val finalPrompt = if (useQaPatched && st.qaPatchedPrompt.isNotBlank()) {
            st.qaPatchedPrompt
        } else {
            st.compiledPrompt
        }
        if (finalPrompt.isBlank()) {
            _uiState.update { it.copy(toastMessage = "Compile a prompt before saving to dataset") }
            return
        }
        val modeCode = if (st.target == PromptTarget.MINIMAX_H3_VIDEO) st.h3Mode.code else st.kreaMode.code
        val record = PromptSessionRecord(
            createdAtIso = Instant.now().toString(),
            target = st.target,
            modeCode = modeCode,
            durationSec = st.durationSec,
            userIntent = st.userIntent,
            referenceManifest = PromptCompiler.buildReferenceManifest(st.assets),
            stage2Assessment = st.stage2Assessment,
            compiledPrompt = st.compiledPrompt.ifBlank { finalPrompt },
            qaAudit = st.qaAuditText,
            qaPatchedPrompt = st.qaPatchedPrompt,
            modelName = st.serverStatus.modelName,
        )
        viewModelScope.launch {
            winnerLogger.append(record)
            val updated = winnerLogger.readAll()
            _uiState.update {
                it.copy(
                    savedWinners = updated,
                    toastMessage = "Saved winner #${updated.size} to lokal_winners.jsonl",
                )
            }
        }
    }

    fun deleteWinner(id: String) {
        viewModelScope.launch {
            winnerLogger.deleteById(id)
            _uiState.update { it.copy(savedWinners = winnerLogger.readAll()) }
        }
    }

    fun loadWinnerIntoStudio(record: PromptSessionRecord) {
        _uiState.update { st ->
            val h3 = H3Mode.entries.firstOrNull { it.code == record.modeCode } ?: st.h3Mode
            val krea = KreaMode.entries.firstOrNull { it.code == record.modeCode } ?: st.kreaMode
            st.copy(
                activeTab = StudioTab.STUDIO,
                target = record.target,
                h3Mode = h3,
                kreaMode = krea,
                durationSec = record.durationSec,
                userIntent = record.userIntent,
                stage2Assessment = record.stage2Assessment,
                compiledPrompt = record.qaPatchedPrompt.ifBlank { record.compiledPrompt },
                validationReport = PromptValidator.validate(
                    record.qaPatchedPrompt.ifBlank { record.compiledPrompt },
                    record.target,
                    h3,
                    krea,
                    record.durationSec,
                ),
                toastMessage = "Loaded saved prompt into Studio",
            )
        }
    }

    fun getDatasetExportUri(): Uri? = winnerLogger.exportShareUri(getApplication())

    fun getDatasetFilePath(): String = winnerLogger.filePath()

    private suspend fun ensureAssetsEncoded(assets: List<MediaAsset>, cfg: EngineConfig): List<MediaAsset> {
        val labels = PromptCompiler.assignReferenceLabels(assets)
        val slots = FrameBudgetPlanner.allocateSlots(assets, cfg.maxVisionSlots)
        val result = ArrayList<MediaAsset>(assets.size)

        for (asset in assets) {
            if (asset.kind == AssetKind.AUDIO_REF) {
                result += asset
                continue
            }
            val allowed = slots[asset.id] ?: 0
            if (allowed <= 0) {
                result += asset.copy(frames = emptyList())
                continue
            }
            if (asset.frames.isNotEmpty() && asset.frames.size <= allowed) {
                result += asset
                continue
            }
            val uri = Uri.parse(asset.uriString)
            val label = labels[asset.id] ?: asset.displayName
            val updated = if (asset.kind == AssetKind.IMAGE) {
                val frame = mediaProcessor.processImage(uri, label, cfg.imageMaxLongEdge, cfg.jpegQuality)
                asset.copy(frames = listOf(frame), isProcessing = false, error = null)
            } else {
                val extracted = mediaProcessor.extractVideoKeyframes(
                    uri = uri,
                    videoLabel = label,
                    targetKeyframes = allowed,
                    maxLongEdge = cfg.imageMaxLongEdge,
                    jpegQuality = cfg.jpegQuality,
                )
                asset.copy(
                    durationSec = extracted.durationSec,
                    frames = extracted.frames,
                    isProcessing = false,
                    error = null,
                )
            }
            result += updated
        }

        _uiState.update { it.copy(assets = result) }
        return result
    }

    private fun buildInterleavedVisualParts(
        assets: List<MediaAsset>,
        labels: Map<String, String>,
        maxImages: Int,
        prefixTag: String = "REFERENCE",
    ): List<ContentPart> {
        val parts = mutableListOf<ContentPart>()
        var emittedImages = 0
        for (asset in assets) {
            if (asset.kind == AssetKind.AUDIO_REF) continue
            val label = labels[asset.id] ?: asset.displayName
            for (frame in asset.frames) {
                if (emittedImages >= maxImages) break
                val tsSuffix = frame.timestampSec?.let { " @ ${PromptCompiler.formatClock(it)}" } ?: ""
                val header = "[$prefixTag $label (${asset.role.label})$tsSuffix — ${frame.label}]"
                parts += ContentPart.Text(header)
                parts += ContentPart.ImageDataUri(frame.dataUri)
                emittedImages++
            }
        }
        return parts
    }
}
