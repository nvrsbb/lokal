package com.lokal.studio.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lokal.studio.model.ReasoningEffort
import com.lokal.studio.ui.theme.StudioColors
import com.lokal.studio.viewmodel.StudioUiState
import com.lokal.studio.viewmodel.StudioViewModel

@Composable
fun EngineSetupScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onShowMessage: (String) -> Unit,
) {
    val cfg = state.config
    val status = state.serverStatus

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Live BigMoeOnEdge Telemetry Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(1.dp, StudioColors.Border),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "ON-DEVICE BIGMOEONEDGE ENGINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.Cyan,
                    )
                    Button(
                        onClick = viewModel::refreshServerStatus,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Amber),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Test Connection")
                    }
                }

                DiagnosticRow("Connection", if (status.reachable) "Online (${status.state})" else "Offline")
                if (status.version.isNotBlank()) DiagnosticRow("BigMoeOnEdge", "v${status.version}")
                DiagnosticRow("Loaded Model", status.modelName.ifBlank { "None loaded" })
                DiagnosticRow(
                    "Vision Projector",
                    if (status.visionEnabled) "Paired (${status.projectorName.ifBlank { "mmproj active" }})" else "NOT DETECTED — place mmproj-BF16.gguf beside model",
                    highlightOk = status.visionEnabled,
                )
                DiagnosticRow(
                    "MoE Flash Streaming",
                    if (status.streamingEnabled) "Active (lossless UFS 4.0 expert streaming)" else "Standard mmap",
                )
                if (status.nCtx > 0) DiagnosticRow("Context Window", "${status.nCtx} tokens")
                if (status.ramTotalMib > 0) {
                    DiagnosticRow(
                        "Device RAM",
                        "${status.ramAvailableMib} MiB free / ${status.ramTotalMib} MiB total",
                    )
                }
                if (status.errorMessage != null) {
                    Text(
                        text = status.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioColors.Rose,
                    )
                }
            }
        }

        // 1b. Vision Projector (mmproj) Discovery & One-Tap Explicit Binding
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(
                1.dp,
                if (status.visionEnabled) StudioColors.Emerald.copy(alpha = 0.45f) else StudioColors.Cyan.copy(alpha = 0.6f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "VISION PROJECTOR (MMPROJ) PAIRING",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (status.visionEnabled) StudioColors.Emerald else StudioColors.Cyan,
                )
                Text(
                    text = if (status.visionEnabled) {
                        "Paired: ${status.projectorName.ifBlank { "mmproj active" }}. You can switch or re-bind below if needed."
                    } else {
                        "If your mmproj is in Downloads or has a header name mismatch with Qwen4 Heretic, BigMoeOnEdge won't auto-pair it. Bind it explicitly below (works across folders!):"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )

                if (state.discoveredProjectors.isNotEmpty()) {
                    state.discoveredProjectors.forEach { proj ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = StudioColors.TextPrimary,
                                )
                                Text(
                                    text = proj.path,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioColors.TextSecondary,
                                )
                            }
                            Button(
                                onClick = { viewModel.bindProjector(proj.path) },
                                enabled = status.reachable && !state.isCheckingServer,
                                colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Emerald),
                            ) {
                                Text("Pair", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.customMmprojPath,
                    onValueChange = viewModel::setCustomMmprojPath,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Projector File Path on Fold 6") },
                    placeholder = { Text("/storage/emulated/0/Download/mmproj-Qwen4-35B-A3B-Heretic-BF16.gguf") },
                )
                Button(
                    onClick = { viewModel.bindProjector(state.customMmprojPath) },
                    enabled = status.reachable && !state.isCheckingServer && state.customMmprojPath.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Cyan),
                ) {
                    Text("Pair mmproj & Reload Model")
                }
            }
        }

        // 2. Endpoint & Auth Settings (Loopback Only)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(1.dp, StudioColors.Border),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "LOCAL SERVER CONNECTION (LOOPBACK)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                )
                OutlinedTextField(
                    value = cfg.baseUrl,
                    onValueChange = { url -> viewModel.updateConfig { it.copy(baseUrl = url) } },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("BigMoeOnEdge Local URL") },
                    placeholder = { Text("http://127.0.0.1:8765") },
                )
                OutlinedTextField(
                    value = cfg.apiKey,
                    onValueChange = { key -> viewModel.updateConfig { it.copy(apiKey = key) } },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("API Key (from BigMoeOnEdge Settings -> Serve on network)") },
                    placeholder = { Text("Leave blank if running Termux bmoe-server without key") },
                )
            }
        }

        // 2b. One-Tap Galaxy Z Fold 6 Optimizer (pushes directly via BigMoeOnEdge PUT /api/config)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(1.dp, StudioColors.Amber.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "GALAXY Z FOLD 6 ENGINE OPTIMIZER (ONE-TAP)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.Amber,
                )
                Text(
                    text = "Trims default 16K context & 8 checkpoints (546 MiB) inside BigMoeOnEdge directly via API to reclaim ~600–700 MiB for Expert Cache + double-buffered HTP0 Hexagon NPU prefill slots, and caps vision tokens so photos prefill in seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            viewModel.applyFold6EnginePreset(
                                ctxSize = 8192,
                                ctxCheckpoints = 2,
                                imageMaxTokens = 512,
                                imageLongEdgePx = 768,
                                presetLabel = "Fold 6 Balanced (8K / 2 ckpt / 512 img tok)",
                            )
                        },
                        enabled = status.reachable && !state.isCheckingServer,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Amber),
                    ) {
                        Text("Balanced (8K)", style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        onClick = {
                            viewModel.applyFold6EnginePreset(
                                ctxSize = 6144,
                                ctxCheckpoints = 1,
                                imageMaxTokens = 384,
                                imageLongEdgePx = 512,
                                presetLabel = "Fold 6 Max Speed (6K / 1 ckpt / 384 img tok)",
                            )
                        },
                        enabled = status.reachable && !state.isCheckingServer,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Cyan),
                    ) {
                        Text("Max Speed (6K)", style = MaterialTheme.typography.labelSmall)
                    }
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { viewModel.resetFold6EnginePreset() },
                    enabled = status.reachable && !state.isCheckingServer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reset BigMoeOnEdge Defaults", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // 3. Fold 6 Performance & Reasoning Tuning
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(1.dp, StudioColors.Border),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "FOLD 6 VISION & REASONING TUNING",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                )

                Text(
                    text = "Image / Keyframe Long Edge (lower = faster Hexagon NPU prefill)",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(512 to "512px Fast", 768 to "768px Balanced", 1024 to "1024px Micro-Texture").forEach { (px, lbl) ->
                        FilterChip(
                            selected = cfg.imageMaxLongEdge == px,
                            onClick = {
                                viewModel.updateConfig { it.copy(imageMaxLongEdge = px) }
                                viewModel.reprocessAllAssets()
                                onShowMessage("Vision resize set to ${px}px")
                            },
                            label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Single-Pass Fast Mode",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StudioColors.TextPrimary,
                        )
                        Text(
                            text = "Runs brief audit + final prompt in 1 pass. Turn OFF for full 2-pass Stage 2 → Stage 3 with KV vision cache reuse.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = cfg.singlePassFastMode,
                        onCheckedChange = { enabled ->
                            viewModel.updateConfig { it.copy(singlePassFastMode = enabled) }
                        },
                    )
                }

                Text(
                    text = "Stage 2 Visual Audit Reasoning Effort",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReasoningEffort.entries.forEach { effort ->
                        FilterChip(
                            selected = cfg.stage2Reasoning == effort,
                            onClick = { viewModel.updateConfig { it.copy(stage2Reasoning = effort) } },
                            label = { Text(effort.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Text(
                    text = "Stage 3 Prompt Compilation Reasoning Effort",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReasoningEffort.entries.forEach { effort ->
                        FilterChip(
                            selected = cfg.stage3Reasoning == effort,
                            onClick = { viewModel.updateConfig { it.copy(stage3Reasoning = effort) } },
                            label = { Text(effort.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        }

        // 4. Galaxy Z Fold 6 On-Device Setup Checklist (512 GB / 1 TB)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = StudioColors.Surface,
            border = BorderStroke(1.dp, StudioColors.Border),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "GALAXY Z FOLD 6 ON-DEVICE CHECKLIST (512 GB / 1 TB)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.Amber,
                )
                SetupStep(
                    num = "1",
                    title = "Install BigMoeOnEdge v0.53.0+ APK",
                    body = "Download app-dev-release.apk from github.com/Helldez/BigMoeOnEdge/releases. v0.52.3+ fixes Hexagon 2.0 NPU prefill and 12 GB phone expert streaming for Qwen4-35B-A3B.",
                )
                SetupStep(
                    num = "2",
                    title = "Place Qwen4 Heretic GGUF + mmproj in ONE Folder",
                    body = "Recommended for 512 GB / 1 TB Fold 6: synthetic0x/Qwen4-35B-A3B-Heretic-GGUF Q4_K_M (36.0 GB) or SMX4_L (41.2 GB, Q8_0 attention/DeltaNet/PLE) or IQ4_XS (33.6 GB), PLUS mmproj-BF16.gguf (0.90 GB) in the exact same folder so BigMoeOnEdge auto-pairs vision.",
                )
                SetupStep(
                    num = "3",
                    title = "Load Model & Enable Local Server",
                    body = "Open BigMoeOnEdge → Models → pick your Qwen4 Heretic GGUF → leave Settings 'Where it runs' on Automatic (Hexagon NPU prefill + lossless UFS 4.0 flash streaming). Enable 'Serve on network' in BigMoeOnEdge Settings, copy the displayed API key above, and tap Test Connection.",
                )
                SetupStep(
                    num = "4",
                    title = "Optional: Zero-Overhead Heretic V2 LoRA Merge",
                    body = "To remove surviving <think> soft refusals without runtime LoRA slowdown, run scripts/merge_heretic_v2_lora.sh once on a PC/Mac before copying the GGUF onto your Fold 6.",
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    highlightOk: Boolean? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = StudioColors.TextSecondary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (highlightOk != null) {
                Icon(
                    imageVector = if (highlightOk) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (highlightOk) StudioColors.Emerald else StudioColors.Amber,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = when (highlightOk) {
                    true -> StudioColors.Emerald
                    false -> StudioColors.Amber
                    null -> StudioColors.TextPrimary
                },
            )
        }
    }
}

@Composable
private fun SetupStep(
    num: String,
    title: String,
    body: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = StudioColors.AmberDim,
        ) {
            Text(
                text = num,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = StudioColors.Amber,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = StudioColors.TextPrimary,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = StudioColors.TextSecondary,
            )
        }
    }
}
