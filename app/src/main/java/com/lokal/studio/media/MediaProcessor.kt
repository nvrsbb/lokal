package com.lokal.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import com.lokal.studio.model.EncodedFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 100% on-device visual & video ingestion engine for Galaxy Z Fold 6.
 * Uses Android's native ImageDecoder (EXIF + HEIC/WebP/JPEG + decode-time downscaling)
 * and Snapdragon hardware-accelerated MediaMetadataRetriever (zero external ffmpeg binary needed).
 */
class MediaProcessor(private val context: Context) {

    data class VideoExtractionResult(
        val durationSec: Double,
        val frames: List<EncodedFrame>,
    )

    fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "asset"
    }

    /**
     * Loads an image URI (including Android Photo Picker content://media/picker/... URIs,
     * Samsung HEIC, WebP, PNG, JPEG), applies EXIF rotation, downscales to [maxLongEdge],
     * and encodes as an inline JPEG base64 data URI.
     */
    suspend fun processImage(
        uri: Uri,
        label: String,
        maxLongEdge: Int,
        jpegQuality: Int,
    ): EncodedFrame = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver

        // Primary path: Android ImageDecoder (API 29+) — single stream open, native EXIF & HEIC support,
        // and decode-time downscaling so 50MP/200MP Samsung photos never spike RAM.
        val bitmap: Bitmap = runCatching {
            val source = ImageDecoder.createSource(resolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width.coerceAtLeast(1)
                val h = info.size.height.coerceAtLeast(1)
                val longEdge = max(w, h)
                if (longEdge > maxLongEdge) {
                    val scale = maxLongEdge.toFloat() / longEdge.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        }.getOrElse {
            // Fallback path: single-read ByteArray decode via BitmapFactory + ExifInterface
            val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to open image URI: $uri")
            require(rawBytes.isNotEmpty()) { "Selected image file is empty" }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val rawLong = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sampleSize = 1
            while (rawLong / (sampleSize * 2) >= maxLongEdge) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: error("Failed to decode image bitmap")

            val orientation = runCatching {
                ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val rotated = applyExifOrientation(decoded, orientation)
            if (rotated !== decoded) decoded.recycle()
            val scaled = scaleDownIfNeeded(rotated, maxLongEdge)
            if (scaled !== rotated) rotated.recycle()
            scaled
        }

        val finalBitmap = scaleDownIfNeeded(bitmap, maxLongEdge)
        if (finalBitmap !== bitmap) bitmap.recycle()

        val encoded = encodeBitmapAsJpegDataUri(finalBitmap, label, null, jpegQuality, 0f)
        finalBitmap.recycle()
        encoded
    }

    /**
     * Extracts [targetKeyframes] smart keyframes from a video clip:
     * 1. Probes lightweight luma signatures across ~12 candidate points via MediaMetadataRetriever
     * 2. Scores inter-frame visual change (scene-change / motion delta)
     * 3. Selects opening + midpoint + closing + top motion peaks via [FrameBudgetPlanner]
     * 4. Encodes selected frames at [maxLongEdge] into inline JPEG data URIs.
     */
    suspend fun extractVideoKeyframes(
        uri: Uri,
        videoLabel: String,
        targetKeyframes: Int,
        maxLongEdge: Int,
        jpegQuality: Int,
    ): VideoExtractionResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var pfdToClose: android.os.ParcelFileDescriptor? = null
        try {
            runCatching {
                retriever.setDataSource(context, uri)
            }.getOrElse {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: error("Unable to open video URI: $uri")
                pfdToClose = pfd
                retriever.setDataSource(pfd.fileDescriptor)
            }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(100L)
                ?: 4_000L
            val durationSec = durationMs / 1000.0
            val count = targetKeyframes.coerceIn(1, 8)

            // Sample up to 12 lightweight probe points for fast scene-change detection
            val probeCount = max(count * 2, 10).coerceAtMost(14)
            val endMarginUs = (durationMs * 1000L - 120_000L).coerceAtLeast(0L)
            val probeTimesUs = (0 until probeCount).map { idx ->
                if (probeCount == 1) 0L else (endMarginUs * idx) / (probeCount - 1)
            }

            var prevLuma: FloatArray? = null
            val scoredCandidates = ArrayList<Pair<Double, Float>>(probeCount)
            for (timeUs in probeTimesUs) {
                val thumb = retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    64,
                    36,
                ) ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

                val luma = thumb?.let { computeLumaGrid(it) }
                thumb?.recycle()

                val diffScore = if (luma != null && prevLuma != null) {
                    meanAbsDiff(prevLuma, luma)
                } else {
                    0f
                }
                if (luma != null) prevLuma = luma
                scoredCandidates += (timeUs / 1_000_000.0) to diffScore
            }

            val selected = FrameBudgetPlanner.selectSmartKeyframes(scoredCandidates, count)
            val frames = selected.mapIndexedNotNull { idx, (tsSec, score) ->
                val timeUs = (tsSec * 1_000_000.0).toLong().coerceIn(0L, durationMs * 1000L)
                val fullFrame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return@mapIndexedNotNull null

                val scaled = scaleDownIfNeeded(fullFrame, maxLongEdge)
                if (scaled !== fullFrame) fullFrame.recycle()

                val label = "$videoLabel Frame ${idx + 1}/${selected.size}"
                val encoded = encodeBitmapAsJpegDataUri(scaled, label, tsSec, jpegQuality, score)
                scaled.recycle()
                encoded
            }

            VideoExtractionResult(durationSec = durationSec, frames = frames)
        } finally {
            runCatching { retriever.release() }
            runCatching { pfdToClose?.close() }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxLongEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longEdge = max(w, h)
        if (longEdge <= maxLongEdge) return bitmap
        val scale = maxLongEdge.toFloat() / longEdge.toFloat()
        val newW = (w * scale).roundToInt().coerceAtLeast(1)
        val newH = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun encodeBitmapAsJpegDataUri(
        bitmap: Bitmap,
        label: String,
        timestampSec: Double?,
        jpegQuality: Int,
        sceneScore: Float,
    ): EncodedFrame {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(55, 95), out)
        val bytes = out.toByteArray()
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return EncodedFrame(
            label = label,
            timestampSec = timestampSec,
            width = bitmap.width,
            height = bitmap.height,
            dataUri = "data:image/jpeg;base64,$base64",
            byteSize = bytes.size,
            sceneChangeScore = sceneScore,
        )
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun computeLumaGrid(bitmap: Bitmap): FloatArray {
        val w = bitmap.width.coerceAtMost(32)
        val h = bitmap.height.coerceAtMost(18)
        val small = if (bitmap.width != w || bitmap.height != h) {
            Bitmap.createScaledBitmap(bitmap, w, h, false)
        } else {
            bitmap
        }
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        val luma = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        return luma
    }

    private fun meanAbsDiff(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        if (len == 0) return 0f
        var sum = 0f
        for (i in 0 until len) {
            sum += abs(a[i] - b[i])
        }
        return sum / len
    }
}
