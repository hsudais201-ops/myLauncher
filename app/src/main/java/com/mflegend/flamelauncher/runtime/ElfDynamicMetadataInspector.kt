package com.mflegend.flamelauncher.runtime

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * A bounded, data-only reader for the dynamic dependency metadata of an ARM64 ELF64
 * shared object. It never loads or executes native code.
 *
 * A successful report is an inventory of DT_NEEDED/DT_SONAME strings, not proof that
 * Android's linker can load the library. In particular, dependency names still need
 * to be resolved against a reviewed Android/Bionic runtime bundle on a real device.
 */
internal object ElfDynamicMetadataInspector {
    data class Report(
        val soname: String?,
        val neededLibraries: List<String>,
        val rPath: List<String>,
        val runPath: List<String>,
        val hasTextRelocations: Boolean
    ) {
        val hasRPath: Boolean get() = rPath.isNotEmpty()
        val hasRunPath: Boolean get() = runPath.isNotEmpty()
    }

    private const val ELF_HEADER_BYTES = 64
    private const val PROGRAM_HEADER_BYTES = 56
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ET_DYN = 3
    private const val EM_AARCH64 = 183
    private const val EM_X86_64 = 62

    enum class Architecture(val elfMachine: Int) {
        ARM64(EM_AARCH64),
        X86_64(EM_X86_64)
    }
    private const val PT_LOAD = 1L
    private const val PT_DYNAMIC = 2L

    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_STRTAB = 5L
    private const val DT_STRSZ = 10L
    private const val DT_SONAME = 14L
    private const val DT_RPATH = 15L
    private const val DT_TEXTREL = 22L
    private const val DT_RUNPATH = 29L

    private const val MAX_DYNAMIC_BYTES = 1024L * 1024L
    private const val MAX_STRING_TABLE_BYTES = 16L * 1024L * 1024L
    private const val MAX_NEEDED_LIBRARIES = 256
    private const val MAX_SEARCH_PATHS = 64
    private const val MAX_STRING_BYTES = 1024

    private data class LoadMapping(val fileOffset: Long, val virtualAddress: Long, val fileSize: Long)
    private data class DynamicMapping(val fileOffset: Long, val virtualAddress: Long, val fileSize: Long)

    private interface Source {
        val size: Long
        fun read(offset: Long, byteCount: Int): ByteArray?
    }

    private class ByteArraySource(private val bytes: ByteArray) : Source {
        override val size: Long get() = bytes.size.toLong()
        override fun read(offset: Long, byteCount: Int): ByteArray? {
            if (offset < 0L || byteCount < 0 || offset > size ||
                byteCount.toLong() > size - offset || offset > Int.MAX_VALUE
            ) return null
            val start = offset.toInt()
            return bytes.copyOfRange(start, start + byteCount)
        }
    }

    private class FileSource(private val file: RandomAccessFile) : Source {
        override val size: Long get() = file.length()
        override fun read(offset: Long, byteCount: Int): ByteArray? {
            if (offset < 0L || byteCount < 0 || offset > size ||
                byteCount.toLong() > size - offset
            ) return null
            return ByteArray(byteCount).also {
                file.seek(offset)
                file.readFully(it)
            }
        }
    }

    /** Backwards-compatible default: inspect ARM64 runtime binaries. */
    fun inspect(bytes: ByteArray): Report? = inspect(bytes, Architecture.ARM64)

    fun inspect(bytes: ByteArray, architecture: Architecture): Report? {
        val structurallyValid = when (architecture) {
            Architecture.ARM64 -> RuntimeBinaryPolicy.isArm64Elf64(bytes)
            Architecture.X86_64 -> RuntimeBinaryPolicy.isX86_64Elf64(bytes)
        }
        if (!structurallyValid) return null
        return inspect(ByteArraySource(bytes), architecture)
    }

    /** Backwards-compatible default: inspect ARM64 runtime binaries. */
    fun inspect(file: File): Report? = inspect(file, Architecture.ARM64)

    fun inspect(file: File, architecture: Architecture): Report? {
        return try {
            val structurallyValid = when (architecture) {
                Architecture.ARM64 -> RuntimeBinaryPolicy.isArm64Elf64(file)
                Architecture.X86_64 -> RuntimeBinaryPolicy.isX86_64Elf64(file)
            }
            if (!file.isFile || Files.isSymbolicLink(file.toPath()) || !structurallyValid) {
                null
            } else {
                RandomAccessFile(file, "r").use { inspect(FileSource(it), architecture) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspect(source: Source, architecture: Architecture): Report? {
        val header = source.read(0L, ELF_HEADER_BYTES) ?: return null
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte() ||
            unsignedByte(header[4]) != ELF_CLASS_64 ||
            unsignedByte(header[5]) != ELF_DATA_LITTLE_ENDIAN ||
            unsignedByte(header[6]) != ELF_VERSION_CURRENT ||
            readU16(header, 16) != ET_DYN || readU16(header, 18) != architecture.elfMachine ||
            readU32(header, 20) != ELF_VERSION_CURRENT.toLong() ||
            readU16(header, 52) != ELF_HEADER_BYTES ||
            readU16(header, 54) != PROGRAM_HEADER_BYTES
        ) return null

        val phoff = readU64(header, 32) ?: return null
        val phnum = readU16(header, 56)
        if (phnum == 0 || phnum == 0xffff) return null
        val tableBytes = phnum * PROGRAM_HEADER_BYTES
        if (phoff < ELF_HEADER_BYTES.toLong() || phoff > source.size ||
            tableBytes.toLong() > source.size - phoff
        ) return null
        val programHeaders = source.read(phoff, tableBytes) ?: return null

        val loads = mutableListOf<LoadMapping>()
        val dynamics = mutableListOf<DynamicMapping>()
        for (index in 0 until phnum) {
            val base = index * PROGRAM_HEADER_BYTES
            when (readU32(programHeaders, base)) {
                PT_LOAD -> {
                    val offset = readU64(programHeaders, base + 8) ?: return null
                    val address = readU64(programHeaders, base + 16) ?: return null
                    val fileSize = readU64(programHeaders, base + 32) ?: return null
                    if (offset > source.size || fileSize > source.size - offset ||
                        address > Long.MAX_VALUE - fileSize
                    ) return null
                    loads += LoadMapping(offset, address, fileSize)
                }
                PT_DYNAMIC -> {
                    val offset = readU64(programHeaders, base + 8) ?: return null
                    val address = readU64(programHeaders, base + 16) ?: return null
                    val fileSize = readU64(programHeaders, base + 32) ?: return null
                    val memorySize = readU64(programHeaders, base + 40) ?: return null
                    if (fileSize == 0L || fileSize > memorySize ||
                        fileSize > MAX_DYNAMIC_BYTES || fileSize % 16L != 0L ||
                        offset > source.size || fileSize > source.size - offset ||
                        address > Long.MAX_VALUE - memorySize
                    ) return null
                    dynamics += DynamicMapping(offset, address, fileSize)
                }
            }
        }
        if (loads.isEmpty() || dynamics.size != 1) return null

        val dynamic = dynamics.single()
        if (!loads.any { load ->
                dynamic.fileOffset >= load.fileOffset &&
                    dynamic.fileOffset - load.fileOffset <= load.fileSize &&
                    dynamic.fileSize <= load.fileSize - (dynamic.fileOffset - load.fileOffset) &&
                    dynamic.virtualAddress >= load.virtualAddress &&
                    dynamic.virtualAddress - load.virtualAddress ==
                        dynamic.fileOffset - load.fileOffset
            }
        ) return null

        val dynamicBytes = source.read(dynamic.fileOffset, dynamic.fileSize.toInt()) ?: return null
        val neededOffsets = mutableListOf<Long>()
        val rPathOffsets = mutableListOf<Long>()
        val runPathOffsets = mutableListOf<Long>()
        var stringTableAddress: Long? = null
        var stringTableSize: Long? = null
        var sonameOffset: Long? = null
        var hasTextRelocations = false
        var terminated = false

        for (offset in dynamicBytes.indices step 16) {
            val tag = readU64(dynamicBytes, offset) ?: return null
            val value = readU64(dynamicBytes, offset + 8) ?: return null
            if (tag == DT_NULL) {
                terminated = true
                break
            }
            when (tag) {
                DT_NEEDED -> {
                    if (neededOffsets.size >= MAX_NEEDED_LIBRARIES) return null
                    neededOffsets += value
                }
                DT_STRTAB -> {
                    if (stringTableAddress != null && stringTableAddress != value) return null
                    stringTableAddress = value
                }
                DT_STRSZ -> {
                    if (stringTableSize != null && stringTableSize != value) return null
                    stringTableSize = value
                }
                DT_SONAME -> {
                    if (sonameOffset != null) return null
                    sonameOffset = value
                }
                DT_RPATH -> {
                    if (rPathOffsets.size >= MAX_SEARCH_PATHS) return null
                    rPathOffsets += value
                }
                DT_RUNPATH -> {
                    if (runPathOffsets.size >= MAX_SEARCH_PATHS) return null
                    runPathOffsets += value
                }
                DT_TEXTREL -> hasTextRelocations = true
            }
        }
        if (!terminated) return null

        val strtabAddress = stringTableAddress ?: return null
        val strtabSize = stringTableSize ?: return null
        if (strtabSize <= 0L || strtabSize > MAX_STRING_TABLE_BYTES) return null
        val candidates = loads.mapNotNull { load ->
            if (strtabAddress < load.virtualAddress) return@mapNotNull null
            val delta = strtabAddress - load.virtualAddress
            if (delta >= load.fileSize || strtabSize > load.fileSize - delta ||
                load.fileOffset > Long.MAX_VALUE - delta
            ) return@mapNotNull null
            load.fileOffset + delta
        }.distinct()
        if (candidates.size != 1) return null
        val stringTable = source.read(candidates.single(), strtabSize.toInt()) ?: return null

        fun readString(stringOffset: Long): String? {
            if (stringOffset < 0L || stringOffset >= strtabSize ||
                stringOffset > Int.MAX_VALUE
            ) return null
            val start = stringOffset.toInt()
            val endLimit = minOf(stringTable.size, start + MAX_STRING_BYTES + 1)
            var end = start
            while (end < endLimit && stringTable[end] != 0.toByte()) end++
            if (end == start || end >= endLimit || end >= stringTable.size) return null
            val value = stringTable.copyOfRange(start, end)
            if (value.any { (it.toInt() and 0xff) !in 0x20..0x7e }) return null
            return String(value, StandardCharsets.US_ASCII)
        }

        val needed = neededOffsets.map { readString(it) ?: return null }
        val rPath = rPathOffsets.map { readString(it) ?: return null }
        val runPath = runPathOffsets.map { readString(it) ?: return null }
        val soname = sonameOffset?.let { readString(it) ?: return null }
        return Report(soname, needed, rPath, runPath, hasTextRelocations)
    }

    private fun unsignedByte(value: Byte): Int = value.toInt() and 0xff
    private fun readU16(bytes: ByteArray, offset: Int): Int =
        unsignedByte(bytes[offset]) or (unsignedByte(bytes[offset + 1]) shl 8)
    private fun readU32(bytes: ByteArray, offset: Int): Long =
        unsignedByte(bytes[offset]).toLong() or
            (unsignedByte(bytes[offset + 1]).toLong() shl 8) or
            (unsignedByte(bytes[offset + 2]).toLong() shl 16) or
            (unsignedByte(bytes[offset + 3]).toLong() shl 24)

    private fun readU64(bytes: ByteArray, offset: Int): Long? {
        var value = 0L
        for (index in 7 downTo 0) {
            val next = unsignedByte(bytes[offset + index]).toLong()
            if (value > (Long.MAX_VALUE - next) / 256L) return null
            value = value * 256L + next
        }
        return value
    }
}
