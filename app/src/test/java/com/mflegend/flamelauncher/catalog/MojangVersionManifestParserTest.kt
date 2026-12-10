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

    @Test
    fun parsesAndValidatesSelectedVersionMetadata() {
        val sha = "0123456789abcdef0123456789abcdef01234567"
        val json = """
            {
              "id":"1.21.4",
              "mainClass":"net.minecraft.client.main.Main",
              "assetIndex":{"id":"17","url":"https://piston-meta.mojang.com/assets/index.json","sha1":"$sha","size":1200},
              "downloads":{"client":{"url":"https://piston-data.mojang.com/client.jar","sha1":"$sha","size":25000000}}
            }
        """.trimIndent()

        val parsed = MojangVersionDetailsParser.parse(json, "1.21.4")

        assertEquals("net.minecraft.client.main.Main", parsed.mainClass)
        assertEquals(25000000L, parsed.clientJarSize)
        assertEquals("17", parsed.assetIndexId)
    }

    @Test
    fun rejectsMetadataForAnotherVersion() {
        val sha = "0123456789abcdef0123456789abcdef01234567"
        val json = """
            {
              "id":"1.20.1",
              "mainClass":"net.minecraft.client.main.Main",
              "assetIndex":{"id":"17","url":"https://piston-meta.mojang.com/assets/index.json","sha1":"$sha","size":1200},
              "downloads":{"client":{"url":"https://piston-data.mojang.com/client.jar","sha1":"$sha","size":25000000}}
            }
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            MojangVersionDetailsParser.parse(json, "1.21.4")
        }
    }

    @Test
    fun rejectsMalformedClientChecksum() {
        val json = """
            {
              "id":"1.21.4",
              "mainClass":"net.minecraft.client.main.Main",
              "assetIndex":{"id":"17","url":"https://piston-meta.mojang.com/assets/index.json","sha1":"0123456789abcdef0123456789abcdef01234567","size":1200},
              "downloads":{"client":{"url":"https://piston-data.mojang.com/client.jar","sha1":"bad","size":25000000}}
            }
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            MojangVersionDetailsParser.parse(json, "1.21.4")
        }
    }
}
