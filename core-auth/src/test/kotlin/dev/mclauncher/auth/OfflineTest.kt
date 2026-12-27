package dev.mclauncher.auth

import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OfflineTest {
    @Test fun keepsTheSavedValueOnlyWhenUnreachable() {
        assertEquals("new" to false, savedIfUnreachable("old") { "new" })
        assertEquals("old" to true, savedIfUnreachable("old") { throw UnknownHostException() })
        assertThrows(IOException::class.java) {
            savedIfUnreachable("old") { throw IOException("Session expired: sign in again") }
        }
    }
}
