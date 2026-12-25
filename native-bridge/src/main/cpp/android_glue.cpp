// Android side: JNI entry point, stdout/stderr capture, exit status file.
#include <android/log.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <unistd.h>

#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

#include "jvm_boot.h"

namespace {

constexpr const char* kTag = "MCJVM";
std::string gStatusPath;
FILE* gLogFile = nullptr;
pthread_t gPump;
int gPipe[2] = {-1, -1};

void emit(const std::string& line) {
    __android_log_write(ANDROID_LOG_INFO, kTag, line.c_str());
    if (gLogFile) {
        fprintf(gLogFile, "%s\n", line.c_str());
        fflush(gLogFile);
    }
}

void bootLog(const char* message) { emit(std::string("[boot] ") + message); }

void* pump(void*) {
    char buffer[2048];
    std::string line;
    ssize_t n;
    while ((n = read(gPipe[0], buffer, sizeof buffer)) > 0) {
        for (ssize_t i = 0; i < n; ++i) {
            if (buffer[i] == '\n' || line.size() > 3000) {
                emit(line);
                line.clear();
            }
            if (buffer[i] != '\n') line += buffer[i];
        }
    }
    if (!line.empty()) emit(line);
    return nullptr;
}

bool startCapture() {
    if (pipe(gPipe) != 0) return false;
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    dup2(gPipe[1], STDOUT_FILENO);
    dup2(gPipe[1], STDERR_FILENO);
    close(gPipe[1]);
    return pthread_create(&gPump, nullptr, pump, nullptr) == 0;
}

void stopCapture() {
    fflush(stdout);
    // Replacing both write ends makes the pump see EOF; /dev/null keeps fds 1 and 2 occupied.
    const int sink = open("/dev/null", O_WRONLY);
    dup2(sink, STDOUT_FILENO);
    dup2(sink, STDERR_FILENO);
    close(sink);
    pthread_join(gPump, nullptr);
}

void writeStatus(const std::string& status) {
    if (FILE* f = fopen(gStatusPath.c_str(), "w")) {
        fputs(status.c_str(), f);
        fclose(f);
    }
}

void finishRun(int code) {
    stopCapture();
    emit("[boot] exit code " + std::to_string(code));
    writeStatus("exit:" + std::to_string(code));
}

std::string toString(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

std::vector<std::string> toStrings(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> out;
    const jsize count = env->GetArrayLength(array);
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        out.push_back(toString(env, item));
        env->DeleteLocalRef(item);
    }
    return out;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_dev_mclauncher_bridge_NativeJvm_run(JNIEnv* env, jobject, jstring javaHome,
                                         jobjectArray jvmArgs, jstring classpath,
                                         jstring mainClass, jobjectArray appArgs,
                                         jstring logPath, jstring statusPath) {
    mcl::BootConfig config;
    config.javaHome = toString(env, javaHome);
    config.jvmArgs = toStrings(env, jvmArgs);
    config.classpath = toString(env, classpath);
    config.mainClass = toString(env, mainClass);
    config.appArgs = toStrings(env, appArgs);
    config.onExit = finishRun;
    config.log = bootLog;

    gStatusPath = toString(env, statusPath);
    gLogFile = fopen(toString(env, logPath).c_str(), "w");
    writeStatus("running");
    setenv("JAVA_HOME", config.javaHome.c_str(), 1);
    // Minecraft and some mods use relative paths.
    if (const char* gameDir = getenv("MCL_GAME_DIR")) {
        if (chdir(gameDir) != 0) __android_log_write(ANDROID_LOG_WARN, kTag, "cannot enter the game folder");
    }
    if (!startCapture()) {
        writeStatus("exit:-1");
        return mcl::kBootFailed;
    }
    const int result = mcl::runJvm(config);
    finishRun(result);
    return result;
}
