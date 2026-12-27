package com.example

import com.example.util.OrderingUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrderingUtilsTest {

    @Test
    fun sortPages_fixesLexicographicalPlainNumbers() {
        val raw = listOf("1.jpg", "10.jpg", "11.jpg", "2.jpg", "3.jpg")
        val sorted = OrderingUtils.sortPagesBySequentialFilenameIfApplicable(raw) { it }
        assertEquals(listOf("1.jpg", "2.jpg", "3.jpg", "10.jpg", "11.jpg"), sorted)
    }

    @Test
    fun sortPages_fixesPrefixedAndMixedExtensions() {
        val raw = listOf("page_10.webp", "page_1.jpg", "page_2.png", "page_11.webp", "page_3.jpg")
        val sorted = OrderingUtils.sortPagesBySequentialFilenameIfApplicable(raw) { it }
        assertEquals(
            listOf("page_1.jpg", "page_2.png", "page_3.jpg", "page_10.webp", "page_11.webp"),
            sorted
        )
    }

    @Test
    fun sortPages_handlesSignedUrlsAndUrlEncoding() {
        val raw = listOf(
            "https://cdn.example.com/ch%201/img%2010.jpg?sig=aaa#frag",
            "https://cdn.example.com/ch%201/img%202.jpg?sig=bbb",
            "https://cdn.example.com/ch%201/img%201.jpg?sig=ccc"
        )
        val sorted = OrderingUtils.sortPagesBySequentialFilenameIfApplicable(raw) { it }
        assertEquals(
            listOf(
                "https://cdn.example.com/ch%201/img%201.jpg?sig=ccc",
                "https://cdn.example.com/ch%201/img%202.jpg?sig=bbb",
                "https://cdn.example.com/ch%201/img%2010.jpg?sig=aaa#frag"
            ),
            sorted
        )
    }

    @Test
    fun sortPages_handlesMultiPartNumericStems() {
        val raw = listOf("01_10.jpg", "02_1.jpg", "01_2.jpg", "01_1.jpg")
        val sorted = OrderingUtils.sortPagesBySequentialFilenameIfApplicable(raw) { it }
        assertEquals(listOf("01_1.jpg", "01_2.jpg", "01_10.jpg", "02_1.jpg"), sorted)
    }

    @Test
    fun sortPages_preservesOrderForHashesMixedPrefixesAndSparseIds() {
        val hashes = listOf("a3f91b2.jpg", "001c8e4.jpg", "f9920d1.jpg")
        assertEquals(hashes, OrderingUtils.sortPagesBySequentialFilenameIfApplicable(hashes) { it })

        val mixedPrefixes = listOf("cover_1.jpg", "page_10.jpg", "page_2.jpg")
        assertEquals(mixedPrefixes, OrderingUtils.sortPagesBySequentialFilenameIfApplicable(mixedPrefixes) { it })

        val sparseIds = listOf("83920192.jpg", "12938471.jpg", "59182734.jpg")
        assertEquals(sparseIds, OrderingUtils.sortPagesBySequentialFilenameIfApplicable(sparseIds) { it })

        val duplicates = listOf("2.jpg", "1.jpg", "1.jpg")
        assertEquals(duplicates, OrderingUtils.sortPagesBySequentialFilenameIfApplicable(duplicates) { it })
    }

    @Test
    fun resolveChapterNumber_extractsFromTitleWhenMissingOrZero() {
        assertEquals(12.5, OrderingUtils.extractChapterNumberFromTitle("Chapter 12.5")!!, 0.0001)
        assertEquals(3.0, OrderingUtils.extractChapterNumberFromTitle("Ch. 03 - Awakening")!!, 0.0001)
        assertEquals(10.5, OrderingUtils.extractChapterNumberFromTitle("Bab 10,5")!!, 0.0001)
        assertEquals(42.0, OrderingUtils.extractChapterNumberFromTitle("Arc Final #42")!!, 0.0001)
        assertEquals(7.0, OrderingUtils.extractChapterNumberFromTitle("7")!!, 0.0001)
        assertNull(OrderingUtils.extractChapterNumberFromTitle("Prolog"))

        // Positive API value wins
        assertEquals(5.0, OrderingUtils.resolveChapterNumber(5.0, "Chapter 99"), 0.0001)
        // Missing/zero API value falls back to title
        assertEquals(12.0, OrderingUtils.resolveChapterNumber(0.0, "Chapter 12"), 0.0001)
        assertEquals(0.0, OrderingUtils.resolveChapterNumber(0.0, "Prolog"), 0.0001)
        assertEquals(14.5, OrderingUtils.resolveChapterNumber(null, "Eps 14,5"), 0.0001)
    }

    @Test
    fun parseChapterNumberOrTitle_respectsFallbackPriority() {
        assertEquals(8.5, OrderingUtils.parseChapterNumberOrTitle("8,5", "Chapter 1", 99.0), 0.0001)
        assertEquals(12.0, OrderingUtils.parseChapterNumberOrTitle(0, "Chapter 12", 99.0), 0.0001)
        assertEquals(6.0, OrderingUtils.parseChapterNumberOrTitle("invalid", "Bab 6", 99.0), 0.0001)
        assertEquals(99.0, OrderingUtils.parseChapterNumberOrTitle(null, "Bonus Side Story", 99.0), 0.0001)
    }
}
