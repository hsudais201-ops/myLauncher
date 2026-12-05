package com.mflegend.flamelauncher.runtime

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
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
        val hasRPath: Boolean,
        val hasRunPath: Boolean,
        val hasTextRelocations: Boolean
    )

    private const val ELF_HEADER_BYTES = 64
    private const val PROGRAM_HEADER_BYTES = 56
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ET_DYN = 3
    private const val EM_AARCH64 = 183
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
    private const val MAX_STRING_BYTES = 1024

    private data class LoadMapping(
        val fileOffset: Long,
        val virtualAddress: Long,
        val fileSize: Long
    )

    private data class DynamicMapping(
        val fileOffset: Long,
        val virtualAddress: Long,
        val fileSize: Long
    )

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

    fun inspect(bytes: ByteArray): Report? {
        if (!RuntimeBinaryPolicy.isArm64Elf64(bytes)) return null
        return inspect(ByteArraySource(bytes))
    }

    fun inspect(file: File): Report? {
        return try {
            if (!file.isFile || Files.isSymbolicLink(file.toPath()) ||
                !RuntimeBinaryPolicy.isArm64Elf64(file)
            ) return null
            RandomAccessFile(file, "r").use { input ->
                inspect(FileSource(input))
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspect(source: Source): Report? {
        val header = source.read(0L, ELF_HEADER_BYTES) ?: return null
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte() ||
            unsignedByte(header[4]) != ELF_CLASS_64 ||
            unsignedByte(header[5]) != ELF_DATA_LITTLE_ENDIAN ||
            unsignedByte(header[6]) != ELF_VERSION_CURRENT ||
            readU16(header, 16) != ET_DYN ||
            readU16(header, 18) != EM_AARCH64 ||
            readU32(header, 20) != ELF_VERSION_CURRENT.toLong() ||
            readU16(header, 52) != ELF_HEADER_BYTES ||
            readU16(header, 54) != PROGRAM_HEADER_BYTES
        ) return null

        val programHeaderOffset = readU64(header, 32) ?: return null
        val programHeaderCount = readU16(header, 56)
        if (programHeaderCount == 0 || programHeaderCount == 0xffff) return null
        val tableBytes = programHeaderCount * PROGRAM_HEADER_BYTES
        if (programHeaderOffset < ELF_HEADER_BYTES.toLong() ||
            programHeaderOffset > source.size ||
            tableBytes.toLong() > source.size - programHeaderOffset
        ) return null
        val programHeaders = source.read(programHeaderOffset, tableBytes) ?: return null

        val loads = mutableListOf<LoadMapping>()
        val dynamics = mutableListOf<DynamicMapping>()
        for (index in 0 until programHeaderCount) {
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
        val backedByLoad = loads.any { load ->
            dynamic.fileOffset >= load.fileOffset &&
                dynamic.fileOffset - load.fileOffset <= load.fileSize &&
                dynamic.fileSize <= load.fileSize - (dynamic.fileOffset - load.fileOffset) &&
                dynamic.virtualAddress >= load.virtualAddress &&
                dynamic.virtualAddress - load.virtualAddress ==
                    dynamic.fileOffset - load.fileOffset
        }
        if (!backedByLoad) return null

        val dynamicBytes = source.read(dynamic.fileOffset, dynamic.fileSize.toInt()) ?: return null
        val neededOffsets = mutableListOf<Long>()
        val auxiliaryStringOffsets = mutableListOf<Long>()
        var stringTableAddress: Long? = null
        var stringTableSize: Long? = null
        var sonameOffset: Long? = null
        var hasRPath = false
        var hasRunPath = false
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
                    hasRPath = true
                    auxiliaryStringOffsets += value
                }
                DT_RUNPATH -> {
                    hasRunPath = true
                    auxiliaryStringOffsets += value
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
            if (delta >= load.fileSize || strtabSize > load.fileSize - delta) return@mapNotNull null
            if (load.fileOffset > Long.MAX_VALUE - delta) return@mapNotNull null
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
        if (auxiliaryStringOffsets.any { readString(it) == null }) return null
        val soname = sonameOffset?.let { readString(it) ?: return null }
        return Report(
            soname = soname,
            neededLibraries = needed,
            hasRPath = hasRPath,
            hasRunPath = hasRunPath,
            hasTextRelocations = hasTextRelocations
        )
    }

    private fun unsignedByte(value: Byte): Int = value.toInt() and 0xff

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        unsignedByte(bytes[offset]) or (unsignedByte(bytes[offset + 1]) shl 8)

    private fun readU32(bytes: ByteArray, offset: Int): Long =
        (unsignedByte(bytes[offset]).toLong()) or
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
