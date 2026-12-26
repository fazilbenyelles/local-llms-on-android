package com.example.local_llm

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDownloadRangeTest {
    @Test
    fun acceptsLargeResumedResponseWithMatchingRange() {
        assertEquals(
            25_504_863_028L,
            validateDownloadContentRange(
                "bytes 10000000000-25504863027/25504863028",
                10_000_000_000L,
                15_504_863_028L,
                25_504_863_028L
            )
        )
    }

    @Test
    fun rejectsMismatchedOrMalformedResponsesBeforeAppending() {
        val badHeaders = listOf(
            null,
            "bytes */100",
            "bytes 4-99/100",
            "bytes 5-98/100",
            "bytes 5-100/100",
            "bytes 5-99/*",
            "bytes 5-99999999999999999999/100"
        )
        badHeaders.forEach { header ->
            assertThrows(IOException::class.java) {
                validateDownloadContentRange(header, 5, null, 100)
            }
        }
        assertThrows(IOException::class.java) {
            validateDownloadContentRange("bytes 5-99/100", 5, 94, 100)
        }
        assertThrows(IOException::class.java) {
            validateDownloadContentRange("bytes 5-99/100", 5, 95, 101)
        }
    }

    @Test
    fun acceptsCompletePartialResponseFromZero() {
        assertEquals(100L, validateDownloadContentRange("bytes 0-99/100", 0, 100, null))
    }

    @Test
    fun onlyPromotesACompletePartialFileWithAKnownSize() {
        assertTrue(isCompletePartialDownload(25_504_863_028L, 25_504_863_028L))
        assertFalse(isCompletePartialDownload(null, 25_504_863_028L))
        assertFalse(isCompletePartialDownload(25_504_863_028L, 25_504_863_027L))
        assertFalse(isCompletePartialDownload(0, 0))
    }

    @Test
    fun verifiesExpectedSha256WithoutCaseSensitivity() {
        val file = File.createTempFile("model-checksum", ".bin")
        try {
            file.writeText("model bytes")
            val expected = MessageDigest.getInstance("SHA-256")
                .digest("model bytes".toByteArray())
                .joinToString("") { "%02x".format(it) }

            assertTrue(matchesSha256(file, expected))
            assertTrue(matchesSha256(file, expected.uppercase()))
            assertFalse(matchesSha256(file, "0".repeat(64)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun validatesExpectedSha256Shape() {
        assertThrows(IllegalArgumentException::class.java) {
            ModelDownloadFile("model.gguf", "https://example.test/model.gguf", expectedSha256 = "invalid")
        }
        ModelDownloadFile("model.gguf", "https://example.test/model.gguf", expectedSha256 = "a".repeat(64))
    }
}
