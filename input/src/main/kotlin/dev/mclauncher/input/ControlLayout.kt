package dev.mclauncher.input

import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** GLFW key codes; mouse buttons are negative (-1 left, -2 right). */
enum class Key(val code: Int, val title: String) {
    W(87, "W"), A(65, "A"), S(83, "S"), D(68, "D"),
    SPACE(32, "Jump"), SHIFT(340, "Sneak"), CTRL(341, "Sprint"),
    E(69, "Inventory"), Q(81, "Drop"), F(70, "Offhand"), T(84, "Chat"),
    ESC(256, "Menu"), F3(292, "F3"), F5(294, "F5"),
    ATTACK(-1, "Attack"), USE(-2, "Use"),
}

/** [x] and [y] are the button's top-left corner as a fraction of the free screen space. */
data class ControlButton(
    val key: Key,
    val x: Float,
    val y: Float,
    val size: Int = 56,
    val opacity: Float = 0.6f,
    val sticky: Boolean = false,
) {
    fun clamped() = copy(
        x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f),
        size = size.coerceIn(32, 128), opacity = opacity.coerceIn(0.1f, 1f))
}

data class ControlLayout(val buttons: List<ControlButton>) {
    fun toJson(): String {
        val array = JSONArray()
        buttons.forEach {
            array.put(JSONObject().put("key", it.key.name).put("x", it.x.toDouble()).put("y", it.y.toDouble())
                .put("size", it.size).put("opacity", it.opacity.toDouble()).put("sticky", it.sticky))
        }
        return JSONObject().put("format", 1).put("buttons", array).toString(2)
    }

    companion object {
        /** Throws if the text is not a layout this version understands. */
        fun fromJson(text: String): ControlLayout {
            val json = JSONObject(text)
            require(json.getInt("format") == 1) { "Unsupported layout format" }
            val array = json.getJSONArray("buttons")
            require(array.length() <= 100) { "Too many buttons" }
            return ControlLayout((0 until array.length()).map {
                val button = array.getJSONObject(it)
                ControlButton(Key.valueOf(button.getString("key")), button.getDouble("x").toFloat(),
                    button.getDouble("y").toFloat(), button.getInt("size"),
                    button.getDouble("opacity").toFloat(), button.getBoolean("sticky")).clamped()
            })
        }

        val DEFAULT = ControlLayout(listOf(
            ControlButton(Key.W, 0.10f, 0.55f), ControlButton(Key.A, 0.02f, 0.75f),
            ControlButton(Key.S, 0.10f, 0.95f), ControlButton(Key.D, 0.18f, 0.75f),
            ControlButton(Key.SPACE, 0.95f, 0.75f), ControlButton(Key.SHIFT, 0.85f, 0.95f, sticky = true),
            ControlButton(Key.ATTACK, 0.82f, 0.60f), ControlButton(Key.USE, 0.95f, 0.50f),
            ControlButton(Key.E, 0.60f, 0.98f), ControlButton(Key.ESC, 0.02f, 0.02f),
        ))
    }
}

class LayoutStore(private val file: File) {
    fun load(): ControlLayout =
        runCatching { ControlLayout.fromJson(file.readText()) }.getOrDefault(ControlLayout.DEFAULT)

    /** All at once, so being killed partway keeps the old layout. */
    fun save(layout: ControlLayout) {
        val temp = File(file.absolutePath + ".new")
        temp.writeText(layout.toJson())
        if (!temp.renameTo(file)) throw IOException("Cannot save the control layout")
    }
}
