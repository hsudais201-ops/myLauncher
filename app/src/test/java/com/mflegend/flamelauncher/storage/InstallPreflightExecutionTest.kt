package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallPreflightExecutionTest {
    private fun estimate(availableBytes: Long?) = StoragePreflight.estimate(
        listOf(InstallArtifact("client", 100L)),
        availableBytes
    )

    @Test
    fun insufficientCapacityNeverInvokesInstallationCallback() {
        var started = false
        val result = startAfterStoragePreflight(
            estimate(16L * 1024 * 1024 + 199L)
        ) {
            started = true
        }

        assertFalse(started)
        assertEquals(
            PreflightExecution.Blocked(InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY),
            result
        )
    }

    @Test
    fun unknownCapacityRequiresConfirmationBeforeCallback() {
        var started = false
        val result = startAfterStoragePreflight(estimate(null)) {
            started = true
        }

        assertFalse(started)
        assertEquals(
            PreflightExecution.Blocked(InstallPreflightDecision.REQUIRE_USER_CONFIRMATION),
            result
        )
    }

    @Test
    fun confirmedUnknownCapacityInvokesCallbackWithWarningDecision() {
        var started = false
        val result = startAfterStoragePreflight(
            estimate(null),
            confirmedUnknownCapacity = true
        ) {
            started = true
            "scheduled"
        }

        assertTrue(started)
        assertEquals(
            PreflightExecution.Started(
                InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING,
                "scheduled"
            ),
            result
        )
    }

    @Test
    fun invalidMetadataNeverInvokesInstallationCallback() {
        var started = false
        val invalid = StoragePreflight.estimate(
            listOf(InstallArtifact("", 100L)),
            availableBytes = null
        )

        val result = startAfterStoragePreflight(invalid, confirmedUnknownCapacity = true) {
            started = true
        }

        assertFalse(started)
        assertEquals(
            PreflightExecution.Blocked(InstallPreflightDecision.BLOCK_INVALID_METADATA),
            result
        )
    }

    @Test
    fun sufficientCapacityInvokesInstallationCallback() {
        val result = startAfterStoragePreflight(estimate(16L * 1024 * 1024 + 200L)) {
            "scheduled"
        }

        assertEquals(
            PreflightExecution.Started(InstallPreflightDecision.PROCEED, "scheduled"),
            result
        )
    }
}
