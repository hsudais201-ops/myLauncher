package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallPreflightCoordinatorTest {
    private val treeUri = "content://com.example.documents/tree/primary%3A"
    private val artifacts = listOf(InstallArtifact("sha256:client", 1L * 1024 * 1024))

    @Test
    fun sufficientCapacityStartsStageAfterReadingCapacity() = runBlocking {
        var stageStarted = false
        var capacityRead = false
        val coordinator = InstallPreflightCoordinator {
            capacityRead = true
            SafCapacityResult.Known(128L * 1024 * 1024)
        }

        val result = coordinator.start(
            treeUri = treeUri,
            candidateArtifacts = artifacts,
            verifiedReusableContentKeys = emptySet()
        ) {
            assertTrue("capacity must be read before staging", capacityRead)
            stageStarted = true
        }

        assertTrue(stageStarted)
        assertTrue(result is InstallPreflightRunResult.Started)
        assertEquals(
            InstallPreflightDecision.PROCEED,
            (result as InstallPreflightRunResult.Started).decision
        )
    }

    @Test
    fun insufficientCapacityBlocksWithoutStartingStage() = runBlocking {
        var stageStarted = false
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Known(0L)
        }

        val result = coordinator.start(
            treeUri, artifacts, emptySet()
        ) {
            stageStarted = true
        }

        assertFalse(stageStarted)
        assertEquals(
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            (result as InstallPreflightRunResult.Blocked).decision
        )
    }

    @Test
    fun unknownCapacityRequiresConfirmationBeforeStage() = runBlocking {
        var stageStarted = false
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            )
        }

        val result = coordinator.start(treeUri, artifacts, emptySet()) {
            stageStarted = true
        }

        assertFalse(stageStarted)
        assertEquals(
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
            (result as InstallPreflightRunResult.Blocked).decision
        )
    }

    @Test
    fun confirmedUnknownCapacityStartsWithWarningDecision() = runBlocking {
        var stageStarted = false
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
        }

        val result = coordinator.start(
            treeUri = treeUri,
            candidateArtifacts = artifacts,
            verifiedReusableContentKeys = emptySet(),
            userConfirmedUnknownCapacity = true
        ) {
            stageStarted = true
        }

        assertTrue(stageStarted)
        assertEquals(
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING,
            (result as InstallPreflightRunResult.Started).decision
        )
    }

    @Test
    fun verifiedReusableArtifactsAreExcludedFromEstimate() = runBlocking {
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Known(17L * 1024 * 1024)
        }
        var stageStarted = false

        val result = coordinator.start(
            treeUri = treeUri,
            candidateArtifacts = artifacts,
            verifiedReusableContentKeys = setOf("sha256:client")
        ) {
            stageStarted = true
        }

        assertTrue(stageStarted)
        assertEquals(16L * 1024 * 1024,
            (result as InstallPreflightRunResult.Started).estimate.additionalBytes)
    }

    @Test
    fun providerExceptionBecomesUnknownAndCannotStartWithoutConfirmation() = runBlocking {
        var stageStarted = false
        val coordinator = InstallPreflightCoordinator {
            error("provider unavailable")
        }

        val result = coordinator.start(treeUri, artifacts, emptySet()) {
            stageStarted = true
        }

        assertFalse(stageStarted)
        assertEquals(
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
            (result as InstallPreflightRunResult.Blocked).decision
        )
        assertEquals(
            StoragePreflightEstimate.Status.UNKNOWN_CAPACITY,
            result.estimate.status
        )
    }

    @Test
    fun recheckReadsCapacityAgainAndBlocksBeforeNextLargeStage() = runBlocking {
        var reads = 0
        var initialStageStarted = false
        var largeStageStarted = false
        val coordinator = InstallPreflightCoordinator {
            reads++
            if (reads == 1) {
                SafCapacityResult.Known(128L * 1024 * 1024)
            } else {
                SafCapacityResult.Known(0L)
            }
        }

        val initial = coordinator.start(treeUri, artifacts, emptySet()) {
            initialStageStarted = true
        }
        val recheck = coordinator.recheckBeforeLargeStage(
            treeUri, artifacts, emptySet()
        ) {
            largeStageStarted = true
        }

        assertTrue(initial is InstallPreflightRunResult.Started)
        assertTrue(initialStageStarted)
        assertEquals(2, reads)
        assertFalse(largeStageStarted)
        assertEquals(
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            (recheck as InstallPreflightRunResult.Blocked).decision
        )
    }

    @Test(expected = CancellationException::class)
    fun cancellationFromCapacityReaderIsNotConvertedToUnknown(): Unit = runBlocking {
        val coordinator = InstallPreflightCoordinator {
            throw CancellationException("cancelled")
        }

        coordinator.start(treeUri, artifacts, emptySet()) { }
    }

    @Test
    fun stagingFailurePropagatesInsteadOfReportingStarted() = runBlocking {
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Known(128L * 1024 * 1024)
        }

        val failure = runCatching {
            coordinator.start(treeUri, artifacts, emptySet()) {
                error("temporary document creation failed")
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("temporary document creation failed", failure?.message)
    }

    @Test(expected = CancellationException::class)
    fun cancellationDuringStagingIsPropagated(): Unit = runBlocking {
        val coordinator = InstallPreflightCoordinator {
            SafCapacityResult.Known(128L * 1024 * 1024)
        }

        coordinator.start(treeUri, artifacts, emptySet()) {
            throw CancellationException("staging cancelled")
        }
    }
}
