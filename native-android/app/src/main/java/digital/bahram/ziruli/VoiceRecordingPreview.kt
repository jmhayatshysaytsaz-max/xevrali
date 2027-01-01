package digital.bahram.ziruli

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun VoiceRecordingPreview(
    file: File,
    onSend: () -> Unit,
    onRetake: () -> Unit,
    onCancel: () -> Unit,
    sending: Boolean = false,
    onError: (String) -> Unit = {}
) {
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    var prepared by remember(file.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(file.absolutePath) { mutableStateOf(0) }
    var positionMs by remember(file.absolutePath) { mutableStateOf(0) }
    var playbackError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    val player = remember(file.absolutePath) { MediaPlayer() }

    DisposableEffect(player, file) {
        try {
            player.setOnPreparedListener {
                durationMs = it.duration.coerceAtLeast(0)
                prepared = true
            }
            player.setOnCompletionListener {
                playing = false
                positionMs = durationMs
                runCatching { it.seekTo(0) }
            }
            player.setOnErrorListener { failed, _, _ ->
                playing = false
                playbackError = "پخش صدای ضبط‌شده ممکن نشد."
                onError(playbackError!!)
                runCatching { failed.reset() }
                true
            }
            player.setDataSource(file.absolutePath)
            player.prepareAsync()
        } catch (error: Exception) {
            playbackError = error.message ?: "آماده‌سازی پیش‌نمایش صدا ناموفق بود."
            onError(playbackError!!)
        }
        onDispose {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(playing, prepared) {
        while (playing && prepared) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(positionMs)
            delay(140)
        }
    }

    val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bars = remember(file.absolutePath) { List(32) { index -> 5 + ((index * 17 + index * index * 5) % 21) } }

    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp)
            .background(Color(0xFF102C22), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("پیش‌نمایش پیام صوتی", color = Color(0xFF9FE3C8))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = prepared && playbackError == null && !sending,
                onClick = {
                    runCatching {
                        if (playing) {
                            player.pause()
                            playing = false
                        } else {
                            if (durationMs > 0 && positionMs >= durationMs) {
                                player.seekTo(0)
                                positionMs = 0
                            }
                            player.start()
                            playing = true
                        }
                    }.onFailure {
                        playing = false
                        playbackError = it.message ?: "پخش صدای ضبط‌شده ناموفق بود."
                        onError(playbackError!!)
                    }
                },
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
            ) { Text(if (!prepared) "…" else if (playing) "Ⅱ" else "▶") }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().height(30.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    bars.forEachIndexed { index, barHeight ->
                        Box(
                            Modifier.width(3.dp).height(barHeight.dp)
                                .background(
                                    if (index.toFloat() / bars.size <= progress) Color(0xFF55D7AC) else Color(0xFF77978A),
                                    RoundedCornerShape(3.dp)
                                )
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatVoiceTime(positionMs), color = Color.LightGray)
                    Text(if (prepared) formatVoiceTime(durationMs) else "در حال آماده‌سازی صدا…", color = Color.LightGray)
                }
            }
        }
        playbackError?.let { Text(it, color = Color(0xFFFF9A9A)) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(enabled = prepared && playbackError == null && !sending, onClick = onSend, modifier = Modifier.weight(1f)) {
                Text(if (sending) "در حال ارسال…" else "ارسال ویس")
            }
            TextButton(enabled = !sending, onClick = onRetake) { Text("ضبط مجدد") }
            TextButton(enabled = !sending, onClick = onCancel) { Text("لغو") }
        }
    }
}

private fun formatVoiceTime(milliseconds: Int): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
