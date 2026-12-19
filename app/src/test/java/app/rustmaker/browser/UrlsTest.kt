package app.rustmaker.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlsTest {
    @Test
    fun barePublicHostGetsHttps() {
        assertEquals("https://example.com/path", fullUrlFromHostless("example.com/path"))
    }

    @Test
    fun localhostGetsHttp() {
        assertEquals("http://localhost:8000/x", fullUrlFromHostless("localhost:8000/x"))
        assertEquals("http://127.0.0.1:3000/", fullUrlFromHostless("127.0.0.1:3000/"))
    }

    @Test
    fun privateLanGetsHttpBut172OutsideRangeDoesNot() {
        assertEquals("http://192.168.1.20/admin", fullUrlFromHostless("192.168.1.20/admin"))
        assertEquals("http://172.16.0.5/", fullUrlFromHostless("172.16.0.5/"))
        assertEquals("https://172.32.0.5/", fullUrlFromHostless("172.32.0.5/"))
    }

    @Test
    fun existingSchemeUnchanged() {
        assertEquals("https://example.com/a?b=1", fullUrlFromHostless("https://example.com/a?b=1"))
        assertEquals("http://example.com/", fullUrlFromHostless("http://example.com/"))
        assertEquals("data:text/plain,hi", fullUrlFromHostless("data:text/plain,hi"))
    }

    @Test
    fun isHttpUrlCases() {
        assertTrue(isHttpUrl("https://x.test"))
        assertTrue(isHttpUrl("http://x.test"))
        assertFalse(isHttpUrl("ftp://x.test"))
        assertFalse(isHttpUrl("example.com"))
    }
}
