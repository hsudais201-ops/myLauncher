// The LWJGL 2 API as Minecraft 1.12.2 and older use it, on the launcher's GLFW layer and GL4ES:
// a window, fixed-function drawing, input arriving the way the Android side sends it, and sound.
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.Sys;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.system.JNI;
import org.lwjgl.util.glu.GLU;

public class Lwjgl2Test {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static long host(String name) {
        long address = GLFW.getLibrary().getFunctionAddress(name);
        check(address != 0, name);
        return address;
    }

    /** The next key event for this key, or null. */
    private static Boolean nextKey(int key) {
        while (Keyboard.next()) {
            if (Keyboard.getEventKey() == key) return Keyboard.getEventKeyState();
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        Display.setDisplayMode(new DisplayMode(64, 32));
        Display.setTitle("lwjgl2");
        Display.create(new PixelFormat().withDepthBits(24));
        Keyboard.create();
        Mouse.create();
        check(Display.isCreated(), "display");
        check(Sys.getTime() > 0 && Sys.getTimerResolution() > 0, "timer");
        check(GLContext.getCapabilities().OpenGL13, "OpenGL 1.3");

        GL11.glViewport(0, 0, 64, 32);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0, 64, 0, 32, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GLU.gluPerspective(70f, 2f, 0.05f, 100f);
        FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, matrix);
        check(Math.abs(matrix.get(11) + 1f) < 0.001f, "gluPerspective and glGetFloat");
        GL11.glLoadIdentity();
        GL11.glMultMatrix(matrix);

        GL11.glLoadIdentity();
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glColor4f(0, 1, 0, 1);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(0, 0);
        GL11.glVertex2f(64, 0);
        GL11.glVertex2f(64, 32);
        GL11.glVertex2f(0, 32);
        GL11.glEnd();
        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(32, 16, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
        check(pixel.get(0) == 0 && (pixel.get(1) & 255) == 255, "drawing");
        IntBuffer viewport = BufferUtils.createIntBuffer(16);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        check(viewport.get(2) == 64 && viewport.get(3) == 32, "glGetInteger");
        check(GL11.glGetError() == GL11.GL_NO_ERROR, "GL error");
        Display.update();
        check(Display.getWidth() == 64 && Display.getHeight() == 32, "size");

        // A touch button sends a key with no text. It must still arrive, and be held.
        JNI.invokeV(GLFW.GLFW_KEY_W, 1, host("mclKey"));
        Display.update();
        check(Boolean.TRUE.equals(nextKey(Keyboard.KEY_W)), "a touch button's press");
        check(Keyboard.isKeyDown(Keyboard.KEY_W), "held");
        JNI.invokeV(GLFW.GLFW_KEY_W, 0, host("mclKey"));
        Display.update();
        check(Boolean.FALSE.equals(nextKey(Keyboard.KEY_W)), "release");

        // A physical keyboard sends the key and then its text.
        JNI.invokeV(GLFW.GLFW_KEY_T, 1, host("mclKey"));
        JNI.invokeV('t', host("mclText"));
        Display.update();
        check(Keyboard.next() && Keyboard.getEventKey() == Keyboard.KEY_T
            && Keyboard.getEventCharacter() == 't' && Keyboard.getEventKeyState(), "key with its character");
        check(!Keyboard.next(), "only one event");
        JNI.invokeV(GLFW.GLFW_KEY_T, 0, host("mclKey"));
        // The on-screen keyboard sends text alone.
        JNI.invokeV('é', host("mclText"));
        Display.update();
        String typed = "";
        while (Keyboard.next()) {
            if (Keyboard.getEventCharacter() != 0) typed += Keyboard.getEventCharacter();
        }
        check(typed.equals("é"), "typed '" + typed + "'");

        while (Mouse.next()) { }
        JNI.invokeV(GLFW.GLFW_MOUSE_BUTTON_RIGHT, 1, host("mclMouseButton"));
        Display.update();
        boolean right = false;
        while (Mouse.next()) right |= Mouse.getEventButton() == 1 && Mouse.getEventButtonState();
        check(right && Mouse.isButtonDown(1), "mouse button");
        Mouse.setGrabbed(true);
        check(JNI.invokeI(host("mclCursorGrabbed")) == 1, "grabbed");
        Mouse.setGrabbed(false);
        check(JNI.invokeI(host("mclCursorGrabbed")) == 0, "released");

        AL.create();
        int buffer = AL10.alGenBuffers();
        int source = AL10.alGenSources();
        ByteBuffer samples = BufferUtils.createByteBuffer(800);
        AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO8, samples, 8000);
        AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
        AL10.alSourcePlay(source);
        check(AL10.alGetError() == AL10.AL_NO_ERROR, "sound");
        AL.destroy();

        check(!Display.isCloseRequested(), "close");
        Display.destroy();
        System.out.println("lwjgl2 test passed: " + Sys.getVersion());
    }
}
