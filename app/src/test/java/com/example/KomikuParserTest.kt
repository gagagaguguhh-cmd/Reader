package com.example

import com.example.data.remote.KomikuApiClient
import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.UrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KomikuParserTest {

    @Test
    fun detectTarget_parsesKomikuMangaAndChapterUrls() {
        val manga = UrlParser.detectTarget("https://komiku.to/manga/black-clover")
        assertEquals(ParsedSourceTarget.KomikuManga("black-clover"), manga)

        val mangaSlash = UrlParser.detectTarget("https://komiku.to/manga/overgeared-new/")
        assertEquals(ParsedSourceTarget.KomikuManga("overgeared-new"), mangaSlash)

        val ch = UrlParser.detectTarget("https://komiku.to/black-clover-chapter-1/")
        assertEquals(ParsedSourceTarget.KomikuChapter("black-clover", "1"), ch)

        val chDec = UrlParser.detectTarget("https://komiku.to/black-clover-chapter-12.5")
        assertEquals(ParsedSourceTarget.KomikuChapter("black-clover", "12.5"), chDec)

        val prefix = UrlParser.detectTarget("km:solo-leveling")
        assertEquals(ParsedSourceTarget.KomikuManga("solo-leveling"), prefix)
    }

    @Test
    fun chapterId_roundTripsSlugAndNumberWithUnderscoresOrDecimals() {
        val id = MangaSource.komikuChapterId("black-clover", "12.50")
        assertEquals("km_ch_black-clover_12.5", id)
        assertEquals("black-clover" to "12.5", MangaSource.parseKomikuChapterRef(id))

        val intId = MangaSource.komikuChapterId("overgeared-new", "1.0")
        assertEquals("km_ch_overgeared-new_1", intId)
        assertEquals("overgeared-new" to "1", MangaSource.parseKomikuChapterRef(intId))
    }

    @Test
    fun parseSvelteKitData_resolvesLastDataNodeAndDevaluePointers() {
        val payload = """
            {
              "type": "data",
              "nodes": [
                {"type": "data", "data": [{"ignored": 1}, "x"]},
                {
                  "type": "data",
                  "data": [
                    {"comic": 1, "gated": 6, "pages": 7},
                    {"id": 2, "title": 3, "synopsis": -1, "thumbnail": 4},
                    42,
                    "Black Clover",
                    {"variants": 5},
                    {"md": "https://img.komiku.to/cover.webp"},
                    false,
                    {"is_premium": 6, "pages": 8},
                    [9, 10],
                    {"src": 11, "page_number": 12, "width": 13, "height": 14},
                    {"src": 15, "page_number": 16, "width": 17, "height": 17},
                    "https://img.komiku.to/p1.webp",
                    1,
                    800,
                    1200,
                    "https://mangaku.top/p2.webp",
                    2,
                    0
                  ]
                }
              ]
            }
        """.trimIndent()

        val root = KomikuApiClient.parseSvelteKitData(payload)
        @Suppress("UNCHECKED_CAST")
        val comic = root["comic"] as Map<String, Any?>
        assertEquals(42, comic["id"])
        assertEquals("Black Clover", comic["title"])
        assertNull(comic["synopsis"])

        @Suppress("UNCHECKED_CAST")
        val pagesObj = root["pages"] as Map<String, Any?>
        assertEquals(false, pagesObj["is_premium"])
        @Suppress("UNCHECKED_CAST")
        val pages = pagesObj["pages"] as List<Map<String, Any?>>
        assertEquals(2, pages.size)
        assertEquals("https://img.komiku.to/p1.webp", pages[0]["src"])
        assertEquals(800, pages[0]["width"])
        assertEquals("https://mangaku.top/p2.webp", pages[1]["src"])
        assertEquals(0, pages[1]["width"])
    }

    @Test
    fun imageHeadersFor_omitsRefererForMangakuOnly() {
        val mangakuHeaders = KomikuApiClient.imageHeadersFor("https://cdn.mangaku.top/ch1/001.jpg")
        assertFalse(mangakuHeaders.containsKey("Referer"))

        val komikuHeaders = KomikuApiClient.imageHeadersFor("https://img.komiku.to/ch1/001.webp")
        assertTrue(komikuHeaders["Referer"] == "https://komiku.to/")
    }
}
