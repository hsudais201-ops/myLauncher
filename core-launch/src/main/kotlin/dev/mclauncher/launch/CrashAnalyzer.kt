package dev.mclauncher.launch

data class Finding(val title: String, val advice: String, val line: String)

/** Recognises common Java and mod loader failures. A hint, not a verdict. */
object CrashAnalyzer {
    private class Rule(val pattern: Regex, val title: String, val advice: (MatchResult) -> String)

    private val rules = listOf(
        Rule(Regex("java\\.lang\\.OutOfMemoryError"), "Out of memory",
            { "Give the instance more RAM, or remove heavy mods and resource packs." }),
        Rule(Regex("UnsupportedClassVersionError.*"), "Java is too old",
            { match ->
                val needed = Regex("class file version (\\d+)").find(match.value)
                    ?.groupValues?.get(1)?.toIntOrNull()?.minus(44)
                if (needed == null) "Pick a newer Java runtime for this instance."
                else "Pick a Java $needed or newer runtime for this instance."
            }),
        Rule(Regex("Incompatible mods? (?:set )?found|ModResolutionException"), "Fabric or Quilt mods do not fit",
            { "A mod is missing a dependency or targets another version. The lines below name it." }),
        Rule(Regex("Missing or unsupported mandatory dependencies"), "Forge or NeoForge mods do not fit",
            { "Install the listed dependencies, or remove the mod that needs them." }),
        Rule(Regex("DuplicateModsFoundException|Found duplicate mods|duplicate mods? found", RegexOption.IGNORE_CASE),
            "Same mod installed twice", { "Delete the extra copy in the Mods tab." }),
        Rule(Regex("java\\.lang\\.UnsatisfiedLinkError"), "A native library is missing",
            { "The game or a mod needs a library that is not built for Android. " +
                "Minecraft itself cannot start yet: the rendering bridge is missing." }),
        Rule(Regex("libjvm\\.so not found|JNI_CreateJavaVM failed|dlopen failed"), "Java runtime did not load",
            { "Delete the runtime and add an Android (bionic) arm64 build. Desktop JDKs will not work." }),
        Rule(Regex("PKIX path building failed|SSLHandshakeException"), "Secure connection failed",
            { "Check the phone's date and time. The Java runtime may also lack certificates." }),
        Rule(Regex("UnknownHostException|java\\.net\\.ConnectException"), "No network connection",
            { "Check the connection and try again." }),
        Rule(Regex("No space left on device"), "Storage is full", { "Free some storage and try again." }),
        Rule(Regex("A fatal error has been detected by the Java Runtime|SIGSEGV|SIGBUS"), "Native crash",
            { "Java or a native library crashed. Export the logs, including any hs_err file." }),
    )

    /** At most one finding per rule, in rule order. */
    fun analyze(lines: List<String>): List<Finding> = rules.mapNotNull { rule ->
        lines.firstNotNullOfOrNull { line ->
            rule.pattern.find(line)?.let { Finding(rule.title, rule.advice(it), line.trim()) }
        }
    }

    private val problem = Regex("Exception|\\bERROR\\b|\\bFATAL\\b|/ERROR]|/FATAL]|Error:|Caused by|^\\s+at |\\bfailed\\b")

    fun isProblem(line: String): Boolean = problem.containsMatchIn(line)
}
