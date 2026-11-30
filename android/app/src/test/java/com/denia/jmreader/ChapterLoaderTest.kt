package com.denia.jmreader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ChapterLoaderTest {
    private fun chapter(count: Int) = JSONObject().put("id", "1477226")
        .put("images", JSONArray().apply { repeat(count) { put("${it + 1}.jpg") } })

    @Test fun recoversWhenSuccessfulEdgeReturnsNoImages() = runBlocking {
        val tried = mutableListOf<String>()
        val result = loadReadableChapter(listOf("empty", "healthy", "unused")) { host ->
            tried += host
            chapter(if (host == "empty") 0 else 215)
        }
        assertEquals(listOf("empty", "healthy"), tried)
        assertEquals("healthy", result.first)
        assertEquals(215, result.second.getJSONArray("images").length())
    }

    @Test fun keepsHealthyChapterWithoutExtraRequests() = runBlocking {
        val original = chapter(12)
        val tried = mutableListOf<String>()
        val result = loadReadableChapter(listOf("healthy", "unused")) { host ->
            tried += host
            original
        }
        assertEquals(listOf("healthy"), tried)
        assertSame(original, result.second)
    }

    @Test fun skipsMalformedAndUnreachableEdgesWithoutRepeatingHosts() = runBlocking {
        val tried = mutableListOf<String>()
        val result = loadReadableChapter(listOf("bad-data", "offline", "bad-data", "healthy")) { host ->
            tried += host
            when (host) {
                "bad-data" -> JSONObject().put("_raw", "invalid envelope")
                "offline" -> throw IOException("connection reset")
                else -> chapter(4)
            }
        }
        assertEquals(listOf("bad-data", "offline", "healthy"), tried)
        assertEquals(4, result.second.getJSONArray("images").length())
    }

    @Test fun doesNotTreatBlankFilenamesAsReadablePages() = runBlocking {
        val result = loadReadableChapter(listOf("blank", "healthy")) { host ->
            if (host == "blank") JSONObject().put("images", JSONArray().put(" ").put(JSONObject.NULL))
            else chapter(2)
        }
        assertEquals("healthy", result.first)
    }

    @Test fun reportsRetryableFailureWhenEveryEdgeHasEmptyImages() = runBlocking {
        try {
            loadReadableChapter(listOf("one", "two")) { chapter(0) }
            fail("An empty API response must not open a zero-page reader")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("重试"))
        }
    }

    @Test fun preservesNetworkFailureWhenAllEdgesAreOffline() = runBlocking {
        val failure = IOException("offline")
        try {
            loadReadableChapter(listOf("one", "two")) { throw failure }
            fail("Expected network error")
        } catch (e: IOException) {
            assertSame(failure, e)
        }
    }

    @Test fun cancellationDoesNotStartAnotherRequest() = runBlocking {
        val tried = mutableListOf<String>()
        try {
            loadReadableChapter(listOf("one", "two")) { host ->
                tried += host
                throw CancellationException("reader closed")
            }
            fail("Expected cancellation")
        } catch (e: CancellationException) {
            assertEquals(listOf("one"), tried)
        }
    }
}
