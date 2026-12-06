package com.mflegend.flamelauncher.runtime

/**
 * Conservative classification of DT_NEEDED names for an imported native runtime.
 *
 * This is a triage aid only. An Android NDK name is merely a public-library
 * candidate: availability depends on the device API level and linker namespace.
 * No classification proves that a dependency can be loaded.
 */
object NativeDependencyAssessment {
    enum class Source {
        ANDROID_PUBLIC_NDK_CANDIDATE,
        JAVA_RUNTIME_CANDIDATE,
        THIRD_PARTY_OR_UNKNOWN
    }

    data class Dependency(
        val name: String,
        val source: Source,
        val requiresDeviceResolutionCheck: Boolean = true
    )

    data class Report(
        val architecture: ElfDynamicMetadataInspector.Architecture,
        val dependencies: List<Dependency>,
        val hasTextRelocations: Boolean,
        val searchPaths: List<String>,
        val searchPathsRequireReview: Boolean,
        val hasUnsafeSearchPaths: Boolean
    ) {
        val unresolvedCount: Int
            get() = dependencies.count { it.source != Source.ANDROID_PUBLIC_NDK_CANDIDATE }

        val warnings: List<String>
            get() = buildList {
                if (architecture == ElfDynamicMetadataInspector.Architecture.X86_64 &&
                    dependencies.any { it.name in androidPublicNdkCandidates }
                ) {
                    add("x86-64 Android system-library availability is not ABI/API verified; names remain unresolved.")
                }
                if (dependencies.any { it.source == Source.THIRD_PARTY_OR_UNKNOWN }) {
                    add("One or more dependencies need a provenance-reviewed runtime or vendor library.")
                }
                if (dependencies.any { it.source == Source.JAVA_RUNTIME_CANDIDATE }) {
                    add("Java runtime dependencies must be matched to the exact imported runtime build.")
                }
                if (searchPathsRequireReview) {
                    add("ELF RPATH/RUNPATH entries require review against the final Android runtime layout.")
                }
                if (hasUnsafeSearchPaths) {
                    add("An ELF search path is absolute, empty, or contains a parent-directory segment.")
                }
                if (hasTextRelocations) {
                    add("The ELF declares text relocations; Android linker compatibility is not established.")
                }
                if (dependencies.isNotEmpty()) {
                    add("Every dependency still requires device/API-level resolution testing; this report never enables Minecraft Play.")
                }
            }
    }

    private val androidPublicNdkCandidates = setOf(
        "libaaudio.so", "libamidi.so", "libandroid.so", "libbinder_ndk.so",
        "libcamera2ndk.so", "libc.so", "libdl.so", "libEGL.so", "libGLESv1_CM.so",
        "libGLESv2.so", "libGLESv3.so", "libjnigraphics.so", "liblog.so", "libm.so",
        "libmediandk.so", "libnativewindow.so", "libneuralnetworks.so", "libOpenSLES.so",
        "libsync.so", "libvulkan.so", "libz.so"
    )

    private val javaRuntimeCandidates = setOf(
        "libawt.so", "libfontmanager.so", "libjava.so", "libjli.so", "libjvm.so",
        "libnet.so", "libnio.so", "libverify.so", "libzip.so"
    )

    internal fun assess(
        report: ElfDynamicMetadataInspector.Report,
        architecture: ElfDynamicMetadataInspector.Architecture = ElfDynamicMetadataInspector.Architecture.ARM64
    ): Report {
        val dependencies = report.neededLibraries.distinct().map { name ->
            val source = when {
                architecture == ElfDynamicMetadataInspector.Architecture.ARM64 &&
                    name in androidPublicNdkCandidates -> Source.ANDROID_PUBLIC_NDK_CANDIDATE
                name in javaRuntimeCandidates -> Source.JAVA_RUNTIME_CANDIDATE
                else -> Source.THIRD_PARTY_OR_UNKNOWN
            }
            Dependency(name = name, source = source)
        }
        val searchPaths = report.rPath + report.runPath
        return Report(
            architecture = architecture,
            dependencies = dependencies,
            hasTextRelocations = report.hasTextRelocations,
            searchPaths = searchPaths,
            searchPathsRequireReview = searchPaths.isNotEmpty(),
            hasUnsafeSearchPaths = searchPaths.any(::isUnsafeSearchPath)
        )
    }

    private fun isUnsafeSearchPath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/")) return true
        return path.split('/', '\\').any { it == ".." }
    }
}
