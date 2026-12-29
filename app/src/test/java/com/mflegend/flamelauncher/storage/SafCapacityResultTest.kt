package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun standardTreeGrantWithoutProviderSourceHasExplicitUnknownReason() {
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            ),
            SafStorageCapacityReader().read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
    }

    @Test
    fun androidAdapterKeepsStandardTreeGrantCapacityUnknown() = runBlocking {
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            ),
            AndroidSafStorageCapacityReader().read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
    }

    @Test
    fun providerAvailableBytesAreReturnedForExactRoot() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, false))
        )
        assertEquals(
            SafCapacityResult.Known(8_000L),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun providerAvailableBytesAreReturnedForConfirmedDescendant() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, true)),
            childMatches = true
        )
        assertEquals(
            SafCapacityResult.Known(8_000L),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
        assertTrue(source.childCheckWasCalled)
    }

    @Test
    fun descendantIsNotAssumedWhenProviderCannotCheckChildren() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, false))
        )
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
        assertTrue(!source.childCheckWasCalled)
    }

    @Test
    fun nullCapacityRemainsUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", null, false))
        )
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun negativeCapacityIsRejected() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", -1L, false))
        )
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun zeroCapacityIsAValidKnownValue() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 0L, false))
        )
        assertEquals(
            SafCapacityResult.Known(0L),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun ambiguousRootsRemainUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(
                SafRootMetadata("primary:", 8_000L, false),
                SafRootMetadata("primary:", 9_000L, false)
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
    fun providerQueryFailureRemainsUnknown() {
        val source = FakeSafRootMetadataSource(throwOnQuery = true)
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3A"
            )
        )
    }

    @Test
    fun childCheckFailureRemainsUnknown() {
        val source = FakeSafRootMetadataSource(
            roots = listOf(SafRootMetadata("primary:", 8_000L, true)),
            throwOnChildCheck = true
        )
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafStorageCapacityReader(source).read(
                "content://com.example.documents/tree/primary%3ADocuments"
            )
        )
    }

    @Test
    fun malformedUriDoesNotQueryProvider() {
        val source = FakeSafRootMetadataSource()
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafStorageCapacityReader(source).read("content://[invalid")
        )
        assertTrue(!source.queryWasCalled)
    }

    @Test
    fun nonContentUriIsRejected() {
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafStorageCapacityReader().read("file:///storage/emulated/0")
        )
    }

    @Test
    fun contentDocumentUriIsNotAcceptedAsTreeGrant() {
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafStorageCapacityReader().read(
                "content://com.example.documents/document/primary%3Afile.txt"
            )
        )
    }
}

private class FakeSafRootMetadataSource(
    private val roots: List<SafRootMetadata> = emptyList(),
    private val childMatches: Boolean = false,
    private val throwOnQuery: Boolean = false,
    private val throwOnChildCheck: Boolean = false
) : SafRootMetadataSource {
    var queryWasCalled = false
        private set
    var childCheckWasCalled = false
        private set

    override fun queryRoots(authority: String): List<SafRootMetadata> {
        queryWasCalled = true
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
