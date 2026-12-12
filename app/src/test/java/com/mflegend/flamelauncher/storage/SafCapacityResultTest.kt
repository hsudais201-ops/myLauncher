package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun knownCapacityCanRepresentZeroAndPositiveValues() {
        assertEquals(SafCapacityResult.Known(0L), SafCapacityResult.Known(0L))
        assertEquals(SafCapacityResult.Known(4096L), SafCapacityResult.Known(4096L))
    }

    @Test
    fun unknownReasonsRemainDistinctForActionableUi() {
        val reasons = SafCapacityResult.Unknown.Reason.values().toSet()
        assertEquals(
            setOf(
                SafCapacityResult.Unknown.Reason.COLUMN_UNSUPPORTED,
                SafCapacityResult.Unknown.Reason.VALUE_UNAVAILABLE,
                SafCapacityResult.Unknown.Reason.INVALID_VALUE,
                SafCapacityResult.Unknown.Reason.PERMISSION_OR_PROVIDER_ERROR
            ),
            reasons
        )
    }
}
