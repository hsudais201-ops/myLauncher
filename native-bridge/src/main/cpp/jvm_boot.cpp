#include "jvm_boot.h"

#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <unistd.h>

#include <algorithm>

namespace mcl {
namespace {

const BootConfig* gConfig = nullptr;

void logf(const std::string& message) {
    if (gConfig && gConfig->log) gConfig->log(message.c_str());
}

bool exists(const std::string& path) { return access(path.c_str(), R_OK) == 0; }

// Directory holding libjava.so; layout differs between Java 8 and 9+.
std::string findLibDir(const std::string& home) {
    for (const char* sub : {"/lib", "/lib/aarch64", "/jre/lib/aarch64", "/lib/arm", "/lib/amd64"}) {
        if (exists(home + sub + "/server/libjvm.so")) return home + sub;
    }
    return "";
}

void* preload(const std::string& path) {
    if (!exists(path)) return nullptr;
    void* handle = dlopen(path.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (!handle) logf(std::string("dlopen failed: ") + dlerror());
    else logf("loaded " + path);
    return handle;
}

void JNICALL exitHook(jint code) {
    if (gConfig && gConfig->onExit) gConfig->onExit(code);
}

void JNICALL abortHook() {
    if (gConfig && gConfig->onExit) gConfig->onExit(134);
}

int boot(const BootConfig& config) {
    const std::string libDir = findLibDir(config.javaHome);
    if (libDir.empty()) {
        logf("libjvm.so not found under " + config.javaHome);
        return kBootFailed;
    }

    // Order matters: Android's linker ignores LD_LIBRARY_PATH changes made at
    // runtime, so dependencies must already be loaded by the time they're needed.
    if (!preload(libDir + "/libjli.so")) preload(libDir + "/jli/libjli.so");
    void* jvmLib = preload(libDir + "/server/libjvm.so");
    if (!jvmLib) return kBootFailed;
    for (const char* name : {"libverify.so", "libjava.so", "libzip.so", "libjimage.so",
                             "libnet.so", "libnio.so"}) {
        preload(libDir + "/" + name);
    }

    // dlsym on this handle: ART exports a symbol with the same name.
    using CreateFn = jint (*)(JavaVM**, JNIEnv**, void*);
    auto create = reinterpret_cast<CreateFn>(dlsym(jvmLib, "JNI_CreateJavaVM"));
    if (!create) {
        logf("JNI_CreateJavaVM symbol missing");
        return kBootFailed;
    }

    std::vector<std::string> strings = config.jvmArgs;
    strings.push_back("-Djava.class.path=" + config.classpath);
    std::vector<JavaVMOption> options;
    for (auto& s : strings) options.push_back({const_cast<char*>(s.c_str()), nullptr});
    options.push_back({const_cast<char*>("exit"), reinterpret_cast<void*>(exitHook)});
    options.push_back({const_cast<char*>("abort"), reinterpret_cast<void*>(abortHook)});

    JavaVMInitArgs args{};
    args.version = JNI_VERSION_1_6;
    args.nOptions = static_cast<jint>(options.size());
    args.options = options.data();
    args.ignoreUnrecognized = JNI_FALSE;

    JavaVM* vm = nullptr;
    JNIEnv* env = nullptr;
    const jint rc = create(&vm, &env, &args);
    if (rc != JNI_OK) {
        logf("JNI_CreateJavaVM failed: " + std::to_string(rc));
        return kBootFailed;
    }
    logf("JVM created");

    int result = kOk;
    std::string name = config.mainClass;
    std::replace(name.begin(), name.end(), '.', '/');
    jclass mainClass = env->FindClass(name.c_str());
    jmethodID main = mainClass
        ? env->GetStaticMethodID(mainClass, "main", "([Ljava/lang/String;)V")
        : nullptr;
    if (main) {
        jclass stringClass = env->FindClass("java/lang/String");
        jobjectArray array = env->NewObjectArray(
            static_cast<jsize>(config.appArgs.size()), stringClass, nullptr);
        for (size_t i = 0; i < config.appArgs.size(); ++i) {
            jstring value = env->NewStringUTF(config.appArgs[i].c_str());
            env->SetObjectArrayElement(array, static_cast<jsize>(i), value);
            env->DeleteLocalRef(value);
        }
        env->CallStaticVoidMethod(mainClass, main, array);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();  // prints the stack trace to stderr
        result = main ? kUncaughtException : kBootFailed;
    }
    // Detach first so DestroyJavaVM waits for the other non-daemon threads.
    vm->DetachCurrentThread();
    vm->DestroyJavaVM();
    return result;
}

struct ThreadArgs {
    const BootConfig* config;
    int result;
};

void* threadMain(void* raw) {
    auto* args = static_cast<ThreadArgs*>(raw);
    args->result = boot(*args->config);
    return nullptr;
}

}  // namespace

int runJvm(const BootConfig& config) {
    gConfig = &config;
    // Fresh pthread: not attached to ART, and with a predictable, large stack.
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8 * 1024 * 1024);
    ThreadArgs args{&config, kBootFailed};
    pthread_t thread;
    const int err = pthread_create(&thread, &attr, threadMain, &args);
    pthread_attr_destroy(&attr);
    if (err != 0) return kBootFailed;
    pthread_join(thread, nullptr);
    return args.result;
}

}  // namespace mcl
