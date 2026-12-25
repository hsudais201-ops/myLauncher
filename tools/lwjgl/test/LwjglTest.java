// Drives the launcher's GLFW layer and LWJGL build the way a game would, on desktop EGL.
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengles.GLES20.*;
import static org.lwjgl.stb.STBImage.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengles.GLES;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;

public class LwjglTest {
    private static int pressed;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        GLFWErrorCallback.createPrint(System.out).set();
        check(glfwInit(), "glfwInit");
        long window = glfwCreateWindow(64, 32, "lwjgl", 0, 0);
        check(window != 0, "window");
        glfwMakeContextCurrent(window);
        GLES.createCapabilities();
        glfwSetKeyCallback(window, (w, key, scancode, action, mods) -> pressed = key);

        // The function the Android side calls to report a key.
        long mclKey = org.lwjgl.glfw.GLFW.getLibrary().getFunctionAddress("mclKey");
        check(mclKey != 0, "mclKey");
        JNI.invokeV(GLFW_KEY_W, 1, mclKey);
        glfwPollEvents();
        check(pressed == GLFW_KEY_W, "key callback");

        try (MemoryStack stack = MemoryStack.stackPush()) {
            glClearColor(1, 0, 0, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            ByteBuffer pixel = stack.malloc(4);
            glReadPixels(0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
            check((pixel.get(0) & 255) == 255 && pixel.get(1) == 0, "rendering");

            byte[] file = "P5 1 1 255\n\u007f".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            ByteBuffer input = stack.malloc(file.length).put(file);
            input.flip();
            IntBuffer width = stack.mallocInt(1), height = stack.mallocInt(1), channels = stack.mallocInt(1);
            ByteBuffer image = stbi_load_from_memory(input, width, height, channels, 0);
            check(image != null && width.get(0) == 1 && image.get(0) == 127, "stb image");
            stbi_image_free(image);
        }
        glfwSwapBuffers(window);
        glfwTerminate();
        System.out.println("lwjgl test passed: " + org.lwjgl.Version.getVersion());
    }
}
