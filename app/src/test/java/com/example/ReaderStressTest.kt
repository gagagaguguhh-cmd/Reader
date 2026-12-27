package com.example

import com.example.data.remote.DoujinDesuApiClient
import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedShinigamiInput
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.UrlParser
import com.example.service.FairChapterGate
import com.example.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLEncoder
import java.util.Collections
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderStressTest {

    private val sampleUuid = "12345678-1234-4abc-8def-1234567890ab"
    private val sampleUuidUpper = sampleUuid.uppercase()

    @Test
    fun urlParser_shinigamiVariantsAndCleaning() {
        val cases = listOf(
            "https://s2.shinigami.mx/series/$sampleUuid" to ParsedSourceTarget.ShinigamiSeries(sampleUuid),
            "HTTPS://S2.SHINIGAMI.MX/SERIES/$sampleUuidUpper/" to ParsedSourceTarget.ShinigamiSeries(sampleUuid),
            "https://s2.shinigami.mx/manga/$sampleUuid?tab=chapters" to ParsedSourceTarget.ShinigamiSeries(sampleUuid),
            "https://s2.shinigami.mx/chapter/$sampleUuid" to ParsedSourceTarget.ShinigamiChapter(sampleUuid),
            "https://s2.shinigami.mx/read/$sampleUuid/" to ParsedSourceTarget.ShinigamiChapter(sampleUuid),
            "https://s2.shinigami.mx/?manga_id=$sampleUuid" to ParsedSourceTarget.ShinigamiSeries(sampleUuid),
            "https://s2.shinigami.mx/?chapter_id=$sampleUuid" to ParsedSourceTarget.ShinigamiChapter(sampleUuid),
            "\uFEFF\u200B  \"$sampleUuid\"\u00A0" to ParsedSourceTarget.ShinigamiSeries(sampleUuid),
        )
        for ((input, expected) in cases) {
            assertEquals("Failed for input: $input", expected, UrlParser.detectTarget(input))
        }
        assertEquals(ParsedShinigamiInput.Series(sampleUuid), UrlParser.parse("https://s2.shinigami.mx/series/$sampleUuid"))
        assertEquals(ParsedShinigamiInput.Chapter(sampleUuid), UrlParser.parse("https://s2.shinigami.mx/chapter/$sampleUuid"))
        assertEquals(ParsedShinigamiInput.RawUuid(sampleUuid), UrlParser.parse(sampleUuidUpper))
    }

    @Test
    fun urlParser_nhentaiVariantsAndBounds() {
        val cases = listOf(
            "697734" to ParsedSourceTarget.NhentaiGallery(697734),
            "https://nhentai.net/g/697734" to ParsedSourceTarget.NhentaiGallery(697734),
            "https://nhentai.net/g/697734/" to ParsedSourceTarget.NhentaiGallery(697734),
            "HTTPS://NHENTAI.NET/G/697734/12/" to ParsedSourceTarget.NhentaiGallery(697734),
            "https://nhentai.net/gallery/697734/?tab=comments#top" to ParsedSourceTarget.NhentaiGallery(697734),
            "https://nhentai.net/api/v2/galleries/697734" to ParsedSourceTarget.NhentaiGallery(697734),
            "https://www.nhentai.to/g/42/" to ParsedSourceTarget.NhentaiGallery(42),
            "/g/177013/" to ParsedSourceTarget.NhentaiGallery(177013),
        )
        for ((input, expected) in cases) {
            assertEquals("Failed for input: $input", expected, UrlParser.detectTarget(input))
        }
        assertNull(UrlParser.detectTarget("https://nhentai.net/g/0/"))
        assertNull(UrlParser.detectTarget("0"))
        assertNull(UrlParser.detectTarget("https://nhentai.net/g/999999999999999/"))
    }

    @Test
    fun urlParser_doujinDesuVariantsAndReservedSlugs() {
        val cases = listOf(
            "https://doujin.desu.xxx/manga/kanmoku-no-ko/" to ParsedSourceTarget.DoujinDesuManga("kanmoku-no-ko"),
            "HTTPS://DOUJIN.DESU.XXX/MANGA/kanmoku-no-ko/" to ParsedSourceTarget.DoujinDesuManga("kanmoku-no-ko"),
            "https://doujin.desu.xxx/series/test-title" to ParsedSourceTarget.DoujinDesuManga("test-title"),
            "https://doujin.desu.xxx/doujin/another-slug/" to ParsedSourceTarget.DoujinDesuManga("another-slug"),
            "https://doujin.desu.xxx/komik/indo-slug/" to ParsedSourceTarget.DoujinDesuManga("indo-slug"),
            "https://doujin.desu.xxx/reader/$sampleUuidUpper" to ParsedSourceTarget.DoujinDesuChapter(sampleUuid),
            "https://doujin.desu.xxx/chapter/ch-abc123" to ParsedSourceTarget.DoujinDesuChapter("ch-abc123"),
            "https://doujin.desu.xxx/api/manga/test-slug" to ParsedSourceTarget.DoujinDesuManga("test-slug"),
            "https://doujin.desu.xxx/api/chapters/$sampleUuid" to ParsedSourceTarget.DoujinDesuChapter(sampleUuid),
            "/api/manga/relative-slug" to ParsedSourceTarget.DoujinDesuManga("relative-slug"),
            "/api/chapters/rel-ch-1" to ParsedSourceTarget.DoujinDesuChapter("rel-ch-1"),
            "kanmoku-no-ko" to ParsedSourceTarget.DoujinDesuManga("kanmoku-no-ko"),
        )
        for ((input, expected) in cases) {
            assertEquals("Failed for input: $input", expected, UrlParser.detectTarget(input))
        }
        assertNull(UrlParser.detectTarget("https://doujin.desu.xxx/manga/page"))
        assertNull(UrlParser.detectTarget("https://doujin.desu.xxx/manga/genre"))
        assertNull(UrlParser.detectTarget("https://doujin.desu.xxx/manga/login"))
        assertNull(UrlParser.detectTarget("https://doujin.desu.xxx/reader/login"))
    }

    @Test
    fun urlParser_rejectsSpoofedAdRedirectAndLookalikeDomains() {
        val spoofed = listOf(
            "https://evil-ad.com/?next=https://nhentai.net/g/12345/",
            "https://evil.com/doujin.desu.xxx/manga/foo",
            "https://spam.example/?ref=shinigami.mx/series/$sampleUuid",
            "https://evilshinigami.com/series/$sampleUuid",
            "https://fake-doujindesu-ads.com/manga/foo",
            "https://not-nhentai.net/g/12345/",
            "https://nhentai.net.evil.com/g/12345/",
            "https://popunder.click/manga/free-prize",
        )
        for (url in spoofed) {
            assertNull("Spoofed URL should be rejected: $url", UrlParser.detectTarget(url))
        }
    }

    @Test
    fun urlParser_fuzzStress2500InputsNoExceptions() {
        val rng = Random(20261225L)
        val alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789:/?#[]@!$&'()*+,;=.-_~ \u200B\uFEFF\u00A0日本語é"
        repeat(2500) { idx ->
            val len = rng.nextInt(180)
            val sb = StringBuilder(len)
            if (idx % 5 == 0) sb.append("https://")
            repeat(len) {
                sb.append(alphabet[rng.nextInt(alphabet.length)])
            }
            val input = sb.toString()
            UrlParser.clean(input)
            UrlParser.parse(input)
            UrlParser.detectTarget(input)
        }
    }

    @Test
    fun mangaSource_idNamespacing10000NoCollisions() {
        val seenMangaIds = HashSet<String>(10_000)
        val seenChapterIds = HashSet<String>(10_000)

        for (i in 1..3_334) {
            val nhManga = MangaSource.nhentaiMangaId(i)
            val nhCh = MangaSource.nhentaiChapterId(i)
            assertTrue(MangaSource.isNhentaiId(nhManga))
            assertTrue(MangaSource.isNhentaiId(nhCh))
            assertEquals(i, MangaSource.parseNhentaiGalleryId(nhManga))
            assertEquals(i, MangaSource.parseNhentaiGalleryId(nhCh))
            assertTrue(seenMangaIds.add(nhManga))
            assertTrue(seenChapterIds.add(nhCh))

            val ddSlug = "slug-title-$i"
            val ddManga = MangaSource.doujinMangaId(ddSlug)
            val ddCh = MangaSource.doujinChapterId("uuid-$i")
            assertTrue(MangaSource.isDoujinId(ddManga))
            assertTrue(MangaSource.isDoujinId(ddCh))
            assertEquals(ddSlug, MangaSource.parseDoujinSlug(ddManga))
            assertEquals("uuid-$i", MangaSource.parseDoujinChapterUuid(ddCh))
            assertTrue(seenMangaIds.add(ddManga))
            assertTrue(seenChapterIds.add(ddCh))

            val rawUuid = "00000000-0000-4000-8000-%012x".format(i)
            val shId = MangaSource.shinigamiMangaId(rawUuid)
            val shCh = MangaSource.shinigamiChapterId(rawUuid)
            assertTrue(MangaSource.isShinigamiId(shId))
            assertTrue(MangaSource.isShinigamiId(shCh))
            assertEquals(MangaSource.SHINIGAMI, MangaSource.resolveSource(shId))
            assertEquals(rawUuid, MangaSource.parseShinigamiUuid(shId))
            assertEquals(rawUuid, MangaSource.parseShinigamiUuid(shCh))
            assertTrue(!MangaSource.isNhentaiId(shId) && !MangaSource.isDoujinId(shId))
            assertTrue(seenMangaIds.add(shId))
            assertTrue(seenChapterIds.add(shCh))
        }

        assertNull(MangaSource.shortBadge(MangaSource.SHINIGAMI))
        assertEquals("NH", MangaSource.shortBadge(MangaSource.NHENTAI))
        assertEquals("DD", MangaSource.shortBadge(MangaSource.DOUJINDESU))
        assertEquals("Shinigami", MangaSource.label(MangaSource.SHINIGAMI))
        assertEquals("nhentai", MangaSource.label(MangaSource.NHENTAI))
        assertEquals("DoujinDesu", MangaSource.label(MangaSource.DOUJINDESU))
    }

    @Test
    fun doujinDesu_xorDecryptAcrossWindowDeltasUtf8AndMalformedInputs() {
        val client = DoujinDesuApiClient(OkHttpClient())
        val windowMs = 3_600_000L
        val baseNow = 1_760_000_000_000L
        val baseWindow = baseNow / windowMs

        val sampleJson = JSONObject()
            .put("title", "Bab 1 + Spesial 日本語 — Cinta & Rahasia")
            .put("slug", "bab-spesial")
            .put("status", "Completed")
            .toString()

        for (delta in listOf(-1L, 0L, 1L)) {
            val key = client.hashKey(baseWindow + delta)
            val hex = encodeDoujinPayload(sampleJson, key)
            val decoded = client.decryptPayload(hex, nowMs = baseNow)
            assertNotNull("Expected decode success for window delta=$delta", decoded)
            assertEquals("Bab 1 + Spesial 日本語 — Cinta & Rahasia", decoded!!.getString("title"))
            assertEquals("bab-spesial", decoded.getString("slug"))
        }

        // Far outside time window should gracefully fail (return null)
        val staleKey = client.hashKey(baseWindow + 5L)
        assertNull(client.decryptPayload(encodeDoujinPayload(sampleJson, staleKey), nowMs = baseNow))

        // Malformed inputs must return null without crashing
        val badHexes = listOf("", "a", "abc", "zzzz", "001122", "ff".repeat(40))
        for (bad in badHexes) {
            assertNull("Expected null for malformed hex: $bad", client.decryptPayload(bad, nowMs = baseNow))
        }
    }

    @Test
    fun fairChapterGate_stress5Chapters40PagesRoundRobinAndCancellation() = runBlocking {
        val chapterCount = 5
        val pagesPerChapter = 40
        val totalExpected = chapterCount * pagesPerChapter

        val gate = FairChapterGate(
            maxWorkersProvider = { 5 },
            activeChaptersProvider = { chapterCount }
        )

        val currentInFlight = AtomicInteger(0)
        val peakInFlight = AtomicInteger(0)
        val completed = AtomicInteger(0)
        val chapterProgress = ConcurrentHashMap<String, AtomicInteger>()
        val firstWaveChapters = Collections.synchronizedSet(mutableSetOf<String>())

        withTimeout(15_000L) {
            val jobs = (1..chapterCount).flatMap { chIdx ->
                val chId = "ch_$chIdx"
                chapterProgress[chId] = AtomicInteger(0)
                (1..pagesPerChapter).map { pageIdx ->
                    async(Dispatchers.Default) {
                        gate.withPermit(chId) {
                            val now = currentInFlight.incrementAndGet()
                            peakInFlight.accumulateAndGet(now, ::maxOf)
                            if (pageIdx <= 2) {
                                firstWaveChapters.add(chId)
                            }
                            delay(2L)
                            chapterProgress[chId]!!.incrementAndGet()
                            completed.incrementAndGet()
                            currentInFlight.decrementAndGet()
                        }
                    }
                }
            }
            jobs.awaitAll()
        }

        assertEquals(totalExpected, completed.get())
        assertEquals(0, currentInFlight.get())
        assertTrue("Peak concurrency (${peakInFlight.get()}) should not exceed 5", peakInFlight.get() <= 5)
        assertTrue("Expected all 5 chapters to participate concurrently, got $firstWaveChapters", firstWaveChapters.size == 5)
        for (chIdx in 1..chapterCount) {
            assertEquals(pagesPerChapter, chapterProgress["ch_$chIdx"]?.get())
        }

        // Verify zero permit leak on mid-flight cancellations
        val cancelJobs = (1..30).map { idx ->
            launch(Dispatchers.Default) {
                try {
                    gate.withPermit("cancel_${idx % 5}") {
                        delay(20L)
                    }
                } catch (_: CancellationException) {
                    // expected
                }
            }
        }
        delay(5L)
        cancelJobs.take(15).forEach { it.cancel() }
        cancelJobs.forEach { it.join() }

        // Gate must still serve 5 concurrent tasks cleanly with zero deadlock
        val postCancelCount = AtomicInteger(0)
        withTimeout(5_000L) {
            (1..5).map { idx ->
                async(Dispatchers.Default) {
                    gate.withPermit("post_$idx") {
                        delay(5L)
                        postCancelCount.incrementAndGet()
                    }
                }
            }.awaitAll()
        }
        assertEquals(5, postCancelCount.get())
    }

    @Test
    fun formatters_edgeCases() {
        assertEquals("0 B", Formatters.formatBytes(0L))
        assertEquals("0 B", Formatters.formatBytes(-512L))
        assertEquals("0 B", Formatters.formatBytes(Long.MIN_VALUE))
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("1 KB", Formatters.formatBytes(1024L))
        assertEquals("1.0 MB", Formatters.formatBytes(1024L * 1024L))
        assertEquals("1.50 GB", Formatters.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))

        assertEquals("0", Formatters.formatChapterNumber(0.0))
        assertEquals("1", Formatters.formatChapterNumber(1.0))
        assertEquals("12.5", Formatters.formatChapterNumber(12.5))
    }

    private fun encodeDoujinPayload(json: String, key: String): String {
        // Inverse of DoujinDesuApiClient.decryptPayload / xorBytes
        val uriEncoded = URLEncoder.encode(json, "UTF-8").replace("+", "%20")
        val plainBytes = uriEncoded.toByteArray(Charsets.ISO_8859_1)
        val out = StringBuilder(plainBytes.size * 2)
        var rolling = 42
        val keyLen = key.length
        for (i in plainBytes.indices) {
            val p = plainBytes[i].toInt() and 0xFF
            val cipher = p xor key[i % keyLen].code xor ((i * 13) and 0xFF) xor rolling
            out.append("%02x".format(cipher and 0xFF))
            rolling = (rolling + (cipher and 0xFF)) and 0xFF
        }
        return out.toString()
    }
}
