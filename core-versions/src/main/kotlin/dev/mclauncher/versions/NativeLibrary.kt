package dev.mclauncher.versions

/** True if [header], the first bytes of a file, is a 64-bit ARM shared library. */
fun isArm64Library(header: ByteArray): Boolean =
    header.size >= 20 &&
        header[0] == 0x7F.toByte() && header[1] == 'E'.code.toByte() &&
        header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
        header[4] == 2.toByte() && // 64-bit
        header[5] == 1.toByte() && // little endian
        header[16] == 3.toByte() && header[17] == 0.toByte() && // shared object
        header[18] == 183.toByte() && header[19] == 0.toByte() // AArch64
