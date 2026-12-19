package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftAssetIndexResolverTest {
    private fun hash(char: Char) = char.toString().repeat(40)

    @Test
    fun resolvesMojangObjectUrlAndPreservesSize() {
        val result = resolveMinecraftAssetIndexObjects(
            listOf(MinecraftAssetIndexObject("minecraft/sounds/ambient/cave.ogg", hash('a'), 1234L))
        )

        assertTrue(result is MinecraftAssetIndexResolution.Ready)
        assertEquals(
            listOf(MinecraftDownload(
                "https://resources.download.minecraft.net/aa/${hash('a')}",
                hash('a'),
                1234L
            )),
            (result as MinecraftAssetIndexResolution.Ready).downloads
        )
    }

    @Test
    fun deduplicatesSameContentAcrossLogicalNamesAndNormalizesHashCase() {
        val upper = hash('A')
        val result = resolveMinecraftAssetIndexObjects(
            listOf(
                MinecraftAssetIndexObject("z/path", upper, 100L),
                MinecraftAssetIndexObject("a/path", hash('a'), 100L)
            )
        )

        assertTrue(result is MinecraftAssetIndexResolution.Ready)
        assertEquals(1, (result as MinecraftAssetIndexResolution.Ready).downloads.size)
        assertEquals(hash('a'), result.downloads.single().sha1)
    }

    @Test
    fun outputOrderIsDeterministicByLogicalName() {
        val result = resolveMinecraftAssetIndexObjects(
            listOf(
                MinecraftAssetIndexObject("z/file", hash('b'), 2L),
                MinecraftAssetIndexObject("a/file", hash('a'), 1L)
            )
        )

        assertTrue(result is MinecraftAssetIndexResolution.Ready)
        assertEquals(
            listOf(hash('a'), hash('b')),
            (result as MinecraftAssetIndexResolution.Ready).downloads.map { it.sha1 }
        )
    }

    @Test
    fun rejectsBlankLogicalName() {
        assertEquals(
            MinecraftAssetIndexResolution.Invalid(MinecraftAssetIndexResolution.Reason.EMPTY_LOGICAL_NAME),
            resolveMinecraftAssetIndexObjects(listOf(MinecraftAssetIndexObject(" ", hash('a'), 1L)))
        )
    }

    @Test
    fun rejectsMalformedHash() {
        assertEquals(
            MinecraftAssetIndexResolution.Invalid(MinecraftAssetIndexResolution.Reason.INVALID_SHA1),
            resolveMinecraftAssetIndexObjects(listOf(MinecraftAssetIndexObject("file", "bad", 1L)))
        )
    }

    @Test
    fun rejectsNegativeSize() {
        assertEquals(
            MinecraftAssetIndexResolution.Invalid(MinecraftAssetIndexResolution.Reason.INVALID_SIZE),
            resolveMinecraftAssetIndexObjects(listOf(MinecraftAssetIndexObject("file", hash('a'), -1L)))
        )
    }

    @Test
    fun rejectsConflictingSizesForSameHash() {
        assertEquals(
            MinecraftAssetIndexResolution.Invalid(
                MinecraftAssetIndexResolution.Reason.CONFLICTING_SIZE_FOR_HASH
            ),
            resolveMinecraftAssetIndexObjects(
                listOf(
                    MinecraftAssetIndexObject("first", hash('a'), 10L),
                    MinecraftAssetIndexObject("second", hash('a'), 11L)
                )
            )
        )
    }

    @Test
    fun emptyIndexResolvesToNoDownloads() {
        assertEquals(
            MinecraftAssetIndexResolution.Ready(emptyList()),
            resolveMinecraftAssetIndexObjects(emptyList())
        )
    }
}
