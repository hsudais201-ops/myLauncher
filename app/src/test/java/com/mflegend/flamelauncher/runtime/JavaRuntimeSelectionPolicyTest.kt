package com.mflegend.flamelauncher.runtime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JavaRuntimeSelectionPolicyTest {
    @Test
    fun selectsExactMajorAmongPreliminaryArm64Candidates() {
        val java17 = runtime("java-17", 17, isPotentialArm64Candidate = true)
        val java21NotCandidate = runtime("java-21-other-abi", 21, isPotentialArm64Candidate = false)
        val java21 = runtime("java-21", 21, isPotentialArm64Candidate = true)

        val selected = JavaRuntimeSelectionPolicy.findExactMajor(
            21,
            listOf(java17, java21NotCandidate, java21)
        )

        assertEquals("java-21", selected?.id)
    }

    @Test
    fun refusesUnknownOrInvalidVersionRequirements() {
        val candidates = listOf(runtime("java-21", 21, isPotentialArm64Candidate = true))
        assertNull(JavaRuntimeSelectionPolicy.findExactMajor(null, candidates))
        assertNull(JavaRuntimeSelectionPolicy.findExactMajor(0, candidates))
        assertNull(JavaRuntimeSelectionPolicy.findExactMajor(17, candidates))
    }

    private fun runtime(id: String, major: Int, isPotentialArm64Candidate: Boolean) =
        AndroidJavaRuntimeManager.InstalledRuntime(
            id = id,
            javaVersion = major.toString() + ".0.0",
            javaMajorVersion = major,
            architecture = "arm64",
            homeDirectory = File("/runtime/$id"),
            jvmLibrary = File("/runtime/$id/lib/server/libjvm.so"),
            isPotentialArm64Candidate = isPotentialArm64Candidate,
            nativeLibraryReport = RuntimeNativeLibraryScanner.Report(
                architecture = ElfDynamicMetadataInspector.Architecture.ARM64,
                sharedObjectsFound = 0,
                inspectedSharedObjects = 0,
                rejectedSharedObjects = 0,
                dependencies = emptyList(),
                searchPaths = emptyList(),
                hasTextRelocations = false,
                truncated = false,
                warnings = emptyList()
            )
        )
}
