package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftVersionManifestAdapterTest {
    private val capacity = SafCapacityResult.Unknown(
        SafCapacityResult.Reason.VALUE_UNAVAILABLE
    )

    private fun download(hash: String = "a".repeat(40), size: Long = 100L) =
        MinecraftDownload(
            "https://resources.download.minecraft.net/file",
            hash,
            size,
            relativePath = "libraries/test/$hash.jar"
        )

    @Test
    fun mapsClientLibrariesAssetIndexAndResolvedObjectsToSha1Artifacts() {
        val detail = MinecraftVersionDetail(
            id = "1.21.4",
            client = download(),
            libraries = listOf(MinecraftLibrary(download("b".repeat(40), 200L))),
            assetIndex = download("c".repeat(40), 300L),
            assetObjects = listOf(download("d".repeat(40), 400L)),
            assetObjectsResolved = true,
            assetIndexId = "1.21.4"
        )

        val result = adaptMinecraftVersionDetail("1.21.4", detail, capacity)

        assertTrue(result is MinecraftManifestPlanResult.Ready)
        val request = (result as MinecraftManifestPlanResult.Ready).request
        val url = "https://resources.download.minecraft.net/file"
        assertEquals(listOf(
            InstallArtifact(
                "sha1:${"a".repeat(40)}", 100L,
                "versions/1.21.4/1.21.4.jar", url
            ),
            InstallArtifact(
                "sha1:${"b".repeat(40)}", 200L,
                "libraries/test/${"b".repeat(40)}.jar", url
            ),
            InstallArtifact(
                "sha1:${"c".repeat(40)}", 300L,
                "assets/indexes/1.21.4.json", url
            ),
            InstallArtifact(
                "sha1:${"d".repeat(40)}", 400L,
                "assets/objects/dd/${"d".repeat(40)}", url
            )
        ), request.artifacts)
        assertEquals(capacity, request.capacity)
        assertEquals(
            setOf(
                "versions/1.21.4/1.21.4.jar",
                "libraries/test/${"b".repeat(40)}.jar",
                "assets/indexes/1.21.4.json",
                "assets/objects/dd/${"d".repeat(40)}"
            ),
            request.expectedArtifactsByRelativePath.keys
        )
    }

    @Test
    fun rejectsAssetIndexUntilAllObjectsAreResolved() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail("1.21.4", download(), emptyList(), download("c".repeat(40))),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.ASSET_OBJECTS_NOT_RESOLVED
            ),
            result
        )
    }

    @Test
    fun permitsVersionWithoutAssetIndex() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail("1.21.4", download(), emptyList(), null),
            capacity
        )
        assertTrue(result is MinecraftManifestPlanResult.Ready)
    }

    @Test
    fun rejectsRequiredLibraryWithoutResolvedArtifact() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4",
                download(),
                libraries = listOf(MinecraftLibrary(artifact = null, required = true)),
                assetIndex = null
            ),
            capacity
        )

        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.UNRESOLVED_REQUIRED_LIBRARY
            ),
            result
        )
    }

    @Test
    fun skipsLibraryExplicitlyMarkedInapplicableForPlatform() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4",
                download(),
                libraries = listOf(MinecraftLibrary(artifact = null, required = false)),
                assetIndex = null
            ),
            capacity
        )

        assertTrue(result is MinecraftManifestPlanResult.Ready)
        val request = (result as MinecraftManifestPlanResult.Ready).request
        assertEquals(1, request.artifacts.size)
    }

    @Test
    fun rejectsSelectedVersionMismatch() {
        val result = adaptMinecraftVersionDetail(
            "1.20.1",
            MinecraftVersionDetail("1.21.4", download(), emptyList(), null),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.VERSION_ID_MISMATCH
            ),
            result
        )
    }

    @Test
    fun rejectsNonHttpsDownloadUrls() {
        val result = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail(
                "1.21.4",
                download().copy(url = "http://example.com/client.jar"),
                emptyList(),
                null
            ),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_DOWNLOAD_URL
            ),
            result
        )
    }

    @Test
    fun rejectsMalformedHashesAndNegativeSizes() {
        val badHash = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail("1.21.4", download(hash = "not-a-hash"), emptyList(), null),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_SHA1
            ),
            badHash
        )

        val badSize = adaptMinecraftVersionDetail(
            "1.21.4",
            MinecraftVersionDetail("1.21.4", download(size = -1L), emptyList(), null),
            capacity
        )
        assertEquals(
            MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_SIZE
            ),
            badSize
        )
    }
}
