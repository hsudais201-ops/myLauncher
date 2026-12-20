package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class MinecraftAssetIndexDocumentParserTest {
    private fun hash(char: Char) = char.toString().repeat(40)

    @Test
    fun parsesValidObjectsMapAndSortsLogicalNames() {
        val result = parseMinecraftAssetIndexDocument(
            """{"objects":{"z/file":{"hash":"${hash('b')}","size":20},"a/file":{"hash":"${hash('a')}","size":10}}}"""
        )
        assertEquals(
            MinecraftAssetIndexDocumentResult.Ready(
                listOf(
                    MinecraftAssetIndexObject("a/file", hash('a'), 10L),
                    MinecraftAssetIndexObject("z/file", hash('b'), 20L)
                )
            ),
            result
        )
    }

    @Test
    fun acceptsEmptyObjectsMap() {
        assertEquals(
            MinecraftAssetIndexDocumentResult.Ready(emptyList()),
            parseMinecraftAssetIndexDocument("""{"objects":{}}""")
        )
    }

    @Test
    fun rejectsMalformedJson() {
        assertEquals(
            MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.MALFORMED_JSON),
            parseMinecraftAssetIndexDocument("""{"objects":""")
        )
    }

    @Test
    fun rejectsMissingOrNonObjectObjectsMap() {
        for (json in listOf("""{"virtual":true}""", """{"objects":[]}""")) {
            assertEquals(
                MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.MISSING_OBJECTS_MAP),
                parseMinecraftAssetIndexDocument(json)
            )
        }
    }

    @Test
    fun rejectsNonObjectEntry() {
        assertEquals(
            MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY),
            parseMinecraftAssetIndexDocument("""{"objects":{"file":"not-an-object"}}""")
        )
    }

    @Test
    fun rejectsNonStringHash() {
        assertEquals(
            MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_HASH_TYPE),
            parseMinecraftAssetIndexDocument("""{"objects":{"file":{"hash":42,"size":1}}}""")
        )
    }

    @Test
    fun rejectsNonIntegralAndNegativeSizes() {
        for (size in listOf("-1", "1.5", "\"large\"", "null")) {
            assertEquals(
                MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_SIZE_TYPE)
                    .takeIf { size != "-1" }
                    ?: MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY),
                parseMinecraftAssetIndexDocument(
                    """{"objects":{"file":{"hash":"${hash('a')}","size":$size}}}"""
                )
            )
        }
    }

    @Test
    fun rejectsInvalidHashAndConflictingSizes() {
        assertEquals(
            MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY),
            parseMinecraftAssetIndexDocument("""{"objects":{"file":{"hash":"bad","size":1}}}""")
        )
        assertEquals(
            MinecraftAssetIndexDocumentResult.Invalid(MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY),
            parseMinecraftAssetIndexDocument(
                """{"objects":{"a":{"hash":"${hash('a')}","size":1},"b":{"hash":"${hash('a')}","size":2}}}"""
            )
        )
    }
}
