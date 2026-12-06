package com.mflegend.flamelauncher.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeDependencyAssessmentTest {
    @Test
    fun classifiesPublicAndroidLibrariesOnlyAsCandidates() {
        val report = NativeDependencyAssessment.assess(
            ElfDynamicMetadataInspector.Report(
                soname = "libsample.so",
                neededLibraries = listOf("libc.so", "liblog.so", "libEGL.so"),
                rPath = emptyList(),
                runPath = emptyList(),
                hasTextRelocations = false
            )
        )

        assertEquals(3, report.dependencies.size)
        assertTrue(report.dependencies.all {
            it.source == NativeDependencyAssessment.Source.ANDROID_PUBLIC_NDK_CANDIDATE
        })
        assertTrue(report.dependencies.all { it.requiresDeviceResolutionCheck })
        assertFalse(report.searchPathsRequireReview)
        assertTrue(report.warnings.any { it.contains("device/API-level") })
    }

    @Test
    fun x86_64DoesNotAssumeArm64NdkCandidateNamesAreAvailable() {
        val report = NativeDependencyAssessment.assess(
            ElfDynamicMetadataInspector.Report(
                soname = null,
                neededLibraries = listOf("libc.so", "liblog.so", "libjvm.so"),
                rPath = emptyList(),
                runPath = emptyList(),
                hasTextRelocations = false
            ),
            ElfDynamicMetadataInspector.Architecture.X86_64
        )

        assertEquals(ElfDynamicMetadataInspector.Architecture.X86_64, report.architecture)
        assertEquals(
            NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN,
            report.dependencies[0].source
        )
        assertEquals(
            NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN,
            report.dependencies[1].source
        )
        assertEquals(
            NativeDependencyAssessment.Source.JAVA_RUNTIME_CANDIDATE,
            report.dependencies[2].source
        )
        assertTrue(report.warnings.any { it.contains("not ABI/API verified") })
    }

    @Test
    fun separatesJavaRuntimeAndUnknownDependencies() {
        val report = NativeDependencyAssessment.assess(
            ElfDynamicMetadataInspector.Report(
                soname = null,
                neededLibraries = listOf("libjvm.so", "libawt.so", "libvendor_codec.so"),
                rPath = emptyList(),
                runPath = emptyList(),
                hasTextRelocations = false
            )
        )

        assertEquals(
            NativeDependencyAssessment.Source.JAVA_RUNTIME_CANDIDATE,
            report.dependencies[0].source
        )
        assertEquals(
            NativeDependencyAssessment.Source.JAVA_RUNTIME_CANDIDATE,
            report.dependencies[1].source
        )
        assertEquals(
            NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN,
            report.dependencies[2].source
        )
        assertEquals(3, report.unresolvedCount)
        assertTrue(report.warnings.any { it.contains("provenance-reviewed") })
    }

    @Test
    fun flagsSearchPathsAndTextRelocationsForReview() {
        val report = NativeDependencyAssessment.assess(
            ElfDynamicMetadataInspector.Report(
                soname = null,
                neededLibraries = emptyList(),
                rPath = listOf("\$ORIGIN/lib", "/vendor/lib"),
                runPath = listOf("../lib"),
                hasTextRelocations = true
            )
        )

        assertTrue(report.searchPathsRequireReview)
        assertTrue(report.hasUnsafeSearchPaths)
        assertTrue(report.hasTextRelocations)
        assertEquals(listOf("\$ORIGIN/lib", "/vendor/lib", "../lib"), report.searchPaths)
        assertTrue(report.warnings.any { it.contains("text relocations") })
    }

    @Test
    fun doesNotTreatUnknownOrPathLikeNamesAsAndroidSystemLibraries() {
        val report = NativeDependencyAssessment.assess(
            ElfDynamicMetadataInspector.Report(
                soname = null,
                neededLibraries = listOf("libpthread.so.0", "vendor/libcodec.so"),
                rPath = emptyList(),
                runPath = emptyList(),
                hasTextRelocations = false
            )
        )

        assertTrue(report.dependencies.all {
            it.source == NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN
        })
    }
}
