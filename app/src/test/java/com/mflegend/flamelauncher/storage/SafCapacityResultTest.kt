package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SafCapacityResultTest {
    @Test
    fun capacityUsesTheRequestedRootRatherThanAnotherProviderRoot() {
        assertEquals(
            SafCapacityResult.Known(4096L),
            capacityForRoot("selected", listOf("other" to 9000L, "selected" to 4096L))
        )
    }

    @Test
    fun zeroBytesIsKnownInsufficientCapacityNotUnknown() {
        assertEquals(
            SafCapacityResult.Known(0L),
            capacityForRoot("selected", listOf("selected" to 0L))
        )
    }

    @Test
    fun missingRootAndNullCapacityRemainUnknown() {
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            capacityForRoot("missing", listOf("other" to 100L))
        )
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE),
            capacityForRoot("selected", listOf("selected" to null))
        )
    }

    @Test
    fun negativeCapacityIsRejected() {
        assertEquals(
            SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE),
            capacityForRoot("selected", listOf("selected" to -1L))
        )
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
