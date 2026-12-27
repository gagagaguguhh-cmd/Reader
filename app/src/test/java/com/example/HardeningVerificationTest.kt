package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ShinigamiLibraryStorage
import com.example.data.remote.CircuitOpenException
import com.example.data.remote.CircuitState
import com.example.data.remote.MangaSource
import com.example.data.remote.OfflineChapterJson
import com.example.data.remote.OfflinePageJson
import com.example.data.remote.RetryPolicy
import com.example.data.remote.SourceCircuitBreaker
import com.example.service.FairChapterGate
import com.example.util.AtomicFileWriter
import com.example.util.ImageValidator
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HardeningVerificationTest {

    private val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
    private val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)
    private val webpBytes = byteArrayOf(
        'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
        0x20, 0x00, 0x00, 0x00,
        'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()
    )
    private val gifBytes = "GIF89a\u0001\u0000\u0001\u0000".toByteArray(Charsets.US_ASCII)
    private val avifBytes = byteArrayOf(
        0x00, 0x00, 0x00, 0x18,
        'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
        'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte()
    )

    @Test
    fun imageValidator_acceptsValidMagicBytesAndRejectsHtmlOrJson() {
        assertTrue(ImageValidator.hasValidImageMagicBytes(jpegBytes))
        assertTrue(ImageValidator.hasValidImageMagicBytes(pngBytes))
        assertTrue(ImageValidator.hasValidImageMagicBytes(webpBytes))
        assertTrue(ImageValidator.hasValidImageMagicBytes(gifBytes))
        assertTrue(ImageValidator.hasValidImageMagicBytes(avifBytes))

        val html = "<html><body>Just a moment...</body></html>".toByteArray()
        val json = """{"error":"rate limited"}""".toByteArray()
        assertFalse(ImageValidator.hasValidImageMagicBytes(html))
        assertFalse(ImageValidator.hasValidImageMagicBytes(json))
        assertFalse(ImageValidator.hasValidImageMagicBytes(ByteArray(0)))

        assertTrue(ImageValidator.isValidImageContentType("image/jpeg"))
        assertTrue(ImageValidator.isValidImageContentType("image/webp; charset=utf-8"))
        assertFalse(ImageValidator.isValidImageContentType("text/html; charset=utf-8"))
        assertFalse(ImageValidator.isValidImageContentType("application/json"))
        assertFalse(ImageValidator.isValidImageContentType(null))

        assertTrue(ImageValidator.isValidImageResponse("image/png", pngBytes))
        assertFalse(ImageValidator.isValidImageResponse("image/png", html))
        assertFalse(ImageValidator.isValidImageResponse("text/html", pngBytes))
    }

    @Test
    fun atomicFileWriter_uniquePartNamesAndConcurrentWrites() = runBlocking {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "atomic_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val target = File(dir, "001.jpg")
            val partA = AtomicFileWriter.uniquePartFile(target, "workerA")
            val partB = AtomicFileWriter.uniquePartFile(target, "workerA")
            assertNotEquals(partA.name, partB.name)
            assertTrue(partA.name.endsWith(".part"))
            assertTrue(partB.name.endsWith(".part"))

            val jobs = (1..12).map { idx ->
                async(Dispatchers.IO) {
                    AtomicFileWriter.atomicWriteBytes(target, jpegBytes + idx.toByte(), jobTag = "w$idx")
                }
            }
            jobs.awaitAll()

            assertTrue(target.exists())
            assertTrue(ImageValidator.isValidImageFile(target))
            val leftoverParts = dir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
            assertTrue("No .part files should remain", leftoverParts.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manifestPages_preservesExactIndicesWithMissingAndCorruptSlots() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = ShinigamiLibraryStorage(context, Moshi.Builder().build())
        val mangaId = "sh_manifest_test_${System.nanoTime()}"
        val folderName = "0001_sh_ch_test"
        val dir = storage.chapterDir(mangaId, folderName)
        try {
            File(dir, "001.jpg").writeBytes(jpegBytes)
            // 002.jpg is missing intentionally
            File(dir, "003.jpg").writeBytes("<html>403</html>".toByteArray()) // corrupt HTML
            File(dir, "004.jpg").writeBytes(pngBytes)

            storage.writeChapterJson(
                mangaId = mangaId,
                folderName = folderName,
                chapterJson = OfflineChapterJson(
                    mangaId = mangaId,
                    chapterId = "sh_ch_test",
                    chapterNumber = 1.0,
                    pages = listOf(
                        OfflinePageJson(i = 1, file = "001.jpg", src = "https://cdn.example.com/1.jpg"),
                        OfflinePageJson(i = 2, file = "002.jpg", src = "https://cdn.example.com/2.jpg"),
                        OfflinePageJson(i = 3, file = "003.jpg", src = "https://cdn.example.com/3.jpg"),
                        OfflinePageJson(i = 4, file = "004.jpg", src = "https://cdn.example.com/4.jpg")
                    )
                )
            )

            val (_, entries) = storage.getManifestPagesForChapter(mangaId, folderName)
            assertEquals(listOf(1, 2, 3, 4), entries.map { it.index })
            assertTrue(entries[0].isValid)
            assertNotNull(entries[0].file)
            assertFalse(entries[1].isValid)
            assertNull(entries[1].file)
            assertFalse(entries[2].isValid)
            assertNull(entries[2].file)
            assertTrue(entries[3].isValid)
            assertNotNull(entries[3].file)
        } finally {
            storage.deleteMangaFiles(mangaId)
        }
    }

    @Test
    fun circuitBreaker_transitionsClosedOpenHalfOpenClosed() {
        val now = AtomicLong(1_000L)
        val breaker = SourceCircuitBreaker(
            sourceId = "shinigami",
            failureThreshold = 3,
            openDurationMs = 10_000L,
            nowProvider = { now.get() }
        )

        assertEquals(CircuitState.CLOSED, breaker.currentState())
        breaker.recordFailure()
        breaker.recordFailure()
        assertEquals(CircuitState.CLOSED, breaker.currentState())
        breaker.recordFailure()
        assertEquals(CircuitState.OPEN, breaker.currentState())

        var threw = false
        try {
            breaker.checkAllowed()
        } catch (_: CircuitOpenException) {
            threw = true
        }
        assertTrue(threw)

        now.addAndGet(10_500L)
        assertEquals(CircuitState.HALF_OPEN, breaker.currentState())
        breaker.checkAllowed()
        breaker.recordSuccess()
        assertEquals(CircuitState.CLOSED, breaker.currentState())
    }

    @Test
    fun retryPolicy_parsesRetryAfterAndAddsJitter() {
        assertEquals(5_000L, RetryPolicy.parseRetryAfterMs("5"))
        assertEquals(60_000L, RetryPolicy.parseRetryAfterMs("999"))
        assertNull(RetryPolicy.parseRetryAfterMs(null))
        assertNull(RetryPolicy.parseRetryAfterMs("invalid"))

        val withRetryAfter = RetryPolicy.computeBackoffWithJitterMs(
            attempt = 1,
            retryAfterMs = 2_000L,
            random = Random(42)
        )
        assertTrue(withRetryAfter in 2_000L..2_400L)

        val jittered = RetryPolicy.computeBackoffWithJitterMs(attempt = 2, baseMs = 400L, random = Random(42))
        assertTrue(jittered in 400L..800L)
    }

    @Test
    fun fairChapterGate_strictlyHonorsWorkerCountOne() = runBlocking {
        val gate = FairChapterGate(
            maxWorkersProvider = { 1 },
            activeChaptersProvider = { 5 }
        )
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val jobs = (1..5).map { ch ->
            async(Dispatchers.Default) {
                gate.withPermit("ch_$ch") {
                    val cur = inFlight.incrementAndGet()
                    peak.accumulateAndGet(cur, ::maxOf)
                    delay(15L)
                    inFlight.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()
        assertEquals("maxWorkers=1 must never run more than 1 concurrent permit", 1, peak.get())
    }

    @Test
    fun mangaSource_resolveSourceRejectsUnknownWithoutDefaultingToShinigami() {
        assertEquals(MangaSource.SHINIGAMI, MangaSource.resolveSource("sh_abc"))
        assertEquals(MangaSource.NHENTAI, MangaSource.resolveSource("nh_12345"))
        assertEquals(MangaSource.DOUJINDESU, MangaSource.resolveSource("dd_some-slug"))
        assertNull(MangaSource.resolveSource("unknown_id"))
        assertNull(MangaSource.resolveSource("12345"))
        assertNull(MangaSource.resolveSource("00000000-0000-4000-8000-000000000001"))
    }
}
