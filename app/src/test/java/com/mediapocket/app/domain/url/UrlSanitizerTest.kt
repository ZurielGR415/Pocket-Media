package com.mediapocket.app.domain.url

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlSanitizerTest {

    @Test
    fun extractsHttpsUrlFromSurroundingSharedTextAndTrimsPunctuation() {
        val shared = "Check out this public clip: https://example.org/videos/sample-123). Thanks!"
        assertEquals(
            "https://example.org/videos/sample-123",
            UrlSanitizer.extractAndSanitize(shared),
        )
    }

    @Test
    fun stripsTrackingParametersWhilePreservingFunctionalOnes() {
        val raw = "https://example.org/watch?v=abc42&utm_source=share&utm_medium=app&si=xyz&fbclid=123&igsh=99&ref=feed"
        assertEquals(
            "https://example.org/watch?v=abc42",
            UrlSanitizer.extractAndSanitize(raw),
        )
    }

    @Test
    fun dropsQuerySeparatorWhenOnlyTrackingParamsExist() {
        val raw = "https://example.org/item/9?utm_campaign=summer&share_id=7&is_from_webapp=1&sender_device=pc"
        assertEquals(
            "https://example.org/item/9",
            UrlSanitizer.extractAndSanitize(raw),
        )
    }

    @Test
    fun rejectsInsecureHttpAndFileSchemes() {
        assertNull(UrlSanitizer.extractAndSanitize("http://example.org/video.mp4"))
        assertNull(UrlSanitizer.extractAndSanitize("file:///sdcard/Download/clip.mp4"))
        assertNull(UrlSanitizer.extractAndSanitize("javascript:alert(1)"))
    }

    @Test
    fun rejectsLocalhostLoopbackAndPrivateIps() {
        assertNull(UrlSanitizer.extractAndSanitize("https://localhost/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://127.0.0.1/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://10.0.0.5/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://172.16.4.2/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://192.168.1.10/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://169.254.1.1/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://[::1]/media"))
        assertNull(UrlSanitizer.extractAndSanitize("https://printer.local/media"))
    }

    @Test
    fun rejectsEmbeddedCredentialsAndBlankInput() {
        assertNull(UrlSanitizer.extractAndSanitize("https://user:pass@example.org/private"))
        assertNull(UrlSanitizer.extractAndSanitize("   "))
    }

    @Test
    fun normalizesDefaultHttpsPortAndHostCase() {
        assertEquals(
            "https://example.org/clip/1",
            UrlSanitizer.extractAndSanitize("HTTPS://EXAMPLE.ORG:443/clip/1"),
        )
    }
}
