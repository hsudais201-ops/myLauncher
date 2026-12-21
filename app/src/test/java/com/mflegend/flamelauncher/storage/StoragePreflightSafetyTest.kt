package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePreflightSafetyTest {
    @Test
    fun includesLargestTemporaryStagingCopyAndFixedSafetyMargin() {
        val result = StoragePreflight.estimate(
            missingArtifacts = listOf(
                InstallArtifact("sha1:client", 100L),
                InstallArtifact("sha1:library", 40L)
            ),
            availableBytes = null
        )

        // 140 bytes downloaded + 100-byte staging copy + 16 MiB fixed margin.
        assertEquals(16L * 1024 * 1024 + 240L, result.additionalBytes)
        assertEquals(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY, result.status)
    }

    @Test
    fun countsDuplicateContentAddressedAssetsOnlyOnce() {
        val result = StoragePreflight.estimate(
            missingArtifacts = listOf(
                InstallArtifact("sha1:shared-asset", 500L),
                InstallArtifact("sha1:shared-asset", 500L),
                InstallArtifact("sha1:client", 100L)
            ),
            availableBytes = 16L * 1024 * 1024 + 1_100L
        )

        // 600 unique download bytes + 500 staging bytes + 16 MiB margin.
        assertEquals(16L * 1024 * 1024 + 1_100L, result.additionalBytes)
        assertEquals(StoragePreflightEstimate.Status.SUFFICIENT, result.status)
    }

    @Test
    fun exactCapacityBoundaryPassesAndOneByteBelowBlocks() {
        val artifacts = listOf(InstallArtifact("sha1:client", 100L))
        val required = 16L * 1024 * 1024 + 200L

        val exact = StoragePreflight.estimate(artifacts, required)
        val below = StoragePreflight.estimate(artifacts, required - 1L)

        assertEquals(StoragePreflightEstimate.Status.SUFFICIENT, exact.status)
        assertEquals(StoragePreflightEstimate.Status.INSUFFICIENT, below.status)
        assertEquals(
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            below.decision(userConfirmedUnknownCapacity = true)
        )
    }

    @Test
    fun unknownCapacityRequiresExplicitConfirmationAndNeverAutoPasses() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("sha1:client", 100L)),
            availableBytes = null
        )

        assertEquals(
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
            estimate.decision()
        )
        assertEquals(
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING,
            estimate.decision(userConfirmedUnknownCapacity = true)
        )
    }

    @Test
    fun conflictingDuplicateSizesAndOverflowAreRejected() {
        val conflict = StoragePreflight.estimate(
            listOf(
                InstallArtifact("sha1:shared", 100L),
                InstallArtifact("sha1:shared", 101L)
            ),
            availableBytes = 1_000_000L
        )
        val overflow = StoragePreflight.estimate(
            listOf(
                InstallArtifact("sha1:large-a", Long.MAX_VALUE),
                InstallArtifact("sha1:large-b", 1L)
            ),
            availableBytes = null
        )

        assertEquals(StoragePreflightEstimate.Status.INVALID_METADATA, conflict.status)
        assertEquals(StoragePreflightEstimate.Status.INVALID_METADATA, overflow.status)
    }
}
