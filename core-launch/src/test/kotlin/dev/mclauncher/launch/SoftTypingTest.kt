package dev.mclauncher.launch

import org.junit.Assert.assertEquals
import org.junit.Test

class SoftTypingTest {
    /** What a text field would hold, with "<key>" for keys other than Backspace. */
    private var field = ""
    private val typing = SoftTyping(
        type = { field += String(Character.toChars(it)) },
        press = { field = if (it == 259) field.dropLast(1) else "$field<$it>" },
    )

    @Test
    fun composingTextIsRewrittenInPlace() {
        typing.compose("h")
        typing.compose("he")
        typing.compose("hex")
        typing.compose("hel")
        typing.commit("hello")
        typing.commit(" ")
        assertEquals("hello ", field)
    }

    @Test
    fun finishedWordsAreNotTakenBack() {
        typing.compose("one")
        typing.finish()
        typing.compose("two")
        assertEquals("onetwo", field)
    }

    @Test
    fun deletingShortensTheComposingWord() {
        typing.compose("abc")
        typing.delete(1, 0)
        typing.compose("abd")
        assertEquals("abd", field)
    }

    @Test
    fun newlineAndForwardDeleteAreKeys() {
        typing.commit("a\n")
        typing.delete(0, 1)
        assertEquals("a<257><261>", field)
    }
}
