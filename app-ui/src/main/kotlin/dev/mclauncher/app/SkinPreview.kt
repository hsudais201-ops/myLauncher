package dev.mclauncher.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** The player model wearing [skin]. Drag to turn it. */
@Composable
fun SkinPreview(name: String, skin: Bitmap, close: () -> Unit) {
    var yaw by remember { mutableFloatStateOf(0.5f) }
    var pitch by remember { mutableFloatStateOf(0.15f) }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(close) { Text(stringResource(R.string.close)) } },
        title = { Text(name) },
        text = {
            Canvas(Modifier.fillMaxWidth().height(320.dp).pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    yaw += drag.x / 150f
                    pitch = (pitch + drag.y / 300f).coerceIn(-0.6f, 0.6f)
                }
            }) {
                // The model is 32 units tall; leave room for it to tilt.
                val unit = minOf(size.height / 38f, size.width / 22f)
                SkinModel.quads(skin.width, skin.height, skin::getPixel, yaw, pitch).forEach { quad ->
                    val p = quad.points
                    val path = Path().apply {
                        moveTo(center.x + p[0] * unit, center.y + p[1] * unit)
                        for (i in 1..3) lineTo(center.x + p[i * 2] * unit, center.y + p[i * 2 + 1] * unit)
                        close()
                    }
                    val color = Color(quad.color)
                    drawPath(path, color)
                    // Covers the hairline gaps between neighbouring texels.
                    if (color.alpha == 1f) drawPath(path, color, style = Stroke(1f))
                }
            }
        },
    )
}
