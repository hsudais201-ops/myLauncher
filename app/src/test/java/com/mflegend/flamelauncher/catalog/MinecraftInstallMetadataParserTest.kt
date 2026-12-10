package com.mflegend.flamelauncher.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class MinecraftInstallMetadataParserTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"
    private val platform = MinecraftPlatform("linux", "6.8.0", "amd64")

    @Test fun parsesParentClientAssetsAndLibraries() {
        val json = """
          {"id":"child","inheritsFrom":"1.20.1","mainClass":"net.minecraft.client.main.Main","assets":"17",
           "assetIndex":{"id":"17","url":"https://piston-meta.mojang.com/index.json","sha1":"$sha","size":100,"totalSize":200},
           "downloads":{"client":{"path":"versions/child/child.jar","url":"https://piston-data.mojang.com/client.jar","sha1":"$sha","size":500}},
           "libraries":[{"name":"org.example:lib:1.0","downloads":{"artifact":{"path":"org/example/lib/1.0/lib-1.0.jar","url":"https://libraries.minecraft.net/org/example/lib.jar","sha1":"$sha","size":50}}}]}
        """.trimIndent()
        val parsed = MinecraftInstallMetadataParser.parse(json, "child", platform)
        assertEquals("1.20.1", parsed.inheritsFrom)
        assertEquals(200L, parsed.assetIndex.totalSize)
        assertEquals("org.example:lib:1.0", parsed.libraries.single().coordinate)
        assertEquals(50L, parsed.libraries.single().artifacts.single().size)
    }

    @Test fun appliesOrderedOperatingSystemRules() {
        val json = """
          {"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},
           "downloads":{"client":{"path":"c.jar","url":"https://piston-data.mojang.com/c","sha1":"$sha","size":1}},
           "libraries":[
             {"name":"windows-only","rules":[{"action":"allow","os":{"name":"windows"}}],"downloads":{"artifact":{"path":"a.jar","url":"https://libraries.minecraft.net/a","sha1":"$sha","size":1}}},
             {"name":"all-except-windows","rules":[{"action":"allow"},{"action":"disallow","os":{"name":"windows"}}],"downloads":{"artifact":{"path":"b.jar","url":"https://libraries.minecraft.net/b","sha1":"$sha","size":1}}}
           ]}
        """.trimIndent()
        val parsed = MinecraftInstallMetadataParser.parse(json, "v", platform)
        assertEquals(listOf("all-except-windows"), parsed.libraries.map { it.coordinate })
    }

    @Test fun rejectsUnsafeArtifactPath() {
        val json = """
          {"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},
           "downloads":{"client":{"path":"../client.jar","url":"https://piston-data.mojang.com/c","sha1":"$sha","size":1}}}
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftInstallMetadataParser.parse(json, "v", platform)
        }
    }

    @Test fun rejectsUntrustedArtifactHost() {
        val json = """
          {"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},
           "downloads":{"client":{"path":"c.jar","url":"https://evil.example/c","sha1":"$sha","size":1}}}
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftInstallMetadataParser.parse(json, "v", platform)
        }
    }

    @Test fun handlesOptionalInheritanceAndTotalAssetSize() {
        val json = """
          {"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},
           "downloads":{"client":{"path":"c.jar","url":"https://piston-data.mojang.com/c","sha1":"$sha","size":1}}}
        """.trimIndent()
        val parsed = MinecraftInstallMetadataParser.parse(json, "v", platform)
        assertNull(parsed.inheritsFrom)
        assertFalse(parsed.libraries.isNotEmpty())
        assertTrue(parsed.assets == null)
    }

    @Test fun acceptsStandardClientDescriptorWithoutPath() {
        val json = """{"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},"downloads":{"client":{"url":"https://piston-data.mojang.com/c","sha1":"$sha","size":1}}}"""
        val parsed = MinecraftInstallMetadataParser.parse(json, "v", platform)
        assertEquals("versions/v/v.jar", parsed.client.path)
    }

    @Test fun acceptsOfficialLibrariesMinecraftNetHost() {
        val json = """{"id":"v","mainClass":"Main","assetIndex":{"id":"1","url":"https://piston-meta.mojang.com/i","sha1":"$sha","size":1},"downloads":{"client":{"url":"https://piston-data.mojang.com/c","sha1":"$sha","size":1}},"libraries":[{"name":"org.example:lib:1","downloads":{"artifact":{"path":"org/example/lib/1/lib.jar","url":"https://libraries.minecraft.net/org/example/lib.jar","sha1":"$sha","size":5}}}]}"""
        assertEquals(1, MinecraftInstallMetadataParser.parse(json, "v", platform).libraries.size)
    }

}
