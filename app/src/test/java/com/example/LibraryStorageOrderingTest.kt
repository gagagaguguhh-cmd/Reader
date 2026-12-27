package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ShinigamiLibraryStorage
import com.example.data.remote.OfflineChapterJson
import com.example.data.remote.OfflinePageJson
import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryStorageOrderingTest {

    @Test
    fun getLocalPagesForChapter_autoHealsLexicographicalSrcOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = ShinigamiLibraryStorage(context, Moshi.Builder().build())
        val mangaId = "test-manga-heal"
        val folderName = "0001_ch1"
        val dir = storage.chapterDir(mangaId, folderName)
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        try {
            listOf("001.jpg", "002.jpg", "003.jpg", "004.jpg").forEach { name ->
                File(dir, name).writeBytes(jpegBytes)
            }
            storage.writeChapterJson(
                mangaId = mangaId,
                folderName = folderName,
                chapterJson = OfflineChapterJson(
                    mangaId = mangaId,
                    chapterId = "ch1",
                    chapterNumber = 1.0,
                    pages = listOf(
                        OfflinePageJson(i = 1, file = "001.jpg", src = "https://cdn.example.com/ch1/1.jpg"),
                        OfflinePageJson(i = 2, file = "002.jpg", src = "https://cdn.example.com/ch1/10.jpg"),
                        OfflinePageJson(i = 3, file = "003.jpg", src = "https://cdn.example.com/ch1/2.jpg"),
                        OfflinePageJson(i = 4, file = "004.jpg", src = "https://cdn.example.com/ch1/3.jpg")
                    )
                )
            )

            val (_, files) = storage.getLocalPagesForChapter(mangaId, folderName)
            assertEquals(listOf("001.jpg", "003.jpg", "004.jpg", "002.jpg"), files.map { it.name })
        } finally {
            storage.deleteMangaFiles(mangaId)
        }
    }

    @Test
    fun getLocalPagesForChapter_fallbackScanUsesNaturalOrderAndIncludesGifAvif() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = ShinigamiLibraryStorage(context, Moshi.Builder().build())
        val mangaId = "test-manga-fallback"
        val folderName = "0001_ch1"
        val dir = storage.chapterDir(mangaId, folderName)
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)
        val gifBytes = "GIF89a\u0001\u0000\u0001\u0000".toByteArray(Charsets.US_ASCII)
        val avifBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte()
        )
        try {
            File(dir, "1000.jpg").writeBytes(jpegBytes)
            File(dir, "10.gif").writeBytes(gifBytes)
            File(dir, "2.avif").writeBytes(avifBytes)
            File(dir, "1.jpg").writeBytes(jpegBytes)
            File(dir, "101.png").writeBytes(pngBytes)

            val (_, files) = storage.getLocalPagesForChapter(mangaId, folderName)
            assertEquals(
                listOf("1.jpg", "2.avif", "10.gif", "101.png", "1000.jpg"),
                files.map { it.name }
            )
        } finally {
            storage.deleteMangaFiles(mangaId)
        }
    }
}
