package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A resolved, ordered unit of Minecraft installation work.
 */
data class MinecraftInstallStage(
    val id: String,
    val artifacts: List<InstallArtifact>
) {
    init {
        require(id.isNotBlank()) { "Stage id must not be blank" }
        require(artifacts.isNotEmpty()) { "A stage must contain at least one artifact" }
    }
}

/** Opaque handle owned by the SAF installation adapter. */
interface MinecraftInstallWorkspace

/**
 * Side-effect boundary for a real installer. Provider and network I/O must
 * remain off the main thread in the supplied implementation.
 */
interface MinecraftInstallOperations {
    suspend fun createWorkspace(): MinecraftInstallWorkspace
    suspend fun downloadVerifyAndPromote(
        stage: MinecraftInstallStage,
        workspace: MinecraftInstallWorkspace,
        onProgress: (completedBytes: Long, totalBytes: Long) -> Unit
    )
    suspend fun removeWorkspace(workspace: MinecraftInstallWorkspace)
}

sealed interface MinecraftInstallResult {
    data class Completed(val completedStages: Int) : MinecraftInstallResult
    data class Blocked(val reason: BlockReason) : MinecraftInstallResult
    data class Failed(
        val completedStages: Int,
        val reason: FailureReason
    ) : MinecraftInstallResult

    enum class BlockReason {
        MISSING_PERSISTED_READ_GRANT,
        MISSING_PERSISTED_WRITE_GRANT,
        PREFLIGHT_PROVIDER_UNAVAILABLE,
        INSUFFICIENT_CAPACITY,
        INVALID_METADATA,
        UNKNOWN_CAPACITY_NOT_CONFIRMED
    }

    enum class FailureReason {
        WORKSPACE_CREATION_FAILED,
        STAGE_FAILED,
        CLEANUP_FAILED,
        CAPACITY_RECHECK_BLOCKED
    }
}

/**
 * Orders installation so storage preflight is accepted before workspace
 * creation. When [recheckCapacity] is supplied, remaining-stage requirements
 * are checked before the first workspace and again before each later stage.
 */
class MinecraftInstallCoordinator(
    private val preflight: suspend () -> SafInstallPreflightResult,
    private val confirmUnknownCapacity: suspend (StoragePreflightEstimate) -> Boolean,
    private val operations: MinecraftInstallOperations,
    private val recheckCapacity: suspend (remainingArtifacts: List<InstallArtifact>) -> SafCapacityResult
) {
    suspend fun install(
        stages: List<MinecraftInstallStage>,
        onProgress: (stageIndex: Int, completedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): MinecraftInstallResult {
        if (stages.isEmpty()) return MinecraftInstallResult.Completed(0)

        val preflightResult = try {
            preflight()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.PREFLIGHT_PROVIDER_UNAVAILABLE
            )
        }

        val ready = when (preflightResult) {
            SafInstallPreflightResult.MissingPersistedReadGrant ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.MISSING_PERSISTED_READ_GRANT
                )
            SafInstallPreflightResult.MissingPersistedWriteGrant ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.MISSING_PERSISTED_WRITE_GRANT
                )
            SafInstallPreflightResult.ProviderUnavailable ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.PREFLIGHT_PROVIDER_UNAVAILABLE
                )
            is SafInstallPreflightResult.Ready -> preflightResult
        }

        // The transfer stages must describe exactly the non-reusable artifacts
        // covered by this preflight. A caller cannot add unestimated downloads.
        val stagedArtifacts = stages.flatMap { it.artifacts }
        val plannedArtifacts = ready.plan.missingArtifacts
        val artifactOrder = compareBy<InstallArtifact>(
            { it.contentKey },
            { it.sizeBytes },
            { it.relativePath.orEmpty() },
            { it.downloadUrl.orEmpty() }
        )
        // Compare the complete artifact records, not just content keys and sizes.
        // A valid hash must never authorize writing that artifact to another path
        // or downloading it from a different manifest URL.
        if (stagedArtifacts.sortedWith(artifactOrder) != plannedArtifacts.sortedWith(artifactOrder)) {
            return MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INVALID_METADATA
            )
        }

        var unknownCapacityConfirmed = false
        when (ready.plan.estimate.decision()) {
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.INSUFFICIENT_CAPACITY
                )
            InstallPreflightDecision.BLOCK_INVALID_METADATA ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.INVALID_METADATA
                )
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION -> {
                if (!confirmUnknownCapacitySafely(ready.plan.estimate)) {
                    return MinecraftInstallResult.Blocked(
                        MinecraftInstallResult.BlockReason.UNKNOWN_CAPACITY_NOT_CONFIRMED
                    )
                }
                unknownCapacityConfirmed = true
            }
            InstallPreflightDecision.PROCEED,
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING -> Unit
        }

        suspend fun recheck(remaining: List<InstallArtifact>): MinecraftInstallResult.BlockReason? {
            val capacity = try {
                recheckCapacity(remaining)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SafCapacityResult.Unknown(
                    SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
                )
            }
            val estimate = StoragePreflight.estimate(remaining, capacity)
            return when (estimate.decision()) {
                InstallPreflightDecision.PROCEED,
                InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING -> null
                InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY ->
                    MinecraftInstallResult.BlockReason.INSUFFICIENT_CAPACITY
                InstallPreflightDecision.BLOCK_INVALID_METADATA ->
                    MinecraftInstallResult.BlockReason.INVALID_METADATA
                InstallPreflightDecision.REQUIRE_USER_CONFIRMATION -> {
                    if (unknownCapacityConfirmed) {
                        null
                    } else if (confirmUnknownCapacitySafely(estimate)) {
                        unknownCapacityConfirmed = true
                        null
                    } else {
                        MinecraftInstallResult.BlockReason.UNKNOWN_CAPACITY_NOT_CONFIRMED
                    }
                }
            }
        }

        // Recheck before any workspace/staging document can be created.
        recheck(stagedArtifacts)?.let { return MinecraftInstallResult.Blocked(it) }

        val workspace = try {
            operations.createWorkspace()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return MinecraftInstallResult.Failed(
                0,
                MinecraftInstallResult.FailureReason.WORKSPACE_CREATION_FAILED
            )
        }

        var completedStages = 0
        for ((index, stage) in stages.withIndex()) {
            if (index > 0) {
                val blockReason = try {
                    recheck(stages.drop(index).flatMap { it.artifacts })
                } catch (cancelled: CancellationException) {
                    cleanupAfterCancellation(workspace)
                    throw cancelled
                }
                if (blockReason != null) {
                    val cleanupSucceeded = cleanup(workspace)
                    if (!cleanupSucceeded) {
                        return MinecraftInstallResult.Failed(
                            completedStages,
                            MinecraftInstallResult.FailureReason.CLEANUP_FAILED
                        )
                    }
                    return if (completedStages == 0) {
                        MinecraftInstallResult.Blocked(blockReason)
                    } else {
                        MinecraftInstallResult.Failed(
                            completedStages,
                            MinecraftInstallResult.FailureReason.CAPACITY_RECHECK_BLOCKED
                        )
                    }
                }
            }

            try {
                operations.downloadVerifyAndPromote(stage, workspace) { done, total ->
                    onProgress(index, done, total)
                }
                completedStages++
            } catch (cancelled: CancellationException) {
                cleanupAfterCancellation(workspace)
                throw cancelled
            } catch (_: Exception) {
                val cleanupSucceeded = cleanup(workspace)
                return MinecraftInstallResult.Failed(
                    completedStages,
                    if (cleanupSucceeded) {
                        MinecraftInstallResult.FailureReason.STAGE_FAILED
                    } else {
                        MinecraftInstallResult.FailureReason.CLEANUP_FAILED
                    }
                )
            }
        }

        return if (cleanup(workspace)) {
            MinecraftInstallResult.Completed(completedStages)
        } else {
            MinecraftInstallResult.Failed(
                completedStages,
                MinecraftInstallResult.FailureReason.CLEANUP_FAILED
            )
        }
    }

    private suspend fun confirmUnknownCapacitySafely(
        estimate: StoragePreflightEstimate
    ): Boolean = try {
        confirmUnknownCapacity(estimate)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private suspend fun cleanup(workspace: MinecraftInstallWorkspace): Boolean {
        val succeeded = try {
            withContext(NonCancellable) {
                operations.removeWorkspace(workspace)
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        // Cleanup is non-cancellable, but cancellation requested while it ran
        // must still be observed by the caller after the workspace is safe.
        currentCoroutineContext().ensureActive()
        return succeeded
    }

    private suspend fun cleanupAfterCancellation(workspace: MinecraftInstallWorkspace) {
        try {
            withContext(NonCancellable) {
                operations.removeWorkspace(workspace)
            }
        } catch (_: Exception) {
            // Preserve cancellation even if best-effort cleanup fails.
        }
    }
}
