package com.mflegend.flamelauncher.runtime

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Bounded, non-executing inventory of shared objects for an explicitly selected ELF ABI.
 *
 * Symbolic links are never followed. Invalid, oversized, and ABI-mismatched .so files
 * are counted as uninspected; a successful scan is not proof of Android linker
 * compatibility and must never be used as a launch authorization.
 */
object RuntimeNativeLibraryScanner {
    data class Report(
        val architecture: ElfDynamicMetadataInspector.Architecture,
        val sharedObjectsFound: Int,
        val inspectedSharedObjects: Int,
        val rejectedSharedObjects: Int,
        val dependencies: List<NativeDependencyAssessment.Dependency>,
        val searchPaths: List<String>,
        val hasTextRelocations: Boolean,
        val truncated: Boolean,
        val warnings: List<String>
    )

    /** Backwards-compatible default: scan ARM64 runtime binaries. */
    fun scan(runtimeHome: File): Report = scan(runtimeHome, ElfDynamicMetadataInspector.Architecture.ARM64)

    fun scan(runtimeHome: File, architecture: ElfDynamicMetadataInspector.Architecture): Report {
        if (!runtimeHome.isDirectory || Files.isSymbolicLink(runtimeHome.toPath())) {
            return emptyReport(architecture, "Runtime directory is missing, invalid, or a symbolic link.")
        }
        val canonicalRoot = try {
            runtimeHome.canonicalFile.toPath()
        } catch (_: IOException) {
            return emptyReport(architecture, "Runtime directory could not be resolved safely.")
        }

        var visitedEntries = 0
        var found = 0
        var inspected = 0
        var rejected = 0
        var truncated = false
        var traversalFailed = false
        var hasTextRelocations = false
        val dependencies = linkedMapOf<String, NativeDependencyAssessment.Dependency>()
        val searchPaths = linkedSetOf<String>()
        val assessmentWarnings = linkedSetOf<String>()

        val visitor = object : SimpleFileVisitor<java.nio.file.Path>() {
            override fun preVisitDirectory(
                directory: java.nio.file.Path,
                attrs: BasicFileAttributes
            ): FileVisitResult {
                if (attrs.isSymbolicLink || !directory.toAbsolutePath().normalize().startsWith(canonicalRoot)) {
                    return FileVisitResult.SKIP_SUBTREE
                }
                visitedEntries++
                if (visitedEntries > MAX_ENTRIES) {
                    truncated = true
                    return FileVisitResult.TERMINATE
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(
                file: java.nio.file.Path,
                attrs: BasicFileAttributes
            ): FileVisitResult {
                visitedEntries++
                if (visitedEntries > MAX_ENTRIES) {
                    truncated = true
                    return FileVisitResult.TERMINATE
                }
                if (attrs.isSymbolicLink || !attrs.isRegularFile ||
                    !file.toAbsolutePath().normalize().startsWith(canonicalRoot) ||
                    !file.fileName.toString().endsWith(".so", ignoreCase = true)
                ) return FileVisitResult.CONTINUE

                found++
                if (attrs.size() <= 0L || attrs.size() > MAX_SHARED_OBJECT_BYTES) {
                    rejected++
                    return FileVisitResult.CONTINUE
                }
                val metadata = ElfDynamicMetadataInspector.inspect(file.toFile(), architecture)
                if (metadata == null) {
                    rejected++
                    return FileVisitResult.CONTINUE
                }
                inspected++
                val assessment = NativeDependencyAssessment.assess(metadata, architecture)
                assessment.dependencies.forEach { dependencies.putIfAbsent(it.name, it) }
                searchPaths += assessment.searchPaths
                assessmentWarnings += assessment.warnings
                hasTextRelocations = hasTextRelocations || assessment.hasTextRelocations
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: java.nio.file.Path, error: IOException): FileVisitResult {
                traversalFailed = true
                return FileVisitResult.CONTINUE
            }
        }

        try {
            Files.walkFileTree(runtimeHome.toPath(), emptySet(), MAX_DEPTH, visitor)
        } catch (_: IOException) {
            traversalFailed = true
        } catch (_: SecurityException) {
            traversalFailed = true
        }

        val warnings = buildList {
            addAll(assessmentWarnings)
            if (rejected > 0) add("$rejected shared object file(s) were not valid ${architecture.name} ELF64 metadata inputs.")
            if (truncated) add("Runtime scan stopped at the safety limit of $MAX_ENTRIES entries.")
            if (traversalFailed) add("Some runtime paths could not be inspected; this report is incomplete.")
            if (inspected > 0) {
                add("Dependency names are candidates only; device/API-level linker resolution remains unverified.")
            }
            if (hasTextRelocations) add("At least one inspected library declares text relocations.")
            if (searchPaths.isNotEmpty()) add("ELF RPATH/RUNPATH entries require review against the Android runtime layout.")
            if (dependencies.values.any { it.source == NativeDependencyAssessment.Source.THIRD_PARTY_OR_UNKNOWN }) {
                add("Unknown/vendor dependencies require provenance and license review.")
            }
        }
        return Report(
            architecture = architecture,
            sharedObjectsFound = found,
            inspectedSharedObjects = inspected,
            rejectedSharedObjects = rejected,
            dependencies = dependencies.values.toList(),
            searchPaths = searchPaths.toList(),
            hasTextRelocations = hasTextRelocations,
            truncated = truncated,
            warnings = warnings
        )
    }

    private fun emptyReport(architecture: ElfDynamicMetadataInspector.Architecture, warning: String) = Report(
        architecture = architecture,
        sharedObjectsFound = 0,
        inspectedSharedObjects = 0,
        rejectedSharedObjects = 0,
        dependencies = emptyList(),
        searchPaths = emptyList(),
        hasTextRelocations = false,
        truncated = false,
        warnings = listOf(warning)
    )

    private const val MAX_ENTRIES = 30_000
    private const val MAX_DEPTH = 32
    private const val MAX_SHARED_OBJECT_BYTES = 1024L * 1024L * 1024L
}
