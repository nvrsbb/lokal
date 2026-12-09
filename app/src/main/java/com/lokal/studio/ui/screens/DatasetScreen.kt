package com.lokal.studio.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lokal.studio.ui.theme.MonoPromptStyle
import com.lokal.studio.ui.theme.StudioColors
import com.lokal.studio.viewmodel.StudioUiState
import com.lokal.studio.viewmodel.StudioViewModel

@Composable
fun DatasetScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PHASE 2 · WINNER JSONL DATASET",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.Amber,
                        )
                        Text(
                            text = "${state.savedWinners.size} verified prompt pair(s) logged",
                            style = MaterialTheme.typography.titleMedium,
                            color = StudioColors.TextPrimary,
                        )
                    }
                    Button(
                        onClick = {
                            val uri = viewModel.getDatasetExportUri()
                            if (uri == null) {
                                onShowMessage("No saved entries yet to export")
                            } else {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/x-ndjson"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "lokal_winners.jsonl")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, "Export lokal_winners.jsonl"))
                            }
                        },
                        enabled = state.savedWinners.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Cyan),
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Export JSONL")
                    }
                }
                Text(
                    text = "Collect 100–200 verified (visual audit → winning H3/Krea prompt) entries on-device, then export this JSONL to train your Phase 3 aesthetic Micro-LoRA on top of Qwen4 Heretic.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                )
            }
        }

        if (state.savedWinners.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = StudioColors.Surface,
                border = BorderStroke(1.dp, StudioColors.Border),
            ) {
                Text(
                    text = "No winners saved yet. After compiling a strong MiniMax H3 or Krea prompt in Studio (or patching v2 in QA Loop), tap Save to append it to lokal_winners.jsonl.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.TextSecondary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            state.savedWinners.forEach { rec ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = StudioColors.Surface,
                    border = BorderStroke(1.dp, StudioColors.Border),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(shape = RoundedCornerShape(4.dp), color = StudioColors.AmberDim) {
                                    Text(
                                        text = "${rec.target.shortLabel} · ${rec.modeCode}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioColors.Amber,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = rec.createdAtIso.take(16).replace('T', ' '),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioColors.TextSecondary,
                                )
                            }
                            IconButton(
                                onClick = { viewModel.deleteWinner(rec.id) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete record",
                                    tint = StudioColors.TextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        if (rec.userIntent.isNotBlank()) {
                            Text(
                                text = rec.userIntent,
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        val bestPrompt = rec.qaPatchedPrompt.ifBlank { rec.compiledPrompt }
                        Text(
                            text = bestPrompt,
                            style = MonoPromptStyle,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Saved Lokal Prompt", bestPrompt)
                                    onShowMessage("Copied saved prompt")
                                },
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Copy", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { viewModel.loadWinnerIntoStudio(rec) },
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Load in Studio", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
