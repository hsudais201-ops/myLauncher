// Runs the GLFW layer on desktop EGL (Mesa, no display needed) with off-screen surfaces.
#define GLFW_INCLUDE_NONE
#include <GLFW/glfw3.h>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <thread>

#include "glfw/host.h"

#define CHECK(condition)                                                  \
    do {                                                                  \
        if (!(condition)) {                                               \
            std::printf("FAILED line %d: %s\n", __LINE__, #condition);    \
            std::exit(1);                                                 \
        }                                                                 \
    } while (0)

static int keys, lastAction, lastMods, resized;
static double seenX, seenY;

int main() {
    static int fakeSurface;  // any non-null pointer stands for "there is a surface"
    CHECK(glfwInit());
    mclSetSurface(&fakeSurface, 64, 32);
    GLFWwindow* window = glfwCreateWindow(1, 1, "test", nullptr, nullptr);
    CHECK(window);
    glfwMakeContextCurrent(window);
    CHECK(glfwGetCurrentContext() == window);

    glfwSetKeyCallback(window, [](GLFWwindow*, int, int, int action, int mods) {
        ++keys;
        lastAction = action;
        lastMods = mods;
    });
    glfwSetCursorPosCallback(window, [](GLFWwindow*, double x, double y) {
        seenX = x;
        seenY = y;
    });
    glfwSetFramebufferSizeCallback(window, [](GLFWwindow*, int width, int) { resized = width; });

    auto clearColor = reinterpret_cast<void (*)(float, float, float, float)>(glfwGetProcAddress("glClearColor"));
    auto clear = reinterpret_cast<void (*)(unsigned)>(glfwGetProcAddress("glClear"));
    auto read = reinterpret_cast<void (*)(int, int, int, int, unsigned, unsigned, void*)>(
        glfwGetProcAddress("glReadPixels"));
    CHECK(clearColor && clear && read);
    auto green = [&] {
        clearColor(0, 1, 0, 1);
        clear(0x4000);
        unsigned char pixel[4] = {};
        read(0, 0, 1, 1, 0x1908, 0x1401, pixel);
        return pixel[0] == 0 && pixel[1] == 255;
    };
    CHECK(green());

    mclKey(GLFW_KEY_LEFT_SHIFT, 1);
    mclKey(GLFW_KEY_W, 1);
    CHECK(glfwGetKey(window, GLFW_KEY_W) == GLFW_RELEASE);  // nothing changes before polling
    glfwPollEvents();
    CHECK(keys == 2 && lastAction == GLFW_PRESS && lastMods == GLFW_MOD_SHIFT);
    CHECK(glfwGetKey(window, GLFW_KEY_W) == GLFW_PRESS);
    mclKey(GLFW_KEY_W, 1);
    glfwPollEvents();
    CHECK(lastAction == GLFW_REPEAT);

    glfwSetInputMode(window, GLFW_STICKY_KEYS, GLFW_TRUE);
    mclKey(GLFW_KEY_W, 0);
    glfwPollEvents();
    CHECK(glfwGetKey(window, GLFW_KEY_W) == GLFW_PRESS);
    CHECK(glfwGetKey(window, GLFW_KEY_W) == GLFW_RELEASE);

    mclCursorPos(5, 6);
    glfwPollEvents();
    CHECK(seenX == 5 && seenY == 6 && !mclCursorGrabbed());
    glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
    CHECK(mclCursorGrabbed());
    mclCursorPos(100, 100);  // ignored while captured
    mclCursorDelta(1, 2);
    mclCursorDelta(1, 2);
    glfwPollEvents();
    CHECK(seenX == 7 && seenY == 10);

    // The app goes to the background and comes back with a new size.
    mclSetSurface(nullptr, 0, 0);
    glfwPollEvents();
    CHECK(!glfwGetWindowAttrib(window, GLFW_FOCUSED));
    glfwSwapBuffers(window);
    mclSetSurface(&fakeSurface, 128, 64);
    glfwPollEvents();
    int width, height;
    glfwGetFramebufferSize(window, &width, &height);
    CHECK(width == 128 && height == 64 && resized == 128);
    CHECK(green());

    CHECK(glfwGetKeyName(GLFW_KEY_W, 0)[0] == 'w');
    CHECK(glfwGetKeyName(GLFW_KEY_ENTER, 0) == nullptr);
    CHECK(glfwGetError(nullptr) == GLFW_NO_ERROR);
    glfwTerminate();

    std::thread escape([] {
        std::this_thread::sleep_for(std::chrono::seconds(1));
        mclKey(GLFW_KEY_ESCAPE, 1);
    });
    CHECK(mclSelfTest() == 0);
    escape.join();
    std::printf("glfw test passed\n");
}
