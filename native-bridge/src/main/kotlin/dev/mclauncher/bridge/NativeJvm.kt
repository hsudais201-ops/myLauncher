package dev.mclauncher.bridge

/** One JVM per process: call only from the :game process, once, off the main thread. */
object NativeJvm {
    init { System.loadLibrary("mcjvm") }

    /** Blocks until the JVM finishes. System.exit() inside Java kills the process instead. */
    external fun run(
        javaHome: String,
        jvmArgs: Array<String>,
        classpath: String,
        mainClass: String,
        appArgs: Array<String>,
        logPath: String,
        statusPath: String,
    ): Int
}
