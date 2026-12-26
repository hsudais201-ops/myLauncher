// Renders a letter with FreeType through LWJGL, the way newer Minecraft versions draw text.
// usage: FtTest <font file>
import static org.lwjgl.util.freetype.FreeType.*;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_Bitmap;

public class FtTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pointer = stack.mallocPointer(1);
            check(FT_Init_FreeType(pointer) == 0, "init");
            long library = pointer.get(0);
            check(FT_New_Face(library, args[0], 0, pointer) == 0, "load " + args[0]);
            FT_Face face = FT_Face.create(pointer.get(0));
            check(FT_Set_Pixel_Sizes(face, 0, 32) == 0, "size");
            check(FT_Load_Char(face, 'A', FT_LOAD_RENDER) == 0, "render");
            FT_Bitmap bitmap = face.glyph().bitmap();
            check(bitmap.width() > 10 && bitmap.rows() > 10, "glyph " + bitmap.width() + "x" + bitmap.rows());
            check(FT_Done_Face(face) == 0 && FT_Done_FreeType(library) == 0, "cleanup");
            System.out.println("freetype test passed: 'A' is " + bitmap.width() + "x" + bitmap.rows() + " pixels");
        }
    }
}
