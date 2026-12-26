// OpenGL 3.2 core profile, as Minecraft 1.17 and newer use it, through LWJGL and MobileGlues.
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;

public class Gl32Test {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void expect(int red, int green, int blue, String what) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer pixel = stack.calloc(4);
            glReadPixels(32, 16, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
            int error = glGetError();
            check(error == 0, what + " error " + error);
            check((pixel.get(0) & 255) == red && (pixel.get(1) & 255) == green && (pixel.get(2) & 255) == blue,
                what + ": got " + (pixel.get(0) & 255) + "," + (pixel.get(1) & 255) + "," + (pixel.get(2) & 255));
        }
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
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        long window = glfwCreateWindow(64, 32, "gl32", 0, 0);
        glfwMakeContextCurrent(window);
        check(GL.createCapabilities().OpenGL32, "no OpenGL 3.2");
        String version = glGetString(GL_VERSION);
        glViewport(0, 0, 64, 32);
        glClearColor(1, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        expect(255, 0, 0, "clear");

        // A uniform block and a vertex buffer, with desktop GLSL 1.50.
        int program = glCreateProgram();
        glAttachShader(program, shader(GL_VERTEX_SHADER,
            "#version 150\nin vec2 position;\nvoid main() { gl_Position = vec4(position, 0.0, 1.0); }"));
        glAttachShader(program, shader(GL_FRAGMENT_SHADER,
            "#version 150\nlayout(std140) uniform Colors { vec4 color; };\nout vec4 result;\n"
                + "void main() { result = color; }"));
        glBindAttribLocation(program, 0, "position");
        glLinkProgram(program);
        check(glGetProgrami(program, GL_LINK_STATUS) == GL_TRUE, glGetProgramInfoLog(program));
        glUseProgram(program);
        glBindVertexArray(glGenVertexArrays());
        glBindBuffer(GL_ARRAY_BUFFER, glGenBuffers());
        glBufferData(GL_ARRAY_BUFFER, new float[] {-1, -1, 3, -1, -1, 3}, GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0);
        int colors = glGenBuffers();
        glBindBuffer(GL_UNIFORM_BUFFER, colors);
        glBufferData(GL_UNIFORM_BUFFER, new float[] {0, 0, 1, 1}, GL_STATIC_DRAW);
        glUniformBlockBinding(program, glGetUniformBlockIndex(program, "Colors"), 0);
        glBindBufferBase(GL_UNIFORM_BUFFER, 0, colors);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        expect(0, 0, 255, "GLSL 1.50 triangle");

        glfwTerminate();
        System.out.println("mobileglues test passed: OpenGL " + version);
    }
}
