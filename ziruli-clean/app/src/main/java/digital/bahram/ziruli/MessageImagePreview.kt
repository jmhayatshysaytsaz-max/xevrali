package digital.bahram.ziruli

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MessageImagePreview(
    client: SupabaseMessagingClient,
    objectPath: String,
    onOpen: (String) -> Unit
) {
    val imageUrl by produceState<String?>(initialValue = null, objectPath) {
        value = try {
            withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(objectPath) }
        } catch (_: Exception) {
            null
        }
    }
    if (imageUrl != null) {
        AsyncImage(
            model = imageUrl,
            contentDescription = "تصویر پیام",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 110.dp, max = 260.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { onOpen(imageUrl!!) }
        )
    }
}
