package com.mediapocket.app.domain.parser

import com.mediapocket.app.domain.model.DrmProtectedException
import com.mediapocket.app.domain.model.FormatLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaInfoParserTest {

    @Test
    fun parsesSyntheticMetadataAndBuildsDeduplicatedFormats() {
        val json = """
            {
              "title": "Synthetic Sample Clip",
              "uploader": "Open Demo Creator",
              "uploader_url": "https://example.org/creator/demo",
              "webpage_url": "https://example.org/videos/42",
              "thumbnail": "https://example.org/thumbs/42.jpg",
              "duration": 95.4,
              "has_drm": false,
              "formats": [
                {"format_id": "v1", "ext": "mp4", "width": 1920, "height": 1080, "vcodec": "avc1", "acodec": "none", "filesize": 10000000},
                {"format_id": "v2", "ext": "webm", "width": 1920, "height": 1080, "vcodec": "vp9", "acodec": "none", "filesize": 9000000},
                {"format_id": "v3", "ext": "mp4", "width": 1280, "height": 720, "vcodec": "avc1", "acodec": "mp4a", "filesize": 5500000},
                {"format_id": "v4", "ext": "mp4", "width": 854, "height": 480, "vcodec": "avc1", "acodec": "mp4a", "filesize": 3200000},
                {"format_id": "a1", "ext": "m4a", "vcodec": "none", "acodec": "mp4a", "filesize_approx": 1500000}
              ]
            }
        """.trimIndent()

        val preview = MediaInfoParser.parse(json, fallbackUrl = "https://example.org/fallback")

        assertEquals("Synthetic Sample Clip", preview.title)
        assertEquals("Open Demo Creator", preview.author)
        assertEquals("https://example.org/videos/42", preview.sourceUrl)
        assertEquals(95L, preview.durationSeconds)

        val videoOptions = preview.formats.filter { !it.isAudioOnly }
        assertEquals(
            listOf(
                FormatLabel.VideoResolution(1080),
                FormatLabel.VideoResolution(720),
                FormatLabel.VideoResolution(480),
            ),
            videoOptions.map { it.labelKey },
        )
        assertEquals(11_500_000L, videoOptions.first().approxSizeBytes)

        val audioOptions = preview.formats.filter { it.isAudioOnly }
        assertEquals(listOf(FormatLabel.AudioM4a, FormatLabel.AudioMp3), audioOptions.map { it.labelKey })
    }

    @Test
    fun mapsVerticalVideoResolutionByShorterEdge() {
        val json = """
            {
              "title": "Vertical Demo Clip",
              "formats": [
                {"format_id": "vv1", "ext": "mp4", "width": 1080, "height": 1920, "vcodec": "avc1", "acodec": "mp4a", "filesize": 4000000},
                {"format_id": "vv2", "ext": "mp4", "width": 720, "height": 1280, "vcodec": "avc1", "acodec": "mp4a", "filesize": 2000000}
              ]
            }
        """.trimIndent()

        val preview = MediaInfoParser.parse(json, fallbackUrl = "https://example.org/vertical/1")
        val labels = preview.formats.filter { !it.isAudioOnly }.map { it.labelKey }
        assertEquals(listOf(FormatLabel.VideoResolution(1080), FormatLabel.VideoResolution(720)), labels)
        assertTrue(preview.formats.first().formatSelector.contains("width<=1080"))
    }

    @Test(expected = DrmProtectedException::class)
    fun refusesRootLevelDrmMedia() {
        val json = """
            {
              "title": "Protected Sample",
              "has_drm": true,
              "formats": []
            }
        """.trimIndent()

        MediaInfoParser.parse(json, fallbackUrl = "https://example.org/drm")
    }

    @Test(expected = DrmProtectedException::class)
    fun refusesWhenAllFormatsAreDrmProtected() {
        val json = """
            {
              "title": "Encrypted Streams",
              "formats": [
                {"format_id": "d1", "ext": "mp4", "height": 1080, "has_drm": true},
                {"format_id": "d2", "ext": "m4a", "has_drm": true}
              ]
            }
        """.trimIndent()

        MediaInfoParser.parse(json, fallbackUrl = "https://example.org/drm-streams")
    }

    @Test
    fun fallsBackToBestMp4WhenNoHeightMetadataPresent() {
        val json = """
            {
              "title": "Minimal Entry",
              "formats": []
            }
        """.trimIndent()

        val preview = MediaInfoParser.parse(json, fallbackUrl = "https://example.org/minimal")
        assertEquals(FormatLabel.BestMp4, preview.formats.first().labelKey)
        assertEquals(3, preview.formats.size)
    }
}
