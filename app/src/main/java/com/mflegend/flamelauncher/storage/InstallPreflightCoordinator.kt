package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.CancellationException

/**
 * Result of one preflight-controlled installation stage.
 *
 * This coordinator deliberately owns only the storage boundary. It does not
 * resolve Minecraft metadata, download artifacts, or create SAF documents.
 */
sealed interface InstallPreflightRunResult {
    data class Started(
        val estimate: StoragePreflightEstimate,
        val decision: InstallPreflightDecision
    ) : InstallPreflightRunResult

    data class Blocked(
        val estimate: StoragePreflightEstimate,
        val decision: InstallPreflightDecision
    ) : InstallPreflightRunResult
}

/**
 * Coordinates capacity lookup, conservative estimation, user confirmation,
 * and the transition into a caller-owned staging operation.
 *
 * The capacity reader should perform provider I/O off the main thread. The
 * staging callback is invoked only after the current estimate permits it.
 * Call [recheckBeforeLargeStage] with the remaining artifacts before starting
 * each substantial transfer stage.
 */
class InstallPreflightCoordinator(
    private val readCapacity: suspend (treeUri: String) -> SafCapacityResult
) {
    suspend fun start(
        treeUri: String,
        candidateArtifacts: List<InstallArtifact>,
        verifiedReusableContentKeys: Set<String>,
        userConfirmedUnknownCapacity: Boolean = false,
        beginStaging: suspend () -> Unit
    ): InstallPreflightRunResult = evaluateAndRun(
        treeUri = treeUri,
        candidateArtifacts = candidateArtifacts,
        verifiedReusableContentKeys = verifiedReusableContentKeys,
        userConfirmedUnknownCapacity = userConfirmedUnknownCapacity,
        beginStage = beginStaging
    )

    /**
     * Re-evaluates the remaining work immediately before a large transfer.
     * Callers should pass only artifacts that are still missing and not
     * already verified/reusable at this point in the install.
     */
    suspend fun recheckBeforeLargeStage(
        treeUri: String,
        remainingArtifacts: List<InstallArtifact>,
        verifiedReusableContentKeys: Set<String>,
        userConfirmedUnknownCapacity: Boolean = false,
        beginStage: suspend () -> Unit
    ): InstallPreflightRunResult = evaluateAndRun(
        treeUri = treeUri,
        candidateArtifacts = remainingArtifacts,
        verifiedReusableContentKeys = verifiedReusableContentKeys,
        userConfirmedUnknownCapacity = userConfirmedUnknownCapacity,
        beginStage = beginStage
    )

    private suspend fun evaluateAndRun(
        treeUri: String,
        candidateArtifacts: List<InstallArtifact>,
        verifiedReusableContentKeys: Set<String>,
        userConfirmedUnknownCapacity: Boolean,
        beginStage: suspend () -> Unit
    ): InstallPreflightRunResult {
        val capacity = try {
            readCapacity(treeUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            )
        }

        val missingArtifacts = StoragePreflight.missingArtifacts(
            candidates = candidateArtifacts,
            verifiedReusableContentKeys = verifiedReusableContentKeys
        )
        val estimate = StoragePreflight.estimate(missingArtifacts, capacity)
        val decision = estimate.decision(userConfirmedUnknownCapacity)

        return when (decision) {
            InstallPreflightDecision.PROCEED,
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING -> {
                beginStage()
                InstallPreflightRunResult.Started(estimate, decision)
            }

            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            InstallPreflightDecision.BLOCK_INVALID_METADATA ->
                InstallPreflightRunResult.Blocked(estimate, decision)
        }
    }
}
