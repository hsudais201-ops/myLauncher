package dev.mclauncher.launch

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import dev.mclauncher.bridge.GameInput

/**
 * An invisible view that the on-screen keyboard types into. Keys that the keyboard sends as key
 * events (often Enter and Backspace) reach the game through the activity, like a physical keyboard.
 */
internal class KeyboardView(context: Context) : View(context) {
    private val typing = SoftTyping(
        type = { GameInput.text(it) },
        press = { GameInput.key(it, true); GameInput.key(it, false) },
    )

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun show() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // "Visible password" asks most keyboards not to autocorrect.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        // Without these a landscape keyboard covers the whole game with its own text box.
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_ACTION_NONE
        typing.finish()
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                typing.commit(text.toString())
                return true
            }

            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
                typing.compose(text.toString())
                return true
            }

            override fun finishComposingText(): Boolean {
                typing.finish()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                typing.delete(beforeLength, afterLength)
                return true
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
                deleteSurroundingText(beforeLength, afterLength)
        }
    }
}
