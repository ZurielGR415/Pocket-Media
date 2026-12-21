package com.mediapocket.app.domain.filename

/**
 * Produces filesystem-safe display filenames while preventing path traversal and excessive length.
 */
object FilenameSanitizer {

    private const val MAX_BASE_LENGTH = 80
    private val ILLEGAL_CHARS_REGEX = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val EXTENSION_CLEAN_REGEX = Regex("""[^a-zA-Z0-9]""")
    private val MULTI_DOT_REGEX = Regex("""\.{2,}""")

    fun sanitize(
        rawTitle: String,
        extension: String,
        fallbackPrefix: String = "media",
    ): String {
        val safeExtension = extension
            .trim()
            .removePrefix(".")
            .replace(EXTENSION_CLEAN_REGEX, "")
            .lowercase()
            .ifEmpty { "mp4" }

        val cleanedBase = rawTitle
            .replace(MULTI_DOT_REGEX, " ")
            .replace(ILLEGAL_CHARS_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .trim('.', ' ', '_', '-')
            .take(MAX_BASE_LENGTH)
            .trim('.', ' ', '_', '-')
            .ifEmpty { fallbackPrefix.replace(ILLEGAL_CHARS_REGEX, "_").ifEmpty { "media" } }

        return "$cleanedBase.$safeExtension"
    }
}
