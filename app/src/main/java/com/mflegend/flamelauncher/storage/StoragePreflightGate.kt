package com.mflegend.flamelauncher.storage

/**
 * Enforces the user-facing decision for a storage preflight result.
 *
 * Unknown capacity is never treated as sufficient: the UI must first present
 * a warning and obtain an explicit user choice. Insufficient capacity and
 * invalid metadata cannot be overridden.
 */
object StoragePreflightGate {
    enum class Decision {
        PROCEED,
        REQUIRE_UNKNOWN_CAPACITY_CONFIRMATION,
        BLOCK_INSUFFICIENT_CAPACITY,
        BLOCK_INVALID_METADATA
    }

    fun decide(
        estimate: StoragePreflightEstimate,
        userConfirmedUnknownCapacity: Boolean = false
    ): Decision = when (estimate.status) {
        StoragePreflightEstimate.Status.SUFFICIENT -> Decision.PROCEED
        StoragePreflightEstimate.Status.UNKNOWN_CAPACITY -> {
            if (userConfirmedUnknownCapacity) {
                Decision.PROCEED
            } else {
                Decision.REQUIRE_UNKNOWN_CAPACITY_CONFIRMATION
            }
        }
        StoragePreflightEstimate.Status.INSUFFICIENT ->
            Decision.BLOCK_INSUFFICIENT_CAPACITY
        StoragePreflightEstimate.Status.INVALID_METADATA ->
            Decision.BLOCK_INVALID_METADATA
    }
}
