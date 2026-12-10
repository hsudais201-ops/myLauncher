package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallStoragePreflightTest {
    private val reserve = InstallStoragePreflight.MINIMUM_RESERVE_BYTES

    @Test
    fun countsUniqueMissingDownloadsAndVerifiedReusableFilesOnlyOnce() {
        val estimate = InstallStoragePreflight.estimate(
            listOf(
                download("client.jar", 100),
                download("library/a.jar", 40),
                download("library/a.jar", 40),
                download("assets/objects/ab/hash", 20, reusable = true),
                download("assets/objects/ab/hash", 20)
            )
        )

        assertEquals(140L, estimate.downloadBytes)
        assertEquals(0L, estimate.materializationBytes)
        assertEquals(100L, estimate.largestStagedFileBytes)
        assertEquals(140L + 100L + reserve, estimate.requiredAvailableBytes)
    }

    @Test
    fun countsDistinctMaterializedDestinationsButNotVerifiedCopies() {
        val estimate = InstallStoragePreflight.estimate(
            listOf(
                download("assets/objects/hash", 50),
                materialization("assets/virtual/index/a.png", 50),
                materialization("assets/resources/a.png", 50),
                materialization("assets/virtual/index/b.png", 25, reusable = true)
            )
        )

        assertEquals(50L, estimate.downloadBytes)
        assertEquals(100L, estimate.materializationBytes)
        assertEquals(50L, estimate.largestStagedFileBytes)
    }

    @Test
    fun exactCapacityIsSufficientAndOneByteLessIsInsufficient() {
        val estimate = InstallStoragePreflight.estimate(listOf(download("client.jar", 10)))
        val required = estimate.requiredAvailableBytes

        assertEquals(
            InstallStorageDecision.Sufficient(required, required),
            InstallStoragePreflight.evaluate(estimate, required)
        )
        assertEquals(
            InstallStorageDecision.Insufficient(required, required - 1),
            InstallStoragePreflight.evaluate(estimate, required - 1)
        )
    }

    @Test
    fun missingOrInvalidCapacityRemainsUnknown() {
        val estimate = InstallStoragePreflight.estimate(listOf(download("client.jar", 10)))

        assertTrue(InstallStoragePreflight.evaluate(estimate, null) is InstallStorageDecision.Unknown)
        assertTrue(InstallStoragePreflight.evaluate(estimate, -1) is InstallStorageDecision.Unknown)
    }

    @Test
    fun duplicateDestinationWithConflictingMetadataIsRejected() {
        val failure = runCatching {
            InstallStoragePreflight.estimate(
                listOf(download("same.jar", 10), download("same.jar", 11))
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun overflowIsRejectedRatherThanWrappingToSmallRequirement() {
        val failure = runCatching {
            InstallStoragePreflight.estimate(
                listOf(
                    download("large-a", Long.MAX_VALUE - 10),
                    download("large-b", 20)
                )
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun safetyMarginCannotBeReducedBelowMinimumReserve() {
        val failure = runCatching {
            InstallStoragePreflight.estimate(emptyList(), safetyMarginBytes = reserve - 1)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    private fun download(key: String, size: Long, reusable: Boolean = false) =
        InstallStorageArtifact(key, size, InstallStorageArtifact.Kind.DOWNLOAD, reusable)

    private fun materialization(key: String, size: Long, reusable: Boolean = false) =
        InstallStorageArtifact(key, size, InstallStorageArtifact.Kind.MATERIALIZATION, reusable)
}
