package dev.mclauncher.launch

import dev.mclauncher.launch.GamepadMapper.Button

/**
 * Something a gamepad button can do in the world. Keys are GLFW codes for Minecraft's default
 * key bindings; the mouse and wheel functions have none.
 */
enum class GameFunction(val label: String, val key: Int = 0) {
    NOTHING("Nothing"),
    JUMP("Jump", 32),
    SNEAK("Sneak", 340),
    SPRINT("Sprint", 341),
    ATTACK("Attack / destroy"),
    USE("Use / place"),
    INVENTORY("Inventory", 69),
    DROP("Drop item", 81),
    SWAP_HANDS("Swap hands", 70),
    CHAT("Chat", 84),
    PLAYER_LIST("Player list", 258),
    PAUSE("Pause menu", 256),
    CAMERA("Change camera", 294),
    DEBUG("Debug screen", 292),
    PREVIOUS_SLOT("Previous hotbar slot"),
    NEXT_SLOT("Next hotbar slot"),
}

/** Which function each button has. Only changes from the defaults are saved. */
data class GamepadBindings(private val changes: Map<Button, GameFunction> = emptyMap()) {
    operator fun get(button: Button): GameFunction = changes[button] ?: default(button)

    fun with(button: Button, function: GameFunction) = GamepadBindings(
        if (function == default(button)) changes - button else changes + (button to function)
    )

    fun save(): String = changes.entries.joinToString(",") { "${it.key.name}=${it.value.name}" }

    companion object {
        /** Reads [save]'s text, skipping anything it does not know. */
        fun load(text: String): GamepadBindings = text.split(',').fold(GamepadBindings()) { bindings, pair ->
            val button = Button.values().firstOrNull { it.name == pair.substringBefore('=') }
            val function = GameFunction.values().firstOrNull { it.name == pair.substringAfter('=') }
            if (button == null || function == null) bindings else bindings.with(button, function)
        }

        private fun default(button: Button) = when (button) {
            Button.A -> GameFunction.JUMP
            Button.B -> GameFunction.SNEAK
            Button.X -> GameFunction.SWAP_HANDS
            Button.Y -> GameFunction.INVENTORY
            Button.L1 -> GameFunction.PREVIOUS_SLOT
            Button.R1 -> GameFunction.NEXT_SLOT
            Button.L2 -> GameFunction.USE
            Button.R2 -> GameFunction.ATTACK
            Button.L3 -> GameFunction.SPRINT
            Button.START -> GameFunction.PAUSE
            Button.SELECT -> GameFunction.PLAYER_LIST
            Button.UP -> GameFunction.CAMERA
            Button.DOWN -> GameFunction.DROP
            Button.LEFT -> GameFunction.DEBUG
            Button.RIGHT -> GameFunction.CHAT
        }
    }
}
