package com.lokal.studio.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.EncodedFrame
import com.lokal.studio.model.MediaAsset
import com.lokal.studio.model.PipelineStage
import com.lokal.studio.model.PrefillProgress
import com.lokal.studio.model.ReferenceRole
import com.lokal.studio.model.RetentionTag
import com.lokal.studio.model.ServerStatus
import com.lokal.studio.model.ValidationIssue
import com.lokal.studio.model.ValidationReport
import com.lokal.studio.prompts.PromptCompiler
import com.lokal.studio.ui.theme.StudioColors
import java.util.Locale

@Composable
fun EngineStatusPill(
    status: ServerStatus,
    isChecking: Boolean,
    onRefresh: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when {
        status.isReadyForVision -> StudioColors.Emerald
        status.reachable -> StudioColors.Amber
        else -> StudioColors.Rose
    }
    val label = when {
        status.isReadyForVision -> status.modelName.removeSuffix(".gguf").ifBlank { "BigMoeOnEdge Ready" }
        status.reachable && status.state == "auth_required" -> "API Key Needed"
        status.reachable && !status.visionEnabled -> "No mmproj Vision"
        status.reachable -> "Engine: ${status.state}"
        else -> "BigMoe Offline"
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = StudioColors.SurfaceElevated,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (status.isReadyForVision) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = StudioColors.EmeraldDim,
                ) {
                    Text(
                        text = "VISION",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = StudioColors.Emerald,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp,
                    color = StudioColors.Cyan,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh engine status",
                    tint = StudioColors.TextSecondary,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable(onClick = onRefresh),
                )
            }
        }
    }
}

@Composable
fun VisionBudgetBar(
    usedSlots: Int,
    maxSlots: Int,
    modifier: Modifier = Modifier,
) {
    val ratio = (usedSlots.toFloat() / maxSlots.coerceAtLeast(1)).coerceIn(0f, 1f)
    val accent = when {
        usedSlots > maxSlots -> StudioColors.Rose
        usedSlots >= maxSlots -> StudioColors.Amber
        else -> StudioColors.Cyan
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "VISION SLOT BUDGET (BIGMOEONEDGE CAP)",
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextSecondary,
            )
            Text(
                text = "$usedSlots / $maxSlots frames",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = accent,
            trackColor = StudioColors.SurfaceElevated,
        )
    }
}

@Composable
fun FrameThumbnail(
    frame: EncodedFrame,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(frame.dataUri) {
        runCatching {
            val base64 = frame.dataUri.substringAfter("base64,", "")
            if (base64.isEmpty()) null else {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }.getOrNull()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(StudioColors.Canvas)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = frame.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = null,
                tint = StudioColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        if (frame.timestampSec != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color(0xB8000000), RoundedCornerShape(topEnd = 4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = PromptCompiler.formatClock(frame.timestampSec),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = StudioColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
fun MediaAssetCard(
    asset: MediaAsset,
    assignedLabel: String,
    allocatedSlots: Int,
    onRoleChange: (ReferenceRole) -> Unit,
    onRetentionChange: (RetentionTag) -> Unit,
    onIgnoreChange: (String) -> Unit,
    onKeyframeCountChange: (Int) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var roleExpanded by remember { mutableStateOf(false) }
    var retentionExpanded by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(asset.ignoreNotes.isNotBlank()) }

    val tagBg = when (asset.kind) {
        AssetKind.IMAGE -> StudioColors.AmberDim
        AssetKind.VIDEO -> StudioColors.CyanDim
        AssetKind.AUDIO_REF -> StudioColors.EmeraldDim
    }
    val tagFg = when (asset.kind) {
        AssetKind.IMAGE -> StudioColors.Amber
        AssetKind.VIDEO -> StudioColors.Cyan
        AssetKind.AUDIO_REF -> StudioColors.Emerald
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header row: <Picture 1> badge + filename + delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = RoundedCornerShape(5.dp), color = tagBg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = when (asset.kind) {
                                AssetKind.IMAGE -> Icons.Default.Image
                                AssetKind.VIDEO -> Icons.Default.Videocam
                                AssetKind.AUDIO_REF -> Icons.Default.AudioFile
                            },
                            contentDescription = null,
                            tint = tagFg,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = assignedLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = tagFg,
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset.displayName,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = StudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildString {
                        if (asset.kind == AssetKind.VIDEO && asset.durationSec != null) {
                            append("${PromptCompiler.formatSeconds(asset.durationSec)}s · ")
                        }
                        if (asset.kind != AssetKind.AUDIO_REF) {
                            append("$allocatedSlots slot(s)")
                            val kb = asset.frames.sumOf { it.byteSize } / 1024
                            if (kb > 0) append(" · ${kb} KB")
                        } else {
                            append("Metadata reference (0 vision slots)")
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = StudioColors.TextSecondary,
                    )
                }

                if (asset.isProcessing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = StudioColors.Cyan,
                    )
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove reference",
                        tint = StudioColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Keyframe / image preview filmstrip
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

            if (asset.error != null) {
                Text(
                    text = asset.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.Rose,
                )
            }

            // Role + Retention dropdown chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SelectorChip(
                        caption = "ROLE",
                        value = asset.role.label,
                        onClick = { roleExpanded = true },
                    )
                    DropdownMenu(
                        expanded = roleExpanded,
                        onDismissRequest = { roleExpanded = false },
                    ) {
                        ReferenceRole.entries.forEach { role ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(role.label, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            role.promptHint,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = StudioColors.TextSecondary,
                                        )
                                    }
                                },
                                onClick = {
                                    onRoleChange(role)
                                    roleExpanded = false
                                },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    SelectorChip(
                        caption = "RETENTION",
                        value = asset.retention.marker,
                        onClick = { retentionExpanded = true },
                    )
                    val choices = RetentionTag.entries.filter {
                        if (asset.kind == AssetKind.AUDIO_REF) it.isAudio else !it.isAudio
                    }
                    DropdownMenu(
                        expanded = retentionExpanded,
                        onDismissRequest = { retentionExpanded = false },
                    ) {
                        choices.forEach { tag ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(tag.marker, style = MaterialTheme.typography.labelSmall)
                                        Text(
                                            tag.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StudioColors.TextSecondary,
                                        )
                                    }
                                },
                                onClick = {
                                    onRetentionChange(tag)
                                    retentionExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            // Video keyframe density slider
            if (asset.kind == AssetKind.VIDEO) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Keyframes: ${asset.requestedKeyframes}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.Cyan,
                    )
                    Slider(
                        value = asset.requestedKeyframes.toFloat(),
                        onValueChange = { onKeyframeCountChange(it.toInt()) },
                        valueRange = 2f..6f,
                        steps = 3,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Expandable "Ignore notes" for explicit H3 exclusion rules
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (asset.ignoreNotes.isBlank()) {
                        "+ Add 'what to ignore' rule (optional)"
                    } else {
                        "Ignore rule: ${asset.ignoreNotes}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = StudioColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            if (showAdvanced) {
                OutlinedTextField(
                    value = asset.ignoreNotes,
                    onValueChange = onIgnoreChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "e.g. ignore background crowd, ignore warm lamp cast",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SelectorChip(
    caption: String,
    value: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = StudioColors.SurfaceElevated,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = StudioColors.TextSecondary,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = StudioColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun PrefillTelemetryCard(
    stage: PipelineStage,
    prefill: PrefillProgress,
    tokensPerSecond: Double?,
    promptTokens: Int,
    completionTokens: Int,
    modifier: Modifier = Modifier,
    livePhase: String = "",
    runStartedEpochMs: Long = 0L,
    lastEventEpochMs: Long = 0L,
    engineLogs: List<String> = emptyList(),
    onCopyLogs: ((String) -> Unit)? = null,
) {
    val isBusy = stage == PipelineStage.INGESTING ||
        stage == PipelineStage.STAGE2_ASSESSMENT ||
        stage == PipelineStage.STAGE3_COMPILE ||
        stage == PipelineStage.STAGE4_QA

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isBusy, runStartedEpochMs) {
        while (isBusy) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
        nowMs = System.currentTimeMillis()
    }

    var logsExpanded by remember { mutableStateOf(false) }

    val elapsedSec = if (runStartedEpochMs > 0L) {
        val endMs = if (isBusy) nowMs else maxOf(lastEventEpochMs, runStartedEpochMs)
        ((endMs - runStartedEpochMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }
    val sinceLastEventSec = if (isBusy && lastEventEpochMs > 0L) {
        ((nowMs - lastEventEpochMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = StudioColors.Surface,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Top row: Stage label + live heartbeat dot + elapsed time + metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (isBusy) {
                        val pulseColor = if (sinceLastEventSec <= 8L) StudioColors.Emerald else StudioColors.Amber
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(pulseColor),
                        )
                    }
                    Text(
                        text = stage.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = when (stage) {
                            PipelineStage.COMPLETED -> StudioColors.Emerald
                            PipelineStage.ERROR -> StudioColors.Rose
                            PipelineStage.IDLE -> StudioColors.TextSecondary
                            else -> StudioColors.Amber
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (runStartedEpochMs > 0L && (isBusy || stage == PipelineStage.COMPLETED)) {
                        Text(
                            text = formatDurationClock(elapsedSec),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (isBusy) StudioColors.TextPrimary else StudioColors.TextSecondary,
                        )
                    }
                    if (prefill.cache > 0 && prefill.total > 0) {
                        Text(
                            text = "KV ${prefill.cacheHitPercent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.Emerald,
                        )
                    }
                    if (tokensPerSecond != null && tokensPerSecond > 0.0) {
                        Text(
                            text = String.format(Locale.US, "%.1f tok/s", tokensPerSecond),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.Cyan,
                        )
                    }
                    if (promptTokens > 0 || completionTokens > 0) {
                        Text(
                            text = "${promptTokens}in/${completionTokens}out",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioColors.TextSecondary,
                        )
                    }
                }
            }

            // Progress bar: determinate during active prefill, animated indeterminate during decode!
            when {
                isBusy && prefill.total > 0 && prefill.fraction < 1f -> {
                    LinearProgressIndicator(
                        progress = { prefill.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = StudioColors.Cyan,
                        trackColor = StudioColors.SurfaceElevated,
                    )
                }
                isBusy -> {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (livePhase.startsWith("Thinking")) StudioColors.Cyan else StudioColors.Amber,
                        trackColor = StudioColors.SurfaceElevated,
                    )
                }
                stage == PipelineStage.COMPLETED -> {
                    LinearProgressIndicator(
                        progress = { 1f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = StudioColors.Emerald,
                        trackColor = StudioColors.SurfaceElevated,
                    )
                }
            }

            // Live phase + heartbeat age line
            val statusDetail = buildString {
                if (livePhase.isNotBlank()) {
                    append(livePhase)
                } else if (prefill.total > 0) {
                    append("Prefill ${prefill.cache + prefill.processed}/${prefill.total} tokens")
                    if (prefill.cache > 0) append(" (${prefill.cache} cached)")
                }
                if (isBusy && lastEventEpochMs > 0L) {
                    if (isNotEmpty()) append(" · ")
                    if (sinceLastEventSec <= 2L) {
                        append("LIVE")
                    } else {
                        append("last event ${sinceLastEventSec}s ago")
                    }
                }
            }
            if (statusDetail.isNotBlank()) {
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (isBusy && sinceLastEventSec > 8L) StudioColors.Amber else StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Live Engine Activity Log drawer (shows latest line even when collapsed)
            if (engineLogs.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { logsExpanded = !logsExpanded },
                    shape = RoundedCornerShape(7.dp),
                    color = StudioColors.Canvas,
                    border = BorderStroke(1.dp, StudioColors.Border),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = null,
                                    tint = StudioColors.Cyan,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (logsExpanded) {
                                        "ENGINE LOG (${engineLogs.size})"
                                    } else {
                                        engineLogs.last()
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                    ),
                                    color = if (logsExpanded) StudioColors.Cyan else StudioColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (logsExpanded && onCopyLogs != null) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy engine log",
                                        tint = StudioColors.TextSecondary,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clickable { onCopyLogs(engineLogs.joinToString("\n")) },
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = if (logsExpanded) "Hide" else "Logs (${engineLogs.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = StudioColors.Cyan,
                                )
                                Icon(
                                    imageVector = if (logsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = StudioColors.TextSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        if (logsExpanded) {
                            val logScroll = rememberScrollState()
                            LaunchedEffect(engineLogs.size) {
                                logScroll.animateScrollTo(logScroll.maxValue)
                            }
                            SelectionContainer {
                                Text(
                                    text = engineLogs.joinToString("\n"),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                    ),
                                    color = StudioColors.TextSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 170.dp)
                                        .verticalScroll(logScroll),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDurationClock(totalSec: Long): String {
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ValidationBadgePanel(
    report: ValidationReport,
    modifier: Modifier = Modifier,
) {
    if (report.issues.isEmpty()) return
    var expanded by remember { mutableStateOf(report.errorCount > 0) }

    val badgeColor = when {
        report.errorCount > 0 -> StudioColors.Rose
        report.warnCount > 0 -> StudioColors.Amber
        else -> StudioColors.Emerald
    }
    val badgeBg = when {
        report.errorCount > 0 -> StudioColors.RoseDim
        report.warnCount > 0 -> StudioColors.AmberDim
        else -> StudioColors.EmeraldDim
    }
    val summary = when {
        report.errorCount > 0 -> "${report.errorCount} Spec Error(s) · ${report.warnCount} Warning(s)"
        report.warnCount > 0 -> "${report.passCount} Passed · ${report.warnCount} Warning(s)"
        else -> "Spec Verified (${report.passCount}/${report.passCount} checks passed)"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(8.dp),
        color = badgeBg,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = when {
                            report.errorCount > 0 -> Icons.Default.Error
                            report.warnCount > 0 -> Icons.Default.Warning
                            else -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(16.dp),
                )
            }

            if (expanded) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    report.issues.forEach { issue ->
                        val c = when (issue.severity) {
                            ValidationIssue.Severity.PASS -> StudioColors.Emerald
                            ValidationIssue.Severity.WARN -> StudioColors.Amber
                            ValidationIssue.Severity.ERROR -> StudioColors.Rose
                        }
                        Text(
                            text = "• ${issue.message}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = c,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CollapsibleThinkingPanel(
    title: String,
    reasoningText: String,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
) {
    if (reasoningText.isBlank()) return
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(8.dp),
        color = StudioColors.SurfaceElevated,
        border = BorderStroke(1.dp, StudioColors.Border),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (isStreaming) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = StudioColors.Cyan,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = StudioColors.Cyan,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Text(
                        text = "$title (${reasoningText.length} chars)",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioColors.Cyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = StudioColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = reasoningText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    ),
                    color = StudioColors.TextSecondary,
                )
            } else if (isStreaming) {
                Spacer(Modifier.height(4.dp))
                val tail = reasoningText.replace('\n', ' ').trim().takeLast(96)
                Text(
                    text = if (reasoningText.length > 96) "…$tail" else tail,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                    ),
                    color = StudioColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
