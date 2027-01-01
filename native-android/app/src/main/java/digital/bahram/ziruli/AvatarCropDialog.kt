package digital.bahram.ziruli

import android.graphics.Bitmap
import android.graphics.Bitmap.createBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.max
import kotlin.math.min

@Composable
fun AvatarCropDialog(
    sourceBitmap: Bitmap,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit
) {
    var zoom by remember(sourceBitmap) { mutableStateOf(1f) }
    var offsetX by remember(sourceBitmap) { mutableStateOf(0f) }
    var offsetY by remember(sourceBitmap) { mutableStateOf(0f) }
    var viewport by remember(sourceBitmap) { mutableStateOf(IntSize.Zero) }

    fun cropSquare(): Bitmap {
        val sidePx = viewport.width.coerceAtLeast(1).toFloat()
        val baseScale = max(
            sidePx / sourceBitmap.width.toFloat(),
            sidePx / sourceBitmap.height.toFloat()
        )
        val effectiveScale = baseScale * zoom
        val cropSide = min(
            min(sourceBitmap.width, sourceBitmap.height).toFloat(),
            sidePx / effectiveScale
        ).toInt().coerceAtLeast(1)
        val left = ((sourceBitmap.width - cropSide) / 2f - offsetX / effectiveScale)
            .toInt().coerceIn(0, sourceBitmap.width - cropSide)
        val top = ((sourceBitmap.height - cropSide) / 2f - offsetY / effectiveScale)
            .toInt().coerceIn(0, sourceBitmap.height - cropSide)
        return createBitmap(sourceBitmap, left, top, cropSide, cropSide)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = Color(0xFF101A16),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF101A16)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("تنظیم کادر عکس پروفایل", color = Color.White)
                Box(
                    modifier = Modifier.size(280.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                        .onSizeChanged { viewport = it }
                        .pointerInput(sourceBitmap, viewport) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                val nextZoom = (zoom * zoomChange).coerceIn(1f, 4f)
                                val side = viewport.width.toFloat().coerceAtLeast(1f)
                                val baseScale = max(
                                    side / sourceBitmap.width.toFloat(),
                                    side / sourceBitmap.height.toFloat()
                                )
                                val renderedWidth = sourceBitmap.width * baseScale * nextZoom
                                val renderedHeight = sourceBitmap.height * baseScale * nextZoom
                                val maxX = max(0f, (renderedWidth - side) / 2f)
                                val maxY = max(0f, (renderedHeight - side) / 2f)
                                offsetX = (offsetX * zoomChange + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY * zoomChange + pan.y).coerceIn(-maxY, maxY)
                                zoom = nextZoom
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = sourceBitmap.asImageBitmap(),
                        contentDescription = "برش مربعی تصویر پروفایل",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().size(280.dp).graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = offsetX
                            translationY = offsetY
                        }
                    )
                }
                Text("برای جابه‌جایی عکس بکش و برای بزرگ‌نمایی دو انگشت را باز و بسته کن.", color = Color.LightGray)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("لغو") }
                    Button(onClick = { onConfirm(cropSquare()) }, modifier = Modifier.weight(1f), enabled = viewport.width > 0) {
                        Text("تأیید برش")
                    }
                }
            }
        }
    }
}
