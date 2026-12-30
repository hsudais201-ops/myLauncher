// The shader libraries Minecraft 26.2 and newer use: GLSL to SPIR-V with shaderc, and back to GLSL
// with SPIRV-Cross. Also loads the Vulkan memory allocator's natives.
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFWVulkan.glfwVulkanSupported;
import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.util.spvc.Spvc.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

public class ShaderTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        check(glfwInit(), "glfwInit");
        check(!glfwVulkanSupported(), "Vulkan must be reported as unsupported, so the game uses OpenGL");

        long compiler = shaderc_compiler_initialize();
        check(compiler != 0, "shaderc compiler");
        String source = "#version 450\nlayout(location = 0) out vec4 color;\nvoid main() { color = vec4(1.0); }\n";
        long result = shaderc_compile_into_spv(compiler, source, shaderc_glsl_fragment_shader, "test.fsh", "main", 0);
        check(shaderc_result_get_compilation_status(result) == shaderc_compilation_status_success,
            shaderc_result_get_error_message(result));
        ByteBuffer code = shaderc_result_get_bytes(result);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pointer = stack.mallocPointer(1);
            check(spvc_context_create(pointer) == SPVC_SUCCESS, "spvc context");
            long context = pointer.get(0);
            IntBuffer words = code.asIntBuffer();
            check(spvc_context_parse_spirv(context, words, words.remaining(), pointer) == SPVC_SUCCESS, "parse");
            long ir = pointer.get(0);
            check(spvc_context_create_compiler(context, SPVC_BACKEND_GLSL, ir, SPVC_CAPTURE_MODE_TAKE_OWNERSHIP,
                pointer) == SPVC_SUCCESS, "spvc compiler");
            check(spvc_compiler_compile(pointer.get(0), pointer) == SPVC_SUCCESS, "compile");
            check(MemoryUtil.memUTF8(pointer.get(0)).contains("void main()"), "no GLSL came back");
            spvc_context_destroy(context);
        }
        shaderc_result_release(result);
        shaderc_compiler_release(compiler);

        // Loads liblwjgl_vma; creating an allocator needs a Vulkan device.
        Class.forName("org.lwjgl.util.vma.Vma");
        glfwTerminate();
        System.out.println("shader test passed");
    }
}
