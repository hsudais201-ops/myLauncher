/*
 * SDL3 video driver for the launcher, used by Minecraft 26.3 and newer. It draws and reads input
 * through the launcher's own GLFW layer (native-bridge/src/main/cpp/glfw), so both kinds of game
 * share one screen, one set of renderers and one input path.
 */
#include "SDL_internal.h"

#include "../SDL_sysvideo.h"
#include "../../events/SDL_events_c.h"
#include "../../events/SDL_keyboard_c.h"
#include "../../events/SDL_mouse_c.h"
#include "../../events/SDL_windowevents_c.h"

#define GLFW_INCLUDE_NONE
#include <GLFW/glfw3.h>

struct SDL_WindowData
{
    SDL_Window *window;
    GLFWwindow *glfw;
    bool relative;
    bool have_last;
    double last_x, last_y;
};

#define KEYBOARD ((SDL_KeyboardID)1)
#define MOUSE    ((SDL_MouseID)1)

static SDL_Scancode MCL_Scancode(int key)
{
    static const struct { int glfw; SDL_Scancode sdl; } keys[] = {
        { GLFW_KEY_SPACE, SDL_SCANCODE_SPACE }, { GLFW_KEY_APOSTROPHE, SDL_SCANCODE_APOSTROPHE },
        { GLFW_KEY_COMMA, SDL_SCANCODE_COMMA }, { GLFW_KEY_MINUS, SDL_SCANCODE_MINUS },
        { GLFW_KEY_PERIOD, SDL_SCANCODE_PERIOD }, { GLFW_KEY_SLASH, SDL_SCANCODE_SLASH },
        { GLFW_KEY_0, SDL_SCANCODE_0 }, { GLFW_KEY_SEMICOLON, SDL_SCANCODE_SEMICOLON },
        { GLFW_KEY_EQUAL, SDL_SCANCODE_EQUALS }, { GLFW_KEY_LEFT_BRACKET, SDL_SCANCODE_LEFTBRACKET },
        { GLFW_KEY_BACKSLASH, SDL_SCANCODE_BACKSLASH }, { GLFW_KEY_RIGHT_BRACKET, SDL_SCANCODE_RIGHTBRACKET },
        { GLFW_KEY_GRAVE_ACCENT, SDL_SCANCODE_GRAVE }, { GLFW_KEY_ESCAPE, SDL_SCANCODE_ESCAPE },
        { GLFW_KEY_ENTER, SDL_SCANCODE_RETURN }, { GLFW_KEY_TAB, SDL_SCANCODE_TAB },
        { GLFW_KEY_BACKSPACE, SDL_SCANCODE_BACKSPACE }, { GLFW_KEY_INSERT, SDL_SCANCODE_INSERT },
        { GLFW_KEY_DELETE, SDL_SCANCODE_DELETE }, { GLFW_KEY_RIGHT, SDL_SCANCODE_RIGHT },
        { GLFW_KEY_LEFT, SDL_SCANCODE_LEFT }, { GLFW_KEY_DOWN, SDL_SCANCODE_DOWN },
        { GLFW_KEY_UP, SDL_SCANCODE_UP }, { GLFW_KEY_PAGE_UP, SDL_SCANCODE_PAGEUP },
        { GLFW_KEY_PAGE_DOWN, SDL_SCANCODE_PAGEDOWN }, { GLFW_KEY_HOME, SDL_SCANCODE_HOME },
        { GLFW_KEY_END, SDL_SCANCODE_END }, { GLFW_KEY_CAPS_LOCK, SDL_SCANCODE_CAPSLOCK },
        { GLFW_KEY_SCROLL_LOCK, SDL_SCANCODE_SCROLLLOCK }, { GLFW_KEY_NUM_LOCK, SDL_SCANCODE_NUMLOCKCLEAR },
        { GLFW_KEY_PRINT_SCREEN, SDL_SCANCODE_PRINTSCREEN }, { GLFW_KEY_PAUSE, SDL_SCANCODE_PAUSE },
        { GLFW_KEY_KP_0, SDL_SCANCODE_KP_0 }, { GLFW_KEY_KP_DECIMAL, SDL_SCANCODE_KP_PERIOD },
        { GLFW_KEY_KP_DIVIDE, SDL_SCANCODE_KP_DIVIDE }, { GLFW_KEY_KP_MULTIPLY, SDL_SCANCODE_KP_MULTIPLY },
        { GLFW_KEY_KP_SUBTRACT, SDL_SCANCODE_KP_MINUS }, { GLFW_KEY_KP_ADD, SDL_SCANCODE_KP_PLUS },
        { GLFW_KEY_KP_ENTER, SDL_SCANCODE_KP_ENTER }, { GLFW_KEY_KP_EQUAL, SDL_SCANCODE_KP_EQUALS },
        { GLFW_KEY_LEFT_SHIFT, SDL_SCANCODE_LSHIFT }, { GLFW_KEY_LEFT_CONTROL, SDL_SCANCODE_LCTRL },
        { GLFW_KEY_LEFT_ALT, SDL_SCANCODE_LALT }, { GLFW_KEY_LEFT_SUPER, SDL_SCANCODE_LGUI },
        { GLFW_KEY_RIGHT_SHIFT, SDL_SCANCODE_RSHIFT }, { GLFW_KEY_RIGHT_CONTROL, SDL_SCANCODE_RCTRL },
        { GLFW_KEY_RIGHT_ALT, SDL_SCANCODE_RALT }, { GLFW_KEY_RIGHT_SUPER, SDL_SCANCODE_RGUI },
        { GLFW_KEY_MENU, SDL_SCANCODE_APPLICATION },
    };
    if (key >= GLFW_KEY_A && key <= GLFW_KEY_Z) {
        return (SDL_Scancode)(SDL_SCANCODE_A + (key - GLFW_KEY_A));
    }
    if (key >= GLFW_KEY_1 && key <= GLFW_KEY_9) {
        return (SDL_Scancode)(SDL_SCANCODE_1 + (key - GLFW_KEY_1));
    }
    if (key >= GLFW_KEY_F1 && key <= GLFW_KEY_F12) {
        return (SDL_Scancode)(SDL_SCANCODE_F1 + (key - GLFW_KEY_F1));
    }
    if (key >= GLFW_KEY_KP_1 && key <= GLFW_KEY_KP_9) {
        return (SDL_Scancode)(SDL_SCANCODE_KP_1 + (key - GLFW_KEY_KP_1));
    }
    for (int i = 0; i < (int)SDL_arraysize(keys); ++i) {
        if (keys[i].glfw == key) {
            return keys[i].sdl;
        }
    }
    return SDL_SCANCODE_UNKNOWN;
}

static struct SDL_WindowData *MCL_Data(GLFWwindow *glfw)
{
    return (struct SDL_WindowData *)glfwGetWindowUserPointer(glfw);
}

static void MCL_OnKey(GLFWwindow *glfw, int key, int scancode, int action, int mods)
{
    const SDL_Scancode code = MCL_Scancode(key);
    (void)glfw;
    (void)mods;
    if (code != SDL_SCANCODE_UNKNOWN) {
        SDL_SendKeyboardKey(0, KEYBOARD, scancode, code, action != GLFW_RELEASE);
    }
}

static void MCL_OnChar(GLFWwindow *glfw, unsigned int codepoint)
{
    char text[8];
    char *end = SDL_UCS4ToUTF8(codepoint, text);
    (void)glfw;
    *end = '\0';
    SDL_SendKeyboardText(text);
}

static void MCL_OnButton(GLFWwindow *glfw, int button, int action, int mods)
{
    static const Uint8 buttons[] = { SDL_BUTTON_LEFT, SDL_BUTTON_RIGHT, SDL_BUTTON_MIDDLE, SDL_BUTTON_X1, SDL_BUTTON_X2 };
    (void)mods;
    if (button >= 0 && button < (int)SDL_arraysize(buttons)) {
        SDL_SendMouseButton(0, MCL_Data(glfw)->window, MOUSE, buttons[button], action == GLFW_PRESS);
    }
}

static void MCL_OnCursor(GLFWwindow *glfw, double x, double y)
{
    struct SDL_WindowData *data = MCL_Data(glfw);
    if (!data->relative) {
        SDL_SendMouseMotion(0, data->window, MOUSE, false, (float)x, (float)y);
    } else if (data->have_last) {
        SDL_SendMouseMotion(0, data->window, MOUSE, true, (float)(x - data->last_x), (float)(y - data->last_y));
    }
    data->last_x = x;
    data->last_y = y;
    data->have_last = true;
}

static void MCL_OnScroll(GLFWwindow *glfw, double x, double y)
{
    SDL_SendMouseWheel(0, MCL_Data(glfw)->window, MOUSE, (float)x, (float)y, SDL_MOUSEWHEEL_NORMAL);
}

static void MCL_OnSize(GLFWwindow *glfw, int width, int height)
{
    if (width > 0 && height > 0) {
        SDL_SendWindowEvent(MCL_Data(glfw)->window, SDL_EVENT_WINDOW_RESIZED, width, height);
    }
}

static void MCL_OnFocus(GLFWwindow *glfw, int focused)
{
    SDL_Window *window = MCL_Data(glfw)->window;
    SDL_SetKeyboardFocus(focused ? window : NULL);
    SDL_SetMouseFocus(focused ? window : NULL);
}

static void MCL_OnClose(GLFWwindow *glfw)
{
    SDL_SendWindowEvent(MCL_Data(glfw)->window, SDL_EVENT_WINDOW_CLOSE_REQUESTED, 0, 0);
}

/* The one window there is, for the calls that do not name it. */
static struct SDL_WindowData *MCL_current;

static bool MCL_SetRelativeMouseMode(bool enabled)
{
    struct SDL_WindowData *data = MCL_current;
    if (data) {
        data->relative = enabled;
        data->have_last = false;
        /* The launcher's touch controls switch on this. */
        glfwSetInputMode(data->glfw, GLFW_CURSOR, enabled ? GLFW_CURSOR_DISABLED : GLFW_CURSOR_NORMAL);
    }
    return true;
}

static bool MCL_WarpMouse(SDL_Window *window, float x, float y)
{
    struct SDL_WindowData *data = window->internal;
    if (data) {
        glfwSetCursorPos(data->glfw, x, y);
        data->have_last = false;
        SDL_SendMouseMotion(0, window, MOUSE, false, x, y);
    }
    return true;
}

static bool MCL_CreateWindow(SDL_VideoDevice *_this, SDL_Window *window, SDL_PropertiesID props)
{
    struct SDL_WindowData *data;
    int width = 0, height = 0;
    (void)_this;
    (void)props;
    if (window->flags & SDL_WINDOW_VULKAN) {
        return SDL_SetError("The launcher draws with OpenGL only");
    }
    data = (struct SDL_WindowData *)SDL_calloc(1, sizeof(*data));
    if (!data) {
        return false;
    }
    data->window = window;
    data->glfw = glfwCreateWindow(window->w > 0 ? window->w : 1, window->h > 0 ? window->h : 1,
                                  window->title ? window->title : "Minecraft", NULL, NULL);
    if (!data->glfw) {
        const char *reason = NULL;
        glfwGetError(&reason);
        SDL_free(data);
        return SDL_SetError("%s", reason ? reason : "Could not create the window");
    }
    window->internal = data;
    MCL_current = data;
    glfwSetWindowUserPointer(data->glfw, data);
    glfwSetKeyCallback(data->glfw, MCL_OnKey);
    glfwSetCharCallback(data->glfw, MCL_OnChar);
    glfwSetMouseButtonCallback(data->glfw, MCL_OnButton);
    glfwSetCursorPosCallback(data->glfw, MCL_OnCursor);
    glfwSetScrollCallback(data->glfw, MCL_OnScroll);
    glfwSetWindowSizeCallback(data->glfw, MCL_OnSize);
    glfwSetWindowFocusCallback(data->glfw, MCL_OnFocus);
    glfwSetWindowCloseCallback(data->glfw, MCL_OnClose);

    /* The window is as large as the screen surface, whatever size was asked for. */
    glfwGetWindowSize(data->glfw, &width, &height);
    SDL_SendWindowEvent(window, SDL_EVENT_WINDOW_SHOWN, 0, 0);
    MCL_OnSize(data->glfw, width, height);
    SDL_SetKeyboardFocus(window);
    SDL_SetMouseFocus(window);
    return true;
}

static void MCL_DestroyWindow(SDL_VideoDevice *_this, SDL_Window *window)
{
    struct SDL_WindowData *data = window->internal;
    (void)_this;
    if (data) {
        if (MCL_current == data) {
            MCL_current = NULL;
        }
        glfwDestroyWindow(data->glfw);
        SDL_free(data);
        window->internal = NULL;
    }
}

static void MCL_ReportSize(SDL_Window *window)
{
    struct SDL_WindowData *data = window->internal;
    int width = 0, height = 0;
    if (data) {
        glfwGetWindowSize(data->glfw, &width, &height);
        MCL_OnSize(data->glfw, width, height);
    }
}

static void MCL_SetWindowSize(SDL_VideoDevice *_this, SDL_Window *window)
{
    (void)_this;
    MCL_ReportSize(window);
}

static SDL_FullscreenResult MCL_SetWindowFullscreen(SDL_VideoDevice *_this, SDL_Window *window,
                                                    SDL_VideoDisplay *display, SDL_FullscreenOp fullscreen)
{
    (void)_this;
    (void)display;
    SDL_SendWindowEvent(window, fullscreen ? SDL_EVENT_WINDOW_ENTER_FULLSCREEN : SDL_EVENT_WINDOW_LEAVE_FULLSCREEN, 0, 0);
    MCL_ReportSize(window);
    return SDL_FULLSCREEN_SUCCEEDED;
}

static void MCL_PumpEvents(SDL_VideoDevice *_this)
{
    (void)_this;
    glfwPollEvents();
}

static bool MCL_LoadLibrary(SDL_VideoDevice *_this, const char *path)
{
    (void)_this;
    (void)path; /* the renderer is chosen by the launcher */
    return true;
}

static void MCL_UnloadLibrary(SDL_VideoDevice *_this)
{
    (void)_this;
}

static SDL_FunctionPointer MCL_GetProcAddress(SDL_VideoDevice *_this, const char *name)
{
    (void)_this;
    return (SDL_FunctionPointer)glfwGetProcAddress(name);
}

/* A context is the GLFW window that owns it. */
static bool MCL_MakeCurrent(SDL_VideoDevice *_this, SDL_Window *window, SDL_GLContext context)
{
    (void)_this;
    (void)window;
    glfwMakeContextCurrent((GLFWwindow *)context);
    return true;
}

static SDL_GLContext MCL_CreateContext(SDL_VideoDevice *_this, SDL_Window *window)
{
    struct SDL_WindowData *data = window->internal;
    if (!data) {
        SDL_SetError("The window has no surface");
        return NULL;
    }
    glfwMakeContextCurrent(data->glfw);
    return (SDL_GLContext)data->glfw;
}

static bool MCL_DestroyContext(SDL_VideoDevice *_this, SDL_GLContext context)
{
    (void)_this;
    (void)context;
    glfwMakeContextCurrent(NULL);
    return true;
}

static int MCL_swap_interval = 1;

static bool MCL_SetSwapInterval(SDL_VideoDevice *_this, int interval)
{
    (void)_this;
    MCL_swap_interval = interval;
    glfwSwapInterval(interval);
    return true;
}

static bool MCL_GetSwapInterval(SDL_VideoDevice *_this, int *interval)
{
    (void)_this;
    *interval = MCL_swap_interval;
    return true;
}

static bool MCL_SwapWindow(SDL_VideoDevice *_this, SDL_Window *window)
{
    struct SDL_WindowData *data = window->internal;
    (void)_this;
    if (data) {
        glfwSwapBuffers(data->glfw);
    }
    return true;
}

static bool MCL_SetClipboardText(SDL_VideoDevice *_this, const char *text)
{
    (void)_this;
    glfwSetClipboardString(NULL, text);
    return true;
}

static char *MCL_GetClipboardText(SDL_VideoDevice *_this)
{
    const char *text = glfwGetClipboardString(NULL);
    (void)_this;
    return SDL_strdup(text ? text : "");
}

static bool MCL_VideoInit(SDL_VideoDevice *_this)
{
    SDL_DisplayMode mode;
    const GLFWvidmode *screen;
    SDL_Mouse *mouse;
    (void)_this;
    if (!glfwInit()) {
        return SDL_SetError("Could not start the launcher's window layer");
    }
    screen = glfwGetVideoMode(glfwGetPrimaryMonitor());
    SDL_zero(mode);
    mode.format = SDL_PIXELFORMAT_XRGB8888;
    mode.w = screen ? screen->width : 1280;
    mode.h = screen ? screen->height : 720;
    mode.refresh_rate = screen ? (float)screen->refreshRate : 60.0f;
    if (SDL_AddBasicVideoDisplay(&mode) == 0) {
        return false;
    }
    SDL_AddKeyboard(KEYBOARD, "Android keyboard");
    SDL_AddMouse(MOUSE, "Android pointer");
    mouse = SDL_GetMouse();
    mouse->SetRelativeMouseMode = MCL_SetRelativeMouseMode;
    mouse->WarpMouse = MCL_WarpMouse;
    return true;
}

static void MCL_VideoQuit(SDL_VideoDevice *_this)
{
    (void)_this;
    glfwTerminate();
}

static void MCL_DeleteDevice(SDL_VideoDevice *device)
{
    SDL_free(device);
}

static SDL_VideoDevice *MCL_CreateDevice(void)
{
    SDL_VideoDevice *device = (SDL_VideoDevice *)SDL_calloc(1, sizeof(SDL_VideoDevice));
    if (!device) {
        return NULL;
    }
    device->VideoInit = MCL_VideoInit;
    device->VideoQuit = MCL_VideoQuit;
    device->PumpEvents = MCL_PumpEvents;
    device->free = MCL_DeleteDevice;
    device->CreateSDLWindow = MCL_CreateWindow;
    device->DestroyWindow = MCL_DestroyWindow;
    device->SetWindowSize = MCL_SetWindowSize;
    device->SetWindowFullscreen = MCL_SetWindowFullscreen;
    device->SetClipboardText = MCL_SetClipboardText;
    device->GetClipboardText = MCL_GetClipboardText;
    device->GL_LoadLibrary = MCL_LoadLibrary;
    device->GL_UnloadLibrary = MCL_UnloadLibrary;
    device->GL_GetProcAddress = MCL_GetProcAddress;
    device->GL_CreateContext = MCL_CreateContext;
    device->GL_MakeCurrent = MCL_MakeCurrent;
    device->GL_DestroyContext = MCL_DestroyContext;
    device->GL_SetSwapInterval = MCL_SetSwapInterval;
    device->GL_GetSwapInterval = MCL_GetSwapInterval;
    device->GL_SwapWindow = MCL_SwapWindow;
    return device;
}

VideoBootStrap PRIVATE_bootstrap = {
    "mclauncher", "Minecraft launcher video driver",
    MCL_CreateDevice,
    NULL,
    false
};
