package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val TAG = "PerceptualHashEngine"

data class VisualSignature(
    val dHash: Long,
    val aHash: Long,
    val colorHistogram: List<Float>,
    val aspectRatio: Float
) {
    val dHashHex: String
        get() = dHash.toULong().toString(16).padStart(16, '0').uppercase()

    fun toJson(): JSONObject = JSONObject().apply {
        put("dHash", dHash)
        put("aHash", aHash)
        put("aspectRatio", aspectRatio.toDouble())
        val histArray = JSONArray()
        colorHistogram.forEach { histArray.put(it.toDouble()) }
        put("colorHistogram", histArray)
    }

    companion object {
        fun fromJson(obj: JSONObject): VisualSignature {
            val histArray = obj.optJSONArray("colorHistogram") ?: JSONArray()
            val hist = List(histArray.length()) { idx -> histArray.optDouble(idx, 0.0).toFloat() }
            return VisualSignature(
                dHash = obj.optLong("dHash", 0L),
                aHash = obj.optLong("aHash", 0L),
                colorHistogram = hist,
                aspectRatio = obj.optDouble("aspectRatio", 1.0).toFloat()
            )
        }
    }
}

data class MediaFileMeta(
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val durationMs: Long = 0L
)

data class SimilarityBreakdown(
    val overallPercent: Int,
    val dHashSimilarityPercent: Int,
    val aHashSimilarityPercent: Int,
    val colorSimilarityPercent: Int,
    val hammingDistance: Int
)

object PerceptualHashEngine {

    fun computeSignature(bitmap: Bitmap): VisualSignature {
        val dHash = computeDHash(bitmap)
        val aHash = computeAHash(bitmap)
        val histogram = computeColorHistogram(bitmap)
        val ratio = if (bitmap.height > 0) bitmap.width.toFloat() / bitmap.height.toFloat() else 1f
        return VisualSignature(
            dHash = dHash,
            aHash = aHash,
            colorHistogram = histogram,
            aspectRatio = ratio
        )
    }

    /**
     * 64-bit Difference Hash (dHash):
     * Scales image to 9x8 grayscale and sets each bit if pixel(x, y) > pixel(x + 1, y).
     * Highly resilient to slight scaling, compression, and brightness changes.
     */
    fun computeDHash(source: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(source, 9, 8, true)
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val leftLuma = luminance(scaled.getPixel(x, y))
                val rightLuma = luminance(scaled.getPixel(x + 1, y))
                if (leftLuma > rightLuma) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        if (scaled != source) scaled.recycle()
        return hash
    }

    /**
     * 64-bit Average Hash (aHash):
     * Scales image to 8x8 grayscale and compares each pixel against the 64-pixel mean luminance.
     */
    fun computeAHash(source: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(source, 8, 8, true)
        val lumas = IntArray(64)
        var sum = 0
        var idx = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val l = luminance(scaled.getPixel(x, y))
                lumas[idx++] = l
                sum += l
            }
        }
        val avg = sum / 64
        var hash = 0L
        for (i in 0 until 64) {
            if (lumas[i] >= avg) {
                hash = hash or (1L shl i)
            }
        }
        if (scaled != source) scaled.recycle()
        return hash
    }

    /**
     * 24-bin normalized RGB channel histogram (8 bins per R, G, B channel).
     */
    fun computeColorHistogram(source: Bitmap): List<Float> {
        val scaled = Bitmap.createScaledBitmap(source, 16, 16, true)
        val bins = FloatArray(24)
        val totalPixels = 256f
        for (y in 0 until 16) {
            for (x in 0 until 16) {
                val pixel = scaled.getPixel(x, y)
                val rBin = (Color.red(pixel) * 8) / 256
                val gBin = (Color.green(pixel) * 8) / 256
                val bBin = (Color.blue(pixel) * 8) / 256
                bins[rBin.coerceIn(0, 7)] += 1f
                bins[8 + gBin.coerceIn(0, 7)] += 1f
                bins[16 + bBin.coerceIn(0, 7)] += 1f
            }
        }
        if (scaled != source) scaled.recycle()
        val normFactor = totalPixels * 3f
        return bins.map { it / normFactor }
    }

    private fun luminance(pixel: Int): Int {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int = java.lang.Long.bitCount(hashA xor hashB)

    fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-6) 0f else (dot / denom).toFloat().coerceIn(0f, 1f)
    }

    fun compareSignatures(candidate: VisualSignature, reference: VisualSignature): SimilarityBreakdown {
        val dHamming = hammingDistance(candidate.dHash, reference.dHash)
        val aHamming = hammingDistance(candidate.aHash, reference.aHash)
        val dSim = ((64 - dHamming) / 64f * 100f).coerceIn(0f, 100f)
        val aSim = ((64 - aHamming) / 64f * 100f).coerceIn(0f, 100f)
        val colorSim = (cosineSimilarity(candidate.colorHistogram, reference.colorHistogram) * 100f)
            .coerceIn(0f, 100f)

        val ratioPenalty = if (max(candidate.aspectRatio, reference.aspectRatio) /
            max(0.01f, min(candidate.aspectRatio, reference.aspectRatio)) > 1.8f
        ) 8f else 0f

        val blended = (dSim * 0.55f + aSim * 0.25f + colorSim * 0.20f - ratioPenalty)
            .toInt()
            .coerceIn(0, 100)

        return SimilarityBreakdown(
            overallPercent = blended,
            dHashSimilarityPercent = dSim.toInt(),
            aHashSimilarityPercent = aSim.toInt(),
            colorSimilarityPercent = colorSim.toInt(),
            hammingDistance = dHamming
        )
    }

    fun bestMatchAgainstSamples(
        candidate: VisualSignature,
        samples: List<VisualSignature>
    ): SimilarityBreakdown {
        if (samples.isEmpty()) {
            return SimilarityBreakdown(0, 0, 0, 0, 64)
        }
        return samples
            .map { compareSignatures(candidate, it) }
            .maxBy { it.overallPercent }
    }

    fun loadScaledBitmap(context: Context, uri: Uri, maxDim: Int = 768): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val largest = max(w, h)
                    if (largest > maxDim) {
                        val scale = maxDim.toFloat() / largest.toFloat()
                        decoder.setTargetSize(
                            max(1, (w * scale).toInt()),
                            max(1, (h * scale).toInt())
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, boundsOpts)
                }
                var sampleSize = 1
                val largest = max(boundsOpts.outWidth, boundsOpts.outHeight)
                while (largest / sampleSize > maxDim * 2) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode bitmap for $uri", e)
            null
        }
    }

    fun loadLocalBitmap(filePath: String): Bitmap? {
        return try {
            BitmapFactory.decodeFile(filePath)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode local file $filePath", e)
            null
        }
    }

    fun extractVideoKeyframes(
        context: Context,
        uri: Uri,
        frameCount: Int = 3
    ): Pair<List<Bitmap>, Long> {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        var durationMs = 0L
        try {
            retriever.setDataSource(context, uri)
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationMs = durationStr?.toLongOrNull() ?: 0L
            val ratios = when {
                frameCount <= 1 -> listOf(0.35)
                frameCount == 2 -> listOf(0.2, 0.7)
                else -> listOf(0.15, 0.50, 0.85)
            }
            for (ratio in ratios) {
                val timeUs = if (durationMs > 0L) (durationMs * 1000L * ratio).toLong() else 0L
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                if (raw != null) {
                    val scaled = scaleBitmapDown(raw, 640)
                    if (scaled != raw) raw.recycle()
                    frames.add(scaled)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract video keyframes for $uri", e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
        return frames to durationMs
    }

    fun scaleBitmapDown(source: Bitmap, maxDim: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDim) return source
        val scale = maxDim.toFloat() / largest.toFloat()
        return Bitmap.createScaledBitmap(
            source,
            max(1, (source.width * scale).toInt()),
            max(1, (source.height * scale).toInt()),
            true
        )
    }

    fun saveLocalSampleThumbnail(context: Context, uri: Uri, fileName: String): String? {
        val bitmap = loadScaledBitmap(context, uri, maxDim = 512) ?: return null
        return try {
            val dir = File(context.filesDir, "trained_samples").apply { mkdirs() }
            val outFile = File(dir, "$fileName.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            outFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist local sample thumbnail", e)
            null
        }
    }

    fun queryMediaFileMetadata(context: Context, uri: Uri): MediaFileMeta {
        var name = uri.lastPathSegment ?: "medya"
        var size = 0L
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val isVideo = mime.startsWith("video/")
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query metadata for $uri", e)
        }
        return MediaFileMeta(
            displayName = name,
            sizeBytes = size,
            mimeType = mime,
            isVideo = isVideo
        )
    }

    fun readUriBytesUnderLimit(
        context: Context,
        uri: Uri,
        maxBytes: Int = 14 * 1024 * 1024
    ): ByteArray? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        return null
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading bytes from $uri", e)
            null
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) String.format("%.1f MB", mb) else String.format("%.0f KB", kb)
    }
}
