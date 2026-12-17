package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallPreflightRequestTest {
    @Test
    fun excludesOnlyVerifiedReusableContentAndCountsDuplicateHashesOnce() {
        val request = InstallPreflightRequest(
            versionId = "1.21.4",
            artifacts = listOf(
                InstallArtifact("cached", 500L),
                InstallArtifact("sha256:shared", 100L),
                InstallArtifact("sha256:shared", 100L),
                InstallArtifact("client", 200L)
            ),
            verifiedReusableContentKeys = setOf("cached"),
            capacity = SafCapacityResult.Unknown(
                SafCapacityResult.Reason.VALUE_UNAVAILABLE
            )
        )

        val plan = prepareInstallPreflight(request)

        assertEquals("1.21.4", plan.versionId)
        assertEquals(
            listOf(
                InstallArtifact("sha256:shared", 100L),
                InstallArtifact("sha256:shared", 100L),
                InstallArtifact("client", 200L)
            ),
            plan.missingArtifacts
        )
        // 300 download + 200 largest-file staging copy + 16 MiB fixed margin.
        assertEquals(16L * 1024 * 1024 + 500L, plan.estimate.additionalBytes)
        assertEquals(
            StoragePreflightEstimate.Status.UNKNOWN_CAPACITY,
            plan.estimate.status
        )
    }

    @Test
    fun blankVersionIdFailsClosedEvenWhenCapacityIsKnown() {
        val plan = prepareInstallPreflight(
            InstallPreflightRequest(
                versionId = " ",
                artifacts = listOf(InstallArtifact("client", 100L)),
                verifiedReusableContentKeys = emptySet(),
                capacity = SafCapacityResult.Known(Long.MAX_VALUE)
            )
        )

        assertEquals(
            StoragePreflightEstimate.Status.INVALID_METADATA,
            plan.estimate.status
        )
    }

    @Test
    fun fullyReusableInstallHasNoMissingArtifacts() {
        val plan = prepareInstallPreflight(
            InstallPreflightRequest(
                versionId = "1.20.1",
                artifacts = listOf(InstallArtifact("client", 100L)),
                verifiedReusableContentKeys = setOf("client"),
                capacity = SafCapacityResult.Known(Long.MAX_VALUE)
            )
        )

        assertTrue(plan.missingArtifacts.isEmpty())
        assertEquals(16L * 1024 * 1024, plan.estimate.additionalBytes)
        assertEquals(
            StoragePreflightEstimate.Status.SUFFICIENT,
            plan.estimate.status
        )
    }
}
