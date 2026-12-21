package com.mediapocket.app.domain.filename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameSanitizerTest {

    @Test
    fun removesIllegalCharsAndCollapsesWhitespace() {
        val result = FilenameSanitizer.sanitize("My: Sample/Clip * \"2026\"?  <demo>|  ", "mp4")
        assertEquals("My Sample Clip 2026 demo.mp4", result)
    }

    @Test
    fun preventsPathTraversalSequences() {
        val result = FilenameSanitizer.sanitize("../../etc/passwd", "mp4")
        assertFalse(result.contains(".."))
        assertFalse(result.contains("/"))
        assertTrue(result.endsWith(".mp4"))
    }

    @Test
    fun truncatesLongTitlesSafely() {
        val longTitle = "A".repeat(150)
        val result = FilenameSanitizer.sanitize(longTitle, ".m4a")
        assertTrue(result.endsWith(".m4a"))
        assertEquals(84, result.length) // 80 chars + ".m4a"
    }

    @Test
    fun fallsBackWhenTitleBecomesEmpty() {
        val result = FilenameSanitizer.sanitize("///...***", "mp3", fallbackPrefix = "audio")
        assertEquals("audio.mp3", result)
    }
}
