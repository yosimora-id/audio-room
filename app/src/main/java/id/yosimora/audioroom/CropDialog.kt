package id.yosimora.audioroom

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

/** Area persegi yang terlihat = hasil potongan. Geser untuk pindah, cubit untuk zoom. */
@Composable
fun CropDialog(source: Bitmap, onCancel: () -> Unit, onDone: (left: Int, top: Int, side: Int) -> Unit) {
    val image = remember(source) { source.asImageBitmap() }
    val shortest = minOf(source.width, source.height)
    var zoom by remember(source) { mutableStateOf(1f) }
    var center by remember(source) { mutableStateOf(Offset(source.width / 2f, source.height / 2f)) }

    fun side() = (shortest / zoom).roundToInt().coerceIn(1, shortest)
    fun corner(): IntOffset {
        val side = side()
        return IntOffset(
            (center.x - side / 2f).roundToInt().coerceIn(0, source.width - side),
            (center.y - side / 2f).roundToInt().coerceIn(0, source.height - side),
        )
    }

    Dialog(onDismissRequest = onCancel) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Atur sampul 1:1", style = MaterialTheme.typography.titleMedium)
                Text("Geser untuk memindah, cubit untuk memperbesar.", style = MaterialTheme.typography.bodySmall)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clipToBounds()
                        .pointerInput(source) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                zoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                                val perPixel = side().toFloat() / size.width
                                val half = side() / 2f
                                center = Offset(
                                    (center.x - pan.x * perPixel).coerceIn(half, maxOf(half, source.width - half)),
                                    (center.y - pan.y * perPixel).coerceIn(half, maxOf(half, source.height - half)),
                                )
                            }
                        },
                ) {
                    drawImage(
                        image = image,
                        srcOffset = corner(),
                        srcSize = IntSize(side(), side()),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text("Batal") }
                    Button(onClick = { corner().let { onDone(it.x, it.y, side()) } }) { Text("Pakai") }
                }
            }
        }
    }
}
