package dev.mclauncher.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.mclauncher.input.ControlButton
import dev.mclauncher.input.ControlLayout
import dev.mclauncher.input.Key
import kotlin.math.roundToInt

/** Full-screen editor: drag to move, tap to change. */
@Composable
fun ControlsEditor(vm: LauncherViewModel, instance: String? = null, close: () -> Unit) {
    var buttons by remember { mutableStateOf(vm.loadLayout(instance).buttons) }
    var selected by remember { mutableStateOf(-1) }
    var message by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) message = vm.exportLayout(it, ControlLayout(buttons))
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val layout = vm.importLayout(uri)
            if (layout == null) message = "That file is not a control layout"
            else { buttons = layout.buttons; selected = -1 }
        }
    }
    fun update(index: Int, change: (ControlButton) -> ControlButton) {
        buttons = buttons.mapIndexed { i, button -> if (i == index) change(button).clamped() else button }
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton({ buttons = buttons + ControlButton(Key.SPACE, 0.5f, 0.5f) }) { Text(stringResource(R.string.add)) }
                    TextButton({ import.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_file_short)) }
                    TextButton({ export.launch("controls.json") }) { Text(stringResource(R.string.export)) }
                    TextButton({ buttons = ControlLayout.DEFAULT.buttons }) { Text(stringResource(R.string.reset)) }
                    TextButton({ vm.saveLayout(ControlLayout(buttons), instance); close() }) { Text(stringResource(R.string.save)) }
                }
                if (instance != null) {
                    TextButton({ vm.useSharedLayout(instance); close() }) {
                        Text(stringResource(R.string.use_shared_controls))
                    }
                }
                if (message.isNotEmpty()) Text(message, Modifier.padding(8.dp))
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    buttons.forEachIndexed { index, button ->
                        val width = constraints.maxWidth
                        val height = constraints.maxHeight
                        val size = with(density) { button.size.dp.toPx() }
                        Box(
                            Modifier
                                .offset {
                                    IntOffset((button.x * (width - size)).roundToInt(),
                                        (button.y * (height - size)).roundToInt())
                                }
                                .size(button.size.dp)
                                .alpha(button.opacity)
                                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                                .pointerInput(index, width, height, size) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        update(index) {
                                            it.copy(x = it.x + drag.x / maxOf(1f, width - size),
                                                y = it.y + drag.y / maxOf(1f, height - size))
                                        }
                                    }
                                }
                                .clickable { selected = index },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(button.key.title, style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
    val button = buttons.getOrNull(selected) ?: return
    AlertDialog(
        onDismissRequest = { selected = -1 },
        confirmButton = { TextButton({ selected = -1 }) { Text(stringResource(R.string.done)) } },
        dismissButton = {
            TextButton({ buttons = buttons.filterIndexed { i, _ -> i != selected }; selected = -1 }) {
                Text(stringResource(R.string.remove))
            }
        },
        title = { Text(button.key.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.size))
                Slider(button.size.toFloat(), { v -> update(selected) { it.copy(size = v.toInt()) } },
                    valueRange = 32f..128f)
                Text(stringResource(R.string.opacity))
                Slider(button.opacity, { v -> update(selected) { it.copy(opacity = v) } }, valueRange = 0.1f..1f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(button.sticky, { v -> update(selected) { it.copy(sticky = v) } })
                    Text(stringResource(R.string.sticky))
                }
                Text(stringResource(R.string.key))
                Key.values().forEach { key ->
                    FilterChip(button.key == key, { update(selected) { it.copy(key = key) } }, { Text(key.title) })
                }
            }
        },
    )
}
