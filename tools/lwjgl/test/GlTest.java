// Old-style desktop OpenGL, as Minecraft before 1.17 uses it, through LWJGL and GL4ES.
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;

public class GlTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void expect(int red, int green, int blue, String what) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer pixel = stack.calloc(4);
            int before = glGetError();
            glReadPixels(32, 16, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
            int after = glGetError();
            check(before == 0 && after == 0, what + " errors " + before + " " + after);
            check((pixel.get(0) & 255) == red && (pixel.get(1) & 255) == green && (pixel.get(2) & 255) == blue,
                what + ": got " + (pixel.get(0) & 255) + "," + (pixel.get(1) & 255) + "," + (pixel.get(2) & 255));
        }
    }

    private static void quad() {
        glBegin(GL_QUADS);
        glVertex2f(-1, -1);
        glVertex2f(1, -1);
        glVertex2f(1, 1);
        glVertex2f(-1, 1);
        glEnd();
    }

    private static int shader(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        check(glGetShaderi(shader, GL_COMPILE_STATUS) == GL_TRUE, glGetShaderInfoLog(shader));
        return shader;
    }

    public static void main(String[] args) {
        check(glfwInit(), "glfwInit");
        long window = glfwCreateWindow(64, 32, "gl", 0, 0);
        glfwMakeContextCurrent(window);
        GL.createCapabilities();
        String version = glGetString(GL_VERSION);
        check(version.startsWith("2.1"), "version " + version);
        glViewport(0, 0, 64, 32);
        glClearColor(1, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        expect(255, 0, 0, "clear");

        glColor3f(0, 1, 0);
        quad();
        expect(0, 255, 0, "fixed function quad");

        int program = glCreateProgram();
        glAttachShader(program, shader(GL_VERTEX_SHADER,
            "#version 120\nvoid main() { gl_Position = gl_Vertex; }"));
        glAttachShader(program, shader(GL_FRAGMENT_SHADER,
            "#version 120\nvoid main() { gl_FragColor = vec4(0.0, 0.0, 1.0, 1.0); }"));
        glLinkProgram(program);
        check(glGetProgrami(program, GL_LINK_STATUS) == GL_TRUE, glGetProgramInfoLog(program));
        glUseProgram(program);
        quad();
        expect(0, 0, 255, "GLSL 1.20 shader");

        check(glGetError() == GL_NO_ERROR, "glGetError");
        glfwTerminate();
        System.out.println("gl4es test passed: OpenGL " + version);
    }
}
