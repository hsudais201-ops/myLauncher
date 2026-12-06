package com.mflegend.flamelauncher.runtime

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Path and capacity limits for copying a user-selected runtime into private storage. */
internal object RuntimeImportPolicy {
    const val MAX_ENTRIES = 30_000
    const val MAX_FILE_BYTES = 1024L * 1024L * 1024L
    const val MAX_TOTAL_BYTES = 2L * 1024L * 1024L * 1024L
    const val MAX_PATH_DEPTH = 32

    fun validateEntryName(name: String) {
        require(
            name.isNotBlank() &&
                name.length <= 255 &&
                name != "." &&
                name != ".." &&
                '/' !in name &&
                '\\' !in name &&
                name.indexOf(0.toChar()) < 0 &&
                name.matches(Regex("[A-Za-z0-9._+@-]+"))
        ) { "Java runtime contains an unsafe file or folder name." }
    }

    fun validateRelativePath(segments: List<String>) {
        require(segments.isNotEmpty() && segments.size <= MAX_PATH_DEPTH) {
            "Java runtime path exceeds the allowed directory depth."
        }
        segments.forEach(::validateEntryName)
    }

    /** Reads a bounded UTF-8 metadata file without trusting a prior length() check. */
    fun readBoundedText(file: File, maxBytes: Long): String {
        require(maxBytes >= 0L) { "Maximum metadata size must not be negative." }
        val output = ByteArrayOutputStream()
        file.inputStream().use { input ->
            val buffer = ByteArray(4096)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count.toLong()
                if (total > maxBytes) throw IOException("Runtime metadata exceeds the size limit.")
                output.write(buffer, 0, count)
            }
        }
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray()))
            .toString()
    }

    fun isContained(parent: File, child: File): Boolean = try {
        val canonicalParent = parent.canonicalFile
        val canonicalChild = child.canonicalFile
        canonicalChild != canonicalParent && canonicalChild.toPath().startsWith(canonicalParent.toPath())
    } catch (_: Exception) {
        false
    }
}

/**
 * Performs bounded structural checks on an AArch64 ELF64 shared object.
 *
 * This rejects malformed program-header tables and out-of-file load segments.
 * It does not establish Android/Bionic linker compatibility, ABI/API-level
 * compatibility, or prove that the library can be loaded on Android.
 */
internal object RuntimeBinaryPolicy {
    private const val ELF64_HEADER_BYTES = 64
    private const val ELF64_PROGRAM_HEADER_BYTES = 56
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ET_DYN = 3
    private const val EM_AARCH64 = 183
    private const val EM_X86_64 = 62
    private const val PT_NULL = 0L
    private const val PT_LOAD = 1L
    private const val PT_DYNAMIC = 2L

    private data class ProgramHeaderTable(
        val offset: Long,
        val count: Int,
        val byteCount: Int
    )

    private data class LoadSegment(
        val fileStart: Long,
        val fileEnd: Long,
        val virtualStart: Long,
        val virtualEnd: Long
    )

    private data class DynamicSegment(
        val fileStart: Long,
        val fileEnd: Long,
        val virtualStart: Long,
        val virtualEnd: Long
    )

    /** The byte-array overload expects the complete file, not just its ELF header. */
    fun isArm64Elf64(bytes: ByteArray): Boolean = isElf64SharedObject(bytes, EM_AARCH64)

    /** Structural x86-64 ELF64 check; not evidence of Android linker compatibility. */
    fun isX86_64Elf64(bytes: ByteArray): Boolean = isElf64SharedObject(bytes, EM_X86_64)

    private fun isElf64SharedObject(bytes: ByteArray, expectedMachine: Int): Boolean {
        if (bytes.size < ELF64_HEADER_BYTES) return false
        val table = readProgramHeaderTable(
            bytes.copyOfRange(0, ELF64_HEADER_BYTES),
            bytes.size.toLong(),
            expectedMachine
        ) ?: return false
        if (table.offset > Int.MAX_VALUE.toLong()) return false
        val start = table.offset.toInt()
        val end = start + table.byteCount
        if (end < start || end > bytes.size) return false
        return hasValidProgramHeaders(
            bytes.copyOfRange(start, end),
            table.count,
            bytes.size.toLong()
        )
    }

    private fun readProgramHeaderTable(
        header: ByteArray,
        fileLength: Long,
        expectedMachine: Int
    ): ProgramHeaderTable? {
        if (header.size < ELF64_HEADER_BYTES || fileLength < ELF64_HEADER_BYTES) return null
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
        ) return null
        if (header[4].toInt() and 0xff != ELF_CLASS_64) return null
        if (header[5].toInt() and 0xff != ELF_DATA_LITTLE_ENDIAN) return null
        if (header[6].toInt() and 0xff != ELF_VERSION_CURRENT) return null

        val type = readUnsignedShort(header, 16)
        val machine = readUnsignedShort(header, 18)
        val version = readUnsignedInt(header, 20)
        val programHeaderOffset = readUnsignedLong(header, 32) ?: return null
        val headerSize = readUnsignedShort(header, 52)
        val programHeaderEntrySize = readUnsignedShort(header, 54)
        val programHeaderCount = readUnsignedShort(header, 56)

        if (type != ET_DYN ||
            machine != expectedMachine ||
            version != ELF_VERSION_CURRENT.toLong() ||
            headerSize != ELF64_HEADER_BYTES ||
            programHeaderEntrySize != ELF64_PROGRAM_HEADER_BYTES ||
            programHeaderCount == 0 ||
            programHeaderCount == 0xffff
        ) return null

        val tableBytes = programHeaderCount * ELF64_PROGRAM_HEADER_BYTES
        if (programHeaderOffset < ELF64_HEADER_BYTES.toLong() ||
            programHeaderOffset % 8L != 0L ||
            programHeaderOffset > fileLength ||
            tableBytes.toLong() > fileLength - programHeaderOffset
        ) return null

        return ProgramHeaderTable(programHeaderOffset, programHeaderCount, tableBytes)
    }

    /**
     * Requires PT_DYNAMIC to be backed by the same PT_LOAD mapping that contains
     * it in memory. This rejects detached or inconsistently mapped dynamic tables.
     * All address-end calculations are checked before addition to avoid wraparound.
     */
    private fun hasValidProgramHeaders(
        table: ByteArray,
        count: Int,
        fileLength: Long
    ): Boolean {
        if (count <= 0 || table.size != count * ELF64_PROGRAM_HEADER_BYTES) return false
        val loadSegments = mutableListOf<LoadSegment>()
        val dynamicSegments = mutableListOf<DynamicSegment>()

        for (index in 0 until count) {
            val base = index * ELF64_PROGRAM_HEADER_BYTES
            val type = readUnsignedInt(table, base)
            if (type == PT_NULL) continue

            val fileOffset = readUnsignedLong(table, base + 8) ?: return false
            val virtualAddress = readUnsignedLong(table, base + 16) ?: return false
            val fileSize = readUnsignedLong(table, base + 32) ?: return false
            val memorySize = readUnsignedLong(table, base + 40) ?: return false
            val alignment = readUnsignedLong(table, base + 48) ?: return false

            // Even an empty segment must not advertise an offset beyond EOF.
            // Checking this unconditionally also avoids accepting malformed zero-length
            // metadata segments whose offsets cannot refer to this file.
            if (fileOffset > fileLength || fileSize > fileLength - fileOffset) return false
            if (alignment > 1L && !isPowerOfTwo(alignment)) return false

            when (type) {
                PT_LOAD -> {
                    if (fileSize > memorySize) return false
                    if (virtualAddress > Long.MAX_VALUE - memorySize) return false
                    if (alignment > 1L && fileOffset % alignment != virtualAddress % alignment) {
                        return false
                    }
                    loadSegments += LoadSegment(
                        fileOffset,
                        fileOffset + fileSize,
                        virtualAddress,
                        virtualAddress + memorySize
                    )
                }
                PT_DYNAMIC -> {
                    // Elf64_Dyn entries are 16 bytes; a partial entry cannot be parsed safely.
                    if (fileSize == 0L || fileSize % 16L != 0L || fileSize > memorySize) return false
                    if (virtualAddress > Long.MAX_VALUE - memorySize) return false
                    dynamicSegments += DynamicSegment(
                        fileOffset,
                        fileOffset + fileSize,
                        virtualAddress,
                        virtualAddress + memorySize
                    )
                }
            }
        }

        if (loadSegments.isEmpty() || dynamicSegments.isEmpty()) return false

        return dynamicSegments.all { dynamic ->
            loadSegments.any { load ->
                dynamic.fileStart >= load.fileStart &&
                    dynamic.fileEnd <= load.fileEnd &&
                    dynamic.virtualStart >= load.virtualStart &&
                    dynamic.virtualEnd <= load.virtualEnd &&
                    dynamic.fileStart - load.fileStart ==
                    dynamic.virtualStart - load.virtualStart
            }
        }
    }

    private fun isPowerOfTwo(value: Long): Boolean = value > 0L && (value and (value - 1L)) == 0L

    private fun readUnsignedShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun readUnsignedInt(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xffL) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xffL) shl 24)

    /** Returns null for unsigned ELF values that cannot be represented safely. */
    private fun readUnsignedLong(bytes: ByteArray, offset: Int): Long? {
        var value = 0L
        for (index in 7 downTo 0) {
            val next = bytes[offset + index].toLong() and 0xffL
            if (value > (Long.MAX_VALUE - next) / 256L) return null
            value = value * 256L + next
        }
        return value
    }

    fun isArm64Elf64(file: File): Boolean = isElf64SharedObject(file, EM_AARCH64)

    /** Structural x86-64 ELF64 check; not evidence of Android linker compatibility. */
    fun isX86_64Elf64(file: File): Boolean = isElf64SharedObject(file, EM_X86_64)

    private fun isElf64SharedObject(file: File, expectedMachine: Int): Boolean {
        return try {
            if (!file.isFile) return false
            java.io.RandomAccessFile(file, "r").use { input ->
                val fileLength = input.length()
                if (fileLength < ELF64_HEADER_BYTES) return false

                val header = ByteArray(ELF64_HEADER_BYTES)
                input.readFully(header)
                val table = readProgramHeaderTable(header, fileLength, expectedMachine) ?: return false

                val programHeaders = ByteArray(table.byteCount)
                input.seek(table.offset)
                input.readFully(programHeaders)
                hasValidProgramHeaders(programHeaders, table.count, fileLength)
            }
        } catch (_: Exception) {
            false
        }
    }
}
