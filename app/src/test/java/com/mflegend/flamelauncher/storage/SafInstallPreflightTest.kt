package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafInstallPreflightTest {
    @Test
    fun requiresReadGrantForExactSelectedTree() {
        val selected = "content://provider/tree/primary%3AFlame"
        val grants = listOf(
            SafPersistedReadGrant("content://provider/tree/primary%3AOther", true),
            SafPersistedReadGrant(selected, false)
        )

        assertFalse(hasPersistedReadGrant(selected, grants))
    }

    @Test
    fun acceptsExactPersistedReadGrant() {
        val selected = "content://provider/tree/primary%3AFlame"

        assertTrue(
            hasPersistedReadGrant(
                selected,
                listOf(SafPersistedReadGrant(selected, true))
            )
        )
    }

    @Test
    fun rejectsWriteOnlyGrant() {
        val selected = "content://provider/tree/primary%3AFlame"

        assertFalse(
            hasPersistedReadGrant(
                selected,
                listOf(SafPersistedReadGrant(selected, false))
            )
        )
    }

    @Test
    fun rejectsGrantForDifferentTreeEvenWhenReadable() {
        assertFalse(
            hasPersistedReadGrant(
                "content://provider/tree/primary%3AFlame",
                listOf(
                    SafPersistedReadGrant(
                        "content://provider/tree/primary%3AAndroid%2Fdata",
                        true
                    )
                )
            )
        )
    }
    @Test
    fun requiresReadAndWritePermissionForInstallation() {
        val selected = "content://provider/tree/primary%3AFlame"
        assertFalse(
            hasPersistedWriteGrant(
                selected,
                listOf(SafPersistedReadGrant(selected, canRead = true, canWrite = false))
            )
        )
        assertFalse(
            hasPersistedWriteGrant(
                selected,
                listOf(SafPersistedReadGrant(selected, canRead = false, canWrite = true))
            )
        )
        assertTrue(
            hasPersistedWriteGrant(
                selected,
                listOf(SafPersistedReadGrant(selected, canRead = true, canWrite = true))
            )
        )
    }

}
