package com.mflegend.flamelauncher.storage

import java.net.URI
import java.net.URISyntaxException

/**
 * A normal ACTION_OPEN_DOCUMENT_TREE grant does not expose a provider's
 * protected roots metadata through a portable, permission-safe capacity API.
 *
 * Until a provider-specific capacity API is available, report capacity as
 * unknown. The install decision gate must require explicit user confirmation
 * rather than assuming that an unreadable value means sufficient space.
 */
sealed interface SafCapacityResult {
    data class Known(val availableBytes: Long) : SafCapacityResult
    data class Unknown(val reason: Reason) : SafCapacityResult

    enum class Reason {
        CAPACITY_NOT_EXPOSED_BY_TREE_GRANT,
        VALUE_UNAVAILABLE,
        INVALID_VALUE,
        PERMISSION_OR_PROVIDER_ERROR
    }
}

class SafStorageCapacityReader {
    /**
     * Accepts the URI as text so validation is deterministic in local JVM tests;
     * Android framework Uri methods are stubs in the ordinary unit-test runtime.
     * This reader intentionally performs no provider I/O.
     */
    fun read(treeUri: String): SafCapacityResult {
        val parsed = try {
            URI(treeUri)
        } catch (_: URISyntaxException) {
            return providerError()
        }

        val path = parsed.rawPath.orEmpty()
        if (!parsed.scheme.equals("content", ignoreCase = true) ||
            parsed.rawAuthority.isNullOrBlank() ||
            !path.startsWith("/tree/") ||
            path.removePrefix("/tree/").isBlank()
        ) {
            return providerError()
        }

        return SafCapacityResult.Unknown(
            SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
        )
    }

    private fun providerError() = SafCapacityResult.Unknown(
        SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
    )
}
