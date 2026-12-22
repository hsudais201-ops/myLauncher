// Portable JVM bootstrap: no Android headers, so it can be tested on desktop Linux.
#pragma once
#include <string>
#include <vector>

namespace mcl {

struct BootConfig {
    std::string javaHome;
    std::vector<std::string> jvmArgs;
    std::string classpath;
    std::string mainClass;              // dot or slash form
    std::vector<std::string> appArgs;
    void (*onExit)(int) = nullptr;      // called on System.exit / VM abort, before the process dies
    void (*log)(const char*) = nullptr;
};

constexpr int kOk = 0;
constexpr int kUncaughtException = 1;
constexpr int kBootFailed = -1;

// Blocks until Java main() returns and all non-daemon threads finish.
// Only one JVM can ever be created per process.
int runJvm(const BootConfig& config);

}  // namespace mcl
