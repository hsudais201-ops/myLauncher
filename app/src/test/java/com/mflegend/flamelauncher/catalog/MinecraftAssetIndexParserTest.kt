package com.mflegend.flamelauncher.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MinecraftAssetIndexParserTest {
    private val hashA = "0123456789abcdef0123456789abcdef01234567"
    private val hashB = "1123456789abcdef0123456789abcdef01234567"

    @Test fun parsesMojangObjectPathsAndSizes() {
        val parsed = MinecraftAssetIndexParser.parse(
            """{"objects":{"music/menu.ogg":{"hash":"$hashA","size":120},"icons/icon.png":{"hash":"$hashB","size":45}}}"""
        )
        assertEquals(2, parsed.size)
        val assetA = parsed.single { it.hash == hashA }
        assertEquals("objects/01/$hashA", assetA.relativePath)
        assertEquals(120L, assetA.size)
    }

    @Test fun duplicateHashesAreCountedOnlyOnce() {
        val parsed = MinecraftAssetIndexParser.parse(
            """{"objects":{"first":{"hash":"$hashA","size":120},"alias":{"hash":"$hashA","size":120}}}"""
        )
        assertEquals(1, parsed.size)
    }

    @Test fun conflictingSizesForSameHashAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse(
                """{"objects":{"first":{"hash":"$hashA","size":120},"alias":{"hash":"$hashA","size":121}}}"""
            )
        }
    }

    @Test fun malformedHashesAndNegativeSizesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse("""{"objects":{"bad":{"hash":"not-a-sha1","size":1}}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse("""{"objects":{"bad":{"hash":"$hashA","size":-1}}}""")
        }
    }

    @Test fun nonIntegerAssetSizesAreRejectedInsteadOfCoerced() {
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse(
                """{"objects":{"string-size":{"hash":"$hashA","size":"120"}}}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse(
                """{"objects":{"fractional-size":{"hash":"$hashA","size":120.5}}}"""
            )
        }
    }

    @Test fun missingObjectsMapIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            MinecraftAssetIndexParser.parse("""{"virtual":true}""")
        }
    }
}
