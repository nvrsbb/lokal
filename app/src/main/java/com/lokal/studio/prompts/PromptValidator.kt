package com.lokal.studio.prompts

import com.lokal.studio.model.H3Mode
import com.lokal.studio.model.KreaMode
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.ValidationIssue
import com.lokal.studio.model.ValidationIssue.Severity
import com.lokal.studio.model.ValidationReport
import java.util.Locale

/**
 * Deterministic lint & spec validator for compiled MiniMax H3 and Krea prompts.
 * Runs instantaneously on-device so the user can see compliance badges before pasting into H3/Krea.
 */
object PromptValidator {

    private val shotTimestampRegex = Regex("""\[Shot\s+(\d+)]\s+At\s+(\d{2}):(\d{2})\.(\d{3})""")
    private val anyShotRegex = Regex("""\[Shot\s+(\d+)]""")
    private val visibleRetentionMarkers = setOf(
        "fully_preserved",
        "partially_preserved",
        "attribute_transfer",
        "weak_reference",
    )
    private val audioRetentionMarkers = setOf(
        "fully_copy",
        "partially_copy",
        "reference",
        "weak_reference",
    )

    fun validate(
        prompt: String,
        target: PromptTarget,
        h3Mode: H3Mode,
        kreaMode: KreaMode,
        durationSec: Double,
    ): ValidationReport {
        val clean = prompt.trim()
        if (clean.isEmpty()) {
            return ValidationReport(listOf(ValidationIssue(Severity.WARN, "No compiled prompt yet.")))
        }
        return when (target) {
            PromptTarget.MINIMAX_H3_VIDEO -> validateH3(clean, h3Mode, durationSec)
            PromptTarget.KREA_IMAGE -> validateKrea(clean, kreaMode)
        }
    }

    private fun validateH3(text: String, mode: H3Mode, durationSec: Double): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        val lines = text.lines()
        val firstLine = lines.firstOrNull()?.trim().orEmpty()
        val durStr = String.format(Locale.US, "%.2f", durationSec)

        // 1. Keyframe alignment line checks
        when (mode) {
            H3Mode.I2VA -> {
                val expected = "For the target video, at 0.00 seconds into the target video, <Picture 1> (from [Shot 1]) is fully referenced."
                if (firstLine == expected) {
                    issues += ValidationIssue(Severity.PASS, "I2VA alignment line matches exact H3 spec")
                } else {
                    issues += ValidationIssue(Severity.ERROR, "Missing or malformed I2VA opening alignment line for <Picture 1>")
                }
            }
            H3Mode.FL2VA -> {
                val ok = firstLine.startsWith("How the reference pictures align with the target video") &&
                    firstLine.contains("0.00-second") &&
                    firstLine.contains("${durStr}-second")
                if (ok) {
                    issues += ValidationIssue(Severity.PASS, "FL2VA first/last alignment line matches ${durStr}s duration")
                } else {
                    issues += ValidationIssue(Severity.ERROR, "FL2VA alignment line should map Picture 1 (0.00s) and Picture 2 (${durStr}s)")
                }
            }
            H3Mode.L2VA -> {
                val ok = firstLine.startsWith("How the reference pictures align with the target video") &&
                    firstLine.contains("<Picture 1>") &&
                    firstLine.contains("${durStr}-second")
                if (ok) {
                    issues += ValidationIssue(Severity.PASS, "L2VA last-frame alignment line matches ${durStr}s duration")
                } else {
                    issues += ValidationIssue(Severity.ERROR, "L2VA alignment line should map <Picture 1> to ${durStr}s")
                }
            }
            else -> Unit
        }

        // 2. Section header presence & ordering
        val requiredHeaders = if (mode == H3Mode.REF2VA) {
            listOf(
                "subject_definitions:",
                "summary:",
                "retention_analysis:",
                "detailed_description:",
                "overall_soundscape:",
                "non_diegetic_music:",
            )
        } else {
            listOf(
                "integrated_multimodal_description:",
                "overall_soundscape:",
                "non_diegetic_music:",
            )
        }

        val indices = requiredHeaders.map { header -> header to text.indexOf(header) }
        val missing = indices.filter { it.second < 0 }.map { it.first }
        if (missing.isEmpty()) {
            val inOrder = indices.zipWithNext().all { (a, b) -> a.second < b.second }
            if (inOrder) {
                issues += ValidationIssue(Severity.PASS, "All ${requiredHeaders.size} required ${mode.code} sections present in exact order")
            } else {
                issues += ValidationIssue(Severity.ERROR, "${mode.code} sections are out of required order")
            }
        } else {
            issues += ValidationIssue(Severity.ERROR, "Missing required section(s): ${missing.joinToString(", ")}")
        }

        // 3. Ref2VA retention marker check + summary task-type prefix
        if (mode == H3Mode.REF2VA && missing.isEmpty()) {
            val summaryBlock = extractSection(text, "summary:", "retention_analysis:")
            if (summaryBlock.trimStart().startsWith("[")) {
                issues += ValidationIssue(Severity.PASS, "Summary includes bracketed task-type prefix")
            } else {
                issues += ValidationIssue(Severity.WARN, "Summary should open with a bracketed task prefix like [reference generation]")
            }

            val retentionBlock = extractSection(text, "retention_analysis:", "detailed_description:")
            val hasValidMarker = (visibleRetentionMarkers + audioRetentionMarkers).any { retentionBlock.contains(it) }
            if (hasValidMarker) {
                issues += ValidationIssue(Severity.PASS, "Valid H3 retention markers detected")
            } else {
                issues += ValidationIssue(Severity.ERROR, "retention_analysis is missing official H3 markers (e.g., fully_preserved)")
            }
            if (Regex("""\(S\d+\)""").containsMatchIn(retentionBlock)) {
                issues += ValidationIssue(Severity.WARN, "Speaker IDs like (S1) should not appear inside retention_analysis")
            }
        }

        // 4. Shot sequence & timestamp bounds
        val shotNumbers = anyShotRegex.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        if (shotNumbers.contains(1)) {
            issues += ValidationIssue(Severity.PASS, "Timeline contains [Shot 1] (${shotNumbers.distinct().size} shot(s))")
        } else {
            issues += ValidationIssue(Severity.ERROR, "Missing [Shot 1] marker in timeline description")
        }

        var prevSec = -1.0
        var timestampError = false
        for (match in shotTimestampRegex.findAll(text)) {
            val shotNum = match.groupValues[1].toIntOrNull() ?: continue
            val min = match.groupValues[2].toInt()
            val sec = match.groupValues[3].toInt()
            val ms = match.groupValues[4].toInt()
            val totalSec = min * 60.0 + sec + ms / 1000.0
            if (shotNum == 1) {
                issues += ValidationIssue(Severity.WARN, "[Shot 1] should not carry an explicit timestamp")
            }
            if (totalSec <= prevSec || totalSec > durationSec + 0.05) {
                issues += ValidationIssue(
                    Severity.ERROR,
                    "[Shot $shotNum] cut time ${match.groupValues[2]}:${match.groupValues[3]}.${match.groupValues[4]} is out of order or exceeds ${durStr}s",
                )
                timestampError = true
            }
            prevSec = totalSec
        }
        if (!timestampError && shotTimestampRegex.containsMatchIn(text)) {
            issues += ValidationIssue(Severity.PASS, "All cut timestamps strictly increase within ${durStr}s")
        }

        // 5. Dialogue tag balance (<d>...</d>)
        val openD = Regex("<d>").findAll(text).count()
        val closeD = Regex("</d>").findAll(text).count()
        if (openD != closeD) {
            issues += ValidationIssue(Severity.ERROR, "Unbalanced dialogue tags: $openD <d> vs $closeD </d>")
        } else if (openD > 0) {
            issues += ValidationIssue(Severity.PASS, "$openD balanced <d>...</d> dialogue block(s)")
        }

        return ValidationReport(issues)
    }

    private fun validateKrea(text: String, mode: KreaMode): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        val h3Leaks = listOf("integrated_multimodal_description:", "retention_analysis:", "overall_soundscape:", "[Shot 1]")
            .filter { text.contains(it) }
        if (h3Leaks.isNotEmpty()) {
            issues += ValidationIssue(Severity.ERROR, "H3 scaffolding leaked into Krea prompt: ${h3Leaks.joinToString()}")
        } else {
            issues += ValidationIssue(Severity.PASS, "Clean natural prose (no H3 scaffolding)")
        }

        val wordCount = text.split(Regex("\\s+")).count { it.isNotBlank() }
        if (wordCount < 20) {
            issues += ValidationIssue(Severity.WARN, "Prompt is very short ($wordCount words); add lens/light/texture detail")
        } else {
            issues += ValidationIssue(Severity.PASS, "Rich photographic density ($wordCount words)")
        }

        if (mode == KreaMode.KREA_3_REF_EDIT && !Regex("""Image\s+1""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            issues += ValidationIssue(Severity.WARN, "Krea 3 edit prompt usually anchors references explicitly as Image 1, Image 2...")
        }
        return ValidationReport(issues)
    }

    private fun extractSection(text: String, startHeader: String, endHeader: String): String {
        val start = text.indexOf(startHeader)
        if (start < 0) return ""
        val afterStart = start + startHeader.length
        val end = text.indexOf(endHeader, startIndex = afterStart)
        return if (end < 0) text.substring(afterStart) else text.substring(afterStart, end)
    }
}
