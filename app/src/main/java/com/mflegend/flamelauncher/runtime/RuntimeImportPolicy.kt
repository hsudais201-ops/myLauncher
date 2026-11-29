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
    private const val ELF_HEADER_BYTES = 24
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val ET_DYN = 3
    private const val EM_AARCH64 = 183

    fun isArm64Elf64(header: ByteArray): Boolean {
        if (header.size < ELF_HEADER_BYTES) return false
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
        ) return false
        if (header[4].toInt() and 0xff != ELF_CLASS_64) return false
        if (header[5].toInt() and 0xff != ELF_DATA_LITTLE_ENDIAN) return false
        if (header[6].toInt() and 0xff != ELF_VERSION_CURRENT) return false

        val type = (header[16].toInt() and 0xff) or ((header[17].toInt() and 0xff) shl 8)
        val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
        val version = (header[20].toLong() and 0xffL) or
            ((header[21].toLong() and 0xffL) shl 8) or
            ((header[22].toLong() and 0xffL) shl 16) or
            ((header[23].toLong() and 0xffL) shl 24)

        return type == ET_DYN && machine == EM_AARCH64 && version == ELF_VERSION_CURRENT.toLong()
    }

    fun isArm64Elf64(file: File): Boolean {
        return try {
            if (!file.isFile || file.length() < ELF_HEADER_BYTES) {
                false
            } else {
                val header = ByteArray(ELF_HEADER_BYTES)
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
                complete && isArm64Elf64(header)
            }
        } catch (_: Exception) {
            false
        }
    }
}
