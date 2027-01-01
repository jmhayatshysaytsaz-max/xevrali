package digital.bahram.ziruli

import android.media.MediaPlayer
import android.media.AudioAttributes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    var durationMs by remember(objectPath) { mutableStateOf(0) }
    var positionMs by remember(objectPath) { mutableStateOf(0) }
    val waveform = remember(objectPath) {
        List(34) { index -> 6 + ((index * 13 + index * index * 3) % 19) }
    }

    DisposableEffect(player) {
        onDispose { runCatching { player?.release() } }
    }

    LaunchedEffect(player, playing) {
        while (playing) {
            val active = player ?: break
            positionMs = runCatching { active.currentPosition }.getOrDefault(positionMs)
            delay(160)
        }
    }

    val progress = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .background(Color(0xFF0D3025), RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
                            if (durationMs > 0 && positionMs >= durationMs) {
                                current.seekTo(0)
                                positionMs = 0
                            }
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
                        var created: MediaPlayer? = null
                        try {
                            val url = withContext(Dispatchers.IO) {
                                client.createSignedAttachmentUrl(objectPath)
                            }
                            val mediaPlayer = MediaPlayer()
                            created = mediaPlayer
                            mediaPlayer.setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            mediaPlayer.setOnPreparedListener { prepared ->
                                durationMs = prepared.duration.coerceAtLeast(0)
                                positionMs = 0
                                loading = false
                                prepared.start()
                                playing = true
                            }
                            mediaPlayer.setOnCompletionListener { completed ->
                                playing = false
                                positionMs = durationMs
                                runCatching { completed.seekTo(0) }
                            }
                            mediaPlayer.setOnErrorListener { failed, _, _ ->
                                playing = false
                                loading = false
                                player = null
                                runCatching { failed.release() }
                                onError("پخش پیام صوتی ممکن نشد.")
                                true
                            }
                            mediaPlayer.setDataSource(url)
                            player = mediaPlayer
                            mediaPlayer.prepareAsync()
                        } catch (error: Exception) {
                            runCatching { created?.release() }
                            player = null
                            loading = false
                            onError(error.message ?: "دریافت پیام صوتی ناموفق بود.")
                        }
                    }
                }
            },
            modifier = Modifier.size(44.dp),
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text(when {
                loading -> "…"
                playing -> "Ⅱ"
                else -> "▶"
            })
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(30.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                waveform.forEachIndexed { index, barHeight ->
                    val played = index.toFloat() / waveform.size.toFloat() <= progress
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(barHeight.dp)
                            .background(
                                if (played) Color(0xFF55D7AC) else Color(0xFF8DA99D),
                                RoundedCornerShape(3.dp)
                            )
                    )
                }
            }
            Slider(
                value = progress,
                onValueChange = { fraction ->
                    if (durationMs > 0) positionMs = (fraction * durationMs).toInt().coerceIn(0, durationMs)
                },
                onValueChangeFinished = {
                    runCatching { player?.seekTo(positionMs) }.onFailure { error ->
                        onError(error.message ?: "جابجایی در پیام صوتی ناموفق بود.")
                    }
                },
                enabled = player != null && durationMs > 0 && !loading,
                modifier = Modifier.fillMaxWidth().height(22.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatVoiceTime(positionMs), color = Color(0xFFB8D5C9), style = MaterialTheme.typography.labelSmall)
                Text(
                    if (loading) "در حال دریافت…" else formatVoiceTime(durationMs),
                    color = Color(0xFFB8D5C9),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text(
                when {
                    loading -> "در حال دریافت و آماده‌سازی صدا…"
                    player == null -> "برای دریافت و پخش لمس کن"
                    playing -> "در حال پخش"
                    else -> "آماده پخش"
                },
                color = Color(0xFF9FE3C8),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

private fun formatVoiceTime(milliseconds: Int): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
