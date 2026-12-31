package digital.bahram.ziruli

import android.media.MediaPlayer
import android.media.AudioAttributes
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VoiceMessagePlayer(
    client: SupabaseMessagingClient,
    objectPath: String,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var player by remember(objectPath) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(objectPath) { mutableStateOf(false) }
    var loading by remember(objectPath) { mutableStateOf(false) }

    DisposableEffect(player) {
        onDispose { runCatching { player?.release() } }
    }

    Button(
        enabled = !loading,
        onClick = {
            val current = player
            if (current != null) {
                runCatching {
                    if (current.isPlaying) {
                        current.pause()
                        playing = false
                    } else {
                        current.start()
                        playing = true
                    }
                }.onFailure { error ->
                    playing = false
                    onError(error.message ?: "پخش پیام صوتی ناموفق بود.")
                }
            } else {
                scope.launch {
                    loading = true
                    try {
                        val url = withContext(Dispatchers.IO) { client.createSignedAttachmentUrl(objectPath) }
                        val created = MediaPlayer()
                        created.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        created.setOnPreparedListener { prepared ->
                            prepared.start()
                            playing = true
                            loading = false
                        }
                        created.setOnCompletionListener { completed ->
                            playing = false
                            runCatching { completed.seekTo(0) }
                        }
                        created.setOnErrorListener { failed, _, _ ->
                            playing = false
                            loading = false
                            runCatching { failed.release() }
                            player = null
                            onError("پخش پیام صوتی ممکن نشد.")
                            true
                        }
                        created.setDataSource(url)
                        player = created
                        created.prepareAsync()
                    } catch (error: Exception) {
                        runCatching { player?.release() }
                        player = null
                        loading = false
                        onError(error.message ?: "دریافت پیام صوتی ناموفق بود.")
                    }
                }
            }
        }
    ) {
        Text(when { loading -> "در حال آماده‌سازی صدا…"; playing -> "⏸ توقف موقت"; player != null -> "▶ ادامه پخش"; else -> "▶ پخش پیام صوتی" })
    }
}
