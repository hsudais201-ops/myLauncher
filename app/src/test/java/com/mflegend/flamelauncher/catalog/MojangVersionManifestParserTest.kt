package com.mflegend.flamelauncher.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MojangVersionManifestParserTest {
    @Test
    fun parsesOfficialReleaseAndSnapshotEntries() {
        val json = """
            {
              "latest":{"release":"1.21.4","snapshot":"25w01a"},
              "versions":[
                {"id":"1.21.4","type":"release","url":"https://piston-meta.mojang.com/v1/packages/a/1.21.4.json","time":"2025-01-01T00:00:00+00:00","releaseTime":"2025-01-01T00:00:00+00:00"},
                {"id":"25w01a","type":"snapshot","url":"https://piston-meta.mojang.com/v1/packages/b/25w01a.json","time":"2025-01-02T00:00:00+00:00","releaseTime":"2025-01-02T00:00:00+00:00"}
              ]
            }
        """.trimIndent()

        val parsed = MojangVersionManifestParser.parse(json)

        assertEquals(2, parsed.size)
        assertEquals("1.21.4", parsed[0].id)
        assertEquals("release", parsed[0].type)
        assertEquals("25w01a", parsed[1].id)
        assertEquals("snapshot", parsed[1].type)
    }

    @Test
    fun rejectsNonHttpsOrNonMojangMetadataUrls() {
        val json = """
            {"versions":[
              {"id":"1.21.4","type":"release","url":"http://example.com/version.json","time":"t","releaseTime":"r"}
            ]}
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            MojangVersionManifestParser.parse(json)
        }
    }

    @Test
    fun rejectsUnknownVersionTypes() {
        val json = """
            {"versions":[
              {"id":"1.21.4","type":"desktop","url":"https://piston-meta.mojang.com/version.json","time":"t","releaseTime":"r"}
            ]}
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            MojangVersionManifestParser.parse(json)
        }
    }
}
