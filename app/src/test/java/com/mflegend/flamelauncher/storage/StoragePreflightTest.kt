package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePreflightTest {
    @Test
    fun sufficientCapacityPassesAtExactBoundary() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            availableBytes = 16L * 1024 * 1024 + 200L
        )

        assertEquals(StoragePreflightEstimate.Status.SUFFICIENT, estimate.status)
        assertEquals(16L * 1024 * 1024 + 200L, estimate.additionalBytes)
    }

    @Test
    fun insufficientCapacityIsBlockedByDecision() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            availableBytes = 16L * 1024 * 1024 + 199L
        )

        assertEquals(StoragePreflightEstimate.Status.INSUFFICIENT, estimate.status)
    }

    @Test
    fun unavailableCapacityRemainsUnknown() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            availableBytes = null
        )

        assertEquals(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY, estimate.status)
        assertEquals(16L * 1024 * 1024 + 200L, estimate.additionalBytes)
    }

    @Test
    fun duplicateContentAndReusableFilesAreNotDoubleCounted() {
        val estimate = StoragePreflight.estimate(
            listOf(
                InstallArtifact("sha256:same", 100L),
                InstallArtifact("sha256:same", 100L)
            ),
            availableBytes = null
        )

        assertEquals(16L * 1024 * 1024 + 200L, estimate.additionalBytes)
    }

    @Test
    fun verifiedReusableArtifactsAreExcludedBeforeEstimation() {
        val candidates = listOf(
            InstallArtifact("verified-client", 500L),
            InstallArtifact("missing-library", 200L),
            InstallArtifact("verified-client", 500L)
        )

        val missing = StoragePreflight.missingArtifacts(
            candidates,
            verifiedReusableContentKeys = setOf("verified-client")
        )

        assertEquals(listOf(InstallArtifact("missing-library", 200L)), missing)
        val estimate = StoragePreflight.estimate(missing, availableBytes = null)
        // Only the missing 200-byte artifact plus its staging copy and fixed margin.
        assertEquals(16L * 1024 * 1024 + 400L, estimate.additionalBytes)
    }

    @Test
    fun blankContentKeyIsRetainedSoEstimatorCanRejectInvalidMetadata() {
        val candidates = listOf(InstallArtifact("", 200L))

        val missing = StoragePreflight.missingArtifacts(
            candidates,
            verifiedReusableContentKeys = setOf("")
        )

        assertEquals(candidates, missing)
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(missing, availableBytes = null).status
        )
    }

    @Test
    fun conflictingSizesAreRetainedWhenContentKeyIsMarkedReusable() {
        val candidates = listOf(
            InstallArtifact("sha256:conflict", 100L),
            InstallArtifact("sha256:conflict", 101L)
        )

        val missing = StoragePreflight.missingArtifacts(
            candidates,
            verifiedReusableContentKeys = setOf("sha256:conflict")
        )

        assertEquals(candidates, missing)
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(missing, availableBytes = 1_000_000_000L).status
        )
    }

    @Test
    fun negativeSizeIsRetainedWhenContentKeyIsMarkedReusable() {
        val candidates = listOf(InstallArtifact("sha256:bad-size", -1L))

        val missing = StoragePreflight.missingArtifacts(
            candidates,
            verifiedReusableContentKeys = setOf("sha256:bad-size")
        )

        assertEquals(candidates, missing)
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(missing, availableBytes = 1_000_000_000L).status
        )
    }

    @Test
    fun unverifiedMatchingNamesAreNotExcludedUnlessTheirContentKeyIsVerified() {
        val candidates = listOf(InstallArtifact("sha256:abc", 200L))

        val missing = StoragePreflight.missingArtifacts(
            candidates,
            verifiedReusableContentKeys = emptySet()
        )

        assertEquals(candidates, missing)
    }

    @Test
    fun duplicateContentKeyWithConflictingSizesIsRejected() {
        val estimate = StoragePreflight.estimate(
            listOf(
                InstallArtifact("sha256:same", 100L),
                InstallArtifact("sha256:same", 101L)
            ),
            availableBytes = null
        )

        assertEquals(StoragePreflightEstimate.Status.INVALID_METADATA, estimate.status)
    }

    @Test
    fun stagingCopyAndPercentageMarginAreIncluded() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("large", 200L * 1024 * 1024)),
            availableBytes = null
        )

        // 200 MiB download + 200 MiB staging copy + 20 MiB margin.
        assertEquals(420L * 1024 * 1024, estimate.additionalBytes)
    }

    @Test
    fun invalidAndOverflowingMetadataFailsSafely() {
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(listOf(InstallArtifact("", 1L)), 100L).status
        )
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(
                listOf(InstallArtifact("a", Long.MAX_VALUE), InstallArtifact("b", 1L)),
                100L
            ).status
        )
    }

    @Test
    fun safUnknownCapacityRemainsUnknownInsteadOfPassing() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            SafCapacityResult.Unknown(SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT)
        )

        assertEquals(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY, estimate.status)
        assertEquals(16L * 1024 * 1024 + 200L, estimate.additionalBytes)
    }

    @Test
    fun safKnownCapacityUsesTheSameConservativeBoundary() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            SafCapacityResult.Known(16L * 1024 * 1024 + 200L)
        )

        assertEquals(StoragePreflightEstimate.Status.SUFFICIENT, estimate.status)
    }

    @Test
    fun safKnownNegativeCapacityIsInvalidRatherThanUnknown() {
        val estimate = StoragePreflight.estimate(
            emptyList(),
            SafCapacityResult.Known(-1L)
        )

        assertEquals(StoragePreflightEstimate.Status.INVALID_METADATA, estimate.status)
    }

    @Test
    fun negativeCapacityIsRejected() {
        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            StoragePreflight.estimate(emptyList(), -1L).status
        )
    }

    @Test
    fun emptyInstallStillIncludesFixedSafetyMargin() {
        val estimate = StoragePreflight.estimate(emptyList(), availableBytes = 16L * 1024 * 1024)

        assertEquals(StoragePreflightEstimate.Status.SUFFICIENT, estimate.status)
        assertEquals(16L * 1024 * 1024, estimate.additionalBytes)
    }
}


class StoragePreflightDecisionTest {
    @Test
    fun sufficientCapacityProceedsWithoutConfirmation() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            availableBytes = 16L * 1024 * 1024 + 200L
        )

        assertEquals(InstallPreflightDecision.PROCEED, estimate.decision())
    }

    @Test
    fun insufficientCapacityCannotBeOverriddenByUserConfirmation() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
            availableBytes = 16L * 1024 * 1024 + 199L
        )

        assertEquals(
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            estimate.decision(userConfirmedUnknownCapacity = true)
        )
    }

    @Test
    fun unknownCapacityRequiresExplicitConfirmation() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", 100L)),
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
    fun invalidMetadataAlwaysBlocks() {
        val estimate = StoragePreflight.estimate(
            listOf(InstallArtifact("client", -1L)),
            availableBytes = null
        )

        assertEquals(
            InstallPreflightDecision.BLOCK_INVALID_METADATA,
            estimate.decision(userConfirmedUnknownCapacity = true)
        )
    }
}
