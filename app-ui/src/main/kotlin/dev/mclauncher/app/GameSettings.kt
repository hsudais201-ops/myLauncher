package dev.mclauncher.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.mclauncher.launch.GameOptions
import kotlin.math.roundToInt

/** Changes are saved as they are made and apply the next time the game starts. */
@Composable
fun GameSettingsDialog(options: GameOptions, change: (GameOptions) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(close) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.game_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.resolution_scale, options.resolution))
                Slider(options.resolution.toFloat(),
                    { change(options.copy(resolution = (it / 5).roundToInt() * 5)) }, valueRange = 25f..100f)
                Text(stringResource(R.string.look_sensitivity, options.sensitivity))
                Slider(options.sensitivity.toFloat(),
                    { change(options.copy(sensitivity = (it / 5).roundToInt() * 5)) }, valueRange = 25f..300f)
                Text(stringResource(R.string.hold_time, options.holdMillis))
                Slider(options.holdMillis.toFloat(),
                    { change(options.copy(holdMillis = (it / 50).roundToInt() * 50)) }, valueRange = 250f..1000f)
                Toggle(R.string.vibrate_buttons, options.vibrate) { change(options.copy(vibrate = it)) }
                Text(stringResource(R.string.controller_speed, options.controllerSpeed))
                Slider(options.controllerSpeed.toFloat(),
                    { change(options.copy(controllerSpeed = (it / 5).roundToInt() * 5)) }, valueRange = 25f..300f)
                Toggle(R.string.invert_y, options.invertY) { change(options.copy(invertY = it)) }
                Toggle(R.string.use_joystick, options.joystick) { change(options.copy(joystick = it)) }
                Toggle(R.string.tap_hotbar, options.hotbarTap) { change(options.copy(hotbarTap = it)) }
                Toggle(R.string.show_fps, options.showFps) { change(options.copy(showFps = it)) }
                Toggle(R.string.use_cutout, options.useCutout) { change(options.copy(useCutout = it)) }
                Toggle(R.string.sustained_performance, options.sustainedPerformance) {
                    change(options.copy(sustainedPerformance = it))
                }
            }
        },
    )
}

@Composable
private fun Toggle(@StringRes label: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(on, change)
    }
}
