package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun standardTreeGrantHasAnExplicitUnknownCapacityReason() {
        val result: SafCapacityResult = SafCapacityResult.Unknown(
            SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
        )
        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
            ),
            result
        )
    }

    @Test
    fun unknownReasonsRemainDistinctForActionableUi() {
        assertEquals(
            setOf(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT,
                SafCapacityResult.Reason.VALUE_UNAVAILABLE,
                SafCapacityResult.Reason.INVALID_VALUE,
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            SafCapacityResult.Reason.values().toSet()
        )
    }

    @Test
    fun validTreeGrantReturnsUnknownWithoutQueryingProtectedRoots() {
        val result = SafStorageCapacityReader().read(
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

    @Test
    fun malformedUriIsRejectedAsProviderError() {
        val result = SafStorageCapacityReader().read("content://[invalid")

        assertEquals(
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            result
        )
    }
}
