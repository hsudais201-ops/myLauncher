package dev.mclauncher.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RuntimeDownloadUrlTest {
    @Test
    fun acceptsHttpsUrlWithHostAndPort() {
        val parsed = parseRuntimeDownloadUrl("https://downloads.example.org:8443/runtime.tar.xz?token=abc")
        assertEquals("https", parsed.protocol)
        assertEquals("downloads.example.org", parsed.host)
        assertEquals(8443, parsed.port)
    }

    @Test
    fun rejectsHttpAndProtocolRelativeUrls() {
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("http://downloads.example.org/runtime.tar.xz") }
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("//downloads.example.org/runtime.tar.xz") }
    }

    @Test
    fun rejectsMissingHostAndUserInformation() {
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https:///runtime.tar.xz") }
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https://trusted.example@evil.example/runtime.tar.xz") }
    }

    @Test
    fun rejectsInvalidPortsAndFragments() {
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https://downloads.example.org:0/runtime.tar.xz") }
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https://downloads.example.org:65536/runtime.tar.xz") }
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https://downloads.example.org/runtime.tar.xz#fragment") }
    }

    @Test
    fun rejectsMalformedUrlText() {
        assertThrows(IllegalArgumentException::class.java) { parseRuntimeDownloadUrl("https://downloads.example.org/runtime file.tar.xz") }
    }
}
