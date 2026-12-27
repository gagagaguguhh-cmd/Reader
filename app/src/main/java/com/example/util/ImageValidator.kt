package com.example.util

import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID

/**
 * Two-gate image validator (Content-Type + magic bytes) for JPEG, PNG, WebP, GIF, and AVIF.
 * Prevents HTML challenges, JSON error bodies, or truncated files from poisoning local storage.
 */
object ImageValidator {
    private val MIN_HEADER_BYTES = 12
    private val AVIF_BRANDS = setOf("avif", "avis", "mif1", "msf1", "heic", "heix", "hevc", "hevx")

    fun isValidImageContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return false
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.US)
        return mime.startsWith("image/")
    }

    fun hasValidImageMagicBytes(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val len = length.coerceAtMost(bytes.size)
        if (len < 4) return false

        // JPEG: FF D8 FF
        if ((bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return true
        }

        // PNG: 89 50 4E 47 (0D 0A 1A 0A when available)
        if ((bytes[0].toInt() and 0xFF) == 0x89 &&
            (bytes[1].toInt() and 0xFF) == 0x50 &&
            (bytes[2].toInt() and 0xFF) == 0x4E &&
            (bytes[3].toInt() and 0xFF) == 0x47
        ) {
            return if (len >= 8) {
                (bytes[4].toInt() and 0xFF) == 0x0D &&
                    (bytes[5].toInt() and 0xFF) == 0x0A &&
                    (bytes[6].toInt() and 0xFF) == 0x1A &&
                    (bytes[7].toInt() and 0xFF) == 0x0A
            } else {
                true
            }
        }

        // GIF: GIF8 (GIF87a / GIF89a)
        if (bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte()
        ) {
            return if (len >= 6) {
                (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
                    bytes[5] == 'a'.code.toByte()
            } else {
                true
            }
        }

        // WebP: RIFF....WEBP
        if (len >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return true
        }

        // AVIF / HEIF ISO BMFF: ....ftyp<brand>
        if (len >= 12 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        ) {
            val brand = String(bytes, 8, 4, Charsets.US_ASCII).lowercase(Locale.US)
            return brand in AVIF_BRANDS
        }

        return false
    }

    fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4L) return false
        return runCatching {
            val header = ByteArray(MIN_HEADER_BYTES.coerceAtLeast(16))
            val read = FileInputStream(file).use { it.read(header) }
            read >= 4 && hasValidImageMagicBytes(header, read)
        }.getOrDefault(false)
    }

    fun isValidImageResponse(contentType: String?, bytes: ByteArray, length: Int = bytes.size): Boolean {
        return isValidImageContentType(contentType) && hasValidImageMagicBytes(bytes, length)
    }

    /**
     * Reads true pixel (width, height) from the image file header without decoding pixels.
     * Returns (0, 0) if the header cannot be parsed.
     */
    fun readImageBounds(file: File): Pair<Int, Int> {
        if (!file.exists() || !file.isFile || file.length() < 4L) return 0 to 0
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                opts.outWidth to opts.outHeight
            } else {
                0 to 0
            }
        }.getOrDefault(0 to 0)
    }
}

/**
 * Atomic file write/move utilities using unique `.part` temp files so concurrent workers
 * never overwrite or delete each other's temporary files.
 */
object AtomicFileWriter {
    fun uniquePartFile(target: File, tag: String = UUID.randomUUID().toString()): File {
        val parent = target.parentFile ?: File(".")
        if (!parent.exists()) parent.mkdirs()
        val safeTag = tag.replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifBlank {
            UUID.randomUUID().toString().replace("-", "").take(12)
        }
        return File(parent, "${target.name}.$safeTag.${UUID.randomUUID().toString().take(8)}.part")
    }

    fun atomicWriteText(
        target: File,
        content: String,
        jobTag: String = UUID.randomUUID().toString(),
        syncToDisk: Boolean = true
    ) {
        val part = uniquePartFile(target, jobTag)
        var moved = false
        try {
            FileOutputStream(part).use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
                if (syncToDisk) {
                    runCatching { out.fd.sync() }
                }
            }
            atomicMove(part, target)
            moved = true
        } finally {
            if (!moved && part.exists()) {
                runCatching { part.delete() }
            }
        }
    }

    fun atomicWriteBytes(target: File, bytes: ByteArray, jobTag: String = UUID.randomUUID().toString()) {
        val part = uniquePartFile(target, jobTag)
        var moved = false
        try {
            FileOutputStream(part).use { out ->
                out.write(bytes)
                out.flush()
                runCatching { out.fd.sync() }
            }
            atomicMove(part, target)
            moved = true
        } finally {
            if (!moved && part.exists()) {
                runCatching { part.delete() }
            }
        }
    }

    fun atomicMove(source: File, target: File) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                Files.move(
                    source.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
                return
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    source.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                return
            }
        }
        if (source.renameTo(target)) return
        if (target.exists()) target.delete()
        if (source.renameTo(target)) return
        source.copyTo(target, overwrite = true)
        source.delete()
    }
}
