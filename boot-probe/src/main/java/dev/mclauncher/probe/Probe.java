package dev.mclauncher.probe;

/** Proves the JVM runs. Args: none, "exit <code>", or "throw". */
public final class Probe {
    public static void main(String[] args) {
        for (String key : new String[] {"java.version", "java.home", "os.name", "os.arch"}) {
            System.out.println("PROBE " + key + "=" + System.getProperty(key));
        }
        System.out.println("PROBE maxMemoryMB=" + Runtime.getRuntime().maxMemory() / (1024 * 1024));
        System.err.println("PROBE stderr works");
        if (args.length == 2 && args[0].equals("exit")) System.exit(Integer.parseInt(args[1]));
        if (args.length == 1 && args[0].equals("throw")) throw new RuntimeException("PROBE test exception");
        System.out.println("PROBE done");
    }
}
