package dev.mclauncher.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** The JSON texts inside a backup zip: the settings, and each instance by name. */
internal data class BackupContents(val settings: String, val instances: Map<String, String>)

/** A backup holds only tiny JSON files. */
private const val MAX_ENTRY_BYTES = 64 * 1024

/**
 * Reads only the entries a backup is made of, so picking some other large zip by mistake
 * cannot run the app out of memory.
 */
internal fun readBackup(input: InputStream): BackupContents {
    var settings: String? = null
    val instances = linkedMapOf<String, String>()
    val instanceEntry = Regex("instances/([^/]+)\\.json")
    ZipInputStream(input).use { zip ->
        fun text(): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_ENTRY_BYTES) throw IOException("Not a launcher backup")
                out.write(buffer, 0, n)
            }
            return out.toByteArray().decodeToString()
        }
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.name == "settings.json") {
                settings = text()
            } else {
                val name = instanceEntry.matchEntire(entry.name)?.groupValues?.get(1) ?: continue
                instances[name] = text()
            }
        }
    }
    return BackupContents(settings ?: throw IOException("Not a launcher backup"), instances)
}
