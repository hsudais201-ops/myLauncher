package com.mflegend.flamelauncher.storage

/**
 * Result of the last synchronous safety gate before an installer creates
 * temporary SAF documents or starts transfers.
 */
sealed interface PreflightExecution<out T> {
    data class Started<T>(
        val decision: InstallPreflightDecision,
        val value: T
    ) : PreflightExecution<T>

    data class Blocked(
        val decision: InstallPreflightDecision
    ) : PreflightExecution<Nothing>
}

/**
 * Applies the storage decision before invoking [startInstallation].
 *
 * The callback is never invoked for insufficient capacity, invalid metadata,
 * or unknown capacity without explicit confirmation. The callback is expected
 * to hand work to the installer's background dispatcher; this pure gate does
 * not perform SAF/provider I/O itself.
 */
fun <T> startAfterStoragePreflight(
    estimate: StoragePreflightEstimate,
    confirmedUnknownCapacity: Boolean = false,
    startInstallation: () -> T
): PreflightExecution<T> {
    val decision = estimate.decision(confirmedUnknownCapacity)
    return when (decision) {
        InstallPreflightDecision.PROCEED,
        InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING ->
            PreflightExecution.Started(decision, startInstallation())

        InstallPreflightDecision.REQUIRE_USER_CONFIRMATION,
        InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY,
        InstallPreflightDecision.BLOCK_INVALID_METADATA ->
            PreflightExecution.Blocked(decision)
    }
}
