package com.lokal.studio.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lokal.studio.model.H3Mode
import com.lokal.studio.model.KreaMode
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.StudioTab
import com.lokal.studio.prompts.PromptCompiler
import com.lokal.studio.ui.components.CollapsibleThinkingPanel
import com.lokal.studio.ui.components.MediaAssetCard
import com.lokal.studio.ui.components.PrefillTelemetryCard
import com.lokal.studio.ui.components.ValidationBadgePanel
import com.lokal.studio.ui.components.VisionBudgetBar
import com.lokal.studio.ui.theme.MonoPromptStyle
import com.lokal.studio.ui.theme.StudioColors
import com.lokal.studio.viewmodel.StudioUiState
import com.lokal.studio.viewmodel.StudioViewModel

@Composable
fun StudioScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    isExpandedFoldable: Boolean,
    onPickMedia: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    if (isExpandedFoldable) {
        // Galaxy Z Fold 6 unfolded dual-pane Pro Studio
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                InputControlsPane(
                    state = state,
                    viewModel = viewModel,
                    onPickMedia = onPickMedia,
                )
                Spacer(Modifier.height(16.dp))
            }
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutputResultsPane(
                    state = state,
                    viewModel = viewModel,
                    onShowMessage = onShowMessage,
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        // Galaxy Z Fold 6 folded cover-screen single-pane flow
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            InputControlsPane(
                state = state,
                viewModel = viewModel,
                onPickMedia = onPickMedia,
            )
            OutputResultsPane(
                state = state,
                viewModel = viewModel,
                onShowMessage = onShowMessage,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputControlsPane(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onPickMedia: () -> Unit,
) {
    // 1. Target & Mode card
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "TARGET GENERATOR",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PromptTarget.entries.forEach { target ->
                    FilterChip(
                        selected = state.target == target,
                        onClick = { viewModel.setTarget(target) },
                        label = { Text(target.label, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioColors.AmberDim,
                            selectedLabelColor = StudioColors.Amber,
                        ),
                    )
                }
            }

            if (state.target == PromptTarget.MINIMAX_H3_VIDEO) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    H3Mode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.h3Mode == mode,
                            onClick = { viewModel.setH3Mode(mode) },
                            label = {
                                Text(
                                    "${mode.code} · ${mode.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioColors.CyanDim,
                                selectedLabelColor = StudioColors.Cyan,
                            ),
                        )
                    }
                }
                Text(
                    text = state.h3Mode.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )

                // Duration + Shot count controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Length: ${PromptCompiler.formatSeconds(state.durationSec)}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.Amber,
                    )
                    Slider(
                        value = state.durationSec.toFloat(),
                        onValueChange = { viewModel.setDurationSec(it.toInt().toDouble()) },
                        valueRange = 4f..15f,
                        steps = 10,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Shots:",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.TextSecondary,
                    )
                    (1..4).forEach { count ->
                        FilterChip(
                            selected = state.shotCountHint == count,
                            onClick = { viewModel.setShotCountHint(count) },
                            label = { Text("$count", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KreaMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.kreaMode == mode,
                            onClick = { viewModel.setKreaMode(mode) },
                            label = { Text("${mode.code} · ${mode.label}", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioColors.CyanDim,
                                selectedLabelColor = StudioColors.Cyan,
                            ),
                        )
                    }
                }
                Text(
                    text = state.kreaMode.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            }
        }
    }

    // 2. Stage 1: Visual & Video Reference Rack
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "STAGE 1 · REFERENCES (IMAGES / VIDEO)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                )
                Text(
                    text = "${state.config.imageMaxLongEdge}px",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.Cyan,
                )
            }

            VisionBudgetBar(
                usedSlots = state.usedVisionSlots,
                maxSlots = state.config.maxVisionSlots,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPickMedia,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Add Media", maxLines = 1)
                }
                if (state.target == PromptTarget.MINIMAX_H3_VIDEO) {
                    OutlinedButton(
                        onClick = { viewModel.addAudioReferenceTag("Voice / Audio Track") },
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("+Audio")
                    }
                }
            }

            if (state.assets.isEmpty()) {
                Text(
                    text = "Attach character/scene photos or video clips. Videos auto-extract smart keyframes on-device using Snapdragon hardware decoding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                val labels = state.assignedLabels
                val slots = state.allocatedSlots
                state.assets.forEach { asset ->
                    MediaAssetCard(
                        asset = asset,
                        assignedLabel = labels[asset.id] ?: "<Ref>",
                        allocatedSlots = slots[asset.id] ?: 0,
                        onRoleChange = { viewModel.updateAssetRole(asset.id, it) },
                        onRetentionChange = { viewModel.updateAssetRetention(asset.id, it) },
                        onIgnoreChange = { viewModel.updateAssetIgnoreNotes(asset.id, it) },
                        onKeyframeCountChange = { viewModel.updateVideoKeyframeCount(asset.id, it) },
                        onRemove = { viewModel.removeAsset(asset.id) },
                    )
                }
            }
        }
    }

    // 3. Creative Intent, Dialogue, & Soundscape
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "SCENE INTENT & AUDIO",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
            )
            OutlinedTextField(
                value = state.userIntent,
                onValueChange = viewModel::setUserIntent,
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                label = { Text("What happens in the shot / edit?") },
                placeholder = {
                    Text("e.g. Subject walks toward the rain-streaked window, pauses, turns toward camera as neon light reflects on jacket...")
                },
            )

            if (state.target == PromptTarget.MINIMAX_H3_VIDEO) {
                OutlinedTextField(
                    value = state.dialogueNotes,
                    onValueChange = viewModel::setDialogueNotes,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 3,
                    label = { Text("Verbatim Dialogue / Lyrics (optional)") },
                    placeholder = { Text("e.g. (S1) [English] Wait — did you hear that?") },
                )
                OutlinedTextField(
                    value = state.audioNotes,
                    onValueChange = viewModel::setAudioNotes,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Soundscape / Score Preference (optional)") },
                    placeholder = { Text("e.g. Rain + subway rumble, no background music (N/A)") },
                )
            }
        }
    }

    // Primary Run / Stop CTA
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.isBusy) {
            Button(
                onClick = viewModel::stopActiveRun,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Rose),
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Stop Generation")
            }
        } else {
            Button(
                onClick = viewModel::runStudioPipeline,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Amber),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(
                    if (state.config.singlePassFastMode) {
                        "Fast Audit + Compile (${if (state.target == PromptTarget.MINIMAX_H3_VIDEO) state.h3Mode.code else state.kreaMode.code})"
                    } else {
                        "Run Stage 2 Audit → Stage 3 Compile"
                    },
                )
            }
        }
    }
}

@Composable
private fun OutputResultsPane(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current

    PrefillTelemetryCard(
        stage = state.stage,
        prefill = state.prefillProgress,
        tokensPerSecond = state.tokensPerSecond,
        promptTokens = state.lastPromptTokens,
        completionTokens = state.lastCompletionTokens,
        livePhase = state.livePhase,
        runStartedEpochMs = state.runStartedEpochMs,
        lastEventEpochMs = state.lastEventEpochMs,
        engineLogs = state.engineLogs,
        onCopyLogs = { logsText ->
            copyToClipboard(context, "Lokal Engine Log", logsText)
            onShowMessage("Copied engine log to clipboard")
        },
    )

    if (state.errorMessage != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = StudioColors.RoseDim,
            border = BorderStroke(1.dp, StudioColors.Rose.copy(alpha = 0.5f)),
        ) {
            Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFECDD3),
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    // Stage 3 Compiled Prompt (Hero Output)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "STAGE 3 · COMPILED PROMPT",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.Amber,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, "Lokal Prompt", state.compiledPrompt)
                            onShowMessage("Copied prompt to clipboard")
                        },
                        enabled = state.compiledPrompt.isNotBlank(),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { viewModel.saveCurrentAsWinner(useQaPatched = false) },
                        enabled = state.compiledPrompt.isNotBlank(),
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Save", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            ValidationBadgePanel(report = state.validationReport)

            CollapsibleThinkingPanel(
                title = "Stage 3 Reasoning Trace",
                reasoningText = state.stage3Reasoning,
                isStreaming = state.stage == com.lokal.studio.model.PipelineStage.STAGE3_COMPILE &&
                    state.compiledPrompt.isBlank(),
            )

            if (state.compiledPrompt.isBlank()) {
                Text(
                    text = "Your compiled ${if (state.target == PromptTarget.MINIMAX_H3_VIDEO) "MiniMax H3 (${state.h3Mode.code})" else state.kreaMode.code} prompt will stream live here from Qwen4-35B-A3B on your Fold 6.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                SelectionContainer {
                    Text(
                        text = state.compiledPrompt,
                        style = MonoPromptStyle,
                    )
                }
                OutlinedButton(
                    onClick = {
                        viewModel.setQaOriginalPrompt(state.compiledPrompt)
                        viewModel.selectTab(StudioTab.QA)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Send to Stage 4 Closed-Loop QA")
                }
            }
        }
    }

    // Stage 2 Visual Assessment Audit
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "STAGE 2 · VISUAL & MOTION AUDIT",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.Cyan,
            )
            CollapsibleThinkingPanel(
                title = "Stage 2 Reasoning Trace",
                reasoningText = state.stage2Reasoning,
                isStreaming = state.stage == com.lokal.studio.model.PipelineStage.STAGE2_ASSESSMENT &&
                    state.stage2Assessment.isBlank(),
            )
            if (state.stage2Assessment.isBlank()) {
                Text(
                    text = "Subject invariants, camera/light telemetry, video motion breakdown, and reference conflict resolution appear here before compilation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                SelectionContainer {
                    Text(
                        text = state.stage2Assessment,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextPrimary,
                    )
                }
            }
        }
    }
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
