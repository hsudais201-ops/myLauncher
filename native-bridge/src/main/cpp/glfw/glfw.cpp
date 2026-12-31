// A GLFW 3.4 implementation for one full-screen surface, on EGL and OpenGL ES.
// Written for this project against the public GLFW header. LWJGL loads it as libglfw.so.
//
// Threads: the host (UI) thread only queues input and swaps the surface. Everything
// else, including all callbacks, happens on the game thread, as GLFW requires.
#define GLFW_INCLUDE_NONE
#define _GLFW_BUILD_DLL
#include <GLFW/glfw3.h>

#include <EGL/egl.h>
#include <dlfcn.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <deque>
#include <mutex>
#include <string>

#ifdef __ANDROID__
#include <android/native_window.h>
#endif

#include "host.h"

#define HOST extern "C" __attribute__((visibility("default")))

// The EGL functions in use: the system's, or those of a renderer that wraps EGL (LTW).
#define MCL_EGL_FUNCTIONS(X) \
    X(eglBindAPI) X(eglChooseConfig) X(eglCreateContext) X(eglCreatePbufferSurface) \
    X(eglCreateWindowSurface) X(eglDestroyContext) X(eglDestroySurface) X(eglGetDisplay) \
    X(eglGetProcAddress) X(eglInitialize) X(eglMakeCurrent) X(eglSwapBuffers) \
    X(eglSwapInterval) X(eglTerminate)

namespace {
struct Egl {
#define MCL_FIELD(name) decltype(&::name) name = &::name;
    MCL_EGL_FUNCTIONS(MCL_FIELD)
#undef MCL_FIELD
} gEgl;
bool gWrappedEgl = false;

// LTW gives desktop OpenGL only to programs that get their EGL functions from it.
bool wrapsEgl(const char* library) {
    const char* slash = std::strrchr(library, '/');
    return std::strcmp(slash ? slash + 1 : library, "libltw.so") == 0;
}

bool useEglFrom(const char* library) {
    void* handle = dlopen(library, RTLD_NOW | RTLD_LOCAL);
    if (!handle) return false;
    Egl egl;
#define MCL_LOAD(name)                                               \
    egl.name = reinterpret_cast<decltype(&::name)>(dlsym(handle, #name)); \
    if (!egl.name) return false;
    MCL_EGL_FUNCTIONS(MCL_LOAD)
#undef MCL_LOAD
    gEgl = egl;
    gWrappedEgl = true;
    return true;
}
}  // namespace

// Every call below goes through the table.
#define eglBindAPI gEgl.eglBindAPI
#define eglChooseConfig gEgl.eglChooseConfig
#define eglCreateContext gEgl.eglCreateContext
#define eglCreatePbufferSurface gEgl.eglCreatePbufferSurface
#define eglCreateWindowSurface gEgl.eglCreateWindowSurface
#define eglDestroyContext gEgl.eglDestroyContext
#define eglDestroySurface gEgl.eglDestroySurface
#define eglGetDisplay gEgl.eglGetDisplay
#define eglGetProcAddress gEgl.eglGetProcAddress
#define eglInitialize gEgl.eglInitialize
#define eglMakeCurrent gEgl.eglMakeCurrent
#define eglSwapBuffers gEgl.eglSwapBuffers
#define eglSwapInterval gEgl.eglSwapInterval
#define eglTerminate gEgl.eglTerminate

struct GLFWmonitor {
    void* user = nullptr;
};
struct GLFWcursor {
    int unused;
};

struct GLFWwindow {
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    void* native = nullptr;  // the ANativeWindow behind surface; we hold a reference
    unsigned generation = 0;
    int width = 0, height = 0;
    int shouldClose = 0;
    void* user = nullptr;
    std::string title;
    char keys[GLFW_KEY_LAST + 1] = {};
    char buttons[GLFW_MOUSE_BUTTON_LAST + 1] = {};
    double cursorX = 0, cursorY = 0;
    int cursorMode = GLFW_CURSOR_NORMAL;
    int stickyKeys = 0, stickyButtons = 0, lockMods = 0, rawMotion = 0;

    GLFWkeyfun key = nullptr;
    GLFWcharfun character = nullptr;
    GLFWcharmodsfun charMods = nullptr;
    GLFWmousebuttonfun mouseButton = nullptr;
    GLFWcursorposfun cursorPos = nullptr;
    GLFWcursorenterfun cursorEnter = nullptr;
    GLFWscrollfun scroll = nullptr;
    GLFWdropfun drop = nullptr;
    GLFWwindowposfun pos = nullptr;
    GLFWwindowsizefun size = nullptr;
    GLFWwindowclosefun close = nullptr;
    GLFWwindowrefreshfun refresh = nullptr;
    GLFWwindowfocusfun focus = nullptr;
    GLFWwindowiconifyfun iconify = nullptr;
    GLFWwindowmaximizefun maximize = nullptr;
    GLFWframebuffersizefun framebuffer = nullptr;
    GLFWwindowcontentscalefun contentScale = nullptr;
};

namespace {

constexpr int kEs3Bit = 0x40;  // EGL_OPENGL_ES3_BIT
constexpr size_t kMaxQueued = 1024;

enum class Type { Key, Text, Button, Cursor, Delta, Scroll, Close, Resize, Focus };
struct Event {
    Type type;
    int a = 0, b = 0;
    double x = 0, y = 0;
};

// Shared with the host thread, guarded by gMutex.
std::mutex gMutex;
std::condition_variable gCondition;
std::deque<Event> gEvents;
void* gNative = nullptr;
int gWidth = 0, gHeight = 0;
unsigned gGeneration = 1;
bool gWake = false;
std::atomic<bool> gGrabbed{false};

// Game thread only.
bool gInitialized = false;
EGLDisplay gDisplay = EGL_NO_DISPLAY;
EGLConfig gConfig = nullptr;
GLFWwindow* gWindow = nullptr;
thread_local GLFWwindow* tCurrent = nullptr;
thread_local int tError = GLFW_NO_ERROR;
thread_local char tErrorText[128] = "";
GLFWerrorfun gErrorCallback = nullptr;
GLFWmonitorfun gMonitorCallback = nullptr;
GLFWjoystickfun gJoystickCallback = nullptr;
GLFWmonitor gMonitor;
GLFWmonitor* gMonitors[] = {&gMonitor};
GLFWvidmode gVideoMode = {};
std::string gClipboard;
double gTimeBase = 0;
void* gJoystickUser[GLFW_JOYSTICK_LAST + 1] = {};

void fail(int code, const char* message) {
    tError = code;
    std::snprintf(tErrorText, sizeof tErrorText, "%s", message);
    if (gErrorCallback) gErrorCallback(code, tErrorText);
}

double monotonic() {
    timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    return now.tv_sec + now.tv_nsec * 1e-9;
}

void acquire(void* native) {
#ifdef __ANDROID__
    if (native) ANativeWindow_acquire(static_cast<ANativeWindow*>(native));
#else
    (void)native;
#endif
}

void release(void* native) {
#ifdef __ANDROID__
    if (native) ANativeWindow_release(static_cast<ANativeWindow*>(native));
#else
    (void)native;
#endif
}

EGLSurface createSurface(void* native, int width, int height) {
#ifdef __ANDROID__
    if (native) {
        return eglCreateWindowSurface(gDisplay, gConfig, static_cast<ANativeWindow*>(native), nullptr);
    }
    width = height = 1;  // keeps the context usable while the app is in the background
#else
    if (!native) width = height = 1;  // the desktop test has no real windows
#endif
    const EGLint attributes[] = {EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE};
    return eglCreatePbufferSurface(gDisplay, gConfig, attributes);
}

// Follows the host surface: Android destroys and recreates it when the app is backgrounded.
void syncSurface(GLFWwindow* window) {
    void* native;
    int width, height;
    unsigned generation;
    {
        std::lock_guard<std::mutex> lock(gMutex);
        if (window->generation == gGeneration) return;
        generation = gGeneration;
        native = gNative;
        width = gWidth;
        height = gHeight;
        acquire(native);
    }
    const bool current = tCurrent == window;
    if (current) eglMakeCurrent(gDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (window->surface != EGL_NO_SURFACE) eglDestroySurface(gDisplay, window->surface);
    release(window->native);
    window->native = native;
    window->generation = generation;
    window->surface = createSurface(native, width, height);
    if (window->surface == EGL_NO_SURFACE) fail(GLFW_PLATFORM_ERROR, "Cannot create the EGL surface");
    else if (current) eglMakeCurrent(gDisplay, window->surface, window->surface, window->context);
}

void push(const Event& event) {
    std::lock_guard<std::mutex> lock(gMutex);
    // Only the latest position matters, and movement adds up.
    if (!gEvents.empty() && gEvents.back().type == event.type) {
        if (event.type == Type::Cursor) {
            gEvents.back() = event;
            return;
        }
        if (event.type == Type::Delta) {
            gEvents.back().x += event.x;
            gEvents.back().y += event.y;
            return;
        }
    }
    // A game that stopped polling must not grow the queue without limit.
    if (gEvents.size() >= kMaxQueued) gEvents.pop_front();
    gEvents.push_back(event);
    gCondition.notify_all();
}

int modifiers(const GLFWwindow* w) {
    int mods = 0;
    if (w->keys[GLFW_KEY_LEFT_SHIFT] == GLFW_PRESS || w->keys[GLFW_KEY_RIGHT_SHIFT] == GLFW_PRESS) mods |= GLFW_MOD_SHIFT;
    if (w->keys[GLFW_KEY_LEFT_CONTROL] == GLFW_PRESS || w->keys[GLFW_KEY_RIGHT_CONTROL] == GLFW_PRESS) mods |= GLFW_MOD_CONTROL;
    if (w->keys[GLFW_KEY_LEFT_ALT] == GLFW_PRESS || w->keys[GLFW_KEY_RIGHT_ALT] == GLFW_PRESS) mods |= GLFW_MOD_ALT;
    if (w->keys[GLFW_KEY_LEFT_SUPER] == GLFW_PRESS || w->keys[GLFW_KEY_RIGHT_SUPER] == GLFW_PRESS) mods |= GLFW_MOD_SUPER;
    return mods;
}

// GLFW's sticky mode keeps a released key "pressed" until the game has asked once.
constexpr char kStuck = 3;

void dispatch(const Event& e) {
    GLFWwindow* w = gWindow;
    if (!w) return;
    switch (e.type) {
        case Type::Key: {
            if (e.a < 0 || e.a > GLFW_KEY_LAST) return;
            const bool wasDown = w->keys[e.a] == GLFW_PRESS;
            if (!e.b && !wasDown) return;
            const int action = e.b ? (wasDown ? GLFW_REPEAT : GLFW_PRESS) : GLFW_RELEASE;
            w->keys[e.a] = e.b ? GLFW_PRESS : (w->stickyKeys ? kStuck : GLFW_RELEASE);
            if (w->key) w->key(w, e.a, e.a, action, modifiers(w));
            break;
        }
        case Type::Text:
            if (w->character) w->character(w, static_cast<unsigned>(e.a));
            if (w->charMods) w->charMods(w, static_cast<unsigned>(e.a), modifiers(w));
            break;
        case Type::Button: {
            if (e.a < 0 || e.a > GLFW_MOUSE_BUTTON_LAST) return;
            if ((w->buttons[e.a] == GLFW_PRESS) == (e.b != 0)) return;
            w->buttons[e.a] = e.b ? GLFW_PRESS : (w->stickyButtons ? kStuck : GLFW_RELEASE);
            if (w->mouseButton) w->mouseButton(w, e.a, e.b ? GLFW_PRESS : GLFW_RELEASE, modifiers(w));
            break;
        }
        case Type::Cursor:
            // While the cursor is captured only relative movement counts.
            if (w->cursorMode == GLFW_CURSOR_DISABLED) return;
            w->cursorX = e.x;
            w->cursorY = e.y;
            if (w->cursorPos) w->cursorPos(w, w->cursorX, w->cursorY);
            break;
        case Type::Delta:
            w->cursorX += e.x;
            w->cursorY += e.y;
            if (w->cursorPos) w->cursorPos(w, w->cursorX, w->cursorY);
            break;
        case Type::Scroll:
            if (w->scroll) w->scroll(w, e.x, e.y);
            break;
        case Type::Close:
            w->shouldClose = GLFW_TRUE;
            if (w->close) w->close(w);
            break;
        case Type::Resize:
            w->width = e.a;
            w->height = e.b;
            gVideoMode.width = e.a;
            gVideoMode.height = e.b;
            if (w->size) w->size(w, e.a, e.b);
            if (w->framebuffer) w->framebuffer(w, e.a, e.b);
            if (w->refresh) w->refresh(w);
            break;
        case Type::Focus:
            if (w->focus) w->focus(w, e.a);
            break;
    }
}

void processEvents() {
    if (tCurrent) syncSurface(tCurrent);
    std::deque<Event> events;
    {
        std::lock_guard<std::mutex> lock(gMutex);
        events.swap(gEvents);
        gWake = false;
    }
    for (const Event& event : events) dispatch(event);
}

bool initialized() {
    if (!gInitialized) fail(GLFW_NOT_INITIALIZED, "GLFW is not initialized");
    return gInitialized;
}

}  // namespace

// ---- Host side -------------------------------------------------------------------

HOST void mclSetSurface(void* native, int width, int height) {
    bool resized = false, focusChanged = false;
    {
        std::lock_guard<std::mutex> lock(gMutex);
        if (native != gNative) {
            focusChanged = (native == nullptr) != (gNative == nullptr);
            acquire(native);
            release(gNative);
            gNative = native;
            ++gGeneration;
        }
        if (native && (width != gWidth || height != gHeight)) {
            gWidth = width;
            gHeight = height;
            resized = true;
#ifndef __ANDROID__
            ++gGeneration;  // a pbuffer cannot resize itself
#endif
        }
        gCondition.notify_all();
    }
    if (focusChanged) push({Type::Focus, native ? 1 : 0});
    if (resized) push({Type::Resize, width, height});
}

HOST void mclKey(int key, int down) { push({Type::Key, key, down}); }
HOST void mclText(unsigned int codepoint) { push({Type::Text, static_cast<int>(codepoint)}); }
HOST void mclMouseButton(int button, int down) { push({Type::Button, button, down}); }
HOST void mclCursorPos(double x, double y) { push({Type::Cursor, 0, 0, x, y}); }
HOST void mclCursorDelta(double dx, double dy) { push({Type::Delta, 0, 0, dx, dy}); }
HOST void mclScroll(double dx, double dy) { push({Type::Scroll, 0, 0, dx, dy}); }
HOST void mclRequestClose(void) { push({Type::Close}); }
HOST int mclCursorGrabbed(void) { return gGrabbed ? 1 : 0; }
static std::atomic<int> gFrames{0};
HOST int mclFrameCount(void) { return gFrames; }

// ---- GLFW: library ---------------------------------------------------------------

GLFWAPI int glfwInit(void) {
    if (gInitialized) return GLFW_TRUE;
    // GL4ES probes the hardware when it is loaded: it unbinds the current context and
    // terminates the EGL display. So load it first, before we initialize EGL.
    if (const char* library = std::getenv("MCL_GL_LIBRARY")) {
        if (wrapsEgl(library)) {
            if (!useEglFrom(library)) {
                fail(GLFW_PLATFORM_ERROR, "Cannot use the renderer's EGL functions");
                return GLFW_FALSE;
            }
        } else if (!dlopen(library, RTLD_NOW | RTLD_GLOBAL)) {
            fail(GLFW_PLATFORM_ERROR, dlerror());
        }
    }
    gDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (gDisplay == EGL_NO_DISPLAY || !eglInitialize(gDisplay, nullptr, nullptr)) {
        fail(GLFW_PLATFORM_ERROR, "Cannot initialize EGL");
        return GLFW_FALSE;
    }
#ifndef __ANDROID__
    // Lets a desktop program that cannot call mclSetSurface (the Java test) get a window.
    if (const char* size = std::getenv("MCL_HOST_SURFACE")) {
        int width = 0, height = 0;
        static int surface;
        if (std::sscanf(size, "%dx%d", &width, &height) == 2) mclSetSurface(&surface, width, height);
    }
#endif
    gTimeBase = monotonic();
    gInitialized = true;
    return GLFW_TRUE;
}

GLFWAPI void glfwTerminate(void) {
    if (!gInitialized) return;
    if (gWindow) glfwDestroyWindow(gWindow);
    eglTerminate(gDisplay);
    gDisplay = EGL_NO_DISPLAY;
    gInitialized = false;
    gGrabbed = false;
    std::lock_guard<std::mutex> lock(gMutex);
    gEvents.clear();
}

GLFWAPI void glfwInitHint(int, int) {}
GLFWAPI void glfwInitAllocator(const GLFWallocator*) {}

GLFWAPI void glfwGetVersion(int* major, int* minor, int* rev) {
    if (major) *major = GLFW_VERSION_MAJOR;
    if (minor) *minor = GLFW_VERSION_MINOR;
    if (rev) *rev = GLFW_VERSION_REVISION;
}
GLFWAPI const char* glfwGetVersionString(void) { return "3.4.0 mclauncher EGL"; }

GLFWAPI int glfwGetError(const char** description) {
    const int code = tError;
    if (description) *description = code == GLFW_NO_ERROR ? nullptr : tErrorText;
    tError = GLFW_NO_ERROR;
    return code;
}
GLFWAPI GLFWerrorfun glfwSetErrorCallback(GLFWerrorfun callback) {
    GLFWerrorfun old = gErrorCallback;
    gErrorCallback = callback;
    return old;
}

// Games know only the desktop platforms. X11 is the least surprising answer.
GLFWAPI int glfwGetPlatform(void) { return GLFW_PLATFORM_X11; }
GLFWAPI int glfwPlatformSupported(int platform) { return platform == GLFW_PLATFORM_X11; }

// ---- GLFW: the one monitor ---------------------------------------------------------

GLFWAPI GLFWmonitor** glfwGetMonitors(int* count) {
    *count = 1;
    return gMonitors;
}
GLFWAPI GLFWmonitor* glfwGetPrimaryMonitor(void) { return &gMonitor; }
GLFWAPI void glfwGetMonitorPos(GLFWmonitor*, int* x, int* y) {
    if (x) *x = 0;
    if (y) *y = 0;
}
GLFWAPI const GLFWvidmode* glfwGetVideoMode(GLFWmonitor*) {
    {
        std::lock_guard<std::mutex> lock(gMutex);
        gVideoMode.width = gWidth > 0 ? gWidth : 1280;
        gVideoMode.height = gHeight > 0 ? gHeight : 720;
    }
    gVideoMode.redBits = gVideoMode.greenBits = gVideoMode.blueBits = 8;
    gVideoMode.refreshRate = 60;
    return &gVideoMode;
}
GLFWAPI const GLFWvidmode* glfwGetVideoModes(GLFWmonitor* monitor, int* count) {
    *count = 1;
    return glfwGetVideoMode(monitor);
}
GLFWAPI void glfwGetMonitorWorkarea(GLFWmonitor* monitor, int* x, int* y, int* width, int* height) {
    const GLFWvidmode* mode = glfwGetVideoMode(monitor);
    glfwGetMonitorPos(monitor, x, y);
    if (width) *width = mode->width;
    if (height) *height = mode->height;
}
GLFWAPI void glfwGetMonitorPhysicalSize(GLFWmonitor*, int* widthMM, int* heightMM) {
    if (widthMM) *widthMM = 140;
    if (heightMM) *heightMM = 70;
}
GLFWAPI void glfwGetMonitorContentScale(GLFWmonitor*, float* x, float* y) {
    if (x) *x = 1;
    if (y) *y = 1;
}
GLFWAPI const char* glfwGetMonitorName(GLFWmonitor*) { return "Android display"; }
GLFWAPI void glfwSetMonitorUserPointer(GLFWmonitor*, void* pointer) { gMonitor.user = pointer; }
GLFWAPI void* glfwGetMonitorUserPointer(GLFWmonitor*) { return gMonitor.user; }
GLFWAPI GLFWmonitorfun glfwSetMonitorCallback(GLFWmonitorfun callback) {
    GLFWmonitorfun old = gMonitorCallback;
    gMonitorCallback = callback;
    return old;
}
GLFWAPI void glfwSetGamma(GLFWmonitor*, float) {}
GLFWAPI const GLFWgammaramp* glfwGetGammaRamp(GLFWmonitor*) { return nullptr; }
GLFWAPI void glfwSetGammaRamp(GLFWmonitor*, const GLFWgammaramp*) {}

// ---- GLFW: window ------------------------------------------------------------------

// The surface format and context version are fixed, so hints have no effect.
GLFWAPI void glfwDefaultWindowHints(void) {}
GLFWAPI void glfwWindowHint(int, int) {}
GLFWAPI void glfwWindowHintString(int, const char*) {}

GLFWAPI GLFWwindow* glfwCreateWindow(int, int, const char* title, GLFWmonitor*, GLFWwindow*) {
    if (!initialized()) return nullptr;
    if (gWindow) {
        fail(GLFW_PLATFORM_ERROR, "Only one window is supported");
        return nullptr;
    }
    int width, height;
    {
        std::unique_lock<std::mutex> lock(gMutex);
        if (!gCondition.wait_for(lock, std::chrono::seconds(10), [] { return gNative != nullptr; })) {
            lock.unlock();
            fail(GLFW_PLATFORM_ERROR, "No Android surface appeared");
            return nullptr;
        }
        width = gWidth;
        height = gHeight;
    }
#ifdef __ANDROID__
    const EGLint surfaces = EGL_WINDOW_BIT | EGL_PBUFFER_BIT;
#else
    const EGLint surfaces = EGL_PBUFFER_BIT;
#endif
    const EGLint attributes[] = {
        EGL_SURFACE_TYPE, surfaces, EGL_RENDERABLE_TYPE, kEs3Bit,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE};
    EGLint found = 0;
    eglBindAPI(EGL_OPENGL_ES_API);
    if (!eglChooseConfig(gDisplay, attributes, &gConfig, 1, &found) || found == 0) {
        fail(GLFW_FORMAT_UNAVAILABLE, "No suitable EGL config");
        return nullptr;
    }
    const EGLint es3[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    // LTW is asked for desktop OpenGL 3.2 core, and makes the ES context itself.
    const EGLint core32[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 2,
                             EGL_CONTEXT_OPENGL_PROFILE_MASK, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT, EGL_NONE};
    const EGLint* version = gWrappedEgl ? core32 : es3;
    auto* window = new GLFWwindow();
    window->context = eglCreateContext(gDisplay, gConfig, EGL_NO_CONTEXT, version);
    if (window->context == EGL_NO_CONTEXT) {
        delete window;
        fail(GLFW_VERSION_UNAVAILABLE, "Cannot create an OpenGL ES 3 context");
        return nullptr;
    }
    window->width = width;
    window->height = height;
    window->title = title ? title : "";
    gWindow = window;
    syncSurface(window);
    return window;
}

GLFWAPI void glfwDestroyWindow(GLFWwindow* window) {
    if (!window) return;
    if (tCurrent == window) glfwMakeContextCurrent(nullptr);
    if (window->surface != EGL_NO_SURFACE) eglDestroySurface(gDisplay, window->surface);
    eglDestroyContext(gDisplay, window->context);
    release(window->native);
    if (gWindow == window) gWindow = nullptr;
    gGrabbed = false;
    delete window;
}

GLFWAPI int glfwWindowShouldClose(GLFWwindow* w) { return w->shouldClose; }
GLFWAPI void glfwSetWindowShouldClose(GLFWwindow* w, int value) { w->shouldClose = value; }
GLFWAPI const char* glfwGetWindowTitle(GLFWwindow* w) { return w->title.c_str(); }
GLFWAPI void glfwSetWindowTitle(GLFWwindow* w, const char* title) { w->title = title ? title : ""; }
GLFWAPI void glfwSetWindowIcon(GLFWwindow*, int, const GLFWimage*) {}
GLFWAPI void glfwGetWindowPos(GLFWwindow*, int* x, int* y) {
    if (x) *x = 0;
    if (y) *y = 0;
}
GLFWAPI void glfwSetWindowPos(GLFWwindow*, int, int) {}
GLFWAPI void glfwGetWindowSize(GLFWwindow* w, int* width, int* height) {
    if (width) *width = w->width;
    if (height) *height = w->height;
}
GLFWAPI void glfwGetFramebufferSize(GLFWwindow* w, int* width, int* height) {
    glfwGetWindowSize(w, width, height);
}
// The window is always the whole surface, so these requests are ignored.
GLFWAPI void glfwSetWindowSizeLimits(GLFWwindow*, int, int, int, int) {}
GLFWAPI void glfwSetWindowAspectRatio(GLFWwindow*, int, int) {}
GLFWAPI void glfwSetWindowSize(GLFWwindow*, int, int) {}
GLFWAPI void glfwGetWindowFrameSize(GLFWwindow*, int* left, int* top, int* right, int* bottom) {
    if (left) *left = 0;
    if (top) *top = 0;
    if (right) *right = 0;
    if (bottom) *bottom = 0;
}
GLFWAPI void glfwGetWindowContentScale(GLFWwindow*, float* x, float* y) {
    glfwGetMonitorContentScale(&gMonitor, x, y);
}
GLFWAPI float glfwGetWindowOpacity(GLFWwindow*) { return 1; }
GLFWAPI void glfwSetWindowOpacity(GLFWwindow*, float) {}
GLFWAPI void glfwIconifyWindow(GLFWwindow*) {}
GLFWAPI void glfwRestoreWindow(GLFWwindow*) {}
GLFWAPI void glfwMaximizeWindow(GLFWwindow*) {}
GLFWAPI void glfwShowWindow(GLFWwindow*) {}
GLFWAPI void glfwHideWindow(GLFWwindow*) {}
GLFWAPI void glfwFocusWindow(GLFWwindow*) {}
GLFWAPI void glfwRequestWindowAttention(GLFWwindow*) {}
GLFWAPI GLFWmonitor* glfwGetWindowMonitor(GLFWwindow*) { return &gMonitor; }
GLFWAPI void glfwSetWindowMonitor(GLFWwindow*, GLFWmonitor*, int, int, int, int, int) {}

GLFWAPI int glfwGetWindowAttrib(GLFWwindow*, int attrib) {
    std::lock_guard<std::mutex> lock(gMutex);
    switch (attrib) {
        case GLFW_FOCUSED:
        case GLFW_HOVERED:
        case GLFW_VISIBLE: return gNative != nullptr;
        case GLFW_MAXIMIZED: return GLFW_TRUE;
        case GLFW_CLIENT_API: return GLFW_OPENGL_ES_API;
        case GLFW_CONTEXT_CREATION_API: return GLFW_EGL_CONTEXT_API;
        case GLFW_CONTEXT_VERSION_MAJOR: return 3;
        default: return 0;
    }
}
GLFWAPI void glfwSetWindowAttrib(GLFWwindow*, int, int) {}
GLFWAPI void glfwSetWindowUserPointer(GLFWwindow* w, void* pointer) { w->user = pointer; }
GLFWAPI void* glfwGetWindowUserPointer(GLFWwindow* w) { return w->user; }

#define CALLBACK_SETTER(function, type, field)              \
    GLFWAPI type function(GLFWwindow* w, type callback) {   \
        type old = w->field;                                \
        w->field = callback;                                \
        return old;                                         \
    }
CALLBACK_SETTER(glfwSetKeyCallback, GLFWkeyfun, key)
CALLBACK_SETTER(glfwSetCharCallback, GLFWcharfun, character)
CALLBACK_SETTER(glfwSetCharModsCallback, GLFWcharmodsfun, charMods)
CALLBACK_SETTER(glfwSetMouseButtonCallback, GLFWmousebuttonfun, mouseButton)
CALLBACK_SETTER(glfwSetCursorPosCallback, GLFWcursorposfun, cursorPos)
CALLBACK_SETTER(glfwSetCursorEnterCallback, GLFWcursorenterfun, cursorEnter)
CALLBACK_SETTER(glfwSetScrollCallback, GLFWscrollfun, scroll)
CALLBACK_SETTER(glfwSetDropCallback, GLFWdropfun, drop)
CALLBACK_SETTER(glfwSetWindowPosCallback, GLFWwindowposfun, pos)
CALLBACK_SETTER(glfwSetWindowSizeCallback, GLFWwindowsizefun, size)
CALLBACK_SETTER(glfwSetWindowCloseCallback, GLFWwindowclosefun, close)
CALLBACK_SETTER(glfwSetWindowRefreshCallback, GLFWwindowrefreshfun, refresh)
CALLBACK_SETTER(glfwSetWindowFocusCallback, GLFWwindowfocusfun, focus)
CALLBACK_SETTER(glfwSetWindowIconifyCallback, GLFWwindowiconifyfun, iconify)
CALLBACK_SETTER(glfwSetWindowMaximizeCallback, GLFWwindowmaximizefun, maximize)
CALLBACK_SETTER(glfwSetFramebufferSizeCallback, GLFWframebuffersizefun, framebuffer)
CALLBACK_SETTER(glfwSetWindowContentScaleCallback, GLFWwindowcontentscalefun, contentScale)

// ---- GLFW: events and input ----------------------------------------------------------

GLFWAPI void glfwPollEvents(void) {
    if (initialized()) processEvents();
}
GLFWAPI void glfwWaitEventsTimeout(double timeout) {
    if (!initialized()) return;
    {
        std::unique_lock<std::mutex> lock(gMutex);
        gCondition.wait_for(lock, std::chrono::duration<double>(timeout),
                            [] { return !gEvents.empty() || gWake; });
    }
    processEvents();
}
GLFWAPI void glfwWaitEvents(void) {
    if (!initialized()) return;
    {
        std::unique_lock<std::mutex> lock(gMutex);
        gCondition.wait(lock, [] { return !gEvents.empty() || gWake; });
    }
    processEvents();
}
GLFWAPI void glfwPostEmptyEvent(void) {
    std::lock_guard<std::mutex> lock(gMutex);
    gWake = true;
    gCondition.notify_all();
}

GLFWAPI int glfwGetInputMode(GLFWwindow* w, int mode) {
    switch (mode) {
        case GLFW_CURSOR: return w->cursorMode;
        case GLFW_STICKY_KEYS: return w->stickyKeys;
        case GLFW_STICKY_MOUSE_BUTTONS: return w->stickyButtons;
        case GLFW_LOCK_KEY_MODS: return w->lockMods;
        case GLFW_RAW_MOUSE_MOTION: return w->rawMotion;
        default: return 0;
    }
}
GLFWAPI void glfwSetInputMode(GLFWwindow* w, int mode, int value) {
    switch (mode) {
        case GLFW_CURSOR:
            w->cursorMode = value;
            gGrabbed = value == GLFW_CURSOR_DISABLED;
            break;
        case GLFW_STICKY_KEYS: w->stickyKeys = value; break;
        case GLFW_STICKY_MOUSE_BUTTONS: w->stickyButtons = value; break;
        case GLFW_LOCK_KEY_MODS: w->lockMods = value; break;
        case GLFW_RAW_MOUSE_MOTION: w->rawMotion = value; break;
        default: fail(GLFW_INVALID_ENUM, "Unknown input mode");
    }
}
GLFWAPI int glfwRawMouseMotionSupported(void) { return GLFW_TRUE; }

GLFWAPI const char* glfwGetKeyName(int key, int scancode) {
    if (key == GLFW_KEY_UNKNOWN) key = scancode;
    // Printable keys only, as in desktop GLFW. Their codes are their ASCII characters.
    if (key <= GLFW_KEY_SPACE || key > GLFW_KEY_GRAVE_ACCENT) return nullptr;
    thread_local char name[2];
    name[0] = static_cast<char>(key >= 'A' && key <= 'Z' ? key - 'A' + 'a' : key);
    name[1] = '\0';
    return name;
}
GLFWAPI int glfwGetKeyScancode(int key) { return key >= GLFW_KEY_SPACE && key <= GLFW_KEY_LAST ? key : -1; }

GLFWAPI int glfwGetKey(GLFWwindow* w, int key) {
    if (key < 0 || key > GLFW_KEY_LAST) return GLFW_RELEASE;
    if (w->keys[key] == kStuck) {
        w->keys[key] = GLFW_RELEASE;
        return GLFW_PRESS;
    }
    return w->keys[key];
}
GLFWAPI int glfwGetMouseButton(GLFWwindow* w, int button) {
    if (button < 0 || button > GLFW_MOUSE_BUTTON_LAST) return GLFW_RELEASE;
    if (w->buttons[button] == kStuck) {
        w->buttons[button] = GLFW_RELEASE;
        return GLFW_PRESS;
    }
    return w->buttons[button];
}
GLFWAPI void glfwGetCursorPos(GLFWwindow* w, double* x, double* y) {
    if (x) *x = w->cursorX;
    if (y) *y = w->cursorY;
}
GLFWAPI void glfwSetCursorPos(GLFWwindow* w, double x, double y) {
    w->cursorX = x;
    w->cursorY = y;
}
// There is no pointer image to change, but games expect non-null cursors.
GLFWAPI GLFWcursor* glfwCreateCursor(const GLFWimage*, int, int) { return new GLFWcursor(); }
GLFWAPI GLFWcursor* glfwCreateStandardCursor(int) { return new GLFWcursor(); }
GLFWAPI void glfwDestroyCursor(GLFWcursor* cursor) { delete cursor; }
GLFWAPI void glfwSetCursor(GLFWwindow*, GLFWcursor*) {}

// Gamepads will be translated to keys and mouse on the host side, so none are reported here.
GLFWAPI int glfwJoystickPresent(int) { return GLFW_FALSE; }
GLFWAPI const float* glfwGetJoystickAxes(int, int* count) {
    *count = 0;
    return nullptr;
}
GLFWAPI const unsigned char* glfwGetJoystickButtons(int, int* count) {
    *count = 0;
    return nullptr;
}
GLFWAPI const unsigned char* glfwGetJoystickHats(int, int* count) {
    *count = 0;
    return nullptr;
}
GLFWAPI const char* glfwGetJoystickName(int) { return nullptr; }
GLFWAPI const char* glfwGetJoystickGUID(int) { return nullptr; }
GLFWAPI void glfwSetJoystickUserPointer(int jid, void* pointer) {
    if (jid >= 0 && jid <= GLFW_JOYSTICK_LAST) gJoystickUser[jid] = pointer;
}
GLFWAPI void* glfwGetJoystickUserPointer(int jid) {
    return jid >= 0 && jid <= GLFW_JOYSTICK_LAST ? gJoystickUser[jid] : nullptr;
}
GLFWAPI int glfwJoystickIsGamepad(int) { return GLFW_FALSE; }
GLFWAPI GLFWjoystickfun glfwSetJoystickCallback(GLFWjoystickfun callback) {
    GLFWjoystickfun old = gJoystickCallback;
    gJoystickCallback = callback;
    return old;
}
GLFWAPI int glfwUpdateGamepadMappings(const char*) { return GLFW_TRUE; }
GLFWAPI const char* glfwGetGamepadName(int) { return nullptr; }
GLFWAPI int glfwGetGamepadState(int, GLFWgamepadstate*) { return GLFW_FALSE; }

// In-process only for now; the Android clipboard is not connected yet.
GLFWAPI void glfwSetClipboardString(GLFWwindow*, const char* string) { gClipboard = string ? string : ""; }
GLFWAPI const char* glfwGetClipboardString(GLFWwindow*) { return gClipboard.c_str(); }

GLFWAPI double glfwGetTime(void) { return monotonic() - gTimeBase; }
GLFWAPI void glfwSetTime(double time) { gTimeBase = monotonic() - time; }
GLFWAPI uint64_t glfwGetTimerValue(void) { return static_cast<uint64_t>(monotonic() * 1e9); }
GLFWAPI uint64_t glfwGetTimerFrequency(void) { return 1000000000; }

// ---- GLFW: context -------------------------------------------------------------------

GLFWAPI void glfwMakeContextCurrent(GLFWwindow* window) {
    if (!initialized()) return;
    if (!window) {
        eglMakeCurrent(gDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        tCurrent = nullptr;
        return;
    }
    syncSurface(window);
    if (!eglMakeCurrent(gDisplay, window->surface, window->surface, window->context)) {
        fail(GLFW_PLATFORM_ERROR, "eglMakeCurrent failed");
        return;
    }
    tCurrent = window;
}
GLFWAPI GLFWwindow* glfwGetCurrentContext(void) { return tCurrent; }
GLFWAPI void glfwSwapBuffers(GLFWwindow* window) {
    if (!initialized()) return;
    syncSurface(window);
    eglSwapBuffers(gDisplay, window->surface);  // fails harmlessly if the surface just vanished
    ++gFrames;
}
GLFWAPI void glfwSwapInterval(int interval) {
    if (initialized()) eglSwapInterval(gDisplay, interval);
}

GLFWAPI GLFWglproc glfwGetProcAddress(const char* name) {
    if (auto found = eglGetProcAddress(name)) return reinterpret_cast<GLFWglproc>(found);
    static void* gles = dlopen("libGLESv2.so", RTLD_NOW);
    if (!gles) gles = dlopen("libGLESv2.so.2", RTLD_NOW);
    return gles ? reinterpret_cast<GLFWglproc>(dlsym(gles, name)) : nullptr;
}

GLFWAPI int glfwExtensionSupported(const char* extension) {
    using GetString = const unsigned char* (*)(unsigned);
    auto getString = reinterpret_cast<GetString>(glfwGetProcAddress("glGetString"));
    if (!tCurrent || !getString || !extension || !*extension) return GLFW_FALSE;
    const char* all = reinterpret_cast<const char*>(getString(0x1F03));  // GL_EXTENSIONS
    const size_t length = std::strlen(extension);
    for (const char* at = all; at && (at = std::strstr(at, extension)); at += length) {
        const bool starts = at == all || at[-1] == ' ';
        if (starts && (at[length] == ' ' || at[length] == '\0')) return GLFW_TRUE;
    }
    return GLFW_FALSE;
}

// ---- Vulkan: not supported. The symbols exist because LWJGL looks them up. -----------

GLFWAPI int glfwVulkanSupported(void) { return GLFW_FALSE; }
GLFWAPI const char** glfwGetRequiredInstanceExtensions(uint32_t* count) {
    *count = 0;
    return nullptr;
}
extern "C" {
HOST void glfwInitVulkanLoader(void*) {}
HOST void* glfwGetInstanceProcAddress(void*, const char*) { return nullptr; }
HOST int glfwGetPhysicalDevicePresentationSupport(void*, void*, uint32_t) { return GLFW_FALSE; }
HOST int glfwCreateWindowSurface(void*, GLFWwindow*, const void*, void*) { return -7; }  // VK_ERROR_EXTENSION_NOT_PRESENT
}

// ---- On-screen text composition (IME): the functions Minecraft 26's GLFW adds. The launcher
// sends finished text only, so there is never a composition to report. ---------------------

extern "C" {
HOST void* glfwSetPreeditCallback(GLFWwindow*, void*) { return nullptr; }
HOST void* glfwSetIMEStatusCallback(GLFWwindow*, void*) { return nullptr; }
HOST void* glfwSetPreeditCandidateCallback(GLFWwindow*, void*) { return nullptr; }
HOST void glfwSetPreeditCursorRectangle(GLFWwindow*, int, int, int, int) {}
HOST void glfwGetPreeditCursorRectangle(GLFWwindow*, int* x, int* y, int* w, int* h) {
    if (x) *x = 0;
    if (y) *y = 0;
    if (w) *w = 0;
    if (h) *h = 0;
}
HOST void glfwResetPreeditText(GLFWwindow*) {}
HOST unsigned int* glfwGetPreeditCandidate(GLFWwindow*, int, int* textCount) {
    if (textCount) *textCount = 0;
    return nullptr;
}
}
