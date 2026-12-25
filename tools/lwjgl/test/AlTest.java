// Starts sound the way Minecraft does: device, context, capabilities, a source.
import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

import java.nio.ByteBuffer;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;

public class AlTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        long device = alcOpenDevice((ByteBuffer) null);
        check(device != 0, "device");
        long context = alcCreateContext(device, (int[]) null);
        check(context != 0 && alcMakeContextCurrent(context), "context");
        AL.createCapabilities(ALC.createCapabilities(device));
        int source = alGenSources();
        check(alIsSource(source) && alGetError() == AL_NO_ERROR, "source");
        alDeleteSources(source);
        alcMakeContextCurrent(0);
        alcDestroyContext(context);
        alcCloseDevice(device);
        System.out.println("openal test passed");
    }
}
