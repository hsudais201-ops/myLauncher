// Exercises the GLFW layer on a device without LWJGL: a square follows the pointer.
// Holding a button or any key changes its colour. Escape (the back button) ends it.
#define GLFW_INCLUDE_NONE
#include <GLFW/glfw3.h>

#include "host.h"

namespace {
using ClearColor = void (*)(float, float, float, float);
using Clear = void (*)(unsigned);
using Toggle = void (*)(unsigned);
using Rect = void (*)(int, int, int, int);
constexpr unsigned kColorBuffer = 0x4000, kScissorTest = 0x0C11;
}  // namespace

extern "C" __attribute__((visibility("default"))) int mclSelfTest(void) {
    if (!glfwInit()) return 1;
    GLFWwindow* window = glfwCreateWindow(1280, 720, "Self test", nullptr, nullptr);
    if (!window) {
        glfwTerminate();
        return 2;
    }
    glfwMakeContextCurrent(window);
    auto clearColor = reinterpret_cast<ClearColor>(glfwGetProcAddress("glClearColor"));
    auto clear = reinterpret_cast<Clear>(glfwGetProcAddress("glClear"));
    auto enable = reinterpret_cast<Toggle>(glfwGetProcAddress("glEnable"));
    auto disable = reinterpret_cast<Toggle>(glfwGetProcAddress("glDisable"));
    auto scissor = reinterpret_cast<Rect>(glfwGetProcAddress("glScissor"));
    if (!clearColor || !clear || !enable || !disable || !scissor) {
        glfwTerminate();
        return 3;
    }
    static bool held;
    held = false;
    glfwSetKeyCallback(window, [](GLFWwindow* w, int key, int, int action, int) {
        if (key == GLFW_KEY_ESCAPE && action == GLFW_PRESS) glfwSetWindowShouldClose(w, GLFW_TRUE);
        else held = action != GLFW_RELEASE;
    });
    glfwSetMouseButtonCallback(window, [](GLFWwindow*, int, int action, int) { held = action == GLFW_PRESS; });
    glfwSwapInterval(1);
    while (!glfwWindowShouldClose(window)) {
        int width, height;
        double x, y;
        glfwGetFramebufferSize(window, &width, &height);
        glfwGetCursorPos(window, &x, &y);
        disable(kScissorTest);
        clearColor(0.1f, 0.12f, 0.16f, 1);
        clear(kColorBuffer);
        enable(kScissorTest);
        scissor(static_cast<int>(x) - 60, height - static_cast<int>(y) - 60, 120, 120);
        clearColor(held ? 1.0f : 0.3f, held ? 0.6f : 0.8f, 0.3f, 1);
        clear(kColorBuffer);
        glfwSwapBuffers(window);
        glfwWaitEventsTimeout(1.0 / 30);  // also keeps the loop slow while in the background
    }
    glfwTerminate();
    return 0;
}
