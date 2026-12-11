package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePreflightGateTest {
    @Test
    fun sufficientCapacityProceedsWithoutConfirmation() {
        val estimate = estimate(StoragePreflightEstimate.Status.SUFFICIENT)

        assertEquals(
            StoragePreflightGate.Decision.PROCEED,
            StoragePreflightGate.decide(estimate)
        )
    }

    @Test
    fun unknownCapacityRequiresExplicitUserConfirmation() {
        val estimate = estimate(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY)

        assertEquals(
            StoragePreflightGate.Decision.REQUIRE_UNKNOWN_CAPACITY_CONFIRMATION,
            StoragePreflightGate.decide(estimate)
        )
        assertEquals(
            StoragePreflightGate.Decision.PROCEED,
            StoragePreflightGate.decide(estimate, userConfirmedUnknownCapacity = true)
        )
    }

    @Test
    fun userConfirmationCannotOverrideInsufficientCapacity() {
        assertEquals(
            StoragePreflightGate.Decision.BLOCK_INSUFFICIENT_CAPACITY,
            StoragePreflightGate.decide(
                estimate(StoragePreflightEstimate.Status.INSUFFICIENT),
                userConfirmedUnknownCapacity = true
            )
        )
    }

    @Test
    fun invalidMetadataCannotBeOverridden() {
        assertEquals(
            StoragePreflightGate.Decision.BLOCK_INVALID_METADATA,
            StoragePreflightGate.decide(
                estimate(StoragePreflightEstimate.Status.INVALID_METADATA),
                userConfirmedUnknownCapacity = true
            )
        )
    }

    private fun estimate(status: StoragePreflightEstimate.Status) =
        StoragePreflightEstimate(
            additionalBytes = 1024L,
            availableBytes = null,
            status = status
        )
}
