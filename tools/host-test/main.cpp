// Desktop harness for jvm_boot.cpp.  Usage: host_test <javaHome> <jar> [args...]
#include <cstdio>
#include <cstdlib>
#include "jvm_boot.h"

int main(int argc, char** argv) {
    if (argc < 3) return 2;
    mcl::BootConfig c;
    c.javaHome = argv[1];
    c.classpath = argv[2];
    c.mainClass = "dev.mclauncher.probe.Probe";
    c.jvmArgs = {"-Xmx256m", "-Xrs"};
    for (int i = 3; i < argc; ++i) c.appArgs.emplace_back(argv[i]);
    c.log = [](const char* m) { fprintf(stderr, "[boot] %s\n", m); };
    c.onExit = [](int code) { fprintf(stderr, "[boot] exit hook: %d\n", code); fflush(nullptr); };
    const int result = mcl::runJvm(c);
    fprintf(stderr, "[boot] returned %d\n", result);
    return result == 0 ? 0 : 1;
}
