package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftInstallCoordinatorTest {
    private class Workspace : MinecraftInstallWorkspace

    private class FakeOperations(
        var failStage: Boolean = false,
        var failCleanup: Boolean = false,
        var cancelCleanup: Boolean = false,
        var cancelStage: Boolean = false,
        var failStageId: String? = null
    ) : MinecraftInstallOperations {
        var workspaceCreated = false
        var cleanupCalled = false
        val completed = mutableListOf<String>()

        override suspend fun createWorkspace(): MinecraftInstallWorkspace {
            workspaceCreated = true
            return Workspace()
        }

        override suspend fun downloadVerifyAndPromote(
            stage: MinecraftInstallStage,
            workspace: MinecraftInstallWorkspace,
            onProgress: (Long, Long) -> Unit
        ) {
            if (cancelStage) throw CancellationException("cancelled")
            if (failStage || stage.id == failStageId) error("stage failed")
            onProgress(10L, 10L)
            completed += stage.id
        }

        override suspend fun removeWorkspace(workspace: MinecraftInstallWorkspace) {
            cleanupCalled = true
            if (cancelCleanup) throw CancellationException("cleanup cancelled")
            if (failCleanup) error("cleanup failed")
        }
    }

    private val stages = listOf(
        MinecraftInstallStage(
            "libraries",
            listOf(
                InstallArtifact(
                    "library", 10L,
                    "libraries/example/library.jar",
                    "https://repo.example.com/library.jar"
                )
            )
        ),
        MinecraftInstallStage(
            "client",
            listOf(
                InstallArtifact(
                    "client", 20L,
                    "versions/1.21.4/1.21.4.jar",
                    "https://piston-data.mojang.com/client.jar"
                )
            )
        )
    )

    private fun ready(capacity: SafCapacityResult): SafInstallPreflightResult.Ready {
        val plan = prepareInstallPreflight(
            InstallPreflightRequest(
                versionId = "1.21.4",
                artifacts = listOf(
                    InstallArtifact(
                        "library", 10L,
                        "libraries/example/library.jar",
                        "https://repo.example.com/library.jar"
                    ),
                    InstallArtifact(
                        "client", 20L,
                        "versions/1.21.4/1.21.4.jar",
                        "https://piston-data.mojang.com/client.jar"
                    )
                ),
                verifiedReusableContentKeys = emptySet(),
                capacity = capacity
            )
        )
        return SafInstallPreflightResult.Ready(
            plan,
            VerifiedArtifactReuseScan(
                verifiedContentKeys = emptySet(),
                mismatchedContentKeys = emptySet(),
                unreadableContentKeys = emptySet(),
                invalidMetadataContentKeys = emptySet()
            )
        )
    }

    @Test
    fun insufficientCapacityBlocksBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(1L)) },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INSUFFICIENT_CAPACITY
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun unknownCapacityRequiresConfirmationBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        var confirmationRequested = false
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            )) },
            confirmUnknownCapacity = {
                confirmationRequested = true
                false
            },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertTrue(confirmationRequested)
        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.UNKNOWN_CAPACITY_NOT_CONFIRMED
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun confirmedUnknownCapacityCreatesWorkspaceAndRunsStagesInOrder() = runBlocking {
        val operations = FakeOperations()
        val progressStages = mutableListOf<Int>()
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            )) },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages) { index, done, total ->
            assertEquals(10L, done)
            assertEquals(10L, total)
            progressStages += index
        }

        assertEquals(MinecraftInstallResult.Completed(2), result)
        assertEquals(listOf("libraries", "client"), operations.completed)
        assertEquals(listOf(0, 1), progressStages)
        assertTrue(operations.cleanupCalled)
    }

    @Test
    fun stageArtifactsNotCoveredByPreflightAreBlocked() = runBlocking {
        val operations = FakeOperations()
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(
            listOf(MinecraftInstallStage("unexpected", listOf(InstallArtifact("other", 5L))))
        )

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INVALID_METADATA
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun sameHashAndSizeAtWrongDestinationIsBlockedBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val wrongStages = listOf(
            MinecraftInstallStage(
                "libraries",
                listOf(
                    InstallArtifact(
                        "library", 10L,
                        "libraries/unexpected/other.jar",
                        "https://repo.example.com/library.jar"
                    )
                )
            ),
            stages[1]
        )

        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(wrongStages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INVALID_METADATA
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun missingGrantBlocksBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val result = MinecraftInstallCoordinator(
            preflight = { SafInstallPreflightResult.MissingPersistedReadGrant },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.MISSING_PERSISTED_READ_GRANT
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun missingWriteGrantBlocksBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val result = MinecraftInstallCoordinator(
            preflight = { SafInstallPreflightResult.MissingPersistedWriteGrant },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.MISSING_PERSISTED_WRITE_GRANT
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun providerFailureBlocksBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val result = MinecraftInstallCoordinator(
            preflight = { SafInstallPreflightResult.ProviderUnavailable },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.PREFLIGHT_PROVIDER_UNAVAILABLE
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun failedStageTriggersWorkspaceCleanup() = runBlocking {
        val operations = FakeOperations(failStage = true)
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertTrue(operations.workspaceCreated)
        assertTrue(operations.cleanupCalled)
        assertEquals(
            MinecraftInstallResult.Failed(
                0,
                MinecraftInstallResult.FailureReason.STAGE_FAILED
            ),
            result
        )
    }

    @Test
    fun failureReportsStagesCompletedBeforeFailure() = runBlocking {
        val operations = FakeOperations(failStageId = "client")
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Failed(
                1,
                MinecraftInstallResult.FailureReason.STAGE_FAILED
            ),
            result
        )
        assertEquals(listOf("libraries"), operations.completed)
        assertTrue(operations.cleanupCalled)
    }

    @Test
    fun cancellationStillCleansWorkspaceBeforePropagating() = runBlocking {
        val operations = FakeOperations(cancelStage = true)
        var cancellationObserved = false
        try {
            MinecraftInstallCoordinator(
                preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
                confirmUnknownCapacity = { false },
                operations = operations,
                recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
            ).install(stages)
        } catch (_: CancellationException) {
            cancellationObserved = true
        }

        assertTrue(cancellationObserved)
        assertTrue(operations.cleanupCalled)
    }

    @Test
    fun cleanupFailureIsReportedSeparately() = runBlocking {
        val operations = FakeOperations(failStage = true, failCleanup = true)
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Failed(
                0,
                MinecraftInstallResult.FailureReason.CLEANUP_FAILED
            ),
            result
        )
    }

    @Test
    fun insufficientCapacityRecheckBlocksBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        var checkedArtifacts = emptyList<InstallArtifact>()
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { remaining ->
                checkedArtifacts = remaining
                SafCapacityResult.Known(1L)
            }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INSUFFICIENT_CAPACITY
            ),
            result
        )
        assertEquals(listOf("library", "client"), checkedArtifacts.map { it.contentKey })
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun capacityIsRecheckedBeforeLaterStageAndPartialInstallIsReported() = runBlocking {
        val operations = FakeOperations()
        var checks = 0
        val checkedContentKeys = mutableListOf<List<String>>()
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { true },
            operations = operations,
            recheckCapacity = { remaining ->
                checks++
                checkedContentKeys += remaining.map { it.contentKey }
                if (checks == 1) {
                    SafCapacityResult.Known(Long.MAX_VALUE)
                } else {
                    SafCapacityResult.Known(1L)
                }
            }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Failed(
                1,
                MinecraftInstallResult.FailureReason.CAPACITY_RECHECK_BLOCKED
            ),
            result
        )
        assertEquals(2, checks)
        assertEquals(listOf(listOf("library", "client"), listOf("client")), checkedContentKeys)
        assertEquals(listOf("libraries"), operations.completed)
        assertTrue(operations.cleanupCalled)
    }

    @Test
    fun unknownCapacityRecheckRequiresConfirmationBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        var confirmationCount = 0
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = {
                confirmationCount++
                false
            },
            operations = operations,
            recheckCapacity = {
                SafCapacityResult.Unknown(
                    SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
                )
            }
        ).install(stages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.UNKNOWN_CAPACITY_NOT_CONFIRMED
            ),
            result
        )
        assertEquals(1, confirmationCount)
        assertFalse(operations.workspaceCreated)
    }

    @Test
    fun cancellationDuringWorkspaceCleanupIsPropagated() = runBlocking {
        val operations = FakeOperations(cancelCleanup = true)
        var cancellationObserved = false
        try {
            MinecraftInstallCoordinator(
                preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
                confirmUnknownCapacity = { false },
                operations = operations,
                recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
            ).install(stages)
        } catch (_: CancellationException) {
            cancellationObserved = true
        }

        assertTrue(cancellationObserved)
        assertTrue(operations.cleanupCalled)
        assertEquals(listOf("libraries", "client"), operations.completed)
    }
    @Test
    fun unknownCapacityConfirmationIsReusedAcrossStageRechecks() = runBlocking {
        val operations = FakeOperations()
        var checks = 0
        var confirmations = 0
        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = {
                confirmations++
                true
            },
            operations = operations,
            recheckCapacity = {
                checks++
                SafCapacityResult.Unknown(
                    SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
                )
            }
        ).install(stages)

        assertEquals(MinecraftInstallResult.Completed(2), result)
        assertEquals(2, checks)
        assertEquals(1, confirmations)
        assertEquals(listOf("libraries", "client"), operations.completed)
    }


    @Test
    fun sameHashAndSizeFromWrongDownloadUrlIsBlockedBeforeWorkspaceCreation() = runBlocking {
        val operations = FakeOperations()
        val wrongStages = listOf(
            MinecraftInstallStage(
                "libraries",
                listOf(
                    InstallArtifact(
                        "library", 10L,
                        "libraries/example/library.jar",
                        "https://untrusted.example.com/replaced.jar"
                    )
                )
            ),
            stages[1]
        )

        val result = MinecraftInstallCoordinator(
            preflight = { ready(SafCapacityResult.Known(Long.MAX_VALUE)) },
            confirmUnknownCapacity = { false },
            operations = operations,
            recheckCapacity = { SafCapacityResult.Known(Long.MAX_VALUE) }
        ).install(wrongStages)

        assertEquals(
            MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INVALID_METADATA
            ),
            result
        )
        assertFalse(operations.workspaceCreated)
    }

}
