package com.lokal.studio

import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.H3Mode
import com.lokal.studio.model.KreaMode
import com.lokal.studio.model.MediaAsset
import com.lokal.studio.model.PromptTarget
import com.lokal.studio.model.ReferenceRole
import com.lokal.studio.prompts.PromptCompiler
import com.lokal.studio.prompts.PromptValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptCompilerAndValidatorTest {

    @Test
    fun assignReferenceLabelsNumbersEachKindIndependently() {
        val assets = listOf(
            MediaAsset(id = "a1", uriString = "u1", displayName = "char.jpg", kind = AssetKind.IMAGE),
            MediaAsset(id = "a2", uriString = "u2", displayName = "clip.mp4", kind = AssetKind.VIDEO),
            MediaAsset(id = "a3", uriString = "u3", displayName = "bg.jpg", kind = AssetKind.IMAGE),
            MediaAsset(id = "a4", uriString = "", displayName = "voice.wav", kind = AssetKind.AUDIO_REF),
        )
        val labels = PromptCompiler.assignReferenceLabels(assets)
        assertEquals("<Picture 1>", labels["a1"])
        assertEquals("<Video 1>", labels["a2"])
        assertEquals("<Picture 2>", labels["a3"])
        assertEquals("<Audio 1>", labels["a4"])
    }

    @Test
    fun recommendH3ModeSelectsExpectedModes() {
        assertEquals(H3Mode.T2VA, PromptCompiler.recommendH3Mode(emptyList()))

        val firstOnly = listOf(
            MediaAsset(uriString = "u1", displayName = "p1.jpg", kind = AssetKind.IMAGE, role = ReferenceRole.FIRST_FRAME),
        )
        assertEquals(H3Mode.I2VA, PromptCompiler.recommendH3Mode(firstOnly))

        val lastOnly = listOf(
            MediaAsset(uriString = "u1", displayName = "p1.jpg", kind = AssetKind.IMAGE, role = ReferenceRole.LAST_FRAME),
        )
        assertEquals(H3Mode.L2VA, PromptCompiler.recommendH3Mode(lastOnly))

        val firstAndLast = listOf(
            MediaAsset(uriString = "u1", displayName = "p1.jpg", kind = AssetKind.IMAGE, role = ReferenceRole.FIRST_FRAME),
            MediaAsset(uriString = "u2", displayName = "p2.jpg", kind = AssetKind.IMAGE, role = ReferenceRole.LAST_FRAME),
        )
        assertEquals(H3Mode.FL2VA, PromptCompiler.recommendH3Mode(firstAndLast))

        val multiRef = firstAndLast + MediaAsset(uriString = "u3", displayName = "motion.mp4", kind = AssetKind.VIDEO)
        assertEquals(H3Mode.REF2VA, PromptCompiler.recommendH3Mode(multiRef))
    }

    @Test
    fun validatorPassesValidRef2VaPrompt() {
        val validRef2Va = """
            subject_definitions:
            <Subject 1> is the woman from <Picture 1>, wearing a matte black wool coat with a silver buckle.
            <Video 1> provides the slow handheld tracking motion and neon-lit street pacing.

            summary:
            [reference generation] <Subject 1> walks down a rain-slicked alley following the pacing of <Video 1>.

            retention_analysis:
            <Subject 1> (appears in [Shot 1], [Shot 2]): fully_preserved - face geometry, dark bob hair, and wool coat remain locked.
            <Video 1> (camera pacing): weak_reference - retains slow forward push rhythm without copying background signage.

            detailed_description:
            The target video uses a grounded 35mm live-action style with wet specular reflections and cool sodium streetlights.
            [Shot 1] A medium-wide tracking shot follows <Subject 1> (S1) stepping off a wet curb as the camera pushes in with small amplitude at slow speed. She glances toward the right and speaks calmly, <d>[English] We take the side exit.</d>
            [Shot 2] At 00:04.200, the camera cuts to a tight close-up of <Subject 1> tightening her collar as rain beads on her wool shoulders.

            overall_soundscape:
            Steady rain patters on asphalt while soft leather footsteps splash through shallow puddles.

            non_diegetic_music:
            N/A
        """.trimIndent()

        val report = PromptValidator.validate(
            prompt = validRef2Va,
            target = PromptTarget.MINIMAX_H3_VIDEO,
            h3Mode = H3Mode.REF2VA,
            kreaMode = KreaMode.KREA_2_CINEMATIC,
            durationSec = 8.0,
        )
        assertTrue("Expected zero errors, got: ${report.issues}", report.errorCount == 0)
        assertTrue(report.isClean)
    }

    @Test
    fun validatorCatchesI2VaMissingHeaderAndTimestampOverflow() {
        val badPrompt = """
            integrated_multimodal_description: [Shot 1] Live-action scene.
            [Shot 2] At 00:12.000, the camera cuts to a close-up. <d>[English] Unclosed dialogue
            overall_soundscape: Wind blows.
            non_diegetic_music: N/A
        """.trimIndent()

        val report = PromptValidator.validate(
            prompt = badPrompt,
            target = PromptTarget.MINIMAX_H3_VIDEO,
            h3Mode = H3Mode.I2VA,
            kreaMode = KreaMode.KREA_2_CINEMATIC,
            durationSec = 6.0,
        )
        assertTrue("Expected >= 3 errors (missing I2VA line, timestamp > 6s, unclosed <d>)", report.errorCount >= 3)
    }

    @Test
    fun validatorCatchesH3ScaffoldingLeakedIntoKreaPrompt() {
        val leaked = "integrated_multimodal_description: [Shot 1] Portrait of a ceramic bottle on travertine stone."
        val report = PromptValidator.validate(
            prompt = leaked,
            target = PromptTarget.KREA_IMAGE,
            h3Mode = H3Mode.T2VA,
            kreaMode = KreaMode.KREA_2_CINEMATIC,
            durationSec = 6.0,
        )
        assertEquals(1, report.errorCount)
    }

    @Test
    fun splitByDelimiterStripsCodeFences() {
        val raw = """
            1. Subject Invariants: dark jacket.
            ===FINAL_PROMPT===
            ```text
            integrated_multimodal_description: [Shot 1] Live-action test.
            overall_soundscape: Quiet hum.
            non_diegetic_music: N/A
            ```
        """.trimIndent()

        val (audit, prompt) = PromptCompiler.splitByDelimiter(raw, "===FINAL_PROMPT===")
        assertEquals("1. Subject Invariants: dark jacket.", audit)
        assertTrue(prompt.startsWith("integrated_multimodal_description:"))
        assertTrue(!prompt.contains("```"))
    }
}
