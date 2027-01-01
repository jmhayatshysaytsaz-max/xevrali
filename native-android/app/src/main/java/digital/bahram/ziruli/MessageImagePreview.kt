package digital.bahram.ziruli

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MessageImagePreview(
    client: SupabaseMessagingClient,
    objectPath: String,
    onOpen: (String) -> Unit,
    onError: (String) -> Unit = {}
) {
    var failed by remember(objectPath) { mutableStateOf(false) }
    val imageUrl by produceState<String?>(initialValue = null, objectPath) {
        value = try {
            withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(objectPath) }
        } catch (error: Exception) {
            failed = true
            onError(error.message ?: "دریافت تصویر ناموفق بود.")
            null
        }
    }

    if (imageUrl != null && !failed) {
        AsyncImage(
            model = imageUrl,
            contentDescription = "تصویر پیام",
            contentScale = ContentScale.Crop,
            onError = {
                failed = true
                onError("نمایش تصویر ممکن نشد؛ اتصال یا دسترسی فایل را بررسی کن.")
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 280.dp)
                .clip(RoundedCornerShape(12.dp)).clickable { onOpen(imageUrl!!) }
        )
    } else {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 110.dp).clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF10261E)).padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (failed) "پیش‌نمایش تصویر در دسترس نیست" else "در حال دریافت تصویر…", color = Color(0xFF9FE3C8))
        }
    }
}
