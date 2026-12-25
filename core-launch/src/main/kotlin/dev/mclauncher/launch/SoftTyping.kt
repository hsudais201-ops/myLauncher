package dev.mclauncher.launch

private const val ENTER = 257
private const val BACKSPACE = 259
private const val DELETE = 261

/**
 * Turns what an on-screen keyboard reports into typed characters and key presses.
 *
 * Keyboards may keep a word "composing" and rewrite it as the player types. The game cannot take
 * back text, so a rewrite becomes backspaces followed by the new ending.
 */
class SoftTyping(private val type: (Int) -> Unit, private val press: (Int) -> Unit) {
    private var composing = IntArray(0)

    fun compose(text: String) {
        composing = replace(text)
    }

    fun commit(text: String) {
        replace(text)
        composing = IntArray(0)
    }

    /** The composing word stays as it is. */
    fun finish() {
        composing = IntArray(0)
    }

    fun delete(before: Int, after: Int) {
        composing = composing.copyOf((composing.size - before).coerceAtLeast(0))
        repeat(before) { press(BACKSPACE) }
        repeat(after) { press(DELETE) }
    }

    private fun replace(text: String): IntArray {
        val next = text.codePoints().toArray()
        var same = 0
        while (same < composing.size && same < next.size && composing[same] == next[same]) same++
        repeat(composing.size - same) { press(BACKSPACE) }
        for (i in same until next.size) {
            val c = next[i]
            if (c == '\n'.code) press(ENTER) else if (c >= 32) type(c)
        }
        return next
    }
}
