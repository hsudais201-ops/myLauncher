package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class MinecraftManifestArtifactPathTest {
    private val capacity = SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)

    private fun download(hash: Char, path: String? = null) = MinecraftDownload(
        "https://resources.download.minecraft.net/file",
        hash.toString().repeat(40),
        100L,
        path
    )

    @Test
    fun buildsExactClientLibraryIndexAndObjectPaths() {
        val detail = MinecraftVersionDetail(
            id = "1.21.4",
            client = download('a'),
            libraries = listOf(
                MinecraftLibrary(download('b', "libraries/org/example/lib/1.0/lib-1.0.jar"))
            ),
            assetIndex = download('c'),
            assetObjects = listOf(download('d')),
            assetObjectsResolved = true,
            assetIndexId = "1.21"
        )
        val result = adaptMinecraftVersionDetail("1.21.4", detail, capacity)
        val request = (result as MinecraftManifestPlanResult.Ready).request

        assertEquals(
            setOf(
                "versions/1.21.4/1.21.4.jar",
                "libraries/org/example/lib/1.0/lib-1.0.jar",
                "assets/indexes/1.21.json",
                "assets/objects/dd/${"d".repeat(40)}"
            ),
            request.expectedArtifactsByRelativePath.keys
        )
    }

    @Test
    fun rejectsLibraryArtifactWithoutManifestRelativePath() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4", download('a'),
                listOf(MinecraftLibrary(download('b'))), null
            ),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(MinecraftManifestPlanResult.Reason.MISSING_LIBRARY_PATH),
            result
        )
    }

    @Test
    fun rejectsMissingAssetIndexIdentifier() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4", download('a'), emptyList(), download('c'),
                assetObjectsResolved = true
            ),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(MinecraftManifestPlanResult.Reason.MISSING_ASSET_INDEX_ID),
            result
        )
    }

    @Test
    fun rejectsUnsafeLibraryPaths() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4", download('a'),
                listOf(MinecraftLibrary(download('b', "../escape.jar"))), null
            ),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(MinecraftManifestPlanResult.Reason.INVALID_ARTIFACT_PATH),
            result
        )
    }
}
