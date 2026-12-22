package com.gatobolso.updatecontacts.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import java.io.File
import kotlin.math.max

/**
 * Computes compact 64-bit perceptual difference hashes (dHash) so we can detect
 * when a WhatsApp or Telegram candidate photo is visually the same as a contact's
 * current photo even after JPEG recompression, resizing, or Google Contacts sync.
 */
object ImageSimilarityHelper {

    const val DEFAULT_MAX_HAMMING_DISTANCE = 8

    fun computeDHashForFile(path: String): Long? {
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, 64)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@runCatching null
            try {
                computeDHash(bmp)
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }

    fun computeDHashForUri(context: Context, uriString: String): Long? {
        if (uriString.isBlank()) return null
        return runCatching {
            val uri = uriString.toUri()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return@runCatching null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, 64)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching null
            try {
                computeDHash(bmp)
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }

    fun computeDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        return try {
            val pixels = IntArray(9 * 8)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            var hash = 0L
            var bit = 0
            for (y in 0 until 8) {
                val row = y * 9
                for (x in 0 until 8) {
                    val left = luminance(pixels[row + x])
                    val right = luminance(pixels[row + x + 1])
                    if (right > left) {
                        hash = hash or (1L shl bit)
                    }
                    bit++
                }
            }
            hash
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun areSimilar(
        hashA: Long?,
        hashB: Long?,
        maxDistance: Int = DEFAULT_MAX_HAMMING_DISTANCE
    ): Boolean {
        if (hashA == null || hashB == null) return false
        return hammingDistance(hashA, hashB) <= maxDistance
    }

    private fun luminance(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    private fun calculateSampleSize(width: Int, height: Int, targetMinSide: Int): Int {
        var sample = 1
        val maxDim = max(width, height)
        while (maxDim / (sample * 2) >= targetMinSide) {
            sample *= 2
        }
        return sample
    }
}
