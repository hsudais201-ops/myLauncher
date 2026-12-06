package com.mflegend.flamelauncher.runtime

import java.io.File
import java.nio.file.Files
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeImportPolicyTest {
    @Test
    fun acceptsSafeRuntimePathSegments() {
        RuntimeImportPolicy.validateRelativePath(listOf("lib", "server", "libjvm.so"))
        RuntimeImportPolicy.validateRelativePath(listOf("conf", "security", "java.security"))
    }

    @Test
    fun rejectsUnsafeRuntimePathSegments() {
        listOf("", ".", "..", "../escape", "a/b", "a\\b", "has space", "bad" + 0.toChar())
            .forEach { name ->
                assertFalse(runCatching { RuntimeImportPolicy.validateEntryName(name) }.isSuccess)
            }
        assertFalse(runCatching { RuntimeImportPolicy.validateRelativePath(emptyList()) }.isSuccess)
        assertFalse(runCatching {
            RuntimeImportPolicy.validateRelativePath((1..33).map { "d$it" })
        }.isSuccess)
    }

    @Test
    fun rejectsTooLongFileNames() {
        assertFalse(runCatching {
            RuntimeImportPolicy.validateEntryName("x".repeat(256))
        }.isSuccess)
    }

    @Test
    fun confirmsCanonicalContainment() {
        val root = Files.createTempDirectory("flame-import-root").toFile()
        try {
            val child = File(root, "runtime").apply { mkdir() }
            val sibling = File(root.parentFile, root.name + "-outside").apply { mkdir() }
            assertTrue(RuntimeImportPolicy.isContained(root, child))
            assertFalse(RuntimeImportPolicy.isContained(root, sibling))
            sibling.deleteRecursively()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun safeChildAcceptsOrdinaryDescendants() {
        val root = Files.createTempDirectory("flame-safe-child").toFile()
        try {
            val nested = File(root, "lib/server").apply { mkdirs() }
            val library = File(nested, "libjvm.so").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertTrue(RuntimePathPolicy.isSafeChild(root, library))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun safeChildRejectsSymbolicLinksEvenWhenTheyPointInsideRoot() {
        val root = Files.createTempDirectory("flame-safe-link").toFile()
        try {
            val actual = File(root, "actual").apply { mkdir() }
            val target = File(actual, "release").apply { writeText("JAVA_VERSION=21") }
            val link = File(root, "linked-release")
            Files.createSymbolicLink(link.toPath(), target.toPath())
            assertFalse(RuntimePathPolicy.isSafeChild(root, link))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun safeChildRejectsSymbolicLinkInAnIntermediateDirectory() {
        val root = Files.createTempDirectory("flame-safe-parent-link").toFile()
        try {
            val actual = File(root, "actual").apply { mkdir() }
            val target = File(actual, "release").apply { writeText("JAVA_VERSION=21") }
            val linkDirectory = File(root, "linked")
            Files.createSymbolicLink(linkDirectory.toPath(), actual.toPath())
            assertFalse(RuntimePathPolicy.isSafeChild(root, File(linkDirectory, target.name)))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun readsMetadataAtTheConfiguredByteLimit() {
        val directory = Files.createTempDirectory("flame-release-limit").toFile()
        val metadata = File(directory, "release").apply { writeBytes(byteArrayOf(0x41, 0x42, 0x43)) }
        try {
            assertTrue(RuntimeImportPolicy.readBoundedText(metadata, 3L) == "ABC")
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsMetadataLargerThanTheConfiguredByteLimit() {
        val directory = Files.createTempDirectory("flame-release-oversize").toFile()
        val metadata = File(directory, "release").apply { writeBytes(byteArrayOf(0x41, 0x42, 0x43, 0x44)) }
        try {
            val error = runCatching {
                RuntimeImportPolicy.readBoundedText(metadata, 3L)
            }.exceptionOrNull()
            assertTrue(error is IOException)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsMalformedUtf8Metadata() {
        val directory = Files.createTempDirectory("flame-release-invalid-utf8").toFile()
        val metadata = File(directory, "release").apply { writeBytes(byteArrayOf(0xC3.toByte(), 0x28)) }
        try {
            val error = runCatching {
                RuntimeImportPolicy.readBoundedText(metadata, 16L)
            }.exceptionOrNull()
            assertTrue(error is java.nio.charset.CharacterCodingException)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsNegativeMetadataReadLimit() {
        val directory = Files.createTempDirectory("flame-release-negative").toFile()
        val metadata = File(directory, "release").apply { writeText("JAVA_VERSION=21") }
        try {
            assertFalse(runCatching {
                RuntimeImportPolicy.readBoundedText(metadata, -1L)
            }.isSuccess)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun recognizesOnlyArm64Elf64SharedObjectsWithBoundedLoadAndDynamicSegments() {
        val bytes = validArm64Elf64SharedObject()

        assertTrue(RuntimeBinaryPolicy.isArm64Elf64(bytes))
        listOf(
            bytes.copyOf(63), // truncated ELF64 header
            bytes.copyOf(175), // truncated program-header table
            bytes.copyOf(255), // PT_LOAD extends past the end of the file
            bytes.copyOf().apply { this[4] = 1 },
            bytes.copyOf().apply { this[5] = 2 },
            bytes.copyOf().apply { this[6] = 0 },
            bytes.copyOf().apply { putU16(16, 1) }, // ET_REL is not a shared object
            bytes.copyOf().apply { putU16(18, 62) }, // x86-64
            bytes.copyOf().apply { putU32(20, 2) }, // unsupported ELF header version
            bytes.copyOf().apply { putU16(52, 63) }, // incorrect e_ehsize
            bytes.copyOf().apply { putU16(54, 55) }, // incorrect e_phentsize
            bytes.copyOf().apply { putU16(56, 0) }, // no program headers
            bytes.copyOf().apply { putU16(56, 0xffff) }, // unsupported extended numbering
            bytes.copyOf().apply { putU64(32, 65) }, // unaligned program-header table
            bytes.copyOf().apply { putU64(32, -1L) }, // unsigned offset with high bit set
            bytes.copyOf().apply { putU32(64, 4) }, // no PT_LOAD segment
            bytes.copyOf().apply { putU32(120, 4) }, // no PT_DYNAMIC segment
            bytes.copyOf().apply { putU64(72, 257) }, // PT_LOAD file offset outside file
            bytes.copyOf().apply { putU64(96, 257) }, // PT_LOAD file size exceeds file
            bytes.copyOf().apply { putU64(104, 255) }, // p_filesz exceeds p_memsz
            bytes.copyOf().apply { putU64(112, 3) }, // p_align is not a power of two
            bytes.copyOf().apply { putU64(80, 1) }, // p_offset/p_vaddr alignment mismatch
            bytes.copyOf().apply {
                putU64(128, 250)
                putU64(152, 16) // PT_DYNAMIC file range extends past EOF
            }
        ).forEach { invalidFile ->
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(invalidFile))
        }
    }

    @Test
    fun rejectsZeroLengthProgramSegmentsWhoseOffsetsAreBeyondEndOfFile() {
        val valid = validArm64Elf64SharedObject().copyOf(312).apply {
            putU16(56, 3)
            writeProgramHeader(176, 4, 313, 0, 0, 0, 1) // PT_NOTE, empty but beyond EOF
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(valid))

        val inBoundsEmptySegment = valid.copyOf().apply {
            putU64(184, 312)
        }
        assertTrue(RuntimeBinaryPolicy.isArm64Elf64(inBoundsEmptySegment))
    }

    @Test
    fun requiresDynamicSegmentToBeCoveredByTheSameLoadMapping() {
        val valid = validArm64Elf64SharedObject()
        assertTrue(RuntimeBinaryPolicy.isArm64Elf64(valid))

        val dynamicOutsideLoadFileRange = valid.copyOf().apply {
            putU64(96, 175) // PT_LOAD ends before PT_DYNAMIC begins
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(dynamicOutsideLoadFileRange))

        val dynamicOutsideLoadMemoryRange = valid.copyOf().apply {
            putU64(136, 280) // PT_DYNAMIC virtual range is outside PT_LOAD
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(dynamicOutsideLoadMemoryRange))

        val inconsistentLoadMapping = valid.copyOf().apply {
            putU64(136, 184) // file offset delta is 176, virtual delta is 184
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(inconsistentLoadMapping))
    }

    @Test
    fun rejectsDynamicSegmentsWithPartialElf64Entries() {
        val valid = validArm64Elf64SharedObject()
        assertTrue(RuntimeBinaryPolicy.isArm64Elf64(valid))

        val partialEntry = valid.copyOf().apply { putU64(152, 15) }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(partialEntry))

        val oversizedPartialEntry = valid.copyOf().apply { putU64(152, 17) }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(oversizedPartialEntry))
    }

    @Test
    fun rejectsLoadAndDynamicVirtualAddressRangeOverflow() {
        val valid = validArm64Elf64SharedObject()

        val overflowingLoadRange = valid.copyOf().apply {
            putU64(80, 1)
            putU64(104, Long.MAX_VALUE)
            putU64(112, 1)
            putU64(136, 177) // keep the dynamic segment's relative mapping otherwise valid
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(overflowingLoadRange))

        val overflowingDynamicRange = valid.copyOf().apply {
            putU64(136, Long.MAX_VALUE - 8)
            putU64(160, 16)
        }
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(overflowingDynamicRange))
    }

    @Test
    fun fileClassifierReadsAndValidatesProgramHeadersAndSegmentBounds() {
        val directory = Files.createTempDirectory("flame-elf-program-headers").toFile()
        val candidate = File(directory, "libjvm.so")
        val bytes = validArm64Elf64SharedObject()
        try {
            candidate.writeBytes(bytes.copyOf(63))
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(candidate))

            candidate.writeBytes(bytes.copyOf(175))
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(candidate))

            candidate.writeBytes(bytes.copyOf(255))
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(candidate))

            candidate.writeBytes(bytes)
            assertTrue(RuntimeBinaryPolicy.isArm64Elf64(candidate))

            val invalidSegments = bytes.copyOf().apply { putU64(104, 255) }
            candidate.writeBytes(invalidSegments)
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(candidate))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun recognizesX86_64Elf64SharedObjectsAndRejectsArm64MachineMismatch() {
        val arm64 = validArm64Elf64SharedObject()
        val x86_64 = arm64.copyOf().apply { putU16(18, 62) }

        assertTrue(RuntimeBinaryPolicy.isArm64Elf64(arm64))
        assertFalse(RuntimeBinaryPolicy.isX86_64Elf64(arm64))
        assertTrue(RuntimeBinaryPolicy.isX86_64Elf64(x86_64))
        assertFalse(RuntimeBinaryPolicy.isArm64Elf64(x86_64))

        val malformedX86_64 = x86_64.copyOf().apply { putU64(96, 257) }
        assertFalse(RuntimeBinaryPolicy.isX86_64Elf64(malformedX86_64))
    }

    @Test
    fun fileClassifierValidatesX86_64Elf64WithoutAcceptingArm64() {
        val directory = Files.createTempDirectory("flame-elf-x86-64").toFile()
        val candidate = File(directory, "libjvm.so")
        val x86_64 = validArm64Elf64SharedObject().apply { putU16(18, 62) }
        try {
            candidate.writeBytes(x86_64.copyOf(63))
            assertFalse(RuntimeBinaryPolicy.isX86_64Elf64(candidate))

            candidate.writeBytes(x86_64)
            assertTrue(RuntimeBinaryPolicy.isX86_64Elf64(candidate))
            assertFalse(RuntimeBinaryPolicy.isArm64Elf64(candidate))

            candidate.writeBytes(x86_64.copyOf().apply { putU64(152, 15) })
            assertFalse(RuntimeBinaryPolicy.isX86_64Elf64(candidate))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun validArm64Elf64SharedObject(): ByteArray = ByteArray(256).apply {
        this[0] = 0x7f
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2 // ELFCLASS64
        this[5] = 1 // ELFDATA2LSB
        this[6] = 1 // EV_CURRENT
        putU16(16, 3) // ET_DYN
        putU16(18, 183) // EM_AARCH64
        putU32(20, 1) // e_version = EV_CURRENT
        putU64(32, 64) // e_phoff
        putU16(52, 64) // e_ehsize = sizeof(Elf64_Ehdr)
        putU16(54, 56) // e_phentsize = sizeof(Elf64_Phdr)
        putU16(56, 2) // e_phnum
        writeProgramHeader(64, 1, 0, 0, 256, 256, 4096) // PT_LOAD
        writeProgramHeader(120, 2, 176, 176, 16, 16, 8) // PT_DYNAMIC
    }

    private fun ByteArray.writeProgramHeader(
        offset: Int,
        type: Long,
        fileOffset: Long,
        virtualAddress: Long,
        fileSize: Long,
        memorySize: Long,
        alignment: Long
    ) {
        putU32(offset, type)
        putU64(offset + 8, fileOffset)
        putU64(offset + 16, virtualAddress)
        putU64(offset + 32, fileSize)
        putU64(offset + 40, memorySize)
        putU64(offset + 48, alignment)
    }

    private fun ByteArray.putU16(offset: Int, value: Int) {
        this[offset] = (value and 0xff).toByte()
        this[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun ByteArray.putU32(offset: Int, value: Long) {
        for (index in 0 until 4) {
            this[offset + index] = ((value ushr (index * 8)) and 0xffL).toByte()
        }
    }

    private fun ByteArray.putU64(offset: Int, value: Long) {
        for (index in 0 until 8) {
            this[offset + index] = ((value ushr (index * 8)) and 0xffL).toByte()
        }
    }

}
