package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun standardTreeGrantDoesNotPretendProtectedRootMetadataIsReadable() {
        assertEquals(
            SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT,
            SafCapacityResult.Unknown.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
        )
    }

    @Test
    fun unknownReasonsRemainDistinctForActionableUi() {
        val reasons = SafCapacityResult.Reason.values().toSet()
        assertEquals(
            setOf(
                SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT,
                SafCapacityResult.Reason.VALUE_UNAVAILABLE,
                SafCapacityResult.Reason.INVALID_VALUE,
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            reasons
        )
    }
}
