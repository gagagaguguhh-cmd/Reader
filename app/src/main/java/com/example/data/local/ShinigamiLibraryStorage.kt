package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import com.example.data.remote.FailuresJson
import com.example.data.remote.OfflineChapterJson
import com.example.data.remote.OfflineChapterListItemJson
import com.example.data.remote.OfflineLibraryItem
import com.example.data.remote.OfflineLibraryJson
import com.example.data.remote.OfflineMangaMetaJson
import com.example.util.AtomicFileWriter
import com.example.util.ImageValidator
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ImportedMangaData(
    val meta: OfflineMangaMetaJson,
    val coverFile: File?,
    val chapters: List<OfflineChapterListItemJson>
)

/**
 * Authoritative manifest entry for one reader page. Missing/corrupt pages stay at their
 * exact `index` with `file = null` and `isValid = false` so page numbers NEVER shift.
 */
data class ManifestPageEntry(
    val index: Int,
    val fileName: String,
    val srcUrl: String,
    val file: File?,
    val width: Int,
    val height: Int,
    val isValid: Boolean,
    val error: String? = null,
    val fileModified: Long = 0L,
    val fileSize: Long = 0L
)

class ShinigamiLibraryStorage(
    private val context: Context,
    private val moshi: Moshi
) {
    val rootDir: File
        get() {
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            return File(base, "shinigami-library").apply { if (!exists()) mkdirs() }
        }

    private val libraryAdapter = moshi.adapter(OfflineLibraryJson::class.java)
    private val metaAdapter = moshi.adapter(OfflineMangaMetaJson::class.java)
    private val chapterListType = Types.newParameterizedType(
        List::class.java,
        OfflineChapterListItemJson::class.java
    )
    private val chapterListAdapter = moshi.adapter<List<OfflineChapterListItemJson>>(chapterListType)
    private val chapterAdapter = moshi.adapter(OfflineChapterJson::class.java)
    private val failuresAdapter = moshi.adapter(FailuresJson::class.java)

    private data class CachedManifest(
        val jsonModified: Long,
        val jsonLength: Long,
        val json: OfflineChapterJson?,
        val entries: List<ManifestPageEntry>
    )

    // In-memory LRU cache eliminates repeated chapter.json parsing & per-page I/O when flipping chapters
    private val manifestCache = LruCache<String, CachedManifest>(32)

    private fun manifestCacheKey(mangaId: String, folderName: String): String = "$mangaId/$folderName"

    fun invalidateManifestCache(mangaId: String, folderName: String) {
        manifestCache.remove(manifestCacheKey(mangaId, folderName))
    }

    fun invalidateMangaCache(mangaId: String) {
        val prefix = "$mangaId/"
        val snapshot = manifestCache.snapshot()
        snapshot.keys.forEach { key ->
            if (key.startsWith(prefix)) manifestCache.remove(key)
        }
    }

    fun formatChapterFolderName(index: Int, chapterId: String): String {
        val padded = String.format(Locale.US, "%04d", index.coerceAtLeast(0))
        return "${padded}_${chapterId}"
    }

    fun formatPageFileName(indexOneBased: Int, sourceNameOrUrl: String): String {
        val ext = sourceNameOrUrl.substringAfterLast('.', "jpg")
            .substringBefore('?')
            .substringBefore('#')
            .lowercase(Locale.US)
            .let { if (it in SUPPORTED_IMAGE_EXTS) it else "jpg" }
        return String.format(Locale.US, "%03d.%s", indexOneBased, ext)
    }

    fun mangaDir(mangaId: String): File {
        val primary = File(rootDir, mangaId)
        if (!primary.exists() && mangaId.startsWith("sh_")) {
            val legacy = File(rootDir, mangaId.removePrefix("sh_"))
            if (legacy.exists()) return legacy
        }
        return primary.apply { if (!exists()) mkdirs() }
    }

    fun coverFile(mangaId: String): File = File(mangaDir(mangaId), "cover_portrait.jpg")

    fun chaptersDir(mangaId: String): File =
        File(mangaDir(mangaId), "chapters").apply { if (!exists()) mkdirs() }

    fun chapterDir(mangaId: String, folderName: String): File =
        File(chaptersDir(mangaId), folderName).apply { if (!exists()) mkdirs() }

    fun chapterJsonFile(mangaId: String, folderName: String): File =
        File(chapterDir(mangaId, folderName), "chapter.json")

    fun failuresJsonFile(mangaId: String, folderName: String): File =
        File(chapterDir(mangaId, folderName), "failures.json")

    fun writeLibraryIndex(mangaList: List<MangaEntity>) {
        val items = mangaList.map {
            OfflineLibraryItem(
                mangaId = it.mangaId,
                title = it.title,
                status = it.status,
                userRate = it.userRate,
                coverFile = "cover_portrait.jpg",
                totalChapters = it.totalChapters,
                downloadedChapters = it.downloadedChapters,
                updatedAt = it.updatedAt
            )
        }
        val payload = OfflineLibraryJson(updatedAt = System.currentTimeMillis(), items = items)
        atomicWrite(File(rootDir, "library.json"), libraryAdapter.toJson(payload))
    }

    fun writeMangaMeta(meta: OfflineMangaMetaJson) {
        atomicWrite(File(mangaDir(meta.mangaId), "meta.json"), metaAdapter.toJson(meta))
    }

    fun readMangaMeta(mangaId: String): OfflineMangaMetaJson? {
        val file = File(mangaDir(mangaId), "meta.json")
        if (!file.exists()) return null
        return runCatching { metaAdapter.fromJson(file.readText()) }.getOrNull()
    }

    fun writeChaptersJson(mangaId: String, items: List<OfflineChapterListItemJson>) {
        atomicWrite(File(mangaDir(mangaId), "chapters.json"), chapterListAdapter.toJson(items))
    }

    fun readChaptersJson(mangaId: String): List<OfflineChapterListItemJson> {
        val file = File(mangaDir(mangaId), "chapters.json")
        if (!file.exists()) return emptyList()
        return runCatching { chapterListAdapter.fromJson(file.readText()).orEmpty() }.getOrDefault(emptyList())
    }

    fun writeChapterJson(mangaId: String, folderName: String, chapterJson: OfflineChapterJson) {
        invalidateManifestCache(mangaId, folderName)
        atomicWrite(chapterJsonFile(mangaId, folderName), chapterAdapter.toJson(chapterJson))
    }

    fun readChapterJson(mangaId: String, folderName: String): OfflineChapterJson? {
        val file = chapterJsonFile(mangaId, folderName)
        if (!file.exists()) return null
        return runCatching { chapterAdapter.fromJson(file.readText()) }.getOrNull()
    }

    fun writeFailuresJson(mangaId: String, folderName: String, failures: FailuresJson) {
        val file = failuresJsonFile(mangaId, folderName)
        if (failures.failedPages.isEmpty()) {
            if (file.exists()) file.delete()
        } else {
            atomicWrite(file, failuresAdapter.toJson(failures))
        }
    }

    fun readFailuresJson(mangaId: String, folderName: String): FailuresJson? {
        val file = failuresJsonFile(mangaId, folderName)
        if (!file.exists()) return null
        return runCatching { failuresAdapter.fromJson(file.readText()) }.getOrNull()
    }

    fun computeDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    fun deleteChapterFiles(mangaId: String, folderName: String): Boolean {
        invalidateManifestCache(mangaId, folderName)
        val dir = File(chaptersDir(mangaId), folderName)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    fun deleteMangaFiles(mangaId: String): Boolean {
        invalidateMangaCache(mangaId)
        var ok = true
        val dir = File(rootDir, mangaId)
        if (dir.exists()) ok = dir.deleteRecursively() && ok
        if (mangaId.startsWith("sh_")) {
            val legacy = File(rootDir, mangaId.removePrefix("sh_"))
            if (legacy.exists()) ok = legacy.deleteRecursively() && ok
        }
        return ok
    }

    /**
     * Authoritative manifest-driven page list from `chapter.json`.
     * NEVER drops missing, 0-byte, or corrupt files — returns them as invalid slots
     * at their exact manifest index so neighboring pages never shift.
     *
     * Pass [fastVerifyOnly] = true from the Reader hot path to hit the in-memory LRU cache
     * and skip per-page magic-byte file reads (magic bytes are already verified at download time).
     */
    fun getManifestPagesForChapter(
        mangaId: String,
        folderName: String,
        fastVerifyOnly: Boolean = false
    ): Pair<OfflineChapterJson?, List<ManifestPageEntry>> {
        val cacheKey = manifestCacheKey(mangaId, folderName)
        val dir = File(chaptersDir(mangaId), folderName)
        val jsonFile = File(dir, "chapter.json")
        val jsonExists = jsonFile.exists()
        val jsonMod = if (jsonExists) jsonFile.lastModified() else 0L
        val jsonLen = if (jsonExists) jsonFile.length() else 0L

        if (fastVerifyOnly && jsonExists) {
            manifestCache.get(cacheKey)?.let { cached ->
                if (cached.jsonModified == jsonMod && cached.jsonLength == jsonLen) {
                    val sampleFile = cached.entries.firstOrNull { it.isValid }?.file
                    if (sampleFile == null || sampleFile.exists()) {
                        return cached.json to cached.entries
                    }
                    manifestCache.remove(cacheKey)
                }
            }
        }

        val json = if (jsonExists) runCatching { chapterAdapter.fromJson(jsonFile.readText()) }.getOrNull() else null
        if (json != null && json.pages.isNotEmpty()) {
            val byIndex = json.pages.sortedWith(
                compareBy<com.example.data.remote.OfflinePageJson> { it.i }
                    .thenComparator { a, b -> NaturalOrderComparator.compare(a.file, b.file) }
            )
            val orderedPages = if (byIndex.all { it.src.isNotBlank() }) {
                com.example.util.OrderingUtils.sortPagesBySequentialFilenameIfApplicable(
                    items = byIndex,
                    nameOrUrlSelector = { it.src }
                )
            } else {
                byIndex
            }
            val entries = orderedPages.mapIndexed { pos, page ->
                val pageIndex = if (page.i > 0) page.i else pos + 1
                val candidate = File(dir, page.file)
                val exists = candidate.exists()
                val size = if (exists) candidate.length() else 0L
                val valid = if (fastVerifyOnly) {
                    exists && size >= 4L
                } else {
                    exists && ImageValidator.isValidImageFile(candidate)
                }
                val err = when {
                    !exists -> "File halaman tidak ditemukan"
                    size == 0L -> "File halaman kosong (0 byte)"
                    !valid -> "File halaman rusak atau bukan gambar"
                    else -> null
                }
                val mod = if (valid) candidate.lastModified() else 0L
                val (realW, realH) = if (valid && (page.w <= 0 || page.h <= 0)) {
                    ImageValidator.readImageBounds(candidate)
                } else {
                    page.w to page.h
                }
                ManifestPageEntry(
                    index = pageIndex,
                    fileName = page.file,
                    srcUrl = page.src,
                    file = if (valid) candidate else null,
                    width = realW,
                    height = realH,
                    isValid = valid,
                    error = err,
                    fileModified = mod,
                    fileSize = size
                )
            }
            if (fastVerifyOnly || entries.isNotEmpty()) {
                manifestCache.put(cacheKey, CachedManifest(jsonMod, jsonLen, json, entries))
            }
            return json to entries
        }

        // Legacy fallback only when chapter.json is completely absent
        if (!dir.exists()) return json to emptyList()
        val legacyFiles = dir.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension.lowercase(Locale.US) in SUPPORTED_IMAGE_EXTS &&
                    (if (fastVerifyOnly) it.length() >= 4L else ImageValidator.isValidImageFile(it))
            }
            ?.sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
            .orEmpty()
        val entries = legacyFiles.mapIndexed { idx, file ->
            val (realW, realH) = ImageValidator.readImageBounds(file)
            ManifestPageEntry(
                index = idx + 1,
                fileName = file.name,
                srcUrl = "",
                file = file,
                width = realW,
                height = realH,
                isValid = true,
                error = null,
                fileModified = file.lastModified(),
                fileSize = file.length()
            )
        }
        return json to entries
    }

    /**
     * Returns only valid local image files for storage/counting helpers.
     * For rendering in ReaderScreen, always use [getManifestPagesForChapter] so indices never shift.
     */
    fun getLocalPagesForChapter(mangaId: String, folderName: String): Pair<OfflineChapterJson?, List<File>> {
        val (json, entries) = getManifestPagesForChapter(mangaId, folderName)
        return json to entries.mapNotNull { it.file }
    }

    /**
     * Copies a PC-exported shinigami-library folder selected via Storage Access Framework (SAF)
     * into app-local shinigami-library/ without requesting broad storage permissions.
     */
    suspend fun importFromSafTree(treeUri: Uri, onProgress: (String) -> Unit): List<ImportedMangaData> =
        withContext(Dispatchers.IO) {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootChildren = listChildDocuments(treeUri, rootDocId)

            // Support picking either the shinigami-library folder directly OR a single {mangaId} folder.
            val mangaNodes = if (rootChildren.any { it.name == "meta.json" }) {
                listOf(SafNode(rootDocId, rootDocId.substringAfterLast('/'), isDirectory = true))
            } else {
                rootChildren.filter { it.isDirectory }
            }

            val imported = mutableListOf<ImportedMangaData>()
            for (node in mangaNodes) {
                val nodeChildren = listChildDocuments(treeUri, node.documentId)
                val metaNode = nodeChildren.firstOrNull { it.name == "meta.json" } ?: continue
                onProgress("Mengimpor ${node.name.take(12)}…")

                val metaText = readSafText(treeUri, metaNode.documentId) ?: continue
                val meta = runCatching { metaAdapter.fromJson(metaText) }.getOrNull() ?: continue
                val safeMangaId = sanitizePathSegment(meta.mangaId) ?: continue
                val safeMeta = if (safeMangaId == meta.mangaId) meta else meta.copy(mangaId = safeMangaId)
                val targetMangaDir = mangaDir(safeMeta.mangaId)

                // Copy meta.json
                atomicWrite(File(targetMangaDir, "meta.json"), metaText)

                // Copy cover_portrait.jpg if present
                val coverNode = nodeChildren.firstOrNull { it.name == "cover_portrait.jpg" }
                val targetCover = coverFile(safeMeta.mangaId)
                if (coverNode != null) {
                    copySafFile(treeUri, coverNode.documentId, targetCover)
                }

                // Copy chapters.json if present
                val chaptersJsonNode = nodeChildren.firstOrNull { it.name == "chapters.json" }
                val chapterList = if (chaptersJsonNode != null) {
                    val chText = readSafText(treeUri, chaptersJsonNode.documentId)
                    if (chText != null) {
                        atomicWrite(File(targetMangaDir, "chapters.json"), chText)
                        runCatching { chapterListAdapter.fromJson(chText).orEmpty() }.getOrDefault(emptyList())
                    } else emptyList()
                } else emptyList()

                // Copy chapters/ subfolder recursively with path-traversal protection
                val chaptersDirNode = nodeChildren.firstOrNull { it.isDirectory && it.name == "chapters" }
                if (chaptersDirNode != null) {
                    val targetChaptersRoot = chaptersDir(safeMeta.mangaId)
                    val chapterFolders = listChildDocuments(treeUri, chaptersDirNode.documentId).filter { it.isDirectory }
                    for (chFolder in chapterFolders) {
                        val safeFolderName = sanitizePathSegment(chFolder.name) ?: continue
                        val destFolder = File(targetChaptersRoot, safeFolderName).apply { mkdirs() }
                        val files = listChildDocuments(treeUri, chFolder.documentId).filter { !it.isDirectory }
                        for (fileNode in files) {
                            val safeFileName = sanitizePathSegment(fileNode.name) ?: continue
                            val destFile = File(destFolder, safeFileName)
                            if (!destFile.exists() || destFile.length() == 0L) {
                                copySafFile(treeUri, fileNode.documentId, destFile)
                            }
                        }
                    }
                }

                imported.add(
                    ImportedMangaData(
                        meta = safeMeta,
                        coverFile = targetCover.takeIf { it.exists() && it.length() > 0L },
                        chapters = chapterList
                    )
                )
            }
            imported
        }

    private fun sanitizePathSegment(raw: String): String? {
        val cleaned = raw.trim().replace('\\', '/')
            .substringAfterLast('/')
            .trim()
        if (cleaned.isBlank() || cleaned == "." || cleaned == ".." || cleaned.contains("..")) {
            return null
        }
        return cleaned
    }

    private data class SafNode(val documentId: String, val name: String, val isDirectory: Boolean)

    private fun listChildDocuments(treeUri: Uri, parentDocId: String): List<SafNode> {
        val result = mutableListOf<SafNode>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                if (idIdx < 0 || nameIdx < 0) return@use
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    result.add(
                        SafNode(
                            documentId = docId,
                            name = name,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        )
                    )
                }
            }
        }.onFailure { err ->
            com.example.util.AppDebugLogger.warn("SAF", "Gagal membaca folder SAF: ${err.message}")
        }
        return result
    }

    private fun readSafText(treeUri: Uri, documentId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return runCatching {
            context.contentResolver.openInputStream(docUri)?.bufferedReader()?.use { it.readText() }
        }.onFailure { err ->
            com.example.util.AppDebugLogger.warn("SAF", "Gagal membaca file teks SAF: ${err.message}")
        }.getOrNull()
    }

    private fun copySafFile(treeUri: Uri, documentId: String, target: File) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        val part = AtomicFileWriter.uniquePartFile(target, "saf")
        var succeeded = false
        runCatching {
            context.contentResolver.openInputStream(docUri)?.use { input ->
                part.outputStream().use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
            }
            if (part.exists() && part.length() > 0L) {
                AtomicFileWriter.atomicMove(part, target)
                succeeded = true
            }
        }.onFailure { err ->
            com.example.util.AppDebugLogger.warn(
                tag = "SAF",
                message = "Gagal menyalin file SAF ke ${target.name}: ${err.message}"
            )
        }.also {
            if (!succeeded && part.exists()) {
                runCatching { part.delete() }
            }
        }
    }

    private fun atomicWrite(target: File, content: String) {
        // Metadata JSON is already backed by Room; skip heavy eMMC fsync() while staying atomic via rename.
        AtomicFileWriter.atomicWriteText(target, content, jobTag = "meta", syncToDisk = false)
    }

    companion object {
        private val SUPPORTED_IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")
    }
}
