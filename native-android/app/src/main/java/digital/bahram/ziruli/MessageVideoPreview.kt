package digital.bahram.ziruli

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MessageVideoPreview(
    client: SupabaseMessagingClient,
    objectPath: String,
    fileName: String,
    sizeBytes: Long?,
    onPlay: (String) -> Unit,
    onDownload: () -> Unit,
    onError: (String) -> Unit
) {
    var signedUrl by remember(objectPath) { mutableStateOf<String?>(null) }
    var thumbnail by remember(objectPath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(objectPath) { mutableStateOf(true) }

    LaunchedEffect(objectPath) {
        loading = true
        try {
            val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(objectPath) }
            signedUrl = url
            thumbnail = withContext(Dispatchers.IO) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(url, emptyMap<String, String>())
                        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        retriever.release()
                    }
                }.getOrNull()
            }
        } catch (error: Exception) {
            onError(error.message ?: "پیش‌نمایش ویدئو دریافت نشد.")
        } finally {
            loading = false
        }
    }

    Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xFF0B211A), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF07130F)),
                contentAlignment = Alignment.Center
            ) {
                val frame = thumbnail
                if (frame != null) Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = "پیش‌نمایش ویدئو",
                    modifier = Modifier.fillMaxWidth().height(172.dp),
                    contentScale = ContentScale.Crop
                ) else Text("پیش‌نمایش ویدئو", color = Color(0xFF9FE3C8))
                if (loading) CircularProgressIndicator()
                else Button(enabled = signedUrl != null, onClick = { signedUrl?.let(onPlay) }, shape = RoundedCornerShape(50.dp)) {
                    Text("▶ پخش")
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(fileName, color = Color.White, maxLines = 1)
                    Text(formatMessageFileSize(sizeBytes), color = Color(0xFF9FE3C8))
                }
                Button(enabled = !loading, onClick = onDownload, shape = RoundedCornerShape(50.dp)) { Text("دانلود") }
            }
        }
    }
}

internal fun formatMessageFileSize(bytes: Long?): String {
    if (bytes == null || bytes <= 0L) return "حجم نامشخص"
    return when {
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
