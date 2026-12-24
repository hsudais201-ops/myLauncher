package dev.mclauncher.launch

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LogsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun namesTheJavaVersionNeeded() {
        val finding = CrashAnalyzer.analyze(listOf(
            "Exception in thread \"main\" java.lang.UnsupportedClassVersionError: a/B has been compiled by " +
                "a more recent version of the Java Runtime (class file version 65.0)",
        )).single()
        assertEquals("Java is too old", finding.title)
        assertTrue("Java 21" in finding.advice)
    }

    @Test
    fun reportsEachProblemOnce() {
        val lines = listOf("java.lang.OutOfMemoryError: Java heap space", "java.lang.OutOfMemoryError: again")
        assertEquals(listOf("Out of memory"), CrashAnalyzer.analyze(lines).map { it.title })
        assertTrue(CrashAnalyzer.analyze(listOf("[boot] exit code 0")).isEmpty())
    }

    @Test
    fun hidesTokens() {
        assertEquals("--accessToken *** --demo", Redactor.redact("--accessToken abc123 --demo"))
        assertEquals("(Session ID is ***", Redactor.redact("(Session ID is token:abc:def"))
        assertEquals("token ***", Redactor.redact("token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig"))
        assertEquals(listOf("--accessToken", "***"), Redactor.redact(listOf("--accessToken", "abc123")))
    }

    @Test
    fun findsLauncherLogsAndCrashReports() {
        val logs = temp.newFolder("logs")
        File(logs, "latest.log").writeText("x")
        File(logs, "status.txt").writeText("exit:0")
        val instances = temp.newFolder("instances")
        File(instances, "A/game/crash-reports").mkdirs()
        File(instances, "A/game/crash-reports/crash-1.txt").writeText("x")
        assertEquals(setOf("latest.log", "A: crash-1.txt"), Logs.find(logs, instances).map { it.label }.toSet())
    }

    @Test
    fun readsOnlyTheEndOfAHugeLog() {
        val file = temp.newFile("big.log")
        file.writeText("first\n" + "0123456789\n".repeat(100_000) + "last\n")
        val lines = Logs.read(file)
        assertEquals("last", lines.last())
        assertTrue(lines.size < 100_000)
    }
}
