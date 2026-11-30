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
 * Checks the minimum ELF header fields expected of an AArch64 ELF64 shared object.
 * This does not establish Android/bionic linker or runtime compatibility.
 */
internal object RuntimeBinaryPolicy {
    private const val ELF64_HEADER_BYTES = 64
    private const val ELF64_PROGRAM_HEADER_BYTES = 56
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ET_DYN = 3
    private const val EM_AARCH64 = 183

    /**
     * Checks the ELF64 header and that its program-header table fits in the file.
     * This is structural validation only; it does not establish Android/Bionic
     * linker compatibility or prove that the library can be loaded on Android.
     */
    fun isArm64Elf64(header: ByteArray): Boolean =
        isArm64Elf64(header, header.size.toLong())

    private fun isArm64Elf64(header: ByteArray, fileLength: Long): Boolean {
        if (header.size < ELF64_HEADER_BYTES || fileLength < ELF64_HEADER_BYTES) return false
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
        ) return false
        if (header[4].toInt() and 0xff != ELF_CLASS_64) return false
        if (header[5].toInt() and 0xff != ELF_DATA_LITTLE_ENDIAN) return false
        if (header[6].toInt() and 0xff != ELF_VERSION_CURRENT) return false

        val type = readUnsignedShort(header, 16)
        val machine = readUnsignedShort(header, 18)
        val version = readUnsignedInt(header, 20)
        val programHeaderOffset = readUnsignedLong(header, 32) ?: return false
        val headerSize = readUnsignedShort(header, 52)
        val programHeaderEntrySize = readUnsignedShort(header, 54)
        val programHeaderCount = readUnsignedShort(header, 56)

        if (type != ET_DYN ||
            machine != EM_AARCH64 ||
            version != ELF_VERSION_CURRENT.toLong() ||
            headerSize != ELF64_HEADER_BYTES ||
            programHeaderEntrySize != ELF64_PROGRAM_HEADER_BYTES ||
            programHeaderCount == 0
        ) return false

        val programHeaderTableBytes = programHeaderCount.toLong() * programHeaderEntrySize.toLong()
        return programHeaderOffset >= ELF64_HEADER_BYTES.toLong() &&
            programHeaderOffset <= fileLength &&
            programHeaderTableBytes <= fileLength - programHeaderOffset
    }

    private fun readUnsignedShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun readUnsignedInt(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xffL) or
            ((bytes[offset + 1].toLong() and 0xffL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xffL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xffL) shl 24)

    /** Returns null for unsigned ELF offsets that cannot be represented safely. */
    private fun readUnsignedLong(bytes: ByteArray, offset: Int): Long? {
        var value = 0L
        for (index in 7 downTo 0) {
            val next = bytes[offset + index].toLong() and 0xffL
            if (value > (Long.MAX_VALUE - next) / 256L) return null
            value = value * 256L + next
        }
        return value
    }

    fun isArm64Elf64(file: File): Boolean {
        return try {
            val fileLength = file.length()
            if (!file.isFile || fileLength < ELF64_HEADER_BYTES) {
                false
            } else {
                val header = ByteArray(ELF64_HEADER_BYTES)
                var complete = true
                file.inputStream().use { input ->
                    var offset = 0
                    while (offset < header.size) {
                        val count = input.read(header, offset, header.size - offset)
                        if (count < 0) {
                            complete = false
                            break
                        }
                        offset += count
                    }
                }
                complete && isArm64Elf64(header, fileLength)
            }
        } catch (_: Exception) {
            false
        }
    }
}
