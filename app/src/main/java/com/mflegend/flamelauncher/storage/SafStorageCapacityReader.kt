package com.mflegend.flamelauncher.storage

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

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

/** Optional capacity and relationship metadata exposed by a SAF root. */
data class SafRootMetadata(
    val documentId: String,
    val availableBytes: Long?,
    val supportsChildChecks: Boolean
)

/** Provider boundary kept separate from URI validation and capacity policy. */
interface SafRootMetadataSource {
    fun queryRoots(authority: String): List<SafRootMetadata>

    fun isChildDocument(
        treeUri: String,
        authority: String,
        rootDocumentId: String,
        selectedDocumentId: String
    ): Boolean
}

/**
 * Reads capacity only from the unique SAF root that owns the selected tree.
 * Missing, ambiguous, invalid, or inaccessible values remain explicitly unknown.
 */
class SafStorageCapacityReader(
    private val rootMetadataSource: SafRootMetadataSource? = null
) {
    fun read(treeUri: String): SafCapacityResult {
        val parsed = try {
            URI(treeUri)
        } catch (_: URISyntaxException) {
            return providerError()
        }

        val authority = parsed.rawAuthority
        val rawDocumentId = parsed.rawPath.orEmpty()
            .takeIf { it.startsWith("/tree/") }
            ?.removePrefix("/tree/")
            ?.takeIf { it.isNotBlank() }

        if (!parsed.scheme.equals("content", ignoreCase = true) ||
            authority.isNullOrBlank() ||
            rawDocumentId == null ||
            rawDocumentId.contains('/')
        ) {
            return providerError()
        }

        val selectedDocumentId = try {
            URLDecoder.decode(
                rawDocumentId.replace("+", "%2B"),
                StandardCharsets.UTF_8.name()
            )
        } catch (_: IllegalArgumentException) {
            return providerError()
        }

        val source = rootMetadataSource
            ?: return SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            )

        return try {
            val matchingRoots = source.queryRoots(authority).filter { root ->
                root.documentId == selectedDocumentId ||
                    (root.supportsChildChecks && source.isChildDocument(
                        treeUri = treeUri,
                        authority = authority,
                        rootDocumentId = root.documentId,
                        selectedDocumentId = selectedDocumentId
                    ))
            }

            if (matchingRoots.size != 1) {
                return SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
            }

            when (val availableBytes = matchingRoots.single().availableBytes) {
                null -> SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
                in Long.MIN_VALUE..-1L ->
                    SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE)
                else -> SafCapacityResult.Known(availableBytes)
            }
        } catch (_: Exception) {
            providerError()
        }
    }

    private fun providerError() = SafCapacityResult.Unknown(
        SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
    )
}
