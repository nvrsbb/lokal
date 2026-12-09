package com.lokal.studio

import com.lokal.studio.media.FrameBudgetPlanner
import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.MediaAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameBudgetPlannerTest {

    @Test
    fun allocateSlotsEnforcesBigMoeOnEdgeEightImageCap() {
        val assets = listOf(
            MediaAsset(id = "img1", uriString = "u1", displayName = "1.jpg", kind = AssetKind.IMAGE),
            MediaAsset(id = "img2", uriString = "u2", displayName = "2.jpg", kind = AssetKind.IMAGE),
            MediaAsset(id = "vid1", uriString = "u3", displayName = "a.mp4", kind = AssetKind.VIDEO, requestedKeyframes = 5),
            MediaAsset(id = "vid2", uriString = "u4", displayName = "b.mp4", kind = AssetKind.VIDEO, requestedKeyframes = 5),
            MediaAsset(id = "aud1", uriString = "", displayName = "v.wav", kind = AssetKind.AUDIO_REF),
        )
        val slots = FrameBudgetPlanner.allocateSlots(assets, maxSlots = 8)
        assertEquals(1, slots["img1"])
        assertEquals(1, slots["img2"])
        assertEquals(3, slots["vid1"])
        assertEquals(3, slots["vid2"])
        assertEquals(0, slots["aud1"])
        assertEquals(8, slots.values.sum())
    }

    @Test
    fun selectSmartKeyframesAnchorsFirstMiddleLastAndTopScenePeak() {
        val candidates = listOf(
            0.0 to 0.00f,
            1.0 to 0.04f,
            2.0 to 0.85f, // strong scene cut peak
            3.0 to 0.05f,
            4.0 to 0.06f, // midpoint
            5.0 to 0.04f,
            6.0 to 0.12f,
            7.0 to 0.03f,
            8.0 to 0.02f, // end
        )
        val picked = FrameBudgetPlanner.selectSmartKeyframes(candidates, targetCount = 4)
        val times = picked.map { it.first }
        assertEquals(4, times.size)
        assertEquals(0.0, times.first(), 0.001)
        assertEquals(8.0, times.last(), 0.001)
        assertTrue("Expected midpoint 4.0s to be anchored, got $times", 4.0 in times)
        assertTrue("Expected strong scene-cut peak 2.0s to be selected, got $times", 2.0 in times)
        assertEquals(times.sorted(), times)
    }
}
