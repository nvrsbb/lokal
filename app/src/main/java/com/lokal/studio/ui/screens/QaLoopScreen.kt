package com.lokal.studio.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lokal.studio.ui.components.CollapsibleThinkingPanel
import com.lokal.studio.ui.components.FrameThumbnail
import com.lokal.studio.ui.components.PrefillTelemetryCard
import com.lokal.studio.ui.components.ValidationBadgePanel
import com.lokal.studio.ui.theme.MonoPromptStyle
import com.lokal.studio.ui.theme.StudioColors
import com.lokal.studio.viewmodel.StudioUiState
import com.lokal.studio.viewmodel.StudioViewModel

@Composable
fun QaLoopScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    isExpandedFoldable: Boolean,
    onPickGeneratedMedia: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    if (isExpandedFoldable) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.46f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QaInputsPane(state, viewModel, onPickGeneratedMedia)
                Spacer(Modifier.height(16.dp))
            }
            Column(
                modifier = Modifier
                    .weight(0.54f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QaOutputsPane(state, viewModel, onShowMessage)
                Spacer(Modifier.height(16.dp))
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QaInputsPane(state, viewModel, onPickGeneratedMedia)
            QaOutputsPane(state, viewModel, onShowMessage)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun QaInputsPane(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onPickGeneratedMedia: () -> Unit,
) {
    // Original references carried over from Studio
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
                text = "ORIGINAL REFERENCES (FROM STUDIO)",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
            )
            val allRefFrames = state.assets.flatMap { it.frames }
            if (allRefFrames.isEmpty()) {
                Text(
                    text = "No reference frames loaded in Studio yet — add original references in the Studio tab for side-by-side drift comparison.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allRefFrames.take(4).forEach { frame ->
                        FrameThumbnail(
                            frame = frame,
                            modifier = Modifier.size(width = 88.dp, height = 58.dp),
                        )
                    }
                }
            }
        }
    }

    // Generated H3 / Krea render to audit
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
                text = "GENERATED H3 / KREA OUTPUT TO AUDIT",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.Cyan,
            )
            OutlinedButton(
                onClick = onPickGeneratedMedia,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Attach Generated Render (Image or Video)")
            }

            state.qaGeneratedAssets.forEach { asset ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = StudioColors.SurfaceElevated,
                    border = BorderStroke(1.dp, StudioColors.Border),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (asset.isProcessing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = StudioColors.Cyan,
                                )
                            }
                            IconButton(
                                onClick = { viewModel.removeQaGeneratedAsset(asset.id) },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(15.dp))
                            }
                        }
                        if (asset.frames.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                asset.frames.forEach { frame ->
                                    FrameThumbnail(
                                        frame = frame,
                                        modifier = Modifier.size(width = 88.dp, height = 58.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = state.qaOriginalPrompt,
                onValueChange = viewModel::setQaOriginalPrompt,
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                label = { Text("Original v1 Prompt") },
            )
            OutlinedTextField(
                value = state.qaUserComplaints,
                onValueChange = viewModel::setQaUserComplaints,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
                label = { Text("Known Glitches / Drift Notes (optional)") },
                placeholder = { Text("e.g. Face aged slightly in shot 2, coat clipped through sleeve, unwanted ring on left hand") },
            )
        }
    }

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
            Text("Stop QA Audit")
        }
    } else {
        Button(
            onClick = viewModel::runClosedLoopQa,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Cyan),
        ) {
            Icon(Icons.Default.Compare, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Run Stage 4 Drift Audit → Patch v2")
        }
    }
}

@Composable
private fun QaOutputsPane(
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
            copyToClipboard(context, "Lokal QA Engine Log", logsText)
            onShowMessage("Copied engine log to clipboard")
        },
    )

    // Patched v2 Prompt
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
                    text = "PATCHED V2 PROMPT",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.Emerald,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, "Patched v2 Prompt", state.qaPatchedPrompt)
                            onShowMessage("Copied v2 prompt to clipboard")
                        },
                        enabled = state.qaPatchedPrompt.isNotBlank(),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Copy v2", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = { viewModel.saveCurrentAsWinner(useQaPatched = true) },
                        enabled = state.qaPatchedPrompt.isNotBlank(),
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Save", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            ValidationBadgePanel(report = state.qaValidationReport)

            CollapsibleThinkingPanel(
                title = "Stage 4 QA Reasoning",
                reasoningText = state.qaReasoning,
                isStreaming = state.isRunningQa && state.qaAuditText.isBlank(),
            )

            if (state.qaPatchedPrompt.isBlank()) {
                Text(
                    text = "Attach a rendered MiniMax H3 clip or Krea image and run Stage 4 QA to score drift and auto-compile a surgically patched v2 prompt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                SelectionContainer {
                    Text(text = state.qaPatchedPrompt, style = MonoPromptStyle)
                }
            }
        }
    }

    // Drift Scorecard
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
                text = "SIDE-BY-SIDE DRIFT SCORECARD",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.Amber,
            )
            if (state.qaAuditText.isBlank()) {
                Text(
                    text = "Identity, wardrobe, lighting, and physics scores appear here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            } else {
                SelectionContainer {
                    Text(
                        text = state.qaAuditText,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.TextPrimary,
                    )
                }
            }
        }
    }
}
