package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A resolved, ordered unit of Minecraft installation work.
 *
 * The coordinator deliberately does not know how downloads or SAF documents
 * are implemented. A platform adapter must provide those operations and must
 * keep provider/network I/O off the main thread.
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
 * Side-effect boundary for a real installer.
 *
 * createWorkspace is the first method allowed to create SAF documents. The
 * coordinator never calls it until preflight is ready and the user has
 * explicitly confirmed unknown capacity.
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
        CLEANUP_FAILED
    }
}

/**
 * Orders installation so no staging document or transfer can begin before
 * storage preflight has completed and its decision has been accepted.
 *
 * This is the tested orchestration boundary, not a downloader. A concrete
 * MinecraftInstallOperations implementation must be supplied before the app
 * can install or launch a game.
 */
class MinecraftInstallCoordinator(
    private val preflight: suspend () -> SafInstallPreflightResult,
    private val confirmUnknownCapacity: suspend (StoragePreflightEstimate) -> Boolean,
    private val operations: MinecraftInstallOperations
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
        // covered by this preflight. Otherwise a caller could accidentally
        // schedule an unestimated download after the storage gate passes.
        val stagedArtifacts = stages.flatMap { it.artifacts }
        val stagedSizes = stagedArtifacts.groupBy { it.contentKey }
            .mapValues { (_, rows) -> rows.map { it.sizeBytes }.distinct() }
        val plannedSizes = ready.plan.missingArtifacts.groupBy { it.contentKey }
            .mapValues { (_, rows) -> rows.map { it.sizeBytes }.distinct() }
        if (stagedSizes.values.any { it.size != 1 } ||
            plannedSizes.values.any { it.size != 1 } ||
            stagedSizes != plannedSizes
        ) {
            return MinecraftInstallResult.Blocked(
                MinecraftInstallResult.BlockReason.INVALID_METADATA
            )
        }

        val decision = ready.plan.estimate.decision()
        when (decision) {
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.INSUFFICIENT_CAPACITY
                )
            InstallPreflightDecision.BLOCK_INVALID_METADATA ->
                return MinecraftInstallResult.Blocked(
                    MinecraftInstallResult.BlockReason.INVALID_METADATA
                )
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION -> {
                val confirmed = try {
                    confirmUnknownCapacity(ready.plan.estimate)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (!confirmed) {
                    return MinecraftInstallResult.Blocked(
                        MinecraftInstallResult.BlockReason.UNKNOWN_CAPACITY_NOT_CONFIRMED
                    )
                }
            }
            InstallPreflightDecision.PROCEED,
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING -> Unit
        }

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
        try {
            stages.forEachIndexed { index, stage ->
                operations.downloadVerifyAndPromote(stage, workspace) { done, total ->
                    onProgress(index, done, total)
                }
                completedStages++
            }
        } catch (cancelled: CancellationException) {
            try {
                withContext(NonCancellable) {
                    operations.removeWorkspace(workspace)
                }
            } catch (_: Exception) {
                // Cancellation remains observable even if best-effort cleanup fails.
            }
            throw cancelled
        } catch (_: Exception) {
            return try {
                operations.removeWorkspace(workspace)
                MinecraftInstallResult.Failed(
                    completedStages,
                    MinecraftInstallResult.FailureReason.STAGE_FAILED
                )
            } catch (_: Exception) {
                MinecraftInstallResult.Failed(
                    completedStages,
                    MinecraftInstallResult.FailureReason.CLEANUP_FAILED
                )
            }
        }

        return try {
            operations.removeWorkspace(workspace)
            MinecraftInstallResult.Completed(completedStages)
        } catch (_: Exception) {
            MinecraftInstallResult.Failed(
                completedStages,
                MinecraftInstallResult.FailureReason.CLEANUP_FAILED
            )
        }
    }
}
