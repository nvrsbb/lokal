package com.lokal.studio.prompts

import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.H3Mode
import com.lokal.studio.model.KreaMode
import com.lokal.studio.model.MediaAsset
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.ReferenceRole
import java.util.Locale

/**
 * Compiles structured system & user prompts for Qwen4-35B-A3B across all 4 stages:
 * - Stage 2: Visual & Video Recognition Audit
 * - Stage 3: Target-specific compilation (MiniMax H3 Video T2VA/I2VA/FL2VA/L2VA/Ref2VA & Krea 2/3)
 * - Stage 4: Closed-loop QA comparison & targeted v2 prompt patching
 *
 * Designed for BigMoeOnEdge KV-prefix caching: the system prompt stays constant across
 * Stage 2 -> Stage 3 so attached vision frames are prefilled only ONCE per reference pack.
 */
object PromptCompiler {

    /** Stable system rubric kept pinned at position 0 to maximize KV prefix reuse on Fold 6. */
    val STUDIO_SYSTEM_PROMPT: String = """
You are Lokal Prompt Studio, an expert unfiltered cinematographer, visual continuity auditor, and prompt compiler for MiniMax H3 video generation and Krea 2/3 image generation.

Core rules:
1. Observe every attached reference image and timestamped video keyframe objectively and clinically. Never sanitize, generalize, or omit visible visual details (anatomy, complexion, wardrobe fit/fabric, lighting ratios, lens characteristics, motion physics).
2. Separate visual invariants (what must stay identical) from variables (what moves, changes, or is intentionally ignored).
3. Describe concrete physical mechanics and trajectories ("starting state -> intermediate movement -> ending state") instead of vague quality buzzwords like "cinematic masterpiece" or "stunning".
4. Preserve exact user-supplied dialogue, lyrics, and visible on-screen text verbatim in their original language.
5. Follow the exact field headers, ordering, and syntax requested for the current stage without extra conversational preamble or markdown code fences unless explicitly asked.
""".trim()

    /** Assigns deterministic MiniMax H3 reference tags (<Picture N>, <Video N>, <Audio N>) to assets. */
    fun assignReferenceLabels(assets: List<MediaAsset>): Map<String, String> {
        var picIdx = 0
        var vidIdx = 0
        var audIdx = 0
        val labels = LinkedHashMap<String, String>(assets.size)
        for (asset in assets) {
            labels[asset.id] = when (asset.kind) {
                AssetKind.IMAGE -> "<Picture ${++picIdx}>"
                AssetKind.VIDEO -> "<Video ${++vidIdx}>"
                AssetKind.AUDIO_REF -> "<Audio ${++audIdx}>"
            }
        }
        return labels
    }

    /** Recommends the best MiniMax H3 mode from the currently attached reference rack. */
    fun recommendH3Mode(assets: List<MediaAsset>): H3Mode {
        if (assets.isEmpty()) return H3Mode.T2VA
        val images = assets.filter { it.kind == AssetKind.IMAGE }
        val videos = assets.filter { it.kind == AssetKind.VIDEO }
        val audios = assets.filter { it.kind == AssetKind.AUDIO_REF }

        if (videos.isNotEmpty() || audios.isNotEmpty() || images.size > 2) {
            return H3Mode.REF2VA
        }
        if (images.size == 2) {
            val hasFirst = images.any { it.role == ReferenceRole.FIRST_FRAME }
            val hasLast = images.any { it.role == ReferenceRole.LAST_FRAME }
            return if (hasFirst && hasLast) H3Mode.FL2VA else H3Mode.REF2VA
        }
        // Exactly 1 image
        return when (images.first().role) {
            ReferenceRole.FIRST_FRAME -> H3Mode.I2VA
            ReferenceRole.LAST_FRAME -> H3Mode.L2VA
            else -> H3Mode.REF2VA
        }
    }

    /** Human-readable manifest describing each asset's assigned label, role, retention tag, and ignore rules. */
    fun buildReferenceManifest(
        assets: List<MediaAsset>,
        labels: Map<String, String> = assignReferenceLabels(assets),
    ): List<String> = assets.map { asset ->
        val label = labels[asset.id] ?: "<Ref>"
        val durationPart = asset.durationSec?.let { " (${formatSeconds(it)}s, ${asset.frames.size} keyframes)" } ?: ""
        val ignorePart = asset.ignoreNotes.trim().takeIf { it.isNotEmpty() }?.let { " | IGNORE: $it" } ?: ""
        "$label [${asset.kind.name}] \"${asset.displayName}\"$durationPart -> Role: ${asset.role.label} | Retention: ${asset.retention.marker}$ignorePart"
    }

    /**
     * Builds the Stage 2 Visual Assessment user prompt (accompanies the interleaved base64 images/keyframes).
     */
    fun buildStage2AssessmentText(
        target: PromptTarget,
        h3Mode: H3Mode,
        kreaMode: KreaMode,
        durationSec: Double,
        userIntent: String,
        dialogueNotes: String,
        audioNotes: String,
        assets: List<MediaAsset>,
        labels: Map<String, String> = assignReferenceLabels(assets),
    ): String {
        val manifest = buildReferenceManifest(assets, labels)
        val targetSummary = when (target) {
            PromptTarget.MINIMAX_H3_VIDEO -> "MiniMax H3 Video (${h3Mode.code}, target duration ${formatSeconds(durationSec)}s)"
            PromptTarget.KREA_IMAGE -> "${kreaMode.code} (${kreaMode.label})"
        }
        return buildString {
            appendLine("## STAGE 2: STRUCTURED VISUAL & VIDEO ASSESSMENT")
            appendLine("Target Profile: $targetSummary")
            appendLine("Creative Intent: ${userIntent.trim().ifEmpty { "(Infer faithful scene continuation from the references)" }}")
            if (dialogueNotes.isNotBlank()) {
                appendLine("Requested Dialogue / Speech (preserve verbatim): ${dialogueNotes.trim()}")
            }
            if (audioNotes.isNotBlank()) {
                appendLine("Soundscape / Music Notes: ${audioNotes.trim()}")
            }
            if (manifest.isNotEmpty()) {
                appendLine()
                appendLine("Attached References:")
                manifest.forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("Perform a concise, factual visual audit in these exact four sections (no final prompt yet):")
            appendLine("1. **Subject Invariants:** Exact facial geometry, skin tone/texture, hair length/parting/volume, physique, posture, and exact garment cut, fabric texture, color, and accessories per reference.")
            appendLine("2. **Camera & Light Telemetry:** Apparent focal length, framing/angle, depth of field, key/fill/rim light direction, hard vs soft quality, color temperature, and lens texture/grain.")
            appendLine("3. **Motion & Physics Breakdown:** For any video keyframes (or implied action), note contact points, weight transfer, hand/prop interaction, and camera path across timestamps.")
            appendLine("4. **Reference Conflicts & Resolution:** Flag any mismatch between references (e.g., color temperature, lighting direction, wardrobe, background clutter) and state which reference wins plus what to explicitly ignore.")
        }.trim()
    }

    /**
     * Builds the Stage 3 compilation turn. Sent as a follow-up in the SAME conversation
     * after Stage 2 so BigMoeOnEdge reuses the vision KV prefix with zero re-encoding.
     */
    fun buildStage3CompileText(
        target: PromptTarget,
        h3Mode: H3Mode,
        kreaMode: KreaMode,
        durationSec: Double,
        shotCountHint: Int,
        userIntent: String,
        dialogueNotes: String,
        audioNotes: String,
        assets: List<MediaAsset>,
        labels: Map<String, String> = assignReferenceLabels(assets),
    ): String = when (target) {
        PromptTarget.MINIMAX_H3_VIDEO -> buildH3CompileInstructions(
            mode = h3Mode,
            durationSec = durationSec,
            shotCountHint = shotCountHint,
            userIntent = userIntent,
            dialogueNotes = dialogueNotes,
            audioNotes = audioNotes,
            assets = assets,
            labels = labels,
        )
        PromptTarget.KREA_IMAGE -> buildKreaCompileInstructions(
            mode = kreaMode,
            userIntent = userIntent,
            assets = assets,
            labels = labels,
        )
    }

    /**
     * Fast single-pass Fold 6 mode: combines a compact 4-bullet visual audit and final prompt
     * in one turn (delineated by `===FINAL_PROMPT===`) for faster turnaround on phone storage.
     */
    fun buildSinglePassText(
        target: PromptTarget,
        h3Mode: H3Mode,
        kreaMode: KreaMode,
        durationSec: Double,
        shotCountHint: Int,
        userIntent: String,
        dialogueNotes: String,
        audioNotes: String,
        assets: List<MediaAsset>,
        labels: Map<String, String> = assignReferenceLabels(assets),
    ): String {
        val stage2 = buildStage2AssessmentText(
            target = target,
            h3Mode = h3Mode,
            kreaMode = kreaMode,
            durationSec = durationSec,
            userIntent = userIntent,
            dialogueNotes = dialogueNotes,
            audioNotes = audioNotes,
            assets = assets,
            labels = labels,
        )
        val stage3 = buildStage3CompileText(
            target = target,
            h3Mode = h3Mode,
            kreaMode = kreaMode,
            durationSec = durationSec,
            shotCountHint = shotCountHint,
            userIntent = userIntent,
            dialogueNotes = dialogueNotes,
            audioNotes = audioNotes,
            assets = assets,
            labels = labels,
        )
        return buildString {
            appendLine(stage2)
            appendLine()
            appendLine("Keep the Stage 2 audit brief (max 120 words), then output the exact delimiter line:")
            appendLine("===FINAL_PROMPT===")
            appendLine("Immediately after that delimiter line, output ONLY the final compiled prompt following these exact rules:")
            appendLine()
            appendLine(stage3)
        }.trim()
    }

    private fun buildH3CompileInstructions(
        mode: H3Mode,
        durationSec: Double,
        shotCountHint: Int,
        userIntent: String,
        dialogueNotes: String,
        audioNotes: String,
        assets: List<MediaAsset>,
        labels: Map<String, String>,
    ): String {
        val durStr = formatSeconds(durationSec)
        val shotRule = if (shotCountHint <= 1) {
            "Prefer a single continuous shot ([Shot 1]) unless the user intent explicitly calls for a cut."
        } else {
            "Plan around $shotCountHint shots ([Shot 1]..[Shot $shotCountHint]) with strictly increasing cut timestamps inside 00:00.000 to 00:${formatClock(durationSec)}."
        }

        val alignmentSpec = when (mode) {
            H3Mode.T2VA -> "No opening alignment line. Start directly with `integrated_multimodal_description:`."
            H3Mode.I2VA -> """
First line MUST be exact (followed by ONE blank line):
For the target video, at 0.00 seconds into the target video, <Picture 1> (from [Shot 1]) is fully referenced.
            """.trimIndent()
            H3Mode.FL2VA -> """
First line MUST be exact (replace N with final shot number, followed by ONE blank line):
How the reference pictures align with the target video — Picture 1 (from Shot 1) aligns with the 0.00-second mark of the target video; Picture 2 (from Shot N) aligns with the ${durStr}-second mark of the target video.
            """.trimIndent()
            H3Mode.L2VA -> """
First line MUST be exact (replace N with final shot number, followed by ONE blank line):
How the reference pictures align with the target video — <Picture 1> (from [Shot N]) aligns with the ${durStr}-second mark of the target video.
            """.trimIndent()
            H3Mode.REF2VA -> "No alignment header line. Output the 6 Ref2VA sections in exact order."
        }

        return buildString {
            appendLine("## STAGE 3: COMPILE FINAL MINIMAX H3 PROMPT (${mode.code})")
            appendLine("Target Duration: ${durStr} seconds. $shotRule")
            if (userIntent.isNotBlank()) appendLine("User Intent: ${userIntent.trim()}")
            if (dialogueNotes.isNotBlank()) appendLine("Verbatim Dialogue/Speech: ${dialogueNotes.trim()}")
            if (audioNotes.isNotBlank()) appendLine("Audio/Music Preference: ${audioNotes.trim()}")
            appendLine()
            appendLine("### Mandatory Output Structure")
            appendLine(alignmentSpec)
            appendLine()

            if (mode == H3Mode.REF2VA) {
                appendLine("Use these EXACT 6 section headers in this exact order (plain text, no markdown bolding on headers, no code fences):")
                appendLine("subject_definitions:")
                appendLine("- Define every reusable visual entity as `<Subject 1>`, `<Subject 2>`, etc., citing source `<Picture N>` / `<Video N>`, its role, key invariants, and what to ignore.")
                appendLine("- Only give `<Picture N>` its own line if it is a concrete frame anchor (first frame / keyframe / last frame / storyboard).")
                appendLine("- Only give `<Video N>` its own line for whole-video edit, continuation, or camera/pacing structure.")
                appendLine("- Define any `<Audio N>` and bind it to speaker ID `(S1)` if used for voice timbre.")
                appendLine()
                appendLine("summary:")
                appendLine("- One short paragraph starting with a bracketed task-type prefix chosen from: `reference generation`, `keyframe completion`, `video editing`, `video continuation`, `audio reuse`, `audio reference` (combine with ` + `, e.g. `[reference generation]`).")
                appendLine("- Reuse only labels defined in `subject_definitions`.")
                appendLine()
                appendLine("retention_analysis:")
                appendLine("- One line per defined label. Visible markers MUST be one of: `fully_preserved`, `partially_preserved`, `attribute_transfer`, `weak_reference`.")
                appendLine("- Audio markers MUST be one of: `fully_copy`, `partially_copy`, `reference`, `weak_reference`.")
                appendLine("- Format: `<Subject 1> (appears in [Shot 1]): fully_preserved - concrete details kept and ignored.`")
                appendLine("- Do NOT write `(S1)` speaker IDs inside `retention_analysis`.")
                appendLine()
                appendLine("detailed_description:")
                appendLine("- Begin with 1–2 sentences establishing visual style, lighting, and color grade BEFORE `[Shot 1]`.")
                appendLine("- `[Shot 1]` has NO timestamp. Any subsequent shot starts with `[Shot 2] At MM:SS.mmm, the camera cuts to...` with timestamps strictly inside ${durStr}s.")
                appendLine("- Insert `<Subject N>`, `<Picture N>`, `<Video N>`, `<Audio N>` consistently where they appear.")
                appendLine("- Write physical trajectories explicitly (starting pose/contact -> intermediate transfer -> ending state).")
            } else {
                appendLine("Output these EXACT 3 fields in this exact order (plain text, no markdown bolding on headers, no code fences):")
                appendLine("integrated_multimodal_description: [Shot 1] <visual style>, <initial framing>...")
                appendLine("overall_soundscape: <1-4 sentences of ambient and physical action sounds across the full clip; N/A only if complete silence requested>")
                appendLine("non_diegetic_music: <1-3 sentences describing instrumentation, tempo, rhythm, dynamics audible only to audience; or N/A>")
                appendLine()
                appendLine("- `[Shot 1]` has NO timestamp. Subsequent shots use `[Shot 2] At MM:SS.mmm, the camera cuts to...` within ${durStr}s.")
                when (mode) {
                    H3Mode.I2VA -> appendLine("- Anchor Shot 1 directly on `<Picture 1>` (identity, wardrobe, lighting, spatial layout) then progress through action onset -> continuous motion -> landing.")
                    H3Mode.FL2VA -> appendLine("- Connect Picture 1 (0.00s) to Picture 2 (${durStr}s) through a continuous physical trajectory that lands cleanly on Picture 2's exact pose, framing, and light.")
                    H3Mode.L2VA -> appendLine("- Establish a plausible opening state before converging smoothly onto `<Picture 1>`'s exact composition, lighting, and object states at ${durStr}s.")
                    else -> Unit
                }
            }

            appendLine()
            appendLine("### Shared MiniMax H3 Precision Rules")
            appendLine("- Camera motion: integrate naturally in prose using exact H3 vocabulary (`Zoom In/Out`, `Push In/Pull Out`, `Pan Left/Right`, `Truck Left/Right`, `Tilt Up/Down`, `Pedestal Up/Down`, `Arc Shot`, `Tracking Shot`, `Static Shot`, `Shake Slightly/Strongly`, `POV`, `Roll Clockwise/Counterclockwise`) plus optional `with small/large amplitude` and `at slow/fast speed`.")
            appendLine("- Dialogue & speakers: assign stable IDs `(S1)`, `(S2)` only to vocalizing subjects; wrap exact spoken words as `<d>[Language] verbatim text.</d>`. For off-screen voiceover, write `says in an off-screen voiceover: <d>[Lang] ...</d> while his/her lips remain completely closed.`")
            appendLine("- On-screen visible text: enclose verbatim text in straight double quotes.")
            if (mode == H3Mode.REF2VA) {
                appendLine("- End with `overall_soundscape:` (1-4 sentences, no dialogue repeated) and `non_diegetic_music:` (instrumentation/tempo/dynamics or `N/A`).")
            }
            if (assets.any { it.ignoreNotes.isNotBlank() }) {
                appendLine("- Explicitly enforce every IGNORE note from the reference manifest:")
                assets.filter { it.ignoreNotes.isNotBlank() }.forEach {
                    appendLine("  - ${labels[it.id]}: ignore ${it.ignoreNotes.trim()}")
                }
            }
            appendLine()
            appendLine("Output ONLY the final ready-to-paste MiniMax H3 prompt. No commentary before or after.")
        }.trim()
    }

    private fun buildKreaCompileInstructions(
        mode: KreaMode,
        userIntent: String,
        assets: List<MediaAsset>,
        labels: Map<String, String>,
    ): String = buildString {
        appendLine("## STAGE 3: COMPILE FINAL ${mode.code.uppercase()} PROMPT")
        if (userIntent.isNotBlank()) appendLine("User Intent: ${userIntent.trim()}")
        appendLine()
        when (mode) {
            KreaMode.KREA_2_CINEMATIC -> {
                appendLine("Strip ALL MiniMax H3 scaffolding (`[Shot]`, `retention_analysis`, `<Picture>`, soundscape).")
                appendLine("Write ONE dense, cohesive photographic prompt paragraph for Krea 2 covering in order:")
                appendLine("1. Medium & visual aesthetic (e.g., 35mm editorial photography, medium-format studio portrait)")
                appendLine("2. Subject invariants carried from the Stage 2 audit (exact face, complexion, hair, pose, wardrobe fabric/cut)")
                appendLine("3. Environment, spatial depth, and key props")
                appendLine("4. Camera & lens telemetry (focal length feel, aperture depth of field, angle, framing)")
                appendLine("5. Lighting direction, hard/soft stop, color temperature, skin/fabric micro-texture, and subtle atmospheric cues")
            }
            KreaMode.KREA_3_REF_EDIT -> {
                appendLine("Compile a precision Krea 3 reference-driven edit prompt (plain prose, no H3 tags) following strict Krea 3 ordering:")
                appendLine("1. Reference Mapping: refer to attached images naturally as `Image 1`, `Image 2`, etc. (mapped from ${assets.mapIndexed { idx, a -> "Image ${idx + 1}=${labels[a.id] ?: a.displayName}" }.joinToString(", ")}).")
                appendLine("2. What Stays Locked: explicitly name every face, identity detail, product/label, wardrobe element, or geometry that MUST remain untouched.")
                appendLine("3. What Changes: state the exact modification concisely; use the word \"only\" for single-object or isolated color/background edits, including hex color codes if specified.")
                appendLine("4. Lighting & Camera Continuity: specify matched key light direction, shadows, perspective, lens depth, and surface micro-texture so the edit looks natively photographed.")
            }
        }
        appendLine()
        appendLine("Output ONLY the final ready-to-paste Krea prompt. No commentary or markdown fences.")
    }.trim()

    /**
     * Builds the Stage 4 Closed-Loop QA prompt comparing original reference(s)
     * side-by-side against the generated H3/Krea render (image or video keyframes).
     */
    fun buildStage4QaText(
        target: PromptTarget,
        h3Mode: H3Mode,
        kreaMode: KreaMode,
        durationSec: Double,
        originalPrompt: String,
        userComplaints: String,
    ): String {
        val targetName = when (target) {
            PromptTarget.MINIMAX_H3_VIDEO -> "MiniMax H3 Video (${h3Mode.code}, ${formatSeconds(durationSec)}s)"
            PromptTarget.KREA_IMAGE -> "${kreaMode.code} (${kreaMode.label})"
        }
        return buildString {
            appendLine("## STAGE 4: CLOSED-LOOP OUTPUT QA & TARGETED V2 PATCH")
            appendLine("Target Profile: $targetName")
            appendLine("You are shown the ORIGINAL REFERENCE(S) first, followed by the GENERATED OUTPUT RENDER frame(s).")
            if (userComplaints.isNotBlank()) {
                appendLine("User-Noted Issues to Prioritize: ${userComplaints.trim()}")
            }
            appendLine()
            appendLine("### Original v1 Prompt")
            appendLine(originalPrompt.trim())
            appendLine()
            appendLine("### Required Response Format")
            appendLine("First, provide a clinical QA Audit with 0–10 scores and specific defect bullets:")
            appendLine("- **Identity Drift (X/10):** facial structure, hair, age, complexion differences")
            appendLine("- **Wardrobe & Prop Fidelity (X/10):** garment cut, texture, unwanted artifacts (e.g., extra jewelry/rings, sleeve clipping)")
            appendLine("- **Lighting & Color Continuity (X/10):** key direction, warmth/coolness, shadow mismatch")
            appendLine("- **Physics, Anatomy & Motion (X/10):** hand contact, weight transfer, camera trajectory, temporal flicker")
            appendLine("- **Targeted Patch Strategy:** 2–4 surgical fixes to apply without disturbing parts that already succeeded")
            appendLine()
            appendLine("Then output the exact delimiter line:")
            appendLine("===PATCHED_V2_PROMPT===")
            appendLine("Immediately after that line, output ONLY the complete, drop-in Patched v2 Prompt preserving the exact required $targetName structure.")
        }.trim()
    }

    /** Splits single-pass or QA output cleanly on a delimiter token. */
    fun splitByDelimiter(rawOutput: String, delimiter: String): Pair<String, String> {
        val idx = rawOutput.indexOf(delimiter)
        if (idx < 0) return "" to stripMarkdownFence(rawOutput.trim())
        val before = rawOutput.substring(0, idx).trim()
        val after = rawOutput.substring(idx + delimiter.length).trim()
        return before to stripMarkdownFence(after)
    }

    fun stripMarkdownFence(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        if (firstNewline < 0) return trimmed
        val body = trimmed.substring(firstNewline + 1)
        return if (body.endsWith("```")) body.dropLast(3).trim() else body.trim()
    }

    fun formatSeconds(sec: Double): String = String.format(Locale.US, "%.2f", sec)

    fun formatClock(sec: Double): String {
        val totalMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
        val mins = totalMs / 60_000L
        val remMs = totalMs % 60_000L
        val wholeSec = remMs / 1000L
        val ms = remMs % 1000L
        return String.format(Locale.US, "%02d:%02d.%03d", mins, wholeSec, ms)
    }
}
