package com.example

import com.example.data.local.PreferencesStore
import com.example.data.remote.CloudflareSessionManager
import com.example.data.remote.MangaSource
import com.example.data.remote.ParsedSourceTarget
import com.example.data.remote.UrlParser
import com.example.data.remote.VoratoonApiClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VoratoonParserTest {

    @Test
    fun detectTarget_parsesVoratoonSeriesAndChapterUrls() {
        val series = UrlParser.detectTarget("https://voratoon.co/series/the-regressor-and-the-blind-saintess")
        assertEquals(ParsedSourceTarget.VoratoonSeries("the-regressor-and-the-blind-saintess"), series)

        val ch = UrlParser.detectTarget("https://voratoon.co/series/swordmasters-youngest-son/chapter/200")
        assertEquals(ParsedSourceTarget.VoratoonChapter("swordmasters-youngest-son", "200"), ch)

        val mirror = UrlParser.detectTarget("https://voratoon.me/series/demo-slug/chapter/12.5/")
        assertEquals(ParsedSourceTarget.VoratoonChapter("demo-slug", "12.5"), mirror)

        val prefix = UrlParser.detectTarget("vt:my-series")
        assertEquals(ParsedSourceTarget.VoratoonSeries("my-series"), prefix)
    }

    @Test
    fun chapterId_roundTripsCleanly() {
        val id = MangaSource.voratoonChapterId("swordmasters-youngest-son", "200.0")
        assertEquals("vt_ch_swordmasters-youngest-son_200", id)
        assertEquals("swordmasters-youngest-son" to "200", MangaSource.parseVoratoonChapterRef(id))
    }

    @Test
    fun extractRscMetadataAndChapters_fromHtmlNextFPush() {
        val rawInner = """1:{"id":7488,"data":{"title":"Swordmaster's Youngest Son","slug":"swordmasters-youngest-son","nativeTitle":"검술명가 막내아들","author":"Author X","status":"ongoing","totalChapters":200,"coverImage":"https://cvr.voratoon.me/cover.jpg?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=abc","genres":[{"data":{"name":"Action"}}]},"chapters":[{"id":10,"seriesId":7488,"chapterIndex":2,"isDraft":false,"createdAt":"2026-01-02"},{"id":9,"seriesId":7488,"chapterIndex":1,"isDraft":false,"createdAt":"2026-01-01"}]}"""
        val escaped = rawInner.replace("\\", "\\\\").replace("\"", "\\\"")
        val html = """<html><script>self.__next_f.push([1,"$escaped"])</script></html>"""

        val rsc = VoratoonApiClient.extractRscText(html)
        val wrap = VoratoonApiClient.findSeriesMetadata(rsc, "swordmasters-youngest-son")
        assertNotNull(wrap)
        assertEquals(7488, wrap!!.getInt("id"))
        assertEquals("Swordmaster's Youngest Son", wrap.getJSONObject("data").getString("title"))

        val chapters = VoratoonApiClient.findChaptersInRsc(rsc, wrap)
        assertEquals(2, chapters.size)
        assertEquals("1", chapters[0].indexToken)
        assertEquals("2", chapters[1].indexToken)
    }

    @Test
    fun findChapterImagesInRsc_matchesRequestedChapterIndex() {
        val rsc = """
            {"id":100,"chapterIndex":1,"images":["https://cdn.voratoon.com/1/001.jpg"]}
            {"id":200,"chapterIndex":200,"images":["https://cdn.voratoon.com/200/000.jpg","https://cdn.voratoon.com/200/001.jpg"]}
        """.trimIndent()

        val (chId, imgs) = VoratoonApiClient.findChapterImagesInRsc(rsc, "200")
        assertEquals("200", chId)
        assertEquals(2, imgs.size)
        assertEquals("https://cdn.voratoon.com/200/000.jpg", imgs.first())
    }

    @Test
    fun imageHeadersFor_omitsRefererForS3PresignedUrls() {
        val s3Url = "https://cvr.voratoon.me/img.jpg?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=deadbeef"
        assertTrue(VoratoonApiClient.isS3Presigned(s3Url))
        assertFalse(VoratoonApiClient.imageHeadersFor(s3Url).containsKey("Referer"))

        val cdnUrl = "https://cdn.voratoon.com/wp-content/img/S/Test/200/000.jpg"
        assertFalse(VoratoonApiClient.isS3Presigned(cdnUrl))
        assertEquals("https://voratoon.co/", VoratoonApiClient.imageHeadersFor(cdnUrl)["Referer"])
    }

    @Test
    fun dynamicImageHeadersFor_isolatesSiteCookiesFromCdnHost() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val prefs = PreferencesStore(app)
        val cfManager = CloudflareSessionManager(prefs)
        cfManager.saveSourceSession("voratoon.co", "cf_clearance=site_only_token", "MobileWebViewUA/1.0")

        val api = VoratoonApiClient(
            okHttpClient = OkHttpClient(),
            cloudflareSessionManager = cfManager
        )

        val cdnUrl = "https://cdn.voratoon.com/wp-content/img/T/Test/031/007-HASH"
        val cdnHeaders = api.dynamicImageHeadersFor(cdnUrl)
        assertFalse("Never send .voratoon.co cookies to cdn.voratoon.com", cdnHeaders.containsKey("Cookie"))
        assertEquals(VoratoonApiClient.DEFAULT_USER_AGENT, cdnHeaders["User-Agent"])
        assertEquals("https://voratoon.co/", cdnHeaders["Referer"])

        cfManager.saveSourceSession("cdn.voratoon.com", "cf_clearance=cdn_only_token", "CdnWebViewUA/2.0")
        val cdnHeadersWithCdnSession = api.dynamicImageHeadersFor(cdnUrl)
        assertEquals("cf_clearance=cdn_only_token", cdnHeadersWithCdnSession["Cookie"])
        assertEquals("CdnWebViewUA/2.0", cdnHeadersWithCdnSession["User-Agent"])

        val s3Url = "https://cvr.voratoon.me/cover.jpg?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=deadbeef"
        val s3Headers = api.dynamicImageHeadersFor(s3Url)
        assertFalse(s3Headers.containsKey("Referer"))
        assertFalse(s3Headers.containsKey("Cookie"))
    }

    @Test
    fun cloudflareDetection_distinguishesHardWafBlockFromChallenge() {
        val wafHtml = "<html><title>Attention Required! | Cloudflare</title><body><h1>Sorry, you have been blocked</h1><p>You are unable to access voratoon.com</p></body></html>"
        assertTrue(CloudflareSessionManager.looksLikeHardWafBlock(wafHtml))
        assertFalse(CloudflareSessionManager.looksLikeCfChallenge(wafHtml))

        val turnstileHtml = "<html><title>Just a moment...</title><body><div class=\"cf-chl\">Verify you are human</div></body></html>"
        assertFalse(CloudflareSessionManager.looksLikeHardWafBlock(turnstileHtml))
        assertTrue(CloudflareSessionManager.looksLikeCfChallenge(turnstileHtml))
        assertTrue(CloudflareSessionManager.looksLikeCfChallenge("", "challenge"))
    }

    @Test
    fun cleanWebViewUserAgent_stripsWebViewMarker() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"
        val clean = CloudflareSessionManager.cleanWebViewUserAgent(raw)
        assertFalse(clean.contains("; wv"))
        assertFalse(clean.contains("Version/4.0"))
        assertTrue(clean.contains("Chrome/131.0.0.0"))
    }

    @Test
    fun bookmarkCodecAndCloudId_roundTripsCleanly() {
        val id1 = com.example.data.remote.CloudSyncRepository.bookmarkIdForUrl("https://voratoon.co/series/test-slug/")
        val id2 = com.example.data.remote.CloudSyncRepository.bookmarkIdForUrl("https://voratoon.co/series/test-slug")
        assertEquals(id1, id2)
        assertTrue(id1.startsWith("bm_"))
        assertEquals("voratoon", com.example.data.remote.CloudSyncRepository.normalizeBookmarkSource("VORATOON"))
        assertEquals("web", com.example.data.remote.CloudSyncRepository.normalizeBookmarkSource("unknown-site"))

        val items = listOf(
            com.example.ui.viewmodel.LocalBrowserBookmark(
                id = id1,
                title = "Test Series",
                url = "https://voratoon.co/series/test-slug",
                source = "voratoon",
                host = "voratoon.co",
                updatedAtMs = 1700000000000L
            )
        )
        val json = com.example.ui.viewmodel.LocalBookmarksJsonCodec.serialize(items)
        val decoded = com.example.ui.viewmodel.LocalBookmarksJsonCodec.parse(json)
        assertEquals(1, decoded.size)
        assertEquals("Test Series", decoded.first().title)
        assertEquals("voratoon", decoded.first().source)
    }
}
