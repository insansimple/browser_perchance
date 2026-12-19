package app.rustmaker.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    @Test
    fun sanitizeRemovesPathSeparatorsAndControls() {
        val out = sanitizeFilename("../../etc/passwd")
        assertFalse(out.contains('/'))
        assertFalse(out.contains('\\'))
        assertFalse(out.startsWith(".."))
    }

    @Test
    fun sanitizeBlankFallsBackToDownload() {
        assertEquals("download", sanitizeFilename("   "))
        assertEquals("download", sanitizeFilename(null))
        assertEquals("download", sanitizeFilename("..."))
    }

    @Test
    fun sanitizeTruncatesLongNames() {
        val out = sanitizeFilename("a".repeat(300) + ".txt")
        assertTrue(out.length <= 180)
    }

    @Test
    fun ensureExtensionUsesMimeWhenMissing() {
        assertEquals("photo.png", ensureExtension("photo", "image/png"))
        assertEquals("doc.pdf", ensureExtension("doc", "application/pdf"))
        assertEquals("blob.bin", ensureExtension("blob", null))
    }

    @Test
    fun ensureExtensionKeepsExisting() {
        assertEquals("photo.jpg", ensureExtension("photo.jpg", "image/png"))
    }

    @Test
    fun extensionForMimeCases() {
        assertEquals("html", extensionForMime("text/html; charset=utf-8"))
        assertEquals("txt", extensionForMime("text/plain"))
        assertEquals("mp3", extensionForMime("audio/mpeg"))
        assertEquals("bin", extensionForMime("application/unknown"))
    }
}
