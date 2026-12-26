"""Changes lwjglx for the launcher. usage: lwjglx.py <lwjglx source dir>"""
import pathlib
import sys

lwjglx = pathlib.Path(sys.argv[1]) / "src/main/java/org/lwjgl"


def edit(path, old, new):
    text = (lwjglx / path).read_text(encoding="utf-8")
    if new in text:
        return
    if text.count(old) != 1:
        sys.exit(f"lwjglx.py: {path} does not look as expected")
    (lwjglx / path).write_text(text.replace(old, new), encoding="utf-8")


# A key that types a character is held back until the character arrives. Touch buttons and
# gamepads send keys without one, so what is still waiting after all events is sent on without it.
edit("opengl/Display.java", """        glfwPollEvents();
        Keyboard.poll();""", """        glfwPollEvents();
        if (ingredientKeyEvent != null) {
            Keyboard.addRawKeyEvent(ingredientKeyEvent);
            if (ingredientKeyEvent.queueOutOfOrderRelease) {
                Keyboard.KeyEvent release = ingredientKeyEvent.copy();
                release.state = Keyboard.KeyState.RELEASE;
                release.aChar = '\\0';
                Keyboard.addRawKeyEvent(release);
            }
            ingredientKeyEvent = null;
        }
        Keyboard.poll();""")
