// SDL3 with the launcher's video driver, as Minecraft 26.3 and newer use it through LWJGL: a window,
// an OpenGL 3.2 context drawn by MobileGlues, and input arriving the way the Android side sends it.
import static org.lwjgl.opengl.GL32C.*;
import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLInit.*;
import static org.lwjgl.sdl.SDLKeyboard.*;
import static org.lwjgl.sdl.SDLMouse.*;
import static org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_W;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.system.MemoryUtil.memAddress;
import static org.lwjgl.system.libffi.LibFFI.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.libffi.FFICIF;

public class SdlTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what + ": " + SDL_GetError());
    }

    private static long host(String name) {
        long address = GLFW.getLibrary().getFunctionAddress(name);
        check(address != 0, name);
        return address;
    }

    // Calls a "void f(double, double)", which LWJGL's JNI class has no shortcut for.
    private static void call(long function, double first, double second) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FFICIF cif = FFICIF.malloc(stack);
            check(ffi_prep_cif(cif, FFI_DEFAULT_ABI, ffi_type_void,
                stack.pointers(ffi_type_double, ffi_type_double)) == FFI_OK, "ffi");
            ffi_call(cif, function, null,
                stack.pointers(memAddress(stack.doubles(first)), memAddress(stack.doubles(second))));
        }
    }

    private static final class Seen {
        boolean key, button, size;
        String text = "";
        float x, y, xrel, yrel, wheel;
    }

    private static Seen poll() {
        Seen seen = new Seen();
        try (SDL_Event event = SDL_Event.calloc()) {
            while (SDL_PollEvent(event)) {
                int type = event.type();
                if (type == SDL_EVENT_KEY_DOWN) seen.key = event.key().scancode() == SDL_SCANCODE_W;
                if (type == SDL_EVENT_TEXT_INPUT) seen.text += event.text().textString();
                if (type == SDL_EVENT_MOUSE_BUTTON_DOWN) seen.button = event.button().button() == SDL_BUTTON_RIGHT;
                if (type == SDL_EVENT_MOUSE_WHEEL) seen.wheel = event.wheel().y();
                if (type == SDL_EVENT_WINDOW_RESIZED) seen.size = true;
                if (type == SDL_EVENT_MOUSE_MOTION) {
                    seen.x = event.motion().x();
                    seen.y = event.motion().y();
                    seen.xrel += event.motion().xrel();
                    seen.yrel += event.motion().yrel();
                }
            }
        }
        return seen;
    }

    public static void main(String[] args) {
        check(SDL_Init(SDL_INIT_VIDEO), "SDL_Init");
        check("mclauncher".equals(SDL_GetCurrentVideoDriver()), "video driver " + SDL_GetCurrentVideoDriver());
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 3);
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 2);
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE);
        check(SDL_CreateWindow("vulkan", 64, 32, SDL_WINDOW_VULKAN) == 0, "a Vulkan window must be refused");
        long window = SDL_CreateWindow("test", 854, 480, SDL_WINDOW_OPENGL | SDL_WINDOW_RESIZABLE);
        check(window != 0, "window");
        long context = SDL_GL_CreateContext(window);
        check(context != 0, "context");
        check(SDL_GL_MakeCurrent(window, context), "make current");
        check(SDL_GL_GetProcAddress("glClear") != 0, "proc address");
        SDL_GL_SetSwapInterval(0);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer width = stack.mallocInt(1), height = stack.mallocInt(1);
            SDL_GetWindowSizeInPixels(window, width, height);
            check(width.get(0) == 64 && height.get(0) == 32, "size " + width.get(0) + "x" + height.get(0));

            GL.createCapabilities();
            glClearColor(0, 1, 0, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            ByteBuffer pixel = stack.calloc(4);
            glReadPixels(32, 16, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
            check(glGetError() == 0 && pixel.get(0) == 0 && (pixel.get(1) & 255) == 255, "rendering");
        }
        int frames = JNI.invokeI(host("mclFrameCount"));
        check(SDL_GL_SwapWindow(window), "swap");
        check(JNI.invokeI(host("mclFrameCount")) == frames + 1, "frame count");
        check(poll().size, "resize event");

        // What the Android side calls. Key and button numbers are GLFW's.
        check(SDL_StartTextInput(window), "text input");
        JNI.invokeV(GLFW.GLFW_KEY_W, 1, host("mclKey"));
        JNI.invokeV('w', host("mclText"));
        JNI.invokeV(GLFW.GLFW_MOUSE_BUTTON_RIGHT, 1, host("mclMouseButton"));
        call(host("mclCursorPos"), 10, 12);
        call(host("mclScroll"), 0, 1);
        Seen seen = poll();
        check(seen.key, "key");
        check(seen.text.equals("w"), "text '" + seen.text + "'");
        check(seen.button, "button");
        check(seen.x == 10 && seen.y == 12, "pointer " + seen.x + "," + seen.y);
        check(seen.wheel == 1, "wheel");

        // In the world the game captures the pointer, and the launcher must learn about it.
        check(SDL_SetWindowRelativeMouseMode(window, true), "relative mode");
        check(JNI.invokeI(host("mclCursorGrabbed")) == 1, "grabbed");
        call(host("mclCursorDelta"), 1, 1);
        poll();
        call(host("mclCursorDelta"), 5, -3);
        seen = poll();
        check(seen.xrel == 5 && seen.yrel == -3, "look " + seen.xrel + "," + seen.yrel);
        check(SDL_SetWindowRelativeMouseMode(window, false), "absolute mode");
        check(JNI.invokeI(host("mclCursorGrabbed")) == 0, "released");

        check(SDL_GL_DestroyContext(context), "destroy context");
        SDL_DestroyWindow(window);
        SDL_Quit();
        System.out.println("sdl test passed");
    }
}
