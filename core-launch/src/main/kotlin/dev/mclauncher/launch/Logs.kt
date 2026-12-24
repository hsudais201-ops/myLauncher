package dev.mclauncher.launch

import java.io.File

data class LogFile(val label: String, val file: File)

/** Removes sign-in secrets before a log is shown, copied or exported. */
object Redactor {
    private val option = Regex("(--(?:accessToken|session|xuid|clientId)[ =\n])\\S+")
    private val jwt = Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*")
    private val session = Regex("(Session ID is )\\S+")

    fun redact(line: String): String = line
        .replace(option, "$1***")
        .replace(session, "$1***")
        .replace(jwt, "***")

    /** Handles the value being on the line after its option, as in a printed argument list. */
    fun redact(lines: List<String>): List<String> = lines.mapIndexed { index, line ->
        val previous = if (index > 0) lines[index - 1].trim() else ""
        if (previous == "--accessToken" || previous == "--session") "***" else redact(line)
    }
}

object Logs {
    private const val MAX_BYTES = 1_000_000L

    /** The launcher's own logs, then each instance's game log and crash reports, newest first. */
    fun find(logDir: File, instancesDir: File): List<LogFile> {
        val own = logDir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".log") }
            .map { LogFile(it.name, it) }
        val games = instancesDir.listFiles().orEmpty().flatMap { instance ->
            val game = File(instance, "game")
            val reports = File(game, "crash-reports").listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".txt") }
                .map { LogFile("${instance.name}: ${it.name}", it) }
            val latest = File(game, "logs/latest.log")
            reports + listOfNotNull(if (latest.isFile) LogFile("${instance.name}: latest.log", latest) else null)
        }
        return (own + games).sortedByDescending { it.file.lastModified() }
    }

    /** The end of the file, redacted. A runaway log must not exhaust the launcher's memory. */
    fun read(file: File): List<String> {
        if (!file.isFile) return emptyList()
        val start = (file.length() - MAX_BYTES).coerceAtLeast(0)
        val bytes = file.inputStream().use { input ->
            var skipped = 0L
            while (skipped < start) {
                val step = input.skip(start - skipped)
                if (step <= 0) break
                skipped += step
            }
            input.readBytes()
        }
        val lines = bytes.decodeToString().lines().dropLastWhile { it.isEmpty() }
        // The first line is probably cut in half, so it could hide part of a token from the redactor.
        return Redactor.redact(if (start > 0) lines.drop(1) else lines)
    }
}
