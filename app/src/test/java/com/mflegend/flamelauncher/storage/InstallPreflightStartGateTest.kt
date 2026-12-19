package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallPreflightStartGateTest {
    private val gate = InstallPreflightStartGate()

    @Test
    fun sufficientCapacityStartsStaging() {
        var stagingStarted = false

        val result = gate.start(estimate(StoragePreflightEstimate.Status.SUFFICIENT)) {
            stagingStarted = true
        }

        assertEquals(
            InstallPreflightStartResult.Started(InstallPreflightDecision.PROCEED),
            result
        )
        assertTrue(stagingStarted)
    }

    @Test
    fun unknownCapacityDoesNotStageUntilUserConfirms() {
        var stagingStarted = false

        val result = gate.start(estimate(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY)) {
            stagingStarted = true
        }

        assertEquals(
            InstallPreflightStartResult.Blocked(InstallPreflightDecision.REQUIRE_USER_CONFIRMATION),
            result
        )
        assertFalse(stagingStarted)
    }

    @Test
    fun confirmedUnknownCapacityStartsWithWarningDecision() {
        var stagingStarted = false

        val result = gate.start(
            estimate(StoragePreflightEstimate.Status.UNKNOWN_CAPACITY),
            userConfirmedUnknownCapacity = true
        ) {
            stagingStarted = true
        }

        assertEquals(
            InstallPreflightStartResult.Started(
                InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING
            ),
            result
        )
        assertTrue(stagingStarted)
    }

    @Test
    fun insufficientCapacityCannotBeOverriddenByConfirmation() {
        var stagingStarted = false

        val result = gate.start(
            estimate(StoragePreflightEstimate.Status.INSUFFICIENT),
            userConfirmedUnknownCapacity = true
        ) {
            stagingStarted = true
        }

        assertEquals(
            InstallPreflightStartResult.Blocked(
                InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY
            ),
            result
        )
        assertFalse(stagingStarted)
    }

    @Test
    fun invalidMetadataNeverStartsStaging() {
        var stagingStarted = false

        val result = gate.start(
            estimate(StoragePreflightEstimate.Status.INVALID_METADATA),
            userConfirmedUnknownCapacity = true
        ) {
            stagingStarted = true
        }

        assertEquals(
            InstallPreflightStartResult.Blocked(InstallPreflightDecision.BLOCK_INVALID_METADATA),
            result
        )
        assertFalse(stagingStarted)
    }

    private fun estimate(status: StoragePreflightEstimate.Status) =
        StoragePreflightEstimate(
            additionalBytes = 1024L,
            availableBytes = if (status == StoragePreflightEstimate.Status.UNKNOWN_CAPACITY) null else 4096L,
            status = status
        )
}
