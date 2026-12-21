package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun standardTreeGrantWithoutProviderSourceHasExplicitUnknownReason() {
        val result: SafCapacityResult = SafStorageCapacityReader().read(
            "content://com.example.documents/tree/primary%3ADocuments"
        )

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            ),
            result
        )
    }

    @Test
    fun providerAvailableBytesAreReturnedForExactRoot() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, supportsChildChecks = false))
        )

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3A"
        )

        assertEquals(SafCapacityResult.Known(8_000L), result)
    }

    @Test
    fun providerAvailableBytesAreReturnedForDescendantOfSupportedRoot() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, supportsChildChecks = true)),
            childMatches = true
        )

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3ADocuments"
        )

        assertEquals(SafCapacityResult.Known(8_000L), result)
        assertTrue(source.childCheckWasCalled)
    }

    @Test
    fun descendantIsNotAssumedToBelongToRootWhenProviderCannotCheckChildren() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, supportsChildChecks = false))
        )

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3ADocuments"
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            result
        )
        assertTrue(!source.childCheckWasCalled)
    }

    @Test
    fun nullAvailableBytesRemainUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", null, supportsChildChecks = false))
        )

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3A"
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            result
        )
    }

    @Test
    fun negativeAvailableBytesAreRejected() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", -1L, supportsChildChecks = false))
        )

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3A"
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE),
            result
        )
    }

    @Test
    fun providerFailureRemainsUnknownAndDoesNotEscape() {
        val source = FakeSafRootMetadataSource(throwOnQuery = true)

        val result = SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3A"
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR),
            result
        )
    }

    @Test(expected = CancellationException::class)
    fun providerCancellationIsPropagated() {
        val source = FakeSafRootMetadataSource(cancelOnQuery = true)
        SafStorageCapacityReader(source).read(
            "content://com.example.documents/tree/primary%3A"
        )
    }

    @Test
    fun zeroAvailableBytesIsAValidKnownCapacity() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 0L, supportsChildChecks = false))
        )

        assertEquals(
            SafCapacityResult.Known(0L),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun ambiguousMatchingRootsRemainUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(
                SafRootMetadata("primary:", 8_000L, supportsChildChecks = false),
                SafRootMetadata("primary:", 9_000L, supportsChildChecks = false)
            )
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun childRelationshipProviderFailureRemainsUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, supportsChildChecks = true)),
            throwOnChildCheck = true
        )

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
    }

    @Test
    fun malformedTreeUriDoesNotQueryProvider() {
        val source = FakeSafRootMetadataSource()

        val result = SafStorageCapacityReader(source).read("content://[invalid")

        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR),
            result
        )
        assertTrue(!source.queryWasCalled)
    }

    @Test
    fun nonContentUriIsRejectedAsProviderError() {
        val result = SafStorageCapacityReader().read("file:///storage/emulated/0")

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            result
        )
    }

    @Test
    fun contentUriWithoutAuthorityIsRejectedAsProviderError() {
        val result = SafStorageCapacityReader().read("content:///tree/primary")

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            result
        )
    }

    @Test
    fun contentDocumentUriIsNotAcceptedAsTreeGrant() {
        val result = SafStorageCapacityReader().read(
            "content://com.example.documents/document/primary%3Afile.txt"
        )

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            result
        )
    }

    @Test
    fun treeUriWithoutTreeDocumentIdIsRejected() {
        val result = SafStorageCapacityReader().read(
            "content://com.example.documents/tree/"
        )

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            result
        )
    }
}

private class FakeSafRootMetadataSource(
    private val roots: List<SafRootMetadata> = emptyList(),
    private val childMatches: Boolean = false,
    private val throwOnQuery: Boolean = false,
    private val cancelOnQuery: Boolean = false,
    private val throwOnChildCheck: Boolean = false
) : SafRootMetadataSource {
    var queryWasCalled = false
        private set
    var childCheckWasCalled = false
        private set

    override fun queryRoots(authority: String): List<SafRootMetadata> {
        queryWasCalled = true
        if (cancelOnQuery) throw CancellationException("provider query cancelled")
        check(!throwOnQuery) { "provider unavailable" }
        return roots
    }

    override fun isChildDocument(
        treeUri: String,
        authority: String,
        rootDocumentId: String,
        selectedDocumentId: String
    ): Boolean {
        childCheckWasCalled = true
        check(!throwOnChildCheck) { "provider child check unavailable" }
        return childMatches
    }
}
