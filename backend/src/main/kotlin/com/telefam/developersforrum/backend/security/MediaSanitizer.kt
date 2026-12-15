package com.telefam.developersforrum.backend.security

import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

enum class MediaKind {
    AVATAR,
    BACKGROUND
}

data class SanitizedMediaResult(
    val mediaId: UUID,
    val storageKey: String,
    val file: File,
    val mimeType: String,
    val byteSize: Long,
    val width: Int,
    val height: Int,
    val sha256Hex: String
)

/**
 * Isolated media sanitizer:
 * 1. Validates byte bounds, extension/MIME whitelist in isolation, and binary magic header (never trusts client filename).
 * 2. Inspects dimensions via ImageReader prior to pixel decode to stop decompression bombs.
 * 3. Decodes pixels into a fresh RGB BufferedImage (stripping all EXIF/GPS/XMP/ICC/trailing payloads).
 * 4. Downscales to safe max bounds, re-encodes as compressed JPEG, assigns a fresh UUID filename,
 *    and enforces canonical path confinement inside mediaRoot.
 */
class MediaSanitizer(private val mediaRoot: File) {

    init {
        if (!mediaRoot.exists()) {
            mediaRoot.mkdirs()
        }
    }

    fun inspectAndSanitize(
        userId: UUID,
        kind: MediaKind,
        rawBytes: ByteArray,
        claimedMimeType: String?,
        claimedExtension: String?
    ): SanitizedMediaResult? {
        if (rawBytes.size < 12 || rawBytes.size > MAX_RAW_BYTES) return null

        // Verify claimed MIME & extension in isolation if provided
        if (!claimedMimeType.isNullOrBlank()) {
            val cleanMime = claimedMimeType.substringBefore(';').trim().lowercase()
            if (cleanMime !in ALLOWED_MIME_TYPES) return null
        }
        if (!claimedExtension.isNullOrBlank()) {
            val cleanExt = claimedExtension.trim().lowercase().removePrefix(".")
            if (cleanExt !in ALLOWED_EXTENSIONS) return null
        }

        // Reject text/vector/script payloads regardless of extension or MIME
        val prefix = String(rawBytes, 0, minOf(rawBytes.size, 64), Charsets.US_ASCII).lowercase()
        if (prefix.contains("<svg") || prefix.contains("<html") || prefix.contains("<?xml") || prefix.contains("<script")) {
            return null
        }

        val magicKind = detectMagicFormat(rawBytes) ?: return null
        if (magicKind !in setOf("jpeg", "png")) {
            // Note: WebP headers accepted at boundary; if JVM ImageIO lacks WebP reader plugin,
            // standard Android/iOS/Desktop clients re-encode cropped assets to JPEG before upload.
            if (!hasImageReaderFor(magicKind)) return null
        }

        // Check bounds before decoding full raster
        val decoded: BufferedImage = decodeBoundedRaster(rawBytes) ?: return null
        val targetMaxW = if (kind == MediaKind.AVATAR) 512 else 1440
        val targetMaxH = if (kind == MediaKind.AVATAR) 512 else 810

        val scaled = scaleAndStripMetadata(decoded, targetMaxW, targetMaxH)
        val compressedBytes = reencodeJpeg(scaled, quality = 0.82f) ?: return null
        if (compressedBytes.isEmpty() || compressedBytes.size > MAX_OUTPUT_BYTES) return null

        val mediaId = UUID.randomUUID()
        val relativeKey = "${userId}/${kind.name.lowercase()}_${mediaId}.jpg"
        val canonicalRoot = mediaRoot.canonicalFile
        val destFile = File(canonicalRoot, relativeKey).canonicalFile
        if (!destFile.path.startsWith(canonicalRoot.path + File.separator)) {
            return null
        }
        destFile.parentFile?.mkdirs()
        destFile.writeBytes(compressedBytes)

        val sha = MessageDigest.getInstance("SHA-256")
            .digest(compressedBytes)
            .joinToString("") { "%02x".format(it) }

        return SanitizedMediaResult(
            mediaId = mediaId,
            storageKey = relativeKey,
            file = destFile,
            mimeType = "image/jpeg",
            byteSize = compressedBytes.size.toLong(),
            width = scaled.width,
            height = scaled.height,
            sha256Hex = sha
        )
    }

    fun resolveConfinement(storageKey: String): File? {
        if (storageKey.isBlank() || storageKey.contains("..")) return null
        val canonicalRoot = mediaRoot.canonicalFile
        val target = File(canonicalRoot, storageKey).canonicalFile
        if (!target.path.startsWith(canonicalRoot.path + File.separator)) return null
        if (!target.exists() || !target.isFile) return null
        return target
    }

    fun inspectAndSanitizeVoice(
        conversationId: UUID,
        uploaderId: UUID,
        rawBytes: ByteArray,
        claimedMimeType: String?,
        claimedExtension: String?
    ): SanitizedVoiceResult? {
        if (rawBytes.size < 16 || rawBytes.size > MAX_VOICE_BYTES) return null

        if (!claimedMimeType.isNullOrBlank()) {
            val cleanMime = claimedMimeType.substringBefore(';').trim().lowercase()
            if (cleanMime !in ALLOWED_VOICE_MIMES) return null
        }
        if (!claimedExtension.isNullOrBlank()) {
            val cleanExt = claimedExtension.trim().lowercase().removePrefix(".")
            if (cleanExt !in ALLOWED_VOICE_EXTENSIONS) return null
        }

        val detected = detectAudioMagic(rawBytes) ?: return null
        val blobId = UUID.randomUUID()
        val relativeKey = "voice/$conversationId/${uploaderId}_${blobId}.${detected.second}"
        val canonicalRoot = mediaRoot.canonicalFile
        val destFile = File(canonicalRoot, relativeKey).canonicalFile
        if (!destFile.path.startsWith(canonicalRoot.path + File.separator)) return null
        destFile.parentFile?.mkdirs()
        destFile.writeBytes(rawBytes)

        return SanitizedVoiceResult(
            blobId = blobId,
            storageKey = relativeKey,
            mimeType = detected.first,
            byteSize = rawBytes.size.toLong()
        )
    }

    fun deleteConfinedFile(storageKey: String) {
        val target = resolveConfinement(storageKey) ?: return
        runCatching {
            val len = target.length().toInt().coerceIn(0, MAX_VOICE_BYTES)
            if (len > 0) {
                target.writeBytes(ByteArray(len))
            }
            target.delete()
        }
    }

    private fun detectAudioMagic(b: ByteArray): Pair<String, String>? {
        if (b.size < 12) return null
        // MP4 / M4A: ....ftyp
        if (b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() &&
            b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte()
        ) {
            return "audio/mp4" to "m4a"
        }
        // OGG / Opus: OggS
        if (b[0] == 'O'.code.toByte() && b[1] == 'g'.code.toByte() &&
            b[2] == 'g'.code.toByte() && b[3] == 'S'.code.toByte()
        ) {
            return "audio/ogg" to "ogg"
        }
        // WAV: RIFF....WAVE
        if (b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() &&
            b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() && b[9] == 'A'.code.toByte() &&
            b[10] == 'V'.code.toByte() && b[11] == 'E'.code.toByte()
        ) {
            return "audio/wav" to "wav"
        }
        // WebM/EBML: 1A 45 DF A3
        if ((b[0].toInt() and 0xFF) == 0x1A &&
            (b[1].toInt() and 0xFF) == 0x45 &&
            (b[2].toInt() and 0xFF) == 0xDF &&
            (b[3].toInt() and 0xFF) == 0xA3
        ) {
            return "audio/webm" to "webm"
        }
        // AAC ADTS: FF F1 or FF F9
        if ((b[0].toInt() and 0xFF) == 0xFF &&
            ((b[1].toInt() and 0xF6) == 0xF0)
        ) {
            return "audio/aac" to "aac"
        }
        return null
    }

    private fun detectMagicFormat(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        val b = bytes
        // JPEG: FF D8 FF
        if ((b[0].toInt() and 0xFF) == 0xFF &&
            (b[1].toInt() and 0xFF) == 0xD8 &&
            (b[2].toInt() and 0xFF) == 0xFF
        ) {
            return "jpeg"
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((b[0].toInt() and 0xFF) == 0x89 &&
            b[1].toInt() == 0x50 &&
            b[2].toInt() == 0x4E &&
            b[3].toInt() == 0x47 &&
            b[4].toInt() == 0x0D &&
            b[5].toInt() == 0x0A &&
            b[6].toInt() == 0x1A &&
            b[7].toInt() == 0x0A
        ) {
            return "png"
        }
        // WEBP: RIFF....WEBP
        if (b[0] == 'R'.code.toByte() &&
            b[1] == 'I'.code.toByte() &&
            b[2] == 'F'.code.toByte() &&
            b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() &&
            b[9] == 'E'.code.toByte() &&
            b[10] == 'B'.code.toByte() &&
            b[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        return null
    }

    private fun hasImageReaderFor(format: String): Boolean =
        ImageIO.getImageReadersByFormatName(format).hasNext()

    private fun decodeBoundedRaster(bytes: ByteArray): BufferedImage? {
        return try {
            ByteArrayInputStream(bytes).use { bais ->
                MemoryCacheImageInputStream(bais).use { iis ->
                    val readers = ImageIO.getImageReaders(iis)
                    if (!readers.hasNext()) return null
                    val reader = readers.next()
                    try {
                        reader.input = iis
                        val w = reader.getWidth(0)
                        val h = reader.getHeight(0)
                        if (w <= 0 || h <= 0 || w > MAX_INPUT_DIM || h > MAX_INPUT_DIM) {
                            return null
                        }
                        if (w.toLong() * h.toLong() > MAX_INPUT_PIXELS) {
                            return null
                        }
                        reader.read(0)
                    } finally {
                        reader.dispose()
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleAndStripMetadata(src: BufferedImage, maxW: Int, maxH: Int): BufferedImage {
        val ratio = minOf(maxW.toDouble() / src.width.toDouble(), maxH.toDouble() / src.height.toDouble(), 1.0)
        val outW = maxOf(1, (src.width * ratio).toInt())
        val outH = maxOf(1, (src.height * ratio).toInt())
        val clean = BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB)
        val g: Graphics2D = clean.createGraphics()
        try {
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, outW, outH)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(src, 0, 0, outW, outH, null)
        } finally {
            g.dispose()
        }
        return clean
    }

    private fun reencodeJpeg(image: BufferedImage, quality: Float): ByteArray? {
        return try {
            val writers = ImageIO.getImageWritersByFormatName("jpeg")
            if (!writers.hasNext()) return null
            val writer = writers.next()
            val out = ByteArrayOutputStream()
            try {
                MemoryCacheImageOutputStream(out).use { ios ->
                    writer.output = ios
                    val param = writer.defaultWriteParam
                    if (param.canWriteCompressed()) {
                        param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                        param.compressionQuality = quality
                    }
                    writer.write(null, IIOImage(image, null, null), param)
                }
                out.toByteArray()
            } finally {
                writer.dispose()
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val MAX_RAW_BYTES = 10 * 1024 * 1024
        private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024
        private const val MAX_VOICE_BYTES = 10 * 1024 * 1024
        private const val MAX_INPUT_DIM = 4096
        private const val MAX_INPUT_PIXELS = 16_777_216L
        private val ALLOWED_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
        private val ALLOWED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val ALLOWED_VOICE_MIMES = setOf("audio/mp4", "audio/m4a", "audio/aac", "audio/ogg", "audio/wav", "audio/webm")
        private val ALLOWED_VOICE_EXTENSIONS = setOf("m4a", "mp4", "aac", "ogg", "wav", "webm")
    }
}

data class SanitizedVoiceResult(
    val blobId: UUID,
    val storageKey: String,
    val mimeType: String,
    val byteSize: Long
)
