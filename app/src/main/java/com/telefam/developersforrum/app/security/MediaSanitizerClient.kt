package com.telefam.developersforrum.app.security

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.webkit.MimeTypeMap
import com.telefam.developersforrum.app.core.ImageMagicKind
import com.telefam.developersforrum.app.core.NativeCoreEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class CropViewportParams(
    val aspectRatio: Float, // 1f for avatar, 16f/9f for background
    val scale: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f
)

data class SanitizedLocalMedia(
    val sanitizedFile: File,
    val width: Int,
    val height: Int,
    val byteSize: Long
)

/**
 * Isolated Client-Side Media Sanitizer:
 * - Stages untrusted Photo Picker streams into an isolated private temp directory (0600, random UUID).
 * - Checks MIME & extension in isolation AND verifies magic bytes (JPEG/PNG/WebP via C++ core).
 * - Enforces dimension bounds before full pixel allocation.
 * - Decodes pixels, applies user crop, strips ALL EXIF/XMP/GPS/ICC metadata, scales down,
 *   re-encodes as compressed JPEG, and saves under a fresh random UUID filename.
 */
class MediaSanitizerClient(private val context: Context) {

    private val isolatedStagingDir = File(context.cacheDir, "isolated_media_staging").apply { mkdirs() }
    private val sanitizedOutDir = File(context.filesDir, "sanitized_uploads").apply { mkdirs() }

    suspend fun inspectAndStagePreview(sourceUri: Uri): File? = withContext(Dispatchers.IO) {
        val claimedMime = context.contentResolver.getType(sourceUri)?.substringBefore(';')?.trim()?.lowercase()
        if (claimedMime != null && claimedMime !in ALLOWED_MIMES) {
            return@withContext null
        }
        val extFromMime = claimedMime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.lowercase()
        val extFromPath = MimeTypeMap.getFileExtensionFromUrl(sourceUri.toString()).lowercase()
        val ext = extFromMime ?: extFromPath
        if (ext.isNotBlank() && ext !in ALLOWED_EXTS) {
            return@withContext null
        }

        val stagedFile = File(isolatedStagingDir, "stage_${UUID.randomUUID()}.tmp")
        try {
            var totalBytes = 0L
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(stagedFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_RAW_BYTES) {
                            stagedFile.delete()
                            return@withContext null
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return@withContext null

            if (totalBytes < 12L) {
                stagedFile.delete()
                return@withContext null
            }

            // Magic byte verification (never trust extension or MIME alone)
            val header = ByteArray(16)
            FileInputStream(stagedFile).use { fis ->
                if (fis.read(header) < 12) {
                    stagedFile.delete()
                    return@withContext null
                }
            }
            if (NativeCoreEngine.inspectImageMagicBytes(header) == ImageMagicKind.UNKNOWN) {
                stagedFile.delete()
                return@withContext null
            }

            // Bounds check prior to allocation
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(stagedFile.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0 || w > MAX_INPUT_DIM || h > MAX_INPUT_DIM || w.toLong() * h.toLong() > MAX_INPUT_PIXELS) {
                stagedFile.delete()
                return@withContext null
            }

            stagedFile
        } catch (_: Throwable) {
            stagedFile.delete()
            null
        }
    }

    suspend fun decodePreviewBitmap(stagedFile: File, maxDim: Int = 1440): Bitmap? = withContext(Dispatchers.IO) {
        decodeOrientedSubsampled(stagedFile, maxDim)
    }

    suspend fun cropReencodeAndCompress(
        stagedFile: File,
        isAvatar: Boolean,
        crop: CropViewportParams
    ): SanitizedLocalMedia? = withContext(Dispatchers.IO) {
        try {
            val decoded = decodeOrientedSubsampled(stagedFile, if (isAvatar) 1200 else 1920)
                ?: return@withContext null

            val outW = if (isAvatar) 512 else 1280
            val outH = if (isAvatar) 512 else 720

            val croppedBitmap = renderCroppedBitmap(decoded, outW, outH, crop)
            if (!decoded.isRecycled && decoded !== croppedBitmap) {
                decoded.recycle()
            }

            // Re-encode fresh compressed JPEG (strips all EXIF/XMP/GPS/ICC)
            val compressedBytes = compressJpegWithinBudget(
                bitmap = croppedBitmap,
                maxBytes = if (isAvatar) 350 * 1024 else 750 * 1024
            )
            croppedBitmap.recycle()
            if (compressedBytes.isEmpty()) return@withContext null

            // Rename strictly to random UUID
            val prefix = if (isAvatar) "avatar" else "bg"
            val destFile = File(sanitizedOutDir, "${prefix}_${UUID.randomUUID()}.jpg")
            destFile.writeBytes(compressedBytes)

            SanitizedLocalMedia(
                sanitizedFile = destFile,
                width = outW,
                height = outH,
                byteSize = compressedBytes.size.toLong()
            )
        } catch (_: Throwable) {
            null
        } finally {
            stagedFile.delete()
        }
    }

    private fun decodeOrientedSubsampled(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var inSampleSize = 1
        while (rawW / inSampleSize > maxDim * 2 || rawH / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun renderCroppedBitmap(
        src: Bitmap,
        targetW: Int,
        targetH: Int,
        crop: CropViewportParams
    ): Bitmap {
        val srcW = src.width.toFloat()
        val srcH = src.height.toFloat()
        val srcAspect = srcW / srcH
        val targetAspect = targetW.toFloat() / targetH.toFloat()

        val baseCropW: Float
        val baseCropH: Float
        if (srcAspect > targetAspect) {
            baseCropH = srcH
            baseCropW = srcH * targetAspect
        } else {
            baseCropW = srcW
            baseCropH = srcW / targetAspect
        }

        val clampedScale = crop.scale.coerceIn(1f, 4f)
        val cropW = (baseCropW / clampedScale).coerceIn(32f, srcW)
        val cropH = (baseCropH / clampedScale).coerceIn(32f, srcH)

        val maxShiftX = ((srcW - cropW) / 2f).coerceAtLeast(0f)
        val maxShiftY = ((srcH - cropH) / 2f).coerceAtLeast(0f)

        val centerX = (srcW / 2f) - (crop.offsetXFraction.coerceIn(-1f, 1f) * maxShiftX)
        val centerY = (srcH / 2f) - (crop.offsetYFraction.coerceIn(-1f, 1f) * maxShiftY)

        val left = (centerX - cropW / 2f).toInt().coerceIn(0, (src.width - 1).coerceAtLeast(0))
        val top = (centerY - cropH / 2f).toInt().coerceIn(0, (src.height - 1).coerceAtLeast(0))
        val right = (left + cropW.toInt()).coerceIn(left + 1, src.width)
        val bottom = (top + cropH.toInt()).coerceIn(top + 1, src.height)

        val output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, Rect(left, top, right, bottom), Rect(0, 0, targetW, targetH), paint)
        return output
    }

    private fun compressJpegWithinBudget(bitmap: Bitmap, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        var quality = 84
        while (quality >= 58) {
            baos.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            if (baos.size() <= maxBytes) break
            quality -= 8
        }
        return baos.toByteArray()
    }

    companion object {
        private const val MAX_RAW_BYTES = 15L * 1024L * 1024L
        private const val MAX_INPUT_DIM = 8192
        private const val MAX_INPUT_PIXELS = 36_000_000L
        private val ALLOWED_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
        private val ALLOWED_EXTS = setOf("jpg", "jpeg", "png", "webp")
    }
}
