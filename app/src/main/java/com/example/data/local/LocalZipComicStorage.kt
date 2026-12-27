package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.LruCache
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

@JsonClass(generateAdapter = true)
data class LocalComicPageMeta(
    val file: String,
    val w: Int = 0,
    val h: Int = 0
)

@JsonClass(generateAdapter = true)
data class LocalComicManifest(
    val comicId: String,
    val title: String,
    val sourceFileName: String,
    val pages: List<LocalComicPageMeta> = emptyList()
)

data class LocalComicPageFile(
    val file: File,
    val width: Int,
    val height: Int,
    val fileModified: Long = 0L,
    val fileSize: Long = 0L
)

/**
 * High-speed isolated storage engine for user-downloaded ZIP/CBZ comics.
 * Kept completely separate from `shinigami-library/` so catalogs never mix.
 */
class LocalZipComicStorage(
    private val context: Context,
    private val moshi: Moshi
) {
    private val rootDir: File
        get() = File(context.filesDir, "local-comics").apply { mkdirs() }

    private val manifestAdapter by lazy { moshi.adapter(LocalComicManifest::class.java) }

    // In-memory LRU cache eliminates repeated comic.json parsing & stat() syscalls on reopen
    private val pageListCache = LruCache<String, List<LocalComicPageFile>>(24)

    private val supportedExtensions = setOf("webp", "jpg", "jpeg", "png", "gif", "avif")
    private val archiveExtensions = setOf("zip", "cbz")

    data class DiscoveredZip(
        val uri: Uri,
        val fileName: String,
        val sizeBytes: Long
    )

    fun listZipFilesInTree(treeUri: Uri): List<DiscoveredZip> {
        val result = mutableListOf<DiscoveredZip>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        while (queue.isNotEmpty() && visited.size < MAX_SCAN_DIRS) {
            val currentDocId = queue.removeFirst()
            if (!visited.add(currentDocId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                        if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (docId !in visited) queue.add(docId)
                            continue
                        }
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext !in archiveExtensions) continue
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        result.add(
                            DiscoveredZip(
                                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                                fileName = name,
                                sizeBytes = size.coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
        }
        return result.sortedWith { a, b -> NaturalOrderComparator.compare(a.fileName, b.fileName) }
    }

    fun resolveDocumentMeta(uri: Uri): DiscoveredZip? {
        var name: String? = null
        var size = 0L
        runCatching {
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
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        val finalName = name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "komik.zip"
        return DiscoveredZip(
            uri = uri,
            fileName = finalName,
            sizeBytes = size.coerceAtLeast(0L)
        )
    }

    fun isSupportedArchiveName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in archiveExtensions
    }

    /**
     * Deletes the original SAF document (.zip/.cbz) after it has been safely extracted into app storage.
     * Returns true if the OS granted delete permission and removed the file.
     */
    fun deleteSourceDocument(uri: Uri): Boolean {
        return runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        }.getOrDefault(false)
    }

    /**
     * Returns lightweight ~360px thumbnail path if present for instant grid scrolling,
     * falling back to original cover file (`001.webp`).
     */
    fun getFastCoverPath(folderPath: String, fallbackCoverPath: String): String {
        if (folderPath.isBlank()) return fallbackCoverPath
        val thumb = File(folderPath, THUMB_FILE)
        return if (thumb.exists() && thumb.length() > 0L) thumb.absolutePath else fallbackCoverPath
    }

    /**
     * Lazily generates `cover_thumb.jpg` for previously imported comics that don't have one yet.
     */
    suspend fun ensureCoverThumbnail(folderPath: String, coverPath: String): String =
        withContext(Dispatchers.IO) {
            if (folderPath.isBlank() || coverPath.isBlank()) return@withContext coverPath
            val thumb = File(folderPath, THUMB_FILE)
            if (thumb.exists() && thumb.length() > 0L) return@withContext thumb.absolutePath
            val src = File(coverPath)
            if (!src.exists()) return@withContext coverPath
            if (generateCoverThumbnail(src, thumb)) thumb.absolutePath else coverPath
        }

    suspend fun extractZipComic(
        source: DiscoveredZip,
        onPageProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<LocalComicEntity> = withContext(Dispatchers.IO) {
        val tempZip = File.createTempFile("comic_import_", ".zip", context.cacheDir)
        var targetDir: File? = null
        try {
            val input = context.contentResolver.openInputStream(source.uri)
                ?: return@withContext Result.failure(IllegalStateException("Tidak dapat membuka file ${source.fileName}."))

            var copiedBytes = 0L
            input.use { inStream ->
                BufferedOutputStream(FileOutputStream(tempZip), COPY_BUFFER_SIZE).use { outStream ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        val read = inStream.read(buffer)
                        if (read <= 0) break
                        outStream.write(buffer, 0, read)
                        copiedBytes += read
                    }
                }
            }

            val finalSize = if (source.sizeBytes > 0L) source.sizeBytes else copiedBytes
            val comicId = buildComicId(source.fileName, finalSize)
            val destDir = File(rootDir, comicId)
            targetDir = destDir

            pageListCache.remove(destDir.absolutePath)
            if (destDir.exists()) {
                destDir.deleteRecursively()
            }
            destDir.mkdirs()

            val extractedFiles = mutableListOf<Pair<String, File>>()
            var totalExtractedBytes = 0L
            var coverPath = ""

            ZipFile(tempZip).use { zip ->
                val imageEntries = zip.entries().asSequence()
                    .filter { isValidImageEntry(it) }
                    .sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
                    .toList()

                if (imageEntries.isEmpty()) {
                    destDir.deleteRecursively()
                    return@withContext Result.failure(
                        IllegalArgumentException("Tidak ditemukan gambar (webp/jpg/png/avif) di dalam ${source.fileName}.")
                    )
                }

                if (imageEntries.size > MAX_ENTRY_COUNT) {
                    destDir.deleteRecursively()
                    return@withContext Result.failure(
                        IllegalArgumentException("Arsip terlalu besar (${imageEntries.size} halaman, maks $MAX_ENTRY_COUNT).")
                    )
                }

                val buffer = ByteArray(COPY_BUFFER_SIZE)
                val total = imageEntries.size

                // Fast sequential extraction with 128KB buffer + strict Zip Bomb guards
                imageEntries.forEachIndexed { index, entry ->
                    if (entry.size > MAX_SINGLE_ENTRY_BYTES) {
                        throw SecurityException("Halaman melebihi batas ukuran aman (${source.fileName}).")
                    }
                    val ext = entry.name.substringAfterLast('.', "webp")
                        .lowercase(Locale.US)
                        .takeIf { it in supportedExtensions } ?: "webp"
                    val outName = String.format(Locale.US, "%04d.%s", index + 1, ext)
                    val outFile = File(destDir, outName)

                    var entryBytes = 0L
                    zip.getInputStream(entry).use { entryIn ->
                        BufferedOutputStream(FileOutputStream(outFile), COPY_BUFFER_SIZE).use { out ->
                            while (true) {
                                val read = entryIn.read(buffer)
                                if (read <= 0) break
                                entryBytes += read
                                totalExtractedBytes += read
                                if (entryBytes > MAX_SINGLE_ENTRY_BYTES) {
                                    throw SecurityException("Ukuran halaman melebihi batas aman (potensi zip bomb).")
                                }
                                if (totalExtractedBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                    throw SecurityException("Total ukuran ekstrak arsip melebihi batas aman 1.5 GB.")
                                }
                                out.write(buffer, 0, read)
                            }
                        }
                    }

                    if (index == 0) {
                        coverPath = outFile.absolutePath
                    }
                    extractedFiles.add(outName to outFile)
                    if ((index + 1) % 4 == 0 || index + 1 == total) {
                        onPageProgress(index + 1, total)
                    }
                }
            }

            // Generate lightweight grid cover thumbnail + read image bounds in parallel across cores
            val pageMetas = coroutineScope {
                val thumbJob = if (coverPath.isNotBlank()) {
                    async(Dispatchers.IO) {
                        generateCoverThumbnail(File(coverPath), File(destDir, THUMB_FILE))
                    }
                } else null

                val semaphore = Semaphore(4)
                val metas = extractedFiles.map { (name, file) ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val (w, h) = readImageBounds(file)
                            LocalComicPageMeta(file = name, w = w, h = h)
                        }
                    }
                }.awaitAll()

                thumbJob?.await()
                metas
            }

            val title = cleanComicTitle(source.fileName)
            val manifest = LocalComicManifest(
                comicId = comicId,
                title = title,
                sourceFileName = source.fileName,
                pages = pageMetas
            )
            File(destDir, MANIFEST_FILE).writeText(manifestAdapter.toJson(manifest))

            // Warm page cache immediately so tapping right after import opens in 0ms
            pageListCache.put(
                destDir.absolutePath,
                pageMetas.map { meta ->
                    val f = File(destDir, meta.file)
                    LocalComicPageFile(f, meta.w, meta.h, f.lastModified(), f.length())
                }
            )

            Result.success(
                LocalComicEntity(
                    comicId = comicId,
                    title = title,
                    sourceFileName = source.fileName,
                    sourceSizeBytes = finalSize,
                    folderPath = destDir.absolutePath,
                    coverPath = coverPath,
                    totalPages = pageMetas.size,
                    extractedSizeBytes = totalExtractedBytes,
                    importedAt = System.currentTimeMillis()
                )
            )
        } catch (t: Throwable) {
            targetDir?.deleteRecursively()
            Result.failure(t)
        } finally {
            runCatching { tempZip.delete() }
        }
    }

    /**
     * Ultra-fast cached page loader: returns in-memory page list on cache hit (0ms),
     * or trusts `comic.json` manifest with a single directory check (no per-page stat() storms).
     */
    fun getPagesForComic(folderPath: String): List<LocalComicPageFile> {
        pageListCache.get(folderPath)?.let { cached ->
            if (cached.isNotEmpty() && cached.first().file.exists()) {
                return cached
            }
            pageListCache.remove(folderPath)
        }

        val dir = File(folderPath)
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        val manifestFile = File(dir, MANIFEST_FILE)
        val manifest = if (manifestFile.exists()) {
            runCatching { manifestAdapter.fromJson(manifestFile.readText()) }.getOrNull()
        } else null

        if (manifest != null && manifest.pages.isNotEmpty()) {
            val dirCanonical = runCatching { dir.canonicalPath }.getOrNull()
            val fromManifest = manifest.pages.mapNotNull { meta ->
                val safeName = meta.file.substringAfterLast('/').substringAfterLast('\\')
                if (safeName.isBlank() || safeName == "." || safeName == "..") return@mapNotNull null
                val candidate = File(dir, safeName)
                if (dirCanonical != null) {
                    val cPath = runCatching { candidate.canonicalPath }.getOrNull() ?: return@mapNotNull null
                    if (!cPath.startsWith(dirCanonical)) return@mapNotNull null
                }
                LocalComicPageFile(
                    file = candidate,
                    width = meta.w,
                    height = meta.h,
                    fileModified = candidate.lastModified(),
                    fileSize = candidate.length()
                )
            }
            if (fromManifest.isNotEmpty() && fromManifest.first().file.exists()) {
                pageListCache.put(folderPath, fromManifest)
                return fromManifest
            }
        }

        // Fallback: scan directory directly in natural order (excluding generated cover_thumb.jpg)
        val scanned = dir.listFiles()
            ?.asSequence()
            ?.filter { f ->
                f.isFile &&
                    f.name != THUMB_FILE &&
                    f.extension.lowercase(Locale.US) in supportedExtensions
            }
            ?.sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            ?.map { f ->
                val (w, h) = readImageBounds(f)
                LocalComicPageFile(
                    file = f,
                    width = w,
                    height = h,
                    fileModified = f.lastModified(),
                    fileSize = f.length()
                )
            }
            ?.toList()
            .orEmpty()

        if (scanned.isNotEmpty()) {
            pageListCache.put(folderPath, scanned)
        }
        return scanned
    }

    fun deleteComicFolder(folderPath: String) {
        pageListCache.remove(folderPath)
        val dir = File(folderPath)
        if (dir.exists() && dir.canonicalPath.startsWith(rootDir.canonicalPath)) {
            dir.deleteRecursively()
        }
    }

    private fun generateCoverThumbnail(source: File, target: File): Boolean {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > THUMB_TARGET_WIDTH * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeFile(source.absolutePath, decodeOpts) ?: return false
            val scaled = if (bitmap.width > THUMB_TARGET_WIDTH) {
                val targetH = ((bitmap.height.toFloat() / bitmap.width.toFloat()) * THUMB_TARGET_WIDTH)
                    .toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, THUMB_TARGET_WIDTH, targetH, true).also {
                    if (it !== bitmap) bitmap.recycle()
                }
            } else {
                bitmap
            }
            BufferedOutputStream(FileOutputStream(target), 16 * 1024).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
            }
            scaled.recycle()
            true
        }.getOrDefault(false)
    }

    private fun isValidImageEntry(entry: ZipEntry): Boolean {
        if (entry.isDirectory) return false
        val name = entry.name.replace('\\', '/')
        if (name.contains("__MACOSX/")) return false
        val baseName = name.substringAfterLast('/')
        if (baseName.startsWith(".") || baseName.startsWith("._")) return false
        val ext = baseName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in supportedExtensions
    }

    private fun readImageBounds(file: File): Pair<Int, Int> {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
        }.getOrDefault(0 to 0)
    }

    private fun cleanComicTitle(fileName: String): String {
        val base = fileName.substringBeforeLast('.')
        return base
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { fileName }
    }

    private fun buildComicId(fileName: String, sizeBytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${fileName.lowercase(Locale.US)}:$sizeBytes".toByteArray())
        return "zip_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val COPY_BUFFER_SIZE = 128 * 1024
        private const val MANIFEST_FILE = "comic.json"
        private const val THUMB_FILE = "cover_thumb.jpg"
        private const val THUMB_TARGET_WIDTH = 360
        private const val MAX_SCAN_DIRS = 128
        private const val MAX_ENTRY_COUNT = 2_000
        private const val MAX_SINGLE_ENTRY_BYTES = 50L * 1024L * 1024L
        private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 1536L * 1024L * 1024L
    }
}

/**
 * Natural alphanumeric comparator so `001.webp`, `2.webp`, `10.webp`, `page_12.webp`
 * always sort in true human reading order.
 */
object NaturalOrderComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length

        while (i < lenA && j < lenB) {
            val chA = a[i]
            val chB = b[j]

            if (chA.isDigit() && chB.isDigit()) {
                val numStartA = i
                while (i < lenA && a[i].isDigit()) i++
                val numStartB = j
                while (j < lenB && b[j].isDigit()) j++

                val digitsA = a.substring(numStartA, i).trimStart('0')
                val digitsB = b.substring(numStartB, j).trimStart('0')

                if (digitsA.length != digitsB.length) {
                    return digitsA.length - digitsB.length
                }
                val numCmp = digitsA.compareTo(digitsB)
                if (numCmp != 0) return numCmp

                val rawLenDiff = (i - numStartA) - (j - numStartB)
                if (rawLenDiff != 0) return rawLenDiff
            } else {
                val cA = chA.lowercaseChar()
                val cB = chB.lowercaseChar()
                if (cA != cB) return cA - cB
                i++
                j++
            }
        }
        return lenA - lenB
    }
}
