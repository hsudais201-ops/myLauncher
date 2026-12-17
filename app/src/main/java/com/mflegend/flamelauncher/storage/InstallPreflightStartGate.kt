package com.mflegend.flamelauncher.storage

/**
 * Result of attempting to cross the install preflight boundary.
 *
 * This is deliberately a small orchestration boundary, not a downloader or
 * installer. The staging callback is invoked only after the estimate permits
 * installation, so callers can guarantee that blocked attempts create no
 * temporary SAF documents.
 */
sealed interface InstallPreflightStartResult {
    data class Started(val decision: InstallPreflightDecision) : InstallPreflightStartResult
    data class Blocked(val decision: InstallPreflightDecision) : InstallPreflightStartResult
}

class InstallPreflightStartGate {
    /**
     * Evaluates storage before invoking [beginStaging]. Unknown capacity requires
     * explicit confirmation; known-insufficient and invalid estimates never pass.
     *
     * Provider access and staging remain the caller's responsibility and should
     * run on an IO dispatcher. This method is synchronous so the ordering is
     * deterministic and straightforward to test.
     */
    fun start(
        estimate: StoragePreflightEstimate,
        userConfirmedUnknownCapacity: Boolean = false,
        beginStaging: () -> Unit
    ): InstallPreflightStartResult {
        val decision = estimate.decision(userConfirmedUnknownCapacity)
        return when (decision) {
            InstallPreflightDecision.PROCEED,
            InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING -> {
                beginStaging()
                InstallPreflightStartResult.Started(decision)
            }
            InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
            InstallPreflightDecision.BLOCK_INVALID_METADATA ->
                InstallPreflightStartResult.Blocked(decision)
        }
    }
}
