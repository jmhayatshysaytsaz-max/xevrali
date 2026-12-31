package digital.bahram.ziruli

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MessageVideoPreview(
    client: SupabaseMessagingClient,
    objectPath: String,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var signedUrl by remember(objectPath) { mutableStateOf<String?>(null) }
    var loading by remember(objectPath) { mutableStateOf(true) }

    LaunchedEffect(objectPath) {
        loading = true
        try {
            signedUrl = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(objectPath) }
        } catch (error: Exception) {
            onError(error.message ?: "دریافت ویدئو ناموفق بود.")
        } finally {
            loading = false
        }
    }

    when {
        loading -> CircularProgressIndicator()
        signedUrl != null -> AndroidView(
            modifier = Modifier.fillMaxWidth().height(220.dp),
            factory = { viewContext ->
                VideoView(viewContext).apply {
                    setMediaController(MediaController(viewContext).also { it.setAnchorView(this) })
                    setVideoURI(Uri.parse(signedUrl))
                    setOnErrorListener { _, _, _ ->
                        onError("پخش این ویدئو روی دستگاه ممکن نیست.")
                        true
                    }
                }
            },
            update = { video ->
                if (video.tag != signedUrl) {
                    video.tag = signedUrl
                    video.setVideoURI(Uri.parse(signedUrl))
                }
            }
        )
        else -> Text("پیش‌نمایش ویدئو در دسترس نیست.")
    }
}
