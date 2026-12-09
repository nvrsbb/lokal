package com.lokal.studio.media

import com.lokal.studio.model.AssetKind
import com.lokal.studio.model.MediaAsset
import kotlin.math.abs

/**
 * Pure Kotlin helper that enforces BigMoeOnEdge's strict 8-image-per-message cap
 * and selects high-information video timestamps (first + middle + last + top scene-change peaks).
 */
object FrameBudgetPlanner {

    /**
     * Computes how many vision frames each asset may emit so total images <= [maxSlots].
     * Static images always receive 1 slot first (up to [maxSlots]); remaining slots are
     * distributed proportionally across video assets (minimum 1 frame per video when slots remain).
     */
    fun allocateSlots(assets: List<MediaAsset>, maxSlots: Int = 8): Map<String, Int> {
        val cap = maxSlots.coerceAtLeast(1)
        val result = LinkedHashMap<String, Int>(assets.size)
        var remaining = cap

        val images = assets.filter { it.kind == AssetKind.IMAGE }
        val videos = assets.filter { it.kind == AssetKind.VIDEO }
        val audios = assets.filter { it.kind == AssetKind.AUDIO_REF }

        audios.forEach { result[it.id] = 0 }

        for (img in images) {
            if (remaining > 0) {
                result[img.id] = 1
                remaining--
            } else {
                result[img.id] = 0
            }
        }

        if (videos.isEmpty() || remaining <= 0) {
            videos.forEach { result[it.id] = 0 }
            return result
        }

        // Round-robin distribution up to each video's requestedKeyframes
        val allocated = IntArray(videos.size)
        var progress = true
        while (remaining > 0 && progress) {
            progress = false
            for (i in videos.indices) {
                val target = videos[i].requestedKeyframes.coerceIn(1, cap)
                if (remaining > 0 && allocated[i] < target) {
                    allocated[i]++
                    remaining--
                    progress = true
                }
            }
        }

        videos.forEachIndexed { idx, video ->
            result[video.id] = allocated[idx]
        }
        return result
    }

    /**
     * Selects up to [targetCount] timestamps (in seconds) from candidate `(timestampSec, diffScore)` samples:
     * - Always anchors first frame (index 0) and last frame (last index) when count >= 2
     * - Anchors midpoint when count >= 3
     * - Fills remaining slots with highest scene-change difference scores separated by min spacing
     * - Returns timestamps sorted chronologically.
     */
    fun selectSmartKeyframes(
        candidates: List<Pair<Double, Float>>,
        targetCount: Int,
    ): List<Pair<Double, Float>> {
        if (candidates.isEmpty() || targetCount <= 0) return emptyList()
        if (candidates.size <= targetCount) return candidates.sortedBy { it.first }

        val sorted = candidates.sortedBy { it.first }
        val chosenIndices = linkedSetOf<Int>()

        // Always include opening frame
        chosenIndices += 0
        if (targetCount >= 2) {
            chosenIndices += sorted.lastIndex
        }
        if (targetCount >= 3 && sorted.size >= 3) {
            chosenIndices += sorted.size / 2
        }

        val totalSpan = (sorted.last().first - sorted.first().first).coerceAtLeast(0.1)
        val minSpacingSec = (totalSpan / (targetCount * 1.6)).coerceAtLeast(0.25)

        // Pick top scene-change peaks respecting temporal spacing
        val ranked = sorted.indices
            .filter { it !in chosenIndices }
            .sortedByDescending { sorted[it].second }

        for (idx in ranked) {
            if (chosenIndices.size >= targetCount) break
            val ts = sorted[idx].first
            val tooClose = chosenIndices.any { abs(sorted[it].first - ts) < minSpacingSec }
            if (!tooClose) {
                chosenIndices += idx
            }
        }

        // Backfill evenly if spacing rejected too many candidates
        if (chosenIndices.size < targetCount) {
            for (idx in ranked) {
                if (chosenIndices.size >= targetCount) break
                chosenIndices += idx
            }
        }

        return chosenIndices.sorted().map { sorted[it] }
    }
}
